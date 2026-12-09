//! JNI surface for the Android app.
//!
//! Intentionally tiny: parse the same CLI string the binary accepts, run
//! [`tg_ws_proxy_rs::server`] on a background Tokio runtime, and push log lines plus
//! the `tg://` link back into Kotlin.  Start/stop is cooperative — completing
//! the watch channel breaks the accept loop the same way a Ctrl+C would.

use std::cell::Cell;
use std::io::{self, Write};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::Duration;

use jni::objects::{Global, JClass, JObject, JString, JValue, JValueOwned};
use jni::signature::MethodSignature;
use jni::strings::JNIString;
use jni::sys::{JNI_FALSE, JNI_TRUE, JNI_VERSION_1_6, jboolean, jint, jlong, jstring};
use jni::{EnvUnowned, Outcome, jni_sig};
use tokio::sync::{Notify, watch};
use tracing_subscriber::layer::SubscriberExt as _;
use tracing_subscriber::util::SubscriberInitExt as _;
use tracing_subscriber::{EnvFilter, Registry, fmt::MakeWriter, reload};

use tg_ws_proxy_rs::check;
use tg_ws_proxy_rs::config::Config;
use tg_ws_proxy_rs::default_domains;
use tg_ws_proxy_rs::proxy;
use tg_ws_proxy_rs::scanner;
use tg_ws_proxy_rs::server;
use tg_ws_proxy_rs::stats::STATS;
use tg_ws_proxy_rs::tun_bridge;
use tg_ws_proxy_rs::vless_xhttp;
use tg_ws_proxy_rs::whitelist_crypto;
use tg_ws_proxy_rs::ws_client;

static JVM: OnceLock<jni::JavaVM> = OnceLock::new();
/// Cached in [`JNI_OnLoad`] / the first `native*` call, while the thread still
/// has the app class loader.  `FindClass` after `AttachCurrentThread` on a
/// Tokio worker sees only the system loader, which cannot see `NativeProxy`
/// and leaves a pending `ClassNotFoundException` that kills the process.
static NATIVE_CLASS: OnceLock<Global<JClass<'static>>> = OnceLock::new();

/// Reload handle for the `EnvFilter` installed by [`install_logging`].
///
/// A global subscriber can only be set once per process, so every Start after
/// the first has to swap the filter through this handle instead: with
/// `--quiet` in the app's default arguments the second `try_init` used to fail
/// silently, which left the Log panel permanently empty and made dropping
/// `--quiet` from the arguments field do nothing until the process was killed.
///
/// The `S` parameter is the subscriber the layer is registered on; the filter
/// is the first `.with()` on a bare `Registry`, so it is simply `Registry`.
static LOG_FILTER: OnceLock<reload::Handle<EnvFilter, Registry>> = OnceLock::new();

/// Signatures of the static Kotlin callbacks (`onNativeLog`, `onNativeError`,
/// `onNativeListening`, `onNativeStopped`), parsed at compile time.
static LOG_SIG: MethodSignature = jni_sig!((arg: JString) -> void);
static VOID_SIG: MethodSignature = jni_sig!(() -> void);

struct ProxyState {
    shutdown: Option<watch::Sender<bool>>,
    reset_notify: Option<Arc<Notify>>,
    thread: Option<std::thread::JoinHandle<()>>,
    /// Set by [`stop_proxy`], cleared when the worker is reaped.  The two
    /// readers need different answers while the runtime winds down: Kotlin
    /// must see `nativeIsRunning() == false` the moment Stop is pressed, or
    /// `ACTION_START` would repaint "Running" over a proxy with no listener,
    /// while [`start_proxy`] must keep refusing until the old runtime is gone.
    /// Only [`start_proxy`] ever clears it, so between a Stop and the next
    /// Start `nativeIsRunning()` answers false whatever the worker is doing.
    stopping: bool,
}

static STATE: Mutex<ProxyState> = Mutex::new(ProxyState {
    shutdown: None,
    reset_notify: None,
    thread: None,
    stopping: false,
});

const NATIVE_CLASS_NAME: &str = "com/f1ndle/tgwsproxy/NativeProxy";

