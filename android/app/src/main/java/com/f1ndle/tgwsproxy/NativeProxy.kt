package com.f1ndle.tgwsproxy

/**
 * JNI boundary for `crates/android-jni/src/android.rs`.
 *
 * The native side calls [onNativeLog], [onNativeListening], [onNativeError]
 * and [onNativeStopped] on whichever thread the Tokio runtime happens to be
 * on; [ProxyBridge] hops to the main thread for UI observers.
 */
object NativeProxy {
    init {
        System.loadLibrary("tg_ws_proxy_jni")
    }

    fun load() {
        // Touch the object so `init` runs from Application.onCreate.
    }

    @JvmStatic
    external fun nativeStart(args: String): String?

    @JvmStatic
    external fun nativeStop()

    @JvmStatic
    external fun nativeIsRunning(): Boolean

    @JvmStatic
    external fun nativeTrimMemory()

    @JvmStatic
    external fun nativeResetConnections()

    @JvmStatic
    external fun nativeGetStats(): String?

    @JvmStatic
    external fun nativeResetStats()

    @JvmStatic
    external fun nativeSetLogQuiet(quiet: Boolean)

    @JvmStatic
    external fun nativeRunCheck(args: String): String?

    @JvmStatic
    external fun nativeScanCfIps(args: String): String?

    @JvmStatic
    external fun nativeRunSpeedTest(args: String): String?

    @JvmStatic
    external fun nativeProbeRtt(args: String): Long

    @JvmStatic
    external fun nativeProbeSnis(args: String, extraSnis: String): String?

    @JvmStatic
    external fun nativeAutoTune(args: String): String?

    @JvmStatic
    external fun nativeSetWhitelistSealedConfig(
        enabled: Boolean,
        sealedB64: String,
        deviceHash: String,
    ): String?

    @JvmStatic
    external fun nativeSignSubRequest(
        action: String,
        subject: String,
        deviceHash: String,
        widevineHash: String,
    ): String?

    @JvmStatic
    external fun nativeIsWhitelistActive(): Boolean

    @JvmStatic
    external fun nativeStartTun(tunFd: Int, localSocksPort: Int): String?

    @JvmStatic
    external fun nativeStopTun()

    @JvmStatic
    external fun nativeIsTunRunning(): Boolean

    @JvmStatic
    external fun nativeResetTunConnections()

    @JvmStatic
    fun onNativeLog(line: String) {
        ProxyBridge.onLog(line)
    }

    @JvmStatic
    fun onNativeListening(link: String) {
        ProxyBridge.onListening(link)
    }

    @JvmStatic
    fun onNativeError(message: String) {
        ProxyBridge.reportError(message)
    }

    @JvmStatic
    fun onNativeStopped() {
        ProxyBridge.setRunning(false)
    }
}