#[unsafe(no_mangle)]
pub extern "system" fn JNI_OnLoad(
    vm: *mut jni::sys::JavaVM,
    _reserved: *mut std::ffi::c_void,
) -> jni::sys::jint {
    // SAFETY: JNI_OnLoad is given a valid JavaVM pointer by the runtime.
    let vm = unsafe { jni::JavaVM::from_raw(vm) };
    let _ = vm.with_top_local_frame(|env| {
        cache_native_class_by_name(env);
        jni::errors::Result::Ok(())
    });
    let _ = JVM.set(vm);
    JNI_VERSION_1_6
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_f1ndle_tgwsproxy_NativeProxy_nativeStart<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    class: JClass<'caller>,
    args: JString<'caller>,
) -> jstring {
    unowned_env
        .with_env(|env| -> jni::errors::Result<jstring> {
            cache_native_class(env, &class);
            let args: String = match args.try_to_string(env) {
                Ok(s) => s,
                Err(e) => {
                    // A failed read leaves a pending exception; NewStringUTF
                    // below is not callable while one is pending, so clear it.
                    env.exception_clear();
                    return throw_string(env, &format!("invalid arguments: {e}"));
                }
            };

            match start_proxy(&args) {
                Ok(()) => Ok(std::ptr::null_mut()),
                Err(e) => throw_string(env, &e),
            }
        })
        .into_outcome()
        .into_value()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_f1ndle_tgwsproxy_NativeProxy_nativeStop<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    class: JClass<'caller>,
) {
    unowned_env
        .with_env(|env| -> jni::errors::Result<()> {
            cache_native_class(env, &class);
            stop_proxy();
            Ok(())
        })
        .into_outcome()
        .into_value();
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_f1ndle_tgwsproxy_NativeProxy_nativeIsRunning<
    'caller,
>(
    mut unowned_env: EnvUnowned<'caller>,
    class: JClass<'caller>,
) -> jboolean {
    unowned_env
        .with_env(|env| -> jni::errors::Result<jboolean> {
            cache_native_class(env, &class);
            Ok(match STATE.lock() {
                Ok(state) => {
                    if !state.stopping && state.thread.as_ref().is_some_and(|t| !t.is_finished()) {
                        JNI_TRUE
                    } else {
                        JNI_FALSE
                    }
                }
                Err(_) => JNI_FALSE,
            })
        })
        .into_outcome()
        .into_value()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_f1ndle_tgwsproxy_NativeProxy_nativeTrimMemory<
    'caller,
>(
    _unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) {
    trim_native_memory();
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_f1ndle_tgwsproxy_NativeProxy_nativeResetConnections<
    'caller,
>(
    _unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) {
    proxy::reset_all_cooldowns();
    if let Ok(state) = STATE.lock()
        && let Some(notify) = &state.reset_notify
    {
        notify.notify_one();
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_f1ndle_tgwsproxy_NativeProxy_nativeGetStats<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) -> jstring {
    unowned_env
        .with_env(|env| -> jni::errors::Result<jstring> {
            let snap = STATS.snapshot();
            let clean_route = snap.last_route.replace(['|', '\n', '\r'], " ");
            let clean_domain = snap.last_domain.replace(['|', '\n', '\r'], " ");
            let payload = format!(
                "{}|{}|{}|{}|{}|{}|{}|{}|{}",
                snap.bytes_up,
                snap.bytes_down,
                snap.active_connections,
                snap.total_connections,
                snap.started_at_ms,
                clean_route,
                clean_domain,
                snap.watchdog_recoveries,
                snap.last_rtt_ms,
            );
            throw_string(env, &payload)
        })
        .into_outcome()
        .into_value()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_f1ndle_tgwsproxy_NativeProxy_nativeResetStats<'caller>(
    _unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) {
    STATS.reset_counters();
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_f1ndle_tgwsproxy_NativeProxy_nativeSetLogQuiet<'caller>(
    _unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    quiet: jboolean,
) {
    let level = if quiet == JNI_TRUE { "off" } else { "info" };
    if let Some(handle) = LOG_FILTER.get() {
        let _ = handle.reload(EnvFilter::new(level));
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_f1ndle_tgwsproxy_NativeProxy_nativeRunCheck<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    class: JClass<'caller>,
    args: JString<'caller>,
) -> jstring {
    unowned_env
        .with_env(|env| -> jni::errors::Result<jstring> {
            cache_native_class(env, &class);
            let args_str: String = match args.try_to_string(env) {
                Ok(s) => s,
                Err(e) => {
                    env.exception_clear();
                    return throw_string(env, &format!("error\tconfig\t0\t0\tinvalid arguments: {e}"));
                }
            };
            let result = run_check_tsv(&args_str);
            throw_string(env, &result)
        })
        .into_outcome()
        .into_value()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_f1ndle_tgwsproxy_NativeProxy_nativeScanCfIps<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    class: JClass<'caller>,
    args: JString<'caller>,
) -> jstring {
    unowned_env
        .with_env(|env| -> jni::errors::Result<jstring> {
            cache_native_class(env, &class);
            let args_str: String = match args.try_to_string(env) {
                Ok(s) => s,
                Err(e) => {
                    env.exception_clear();
                    return throw_string(env, &format!("error\t0\t0\tinvalid arguments: {e}"));
                }
            };
            let result = run_cf_ip_scan_tsv(&args_str);
            throw_string(env, &result)
        })
        .into_outcome()
        .into_value()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_f1ndle_tgwsproxy_NativeProxy_nativeRunSpeedTest<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    class: JClass<'caller>,
    args: JString<'caller>,
) -> jstring {
    unowned_env
        .with_env(|env| -> jni::errors::Result<jstring> {
            cache_native_class(env, &class);
            let args_str: String = match args.try_to_string(env) {
                Ok(s) => s,
                Err(e) => {
                    env.exception_clear();
                    return throw_string(env, &format!("0\t0\t0\t0\t0\tinvalid arguments: {e}"));
                }
            };
            let result = run_speed_test_tsv(&args_str);
            throw_string(env, &result)
        })
        .into_outcome()
        .into_value()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_f1ndle_tgwsproxy_NativeProxy_nativeProbeRtt<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    class: JClass<'caller>,
    args: JString<'caller>,
) -> jlong {
    unowned_env
        .with_env(|env| -> jni::errors::Result<jlong> {
            cache_native_class(env, &class);
            let args_str: String = match args.try_to_string(env) {
                Ok(s) => s,
                Err(_) => {
                    env.exception_clear();
                    return Ok(0);
                }
            };
            Ok(run_probe_rtt(&args_str) as jlong)
        })
        .into_outcome()
        .into_value()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_f1ndle_tgwsproxy_NativeProxy_nativeProbeSnis<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    class: JClass<'caller>,
    args: JString<'caller>,
    extra_snis: JString<'caller>,
) -> jstring {
    unowned_env
        .with_env(|env| -> jni::errors::Result<jstring> {
            cache_native_class(env, &class);
            let args_str: String = match args.try_to_string(env) {
                Ok(s) => s,
                Err(_) => {
                    env.exception_clear();
                    String::new()
                }
            };
            let extra_str: String = match extra_snis.try_to_string(env) {
                Ok(s) => s,
                Err(_) => {
                    env.exception_clear();
                    String::new()
                }
            };
            let result = run_probe_snis_tsv(&args_str, &extra_str);
            throw_string(env, &result)
        })
        .into_outcome()
        .into_value()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_f1ndle_tgwsproxy_NativeProxy_nativeSetWhitelistSealedConfig<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    class: JClass<'caller>,
    enabled: jboolean,
    sealed_b64: JString<'caller>,
    device_hash: JString<'caller>,
) -> jstring {
    unowned_env
        .with_env(|env| -> jni::errors::Result<jstring> {
            cache_native_class(env, &class);
            if enabled != JNI_TRUE {
                let _ = vless_xhttp::set_config(false, None);
                return Ok(std::ptr::null_mut());
            }
            let sealed_str: String = match sealed_b64.try_to_string(env) {
                Ok(s) => s,
                Err(e) => {
                    env.exception_clear();
                    return throw_string(env, &format!("invalid sealed string: {e}"));
                }
            };
            let dev_str: String = match device_hash.try_to_string(env) {
                Ok(s) => s,
                Err(e) => {
                    env.exception_clear();
                    return throw_string(env, &format!("invalid device hash string: {e}"));
                }
            };
            match vless_xhttp::set_sealed_config(true, Some(&sealed_str), Some(&dev_str)) {
                Ok(()) => Ok(std::ptr::null_mut()),
                Err(e) => throw_string(env, &e),
            }
        })
        .into_outcome()
        .into_value()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_f1ndle_tgwsproxy_NativeProxy_nativeSignSubRequest<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    class: JClass<'caller>,
    action: JString<'caller>,
    subject: JString<'caller>,
    device_hash: JString<'caller>,
    widevine_hash: JString<'caller>,
) -> jstring {
    unowned_env
        .with_env(|env| -> jni::errors::Result<jstring> {
            cache_native_class(env, &class);
            let act = match action.try_to_string(env) {
                Ok(s) => s,
                Err(_) => {
                    env.exception_clear();
                    return Ok(std::ptr::null_mut());
                }
            };
            let subj = match subject.try_to_string(env) {
                Ok(s) => s,
                Err(_) => {
                    env.exception_clear();
                    return Ok(std::ptr::null_mut());
                }
            };
            let dev = match device_hash.try_to_string(env) {
                Ok(s) => s,
                Err(_) => {
                    env.exception_clear();
                    return Ok(std::ptr::null_mut());
                }
            };
            let wv = match widevine_hash.try_to_string(env) {
                Ok(s) => s,
                Err(_) => {
                    env.exception_clear();
                    return Ok(std::ptr::null_mut());
                }
            };
            match whitelist_crypto::sign_sub_request(&act, &subj, &dev, &wv) {
                Ok(token) => throw_string(env, &token),
                Err(_) => Ok(std::ptr::null_mut()),
            }
        })
        .into_outcome()
        .into_value()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_f1ndle_tgwsproxy_NativeProxy_nativeIsWhitelistActive<'caller>(
    _unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) -> jboolean {
    if vless_xhttp::is_enabled() {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_f1ndle_tgwsproxy_NativeProxy_nativeStartTun<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    class: JClass<'caller>,
    tun_fd: jint,
    local_socks_port: jint,
) -> jstring {
    unowned_env
        .with_env(|env| -> jni::errors::Result<jstring> {
            cache_native_class(env, &class);
            let port = u16::try_from(local_socks_port).unwrap_or(0);
            match tun_bridge::start(tun_fd, port) {
                Ok(()) => Ok(std::ptr::null_mut()),
                Err(e) => throw_string(env, &e),
            }
        })
        .into_outcome()
        .into_value()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_f1ndle_tgwsproxy_NativeProxy_nativeStopTun<'caller>(
    _unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) {
    tun_bridge::stop();
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_f1ndle_tgwsproxy_NativeProxy_nativeIsTunRunning<'caller>(
    _unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) -> jboolean {
    if tun_bridge::is_running() {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_f1ndle_tgwsproxy_NativeProxy_nativeResetTunConnections<'caller>(
    _unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) {
    vless_xhttp::clear_pool();
    tun_bridge::reset_connections();
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_f1ndle_tgwsproxy_NativeProxy_nativeAutoTune<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    class: JClass<'caller>,
    args: JString<'caller>,
) -> jstring {
    unowned_env
        .with_env(|env| -> jni::errors::Result<jstring> {
            cache_native_class(env, &class);
            let args_str: String = match args.try_to_string(env) {
                Ok(s) => s,
                Err(e) => {
                    env.exception_clear();
                    return throw_string(env, &format!("0\t\t\t1\t0\t0\t0\tinvalid arguments: {e}"));
                }
            };
            let result = run_auto_tune_tsv(&args_str);
            throw_string(env, &result)
        })
        .into_outcome()
        .into_value()
}

#[cfg(target_os = "android")]
unsafe extern "C" {
    fn mallopt(param: i32, value: i32) -> i32;
}

/// Force the Android Bionic allocator (Scudo / jemalloc) to purge all freed,
/// dirty pages back to the Linux kernel via `madvise(MADV_DONTNEED)`.
pub fn trim_native_memory() {
    #[cfg(target_os = "android")]
    unsafe {
        // M_PURGE = -101 on Android Bionic (purges dirty/cached pages back to kernel)
        let _ = mallopt(-101, 0);
    }
}

/// Extract the value from a `with_env` outcome, falling back to the default on
/// any JNI error or panic — the Kotlin side is only ever told success or an
/// error `jstring`, never made to observe a Rust panic.
trait OutcomeValue {
    type Value;
    fn into_value(self) -> Self::Value;
}

impl<T: Default> OutcomeValue for Outcome<T, jni::errors::Error> {
    type Value = T;

    fn into_value(self) -> T {
        match self {
            Outcome::Ok(value) => value,
            Outcome::Err(_) | Outcome::Panic(_) => T::default(),
        }
    }
}

fn cache_native_class(env: &mut jni::Env, class: &JClass) {
    if NATIVE_CLASS.get().is_some() {
        return;
    }
    if let Ok(global) = env.new_global_ref(class) {
        let _ = NATIVE_CLASS.set(global);
    }
}

fn cache_native_class_by_name(env: &mut jni::Env) {
    if NATIVE_CLASS.get().is_some() {
        return;
    }
    match env.find_class(JNIString::new(NATIVE_CLASS_NAME)) {
        Ok(class) => cache_native_class(env, &class),
        Err(_) => {
            env.exception_clear();
        }
    }
}

fn throw_string(env: &mut jni::Env, msg: &str) -> jni::errors::Result<jstring> {
    match JString::new(env, msg) {
        Ok(s) => Ok(s.into_raw()),
        Err(_) => Ok(std::ptr::null_mut()),
    }
}

fn start_proxy(args: &str) -> Result<(), String> {
    let mut state = STATE
        .lock()
        .map_err(|_| "proxy state lock poisoned".to_string())?;
    // Reap a worker that has already exited — a `--check` run, a startup
    // failure, or a Stop whose runtime has finished winding down — so the guard
    // below only ever sees a thread that is still doing something.
    if state.thread.as_ref().is_some_and(|t| t.is_finished()) {
        state.thread = None;
        state.reset_notify = None;
        state.stopping = false;
    }
    if state.thread.is_some() {
        // If the worker is currently shutting down, wait for it to cleanly finish
        // so rapid stop-then-start transitions succeed without error.
        if state.stopping {
            let prev_thread = state.thread.take();
            drop(state);
            if let Some(t) = prev_thread {
                let _ = t.join();
            }
            state = STATE
                .lock()
                .map_err(|_| "proxy state lock poisoned".to_string())?;
            state.stopping = false;
            state.thread = None;
        } else {
            return Err("proxy is already running".into());
        }
    }

    let config = Config::try_from_cli_line(args)?;
    install_logging(&config);
    server::install_crypto_provider();

    let (shutdown_tx, shutdown_rx) = watch::channel(false);
    let reset_notify = Arc::new(Notify::new());
    let reset_notify_for_server = Arc::clone(&reset_notify);

    let thread = std::thread::Builder::new()
        .name("tg-ws-proxy".into())
        .spawn(move || {
            let rt = match tokio::runtime::Builder::new_multi_thread()
                .enable_all()
                // The default is one worker per core, i.e. 8+ threads with
                // stacks on a modern phone for an accept loop.  Two is enough
                // and is the right floor: nothing on a worker blocks (DNS goes
                // to the blocking pool via `lookup_host`), but the per-packet
                // AES-CTR and SHA-256 work is real CPU time, so a second
                // worker stays parked to drive the shared IO driver while the
                // first is mid-burst.
                .worker_threads(2)
                .max_blocking_threads(8)
                .thread_name("tg-ws-worker")
                .on_thread_start(attach_runtime_thread)
                .on_thread_stop(detach_runtime_thread)
                .build()
            {
                Ok(rt) => rt,
                Err(e) => {
                    emit_error(&format!("failed to start runtime: {e}"));
                    return;
                }
            };

            let result = rt.block_on(async move {
                let mut shutdown_trim_rx = shutdown_rx.clone();
                tokio::spawn(async move {
                    let mut interval = tokio::time::interval(Duration::from_secs(60));
                    loop {
                        tokio::select! {
                            _ = interval.tick() => {
                                trim_native_memory();
                            }
                            res = shutdown_trim_rx.changed() => {
                                if res.is_err() || *shutdown_trim_rx.borrow() {
                                    break;
                                }
                            }
                        }
                    }
                });

                let shutdown = async move {
                    let mut rx = shutdown_rx;
                    loop {
                        if *rx.borrow() {
                            break;
                        }
                        if rx.changed().await.is_err() {
                            break;
                        }
                    }
                };
                server::run_with_listen_and_reset(
                    config,
                    shutdown,
                    Some(reset_notify_for_server),
                    |info| {
                        emit_listening(&info.tg_link);
                    },
                )
                .await
            });

            // Wind down first, report second.  Reporting here would be true
            // about the port — the listener was dropped when `block_on`
            // returned — but not about the shim: `start_proxy` refuses with
            // "proxy is still stopping" until this thread is finished, and
            // Kotlin turns a reported stop straight into a "Start" button, so
            // reporting first meant Stop, "Stopped", Start, red error, nothing
            // started.  A reported stop has to mean startable.
            //
            // `shutdown_timeout` rather than a plain `drop(rt)`, which would
            // block indefinitely on an outstanding blocking task (a stuck
            // `getaddrinfo`).  So the cost of the new order is bounded: if
            // teardown really takes the full two seconds, the app keeps saying
            // "Running" for those two seconds, which is what is actually
            // happening.  `stop_proxy` still returns to the main thread at
            // once; only this report waits.
            rt.shutdown_timeout(Duration::from_secs(2));

            // Last statement in the thread body on purpose: whatever Kotlin
            // does on the callback, `thread.is_finished()` is a return away.
            match result {
                Ok(()) => emit_stopped(),
                Err(e) => emit_error(&format!("proxy failed: {e}")),
            }
        })
        .map_err(|e| format!("failed to spawn proxy thread: {e}"))?;

    state.shutdown = Some(shutdown_tx);
    state.reset_notify = Some(reset_notify);
    state.thread = Some(thread);
    state.stopping = false;
    Ok(())
}

fn run_check_tsv(args: &str) -> String {
    let mut config = match Config::try_from_cli_line(args) {
        Ok(cfg) => cfg,
        Err(e) => {
            let clean = e.replace(['\t', '\n', '\r'], " ");
            return format!("error\tconfig\t0\t0\t{clean}");
        }
    };
    server::install_crypto_provider();
    let outbound = match config.outbound_connector() {
        Ok(o) => o,
        Err(e) => {
            let clean = e.replace(['\t', '\n', '\r'], " ");
            return format!("error\toutbound\t0\t0\t{clean}");
        }
    };

    let rt = match tokio::runtime::Builder::new_current_thread()
        .enable_all()
        .build()
    {
        Ok(rt) => rt,
        Err(e) => {
            let clean = format!("{e}").replace(['\t', '\n', '\r'], " ");
            return format!("error\truntime\t0\t0\t{clean}");
        }
    };

    let entries = rt.block_on(async move {
        if let Some(ref domains_url) = config.domains_url {
            let remote = default_domains::fetch_remote_domains_with_outbound(domains_url, &outbound).await;
            for d in remote {
                if !config.cf_domains.contains(&d) {
                    config.cf_domains.push(d);
                }
            }
        }
        if config.default_domains {
            let fetched = default_domains::fetch_default_domains_with_outbound(&outbound).await;
            for d in fetched {
                if !config.cf_domains.contains(&d) {
                    config.cf_domains.push(d);
                }
            }
        }
        check::run_check_entries_with_outbound(&config, &outbound).await
    });

    if entries.is_empty() {
        return String::new();
    }

    let mut out = String::new();
    for entry in entries {
        let target = entry.target.replace(['\t', '\n', '\r'], " ");
        let detail = entry.detail.replace(['\t', '\n', '\r'], " ");
        let ok_flag = if entry.ok { 1 } else { 0 };
        let latency = entry.latency_ms.unwrap_or(0);
        if !out.is_empty() {
            out.push('\n');
        }
        out.push_str(&format!(
            "{}\t{}\t{}\t{}\t{}",
            entry.kind, target, ok_flag, latency, detail
        ));
    }
    out
}

fn run_cf_ip_scan_tsv(args: &str) -> String {
    let mut config = match Config::try_from_cli_line(args) {
        Ok(cfg) => cfg,
        Err(e) => {
            let clean = e.replace(['\t', '\n', '\r'], " ");
            return format!("error\t0\t0\t{clean}");
        }
    };
    server::install_crypto_provider();
    ws_client::set_tls_fragmentation(config.tls_frag);
    let outbound = match config.outbound_connector() {
        Ok(o) => o,
        Err(e) => {
            let clean = e.replace(['\t', '\n', '\r'], " ");
            return format!("error\t0\t0\t{clean}");
        }
    };
    let rt = match tokio::runtime::Builder::new_current_thread()
        .enable_all()
        .build()
    {
        Ok(rt) => rt,
        Err(e) => {
            let clean = format!("{e}").replace(['\t', '\n', '\r'], " ");
            return format!("error\t0\t0\t{clean}");
        }
    };

    let entries = rt.block_on(async move {
        if config.cf_domains.is_empty()
            && let Some(ref domains_url) = config.domains_url
        {
            let remote = default_domains::fetch_remote_domains_with_outbound(domains_url, &outbound).await;
            for d in remote {
                if !config.cf_domains.contains(&d) {
                    config.cf_domains.push(d);
                }
            }
        }
        let remote_ips = scanner::fetch_remote_cf_ips("https://ota.f1ndle.biz/api/cf-ips.txt", &outbound).await;
        scanner::scan_cf_ips(&config, &outbound, &remote_ips).await
    });

    let mut out = String::new();
    for entry in entries {
        let ip = entry.ip.replace(['\t', '\n', '\r'], " ");
        let detail = entry.detail.replace(['\t', '\n', '\r'], " ");
        let ok_flag = if entry.ok { 1 } else { 0 };
        let latency = entry.latency_ms.unwrap_or(0);
        if !out.is_empty() {
            out.push('\n');
        }
        out.push_str(&format!("{ip}\t{ok_flag}\t{latency}\t{detail}"));
    }
    out
}

fn run_speed_test_tsv(args: &str) -> String {
    let mut config = match Config::try_from_cli_line(args) {
        Ok(cfg) => cfg,
        Err(e) => {
            let clean = e.replace(['\t', '\n', '\r'], " ");
            return format!("0\t0\t0\t0\t0\t{clean}");
        }
    };
    server::install_crypto_provider();
    ws_client::set_tls_fragmentation(config.tls_frag);
    let outbound = match config.outbound_connector() {
        Ok(o) => o,
        Err(e) => {
            let clean = e.replace(['\t', '\n', '\r'], " ");
            return format!("0\t0\t0\t0\t0\t{clean}");
        }
    };
    let rt = match tokio::runtime::Builder::new_current_thread()
        .enable_all()
        .build()
    {
        Ok(rt) => rt,
        Err(e) => {
            let clean = format!("{e}").replace(['\t', '\n', '\r'], " ");
            return format!("0\t0\t0\t0\t0\t{clean}");
        }
    };

    let res = rt.block_on(async move {
        if config.cf_domains.is_empty()
            && let Some(ref domains_url) = config.domains_url
        {
            let remote = default_domains::fetch_remote_domains_with_outbound(domains_url, &outbound).await;
            for d in remote {
                if !config.cf_domains.contains(&d) {
                    config.cf_domains.push(d);
                }
            }
        }
        scanner::run_speed_test(&config, &outbound).await
    });

    let ok_flag = if res.ok { 1 } else { 0 };
    let throttled_flag = if res.throttled { 1 } else { 0 };
    let detail = res.detail.replace(['\t', '\n', '\r'], " ");
    format!(
        "{}\t{}\t{}\t{}\t{}\t{}",
        ok_flag, res.rtt_ms, res.speed_kbps, res.bytes_downloaded, throttled_flag, detail
    )
}

fn run_probe_rtt(args: &str) -> u64 {
    let mut config = match Config::try_from_cli_line(args) {
        Ok(cfg) => cfg,
        Err(_) => return 0,
    };
    server::install_crypto_provider();
    let outbound = match config.outbound_connector() {
        Ok(o) => o,
        Err(_) => return 0,
    };
    let rt = match tokio::runtime::Builder::new_current_thread()
        .enable_all()
        .build()
    {
        Ok(rt) => rt,
        Err(_) => return 0,
    };
    rt.block_on(async move {
        if config.cf_domains.is_empty()
            && let Some(ref domains_url) = config.domains_url
        {
            let remote = default_domains::fetch_remote_domains_with_outbound(domains_url, &outbound).await;
            for d in remote {
                if !config.cf_domains.contains(&d) {
                    config.cf_domains.push(d);
                }
            }
        }
        scanner::probe_live_rtt(&config, &outbound).await.unwrap_or(0)
    })
}

fn run_probe_snis_tsv(args: &str, extra_snis: &str) -> String {
    server::install_crypto_provider();
    let outbound = Config::try_from_cli_line(args)
        .ok()
        .and_then(|c| c.outbound_connector().ok())
        .unwrap_or_else(tg_ws_proxy_rs::outbound::OutboundConnector::direct);
    let rt = match tokio::runtime::Builder::new_current_thread()
        .enable_all()
        .build()
    {
        Ok(rt) => rt,
        Err(_) => return String::new(),
    };
    let extras: Vec<String> = extra_snis
        .split([',', ' ', '\n', '\t'])
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(ToOwned::to_owned)
        .collect();
    let entries = rt.block_on(async move { scanner::probe_snis(&outbound, &extras).await });
    let mut out = String::new();
    for entry in entries {
        let host = entry.host.replace(['\t', '\n', '\r'], " ");
        let detail = entry.detail.replace(['\t', '\n', '\r'], " ");
        let ok_flag = if entry.ok { 1 } else { 0 };
        let latency = entry.latency_ms.unwrap_or(0);
        if !out.is_empty() {
            out.push('\n');
        }
        out.push_str(&format!("{host}\t{ok_flag}\t{latency}\t{detail}"));
    }
    out
}

fn run_auto_tune_tsv(args: &str) -> String {
    let mut config = match Config::try_from_cli_line(args) {
        Ok(cfg) => cfg,
        Err(e) => {
            let clean = e.replace(['\t', '\n', '\r'], " ");
            return format!("0\t\t\t1\t0\t0\t0\t{clean}");
        }
    };
    server::install_crypto_provider();
    ws_client::set_tls_fragmentation(config.tls_frag);
    let outbound = match config.outbound_connector() {
        Ok(o) => o,
        Err(e) => {
            let clean = e.replace(['\t', '\n', '\r'], " ");
            return format!("0\t\t\t1\t0\t0\t0\t{clean}");
        }
    };
    let rt = match tokio::runtime::Builder::new_current_thread()
        .enable_all()
        .build()
    {
        Ok(rt) => rt,
        Err(e) => {
            let clean = format!("{e}").replace(['\t', '\n', '\r'], " ");
            return format!("0\t\t\t1\t0\t0\t0\t{clean}");
        }
    };
    let res = rt.block_on(async move {
        if let Some(ref domains_url) = config.domains_url {
            let remote = default_domains::fetch_remote_domains_with_outbound(domains_url, &outbound).await;
            for d in remote {
                if !config.cf_domains.contains(&d) {
                    config.cf_domains.push(d);
                }
            }
        }
        if config.default_domains {
            let fetched = default_domains::fetch_default_domains_with_outbound(&outbound).await;
            for d in fetched {
                if !config.cf_domains.contains(&d) {
                    config.cf_domains.push(d);
                }
            }
        }
        scanner::run_auto_tune(&config, &outbound).await
    });

    let ok_flag = if res.ok { 1 } else { 0 };
    let no_tls_flag = if res.cf_no_tls { 1 } else { 0 };
    let throttled_flag = if res.throttled { 1 } else { 0 };
    let domain = res.best_domain.replace(['\t', '\n', '\r'], " ");
    let ips = res.cf_ips_csv.replace(['\t', '\n', '\r'], " ");
    let summary = res.summary.replace(['\t', '\n', '\r'], " ");
    format!(
        "{}\t{}\t{}\t{}\t{}\t{}\t{}\t{}",
        ok_flag, domain, ips, no_tls_flag, res.best_rtt_ms, res.speed_kbps, throttled_flag, summary
    )
}

fn stop_proxy() {
    let mut state = match STATE.lock() {
        Ok(s) => s,
        Err(_) => return,
    };
    if let Some(tx) = state.shutdown.take() {
        let _ = tx.send(true);
    }
    state.reset_notify = None;
    // Deliberately no `join()`: this runs on the Android main thread, and the
    // worker's tail is a bounded runtime shutdown that may still be waiting on
    // a blocking task the OS has stalled (`getaddrinfo`) — an ANR is a much
    // worse outcome than a proxy that takes a moment to finish winding down.
    // The join handle stays in `STATE` so `start_proxy` can still tell "winding
    // down" from "idle".
    state.stopping = true;
}

fn install_logging(config: &Config) {
    let log_level = if config.quiet {
        "off"
    } else if config.verbose {
        // `jni` narrates every thread attach and detach at debug level. That is
        // this file's own plumbing rather than anything the proxy did, and it
        // arrives through tracing-log's bridge from inside the very forwarding
        // path that produced it, so it is noise in the Log panel and a loop
        // waiting for the guard on [`IN_JNI_CALL`] to slip.
        "debug,jni=off"
    } else {
        "info"
    };

    let env_filter =
        tracing_subscriber::EnvFilter::try_from_default_env().unwrap_or_else(|_| log_level.into());

    if let Some(handle) = LOG_FILTER.get() {
        // Reloading also rebuilds tracing's interest cache, which recomputes
        // the global max level — without that a first Start at `off` would pin
        // it to OFF and no later `info!` would ever reach a callsite.
        let _ = handle.reload(env_filter);
        return;
    }

    let (filter, handle) = reload::Layer::new(env_filter);
    // `Registry` + `fmt::layer()` is the same stack the `fmt()` builder used,
    // so the line format is unchanged; it is spelled out only because the
    // builder gives no way to wrap its filter in a reloadable layer.
    let installed = Registry::default()
        .with(filter)
        .with(
            tracing_subscriber::fmt::layer()
                .with_ansi(false)
                .with_target(false)
                .with_writer(AndroidMakeWriter),
        )
        .try_init()
        .is_ok();
    if installed {
        let _ = LOG_FILTER.set(handle);
    }
}

struct AndroidMakeWriter;

impl<'a> MakeWriter<'a> for AndroidMakeWriter {
    type Writer = AndroidWriter;

    fn make_writer(&'a self) -> Self::Writer {
        AndroidWriter { buf: Vec::new() }
    }
}

struct AndroidWriter {
    buf: Vec<u8>,
}

impl Write for AndroidWriter {
    fn write(&mut self, data: &[u8]) -> io::Result<usize> {
        self.buf.extend_from_slice(data);
        drain_lines(&mut self.buf);
        Ok(data.len())
    }

    fn flush(&mut self) -> io::Result<()> {
        if !self.buf.is_empty() {
            let line = String::from_utf8_lossy(&self.buf).into_owned();
            self.buf.clear();
            forward_line(&line);
        }
        Ok(())
    }
}

impl Drop for AndroidWriter {
    fn drop(&mut self) {
        let _ = self.flush();
    }
}

fn drain_lines(buf: &mut Vec<u8>) {
    while let Some(pos) = buf.iter().position(|&b| b == b'\n') {
        let mut line: Vec<u8> = buf.drain(..=pos).collect();
        line.pop();
        if line.last() == Some(&b'\r') {
            line.pop();
        }
        if !line.is_empty() {
            forward_line(&String::from_utf8_lossy(&line));
        }
    }
}

fn forward_line(line: &str) {
    logcat(line);
    emit_log(line);
}

fn logcat(line: &str) {
    const ANDROID_LOG_INFO: i32 = 4;
    #[link(name = "log")]
    unsafe extern "C" {
        fn __android_log_write(
            prio: i32,
            tag: *const std::ffi::c_char,
            text: *const std::ffi::c_char,
        ) -> i32;
    }

    let Ok(text) = std::ffi::CString::new(line.replace('\0', "")) else {
        return;
    };
    let tag = c"tg-ws-proxy";
    // SAFETY: both pointers are valid C strings for the duration of the call.
    unsafe {
        __android_log_write(ANDROID_LOG_INFO, tag.as_ptr(), text.as_ptr());
    }
}

fn emit_log(line: &str) {
    call_static("onNativeLog", line);
}

/// Report a startup failure the way `nativeStart`'s return value would have,
/// had it been synchronous: the app flips out of the running state and shows
/// the message as the current error instead of a scrollback-only log line.
fn emit_error(line: &str) {
    logcat(line);
    call_static("onNativeError", line);
}

fn emit_listening(link: &str) {
    call_static("onNativeListening", link);
}

/// Report a clean worker exit — `--check` success or a graceful shutdown —
/// so the app leaves the running state even though no error occurred.
fn emit_stopped() {
    call_static_void("onNativeStopped");
}

fn call_static(method: &str, arg: &str) {
    call_static_impl(|env, class| {
        let jarg = JString::new(env, arg)?;
        let jarg: JObject = jarg.into();
        env.call_static_method(
            class,
            JNIString::new(method),
            &LOG_SIG,
            &[JValue::Object(&jarg)],
        )
    });
}

fn call_static_void(method: &str) {
    call_static_impl(|env, class| {
        env.call_static_method(class, JNIString::new(method), &VOID_SIG, &[])
    });
}

/// Attach a Tokio runtime thread to the JVM as it starts.
///
/// [`jni::JavaVM::attach_current_thread`] requests a *permanent* attachment
/// (jni's `AttachConfig::scoped` defaults to false), tracked in the crate's own
/// thread-local, so this is not about avoiding an attach per log line —
/// [`call_static_impl`] already pays that only once per thread.  It is about
/// tokio's blocking-pool threads, which are created on demand and reaped after
/// ten idle seconds: every replacement thread that logged used to pay a full
/// `AttachCurrentThread` on its first line.  Doing it here instead makes the
/// attachment lifetime match the thread's, for workers and pool threads alike
/// (tokio spawns its multi-thread workers onto the blocking pool, so both kinds
/// run this callback).
fn attach_runtime_thread() {
    let Some(_reentry) = JniReentryGuard::acquire() else {
        return;
    };
    if let Some(vm) = JVM.get() {
        let _ = vm.attach_current_thread(|_env| jni::errors::Result::Ok(()));
    }
}

/// Detach explicitly rather than leaving it to the thread-local destructor, so
/// a pool thread the runtime is recycling is off the JVM's books before it
/// exits.  Safe here because tokio runs this after the pool loop has returned:
/// no `Env` or `AttachGuard` is left on the stack, which is the one case
/// `detach_current_thread` refuses.
fn detach_runtime_thread() {
    // Held across the detach itself, not just around a callback: jni logs the
    // detach, and forwarding that line would re-attach this thread on its way
    // out. That is the abort described on [`IN_JNI_CALL`].
    let Some(_reentry) = JniReentryGuard::acquire() else {
        return;
    };
    if let Some(vm) = JVM.get() {
        let _ = vm.detach_current_thread();
    }
}

thread_local! {
    /// True while this thread is inside a JNI call this file made.
    ///
    /// `jni` reports every attach and detach through the `log` crate, and
    /// `SubscriberInitExt::init` installs tracing-log's bridge, so those
    /// records reach [`AndroidMakeWriter`] like any other line.  Forwarding one
    /// enters [`call_static_impl`], which attaches the thread, which logs.  On
    /// the detach path it is worse than a loop: the forwarded line re-attaches
    /// the very thread jni is in the middle of detaching, and the process took
    /// SIGABRT on a tokio worker the first time anything ran with `--verbose`.
    ///
    /// Every line still reaches logcat, which is a plain FFI write and cannot
    /// re-enter.  What this suppresses is only the nested trip into Kotlin.
    static IN_JNI_CALL: Cell<bool> = const { Cell::new(false) };
}

/// Holds [`IN_JNI_CALL`] for as long as it lives, so an early return or an
/// unwind cannot leave the flag stuck — which would silence the app's Log
/// panel for the rest of the process while logcat kept filling.
struct JniReentryGuard;

impl JniReentryGuard {
    /// `None` when this thread is already inside a JNI call, i.e. when the
    /// caller is a log line produced by one.
    fn acquire() -> Option<Self> {
        // `try_with`, not `with`: a line can still be forwarded while the
        // thread is being torn down (`AndroidWriter` flushes from its `Drop`),
        // and by then the thread-local may already be gone. `with` panics
        // there, and a panic across the JNI boundary aborts the process --
        // which is the failure this whole guard exists to prevent. A destroyed
        // flag reads as "already inside a call", so the line goes to logcat
        // and no further.
        IN_JNI_CALL
            .try_with(|in_call| {
                if in_call.get() {
                    None
                } else {
                    in_call.set(true);
                    Some(Self)
                }
            })
            .unwrap_or(None)
    }
}

impl Drop for JniReentryGuard {
    fn drop(&mut self) {
        let _ = IN_JNI_CALL.try_with(|in_call| in_call.set(false));
    }
}

/// Left deliberately self-attaching: most startup lines are emitted from the
/// "tg-ws-proxy" thread that drives `block_on`, which the runtime did not
/// create and [`attach_runtime_thread`] therefore never sees.
fn call_static_impl(
    call: impl for<'l> FnOnce(
        &mut jni::Env<'l>,
        &Global<JClass<'static>>,
    ) -> jni::errors::Result<JValueOwned<'l>>,
) {
    // Dropped at the end of the call; see [`IN_JNI_CALL`].
    let Some(_reentry) = JniReentryGuard::acquire() else {
        return;
    };
    let Some(vm) = JVM.get() else {
        return;
    };
    let Some(class) = NATIVE_CLASS.get() else {
        return;
    };
    let _ = vm.attach_current_thread(|env| -> jni::errors::Result<()> {
        if call(env, class).is_err() {
            // A pending exception on a detached worker is fatal (this is what
            // crashed Start: ClassNotFoundException from FindClass).
            env.exception_clear();
        }
        Ok(())
    });
}
