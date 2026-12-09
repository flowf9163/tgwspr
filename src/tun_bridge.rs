//! Pure-Rust userspace TCP/IP TUN bridge for Android per-app direct Telegram bypass.
//!
//! When enabled via Android `VpnService` (scoped strictly to installed Telegram clients via
//! `addAllowedApplication`), raw IPv4 packets arrive on the TUN file descriptor:
//! - TCP connections are terminated by `smoltcp` (`any_ip = true`) and bridged to:
//!   1. Native VLESS + XHTTP tunnel when Whitelist Bypass Mode is active;
//!   2. Local hybrid SOCKS5 proxy (`127.0.0.1:<port>`, free Cloudflare WS) when on Wi-Fi
//!      and the local proxy is running;
//!   3. Direct TCP fallback otherwise.
//! - UDP/53 DNS queries are forwarded directly to whitelisted upstream DNS (`77.88.8.8:53`,
//!   fallback `1.1.1.1:53`) so name resolution works even under strict mobile white-lists.

#[cfg(unix)]
mod imp {
    use std::collections::{HashMap, VecDeque};
    use std::fs::File;
    use std::io::{self, Read, Write};
    use std::net::{Ipv4Addr, SocketAddr, SocketAddrV4};
    use std::os::fd::{AsRawFd, FromRawFd};
    use std::sync::{Arc, Mutex, OnceLock};
    use std::time::{Duration, Instant};

    use smoltcp::iface::{Config as IfaceConfig, Interface, SocketHandle, SocketSet};
    use smoltcp::phy::{Device, DeviceCapabilities, Medium, RxToken, TxToken};
    use smoltcp::socket::tcp;
    use smoltcp::time::{Duration as SmolDuration, Instant as SmolInstant};
    use smoltcp::wire::{HardwareAddress, IpAddress, IpCidr, IpListenEndpoint, Ipv4Address};
    use tokio::io::unix::AsyncFd;
    use tokio::io::{AsyncReadExt, AsyncWriteExt};
    use tokio::net::{TcpStream, UdpSocket};
    use tokio::sync::{Notify, mpsc, watch};
    use tracing::{debug, info, warn};

    use crate::stats::STATS;
    use crate::vless_xhttp;

    const TUN_MTU: usize = 1500;
    const MAX_TUN_SOCKETS: usize = 256;
    const TCP_BUF_SIZE: usize = 64 * 1024;
    const IDLE_TIMEOUT: Duration = Duration::from_secs(600);

    type FourTuple = (Ipv4Addr, u16, Ipv4Addr, u16);

    struct TunController {
        shutdown: Option<watch::Sender<bool>>,
        reset_notify: Option<Arc<Notify>>,
        thread: Option<std::thread::JoinHandle<()>>,
    }

    static TUN_STATE: OnceLock<Mutex<TunController>> = OnceLock::new();

    fn controller() -> &'static Mutex<TunController> {
        TUN_STATE.get_or_init(|| {
            Mutex::new(TunController {
                shutdown: None,
                reset_notify: None,
                thread: None,
            })
        })
    }

    pub fn start(tun_fd: i32, local_socks_port: u16) -> Result<(), String> {
        if tun_fd < 0 {
            return Err("invalid TUN fd".to_string());
        }
        stop();

        // Set non-blocking mode for tokio AsyncFd
        let flags = unsafe { libc::fcntl(tun_fd, libc::F_GETFL) };
        if flags < 0 {
            return Err("fcntl(F_GETFL) failed on TUN fd".to_string());
        }
        if unsafe { libc::fcntl(tun_fd, libc::F_SETFL, flags | libc::O_NONBLOCK) } < 0 {
            return Err("fcntl(F_SETFL, O_NONBLOCK) failed on TUN fd".to_string());
        }

        // SAFETY: Android VpnService.Builder.establish().detachFd() transfers ownership of tun_fd.
        let file = unsafe { File::from_raw_fd(tun_fd) };

        let (shutdown_tx, shutdown_rx) = watch::channel(false);
        let reset_notify = Arc::new(Notify::new());
        let reset_clone = Arc::clone(&reset_notify);

        let handle = std::thread::Builder::new()
            .name("tgws-tun".to_string())
            .spawn(move || {
                let rt = match tokio::runtime::Builder::new_multi_thread()
                    .worker_threads(2)
                    .enable_all()
                    .build()
                {
                    Ok(rt) => rt,
                    Err(e) => {
                        warn!("[tun] failed to create tokio runtime: {}", e);
                        return;
                    }
                };
                rt.block_on(async move {
                    if let Err(e) =
                        run_tun_loop(file, local_socks_port, shutdown_rx, reset_clone).await
                    {
                        warn!("[tun] loop exited with error: {}", e);
                    }
                });
            })
            .map_err(|e| format!("failed to spawn TUN thread: {e}"))?;

        if let Ok(mut guard) = controller().lock() {
            guard.shutdown = Some(shutdown_tx);
            guard.reset_notify = Some(reset_notify);
            guard.thread = Some(handle);
        }
        Ok(())
    }

    pub fn stop() {
        let (tx, handle) = {
            let Ok(mut guard) = controller().lock() else {
                return;
            };
            guard.reset_notify = None;
            (guard.shutdown.take(), guard.thread.take())
        };
        if let Some(tx) = tx {
            let _ = tx.send(true);
        }
        if let Some(h) = handle {
            let _ = h.join();
        }
    }

    pub fn is_running() -> bool {
        let Ok(guard) = controller().lock() else {
            return false;
        };
        guard.thread.as_ref().is_some_and(|t| !t.is_finished())
    }

    pub fn reset_connections() {
        if let Ok(guard) = controller().lock()
            && let Some(notify) = &guard.reset_notify
        {
            notify.notify_one();
        }
    }

    // ── Virtual smoltcp Device backed by in-memory queues ────────────────

    struct VirtualTunDevice {
        rx_queue: VecDeque<Vec<u8>>,
        tx_queue: VecDeque<Vec<u8>>,
    }

    impl VirtualTunDevice {
        fn new() -> Self {
            Self {
                rx_queue: VecDeque::with_capacity(64),
                tx_queue: VecDeque::with_capacity(64),
            }
        }
    }

    struct MemRxToken(Vec<u8>);

    impl RxToken for MemRxToken {
        fn consume<R, F>(self, f: F) -> R
        where
            F: FnOnce(&[u8]) -> R,
        {
            f(&self.0)
        }
    }

    struct MemTxToken<'a>(&'a mut VecDeque<Vec<u8>>);

    impl TxToken for MemTxToken<'_> {
        fn consume<R, F>(self, len: usize, f: F) -> R
        where
            F: FnOnce(&mut [u8]) -> R,
        {
            let mut buf = vec![0u8; len];
            let res = f(&mut buf);
            self.0.push_back(buf);
            res
        }
    }

    impl Device for VirtualTunDevice {
        type RxToken<'a> = MemRxToken;
        type TxToken<'a> = MemTxToken<'a>;

        fn receive(&mut self, _timestamp: SmolInstant) -> Option<(Self::RxToken<'_>, Self::TxToken<'_>)> {
            let pkt = self.rx_queue.pop_front()?;
            Some((MemRxToken(pkt), MemTxToken(&mut self.tx_queue)))
        }

        fn transmit(&mut self, _timestamp: SmolInstant) -> Option<Self::TxToken<'_>> {
            Some(MemTxToken(&mut self.tx_queue))
        }

        fn capabilities(&self) -> DeviceCapabilities {
            let mut caps = DeviceCapabilities::default();
            caps.medium = Medium::Ip;
            caps.max_transmission_unit = TUN_MTU;
            caps
        }
    }

    struct TcpSession {
        tuple: FourTuple,
        to_upstream: Option<mpsc::Sender<Vec<u8>>>,
        from_upstream: mpsc::Receiver<Vec<u8>>,
        pending_to_app: Vec<u8>,
        pending_offset: usize,
        remote_closed: bool,
        created_at: Instant,
    }

    async fn run_tun_loop(
        file: File,
        local_socks_port: u16,
        mut shutdown_rx: watch::Receiver<bool>,
        reset_notify: Arc<Notify>,
    ) -> io::Result<()> {
        let fd_num = file.as_raw_fd();
        info!("[tun] direct Telegram TUN engine started (fd={})", fd_num);
        let tun = AsyncFd::new(file)?;

        let start_time = Instant::now();
        let now_smol = || -> SmolInstant {
            SmolInstant::from_millis(start_time.elapsed().as_millis() as i64)
        };

        let mut device = VirtualTunDevice::new();
        let mut iface_cfg = IfaceConfig::new(HardwareAddress::Ip);
        iface_cfg.random_seed = rand::random();
        let mut iface = Interface::new(iface_cfg, &mut device, now_smol());
        iface.update_ip_addrs(|addrs| {
            let _ = addrs.push(IpCidr::new(IpAddress::v4(10, 214, 0, 2), 30));
        });
        let _ = iface
            .routes_mut()
            .add_default_ipv4_route(Ipv4Address::new(10, 214, 0, 1));
        iface.set_any_ip(true);

        let mut sockets = SocketSet::new(vec![]);
        let mut sessions: HashMap<SocketHandle, TcpSession> = HashMap::new();
        let mut active_tuples: HashMap<FourTuple, SocketHandle> = HashMap::new();

        let wakeup = Arc::new(Notify::new());
        let (dns_tx, mut dns_rx) = mpsc::channel::<Vec<u8>>(64);
        let mut read_buf = [0u8; 2048];
        let mut rx_scratch = vec![0u8; 16 * 1024];

        loop {
            if *shutdown_rx.borrow() {
                break;
            }

            // Compute next smoltcp timer tick (cap at 50ms for responsive cleanup)
            let poll_wait = iface
                .poll_delay(now_smol(), &sockets)
                .map(|d| Duration::from_millis(d.total_millis().clamp(1, 50)))
                .unwrap_or(Duration::from_millis(50));

            tokio::select! {
                _ = shutdown_rx.changed() => {
                    if *shutdown_rx.borrow() {
                        break;
                    }
                }
                _ = reset_notify.notified() => {
                    info!("[tun] network/mode switched — resetting {} active direct sessions", sessions.len());
                    for (h, mut sess) in sessions.drain() {
                        sess.to_upstream.take();
                        let sock = sockets.get_mut::<tcp::Socket>(h);
                        sock.abort();
                        sockets.remove(h);
                    }
                    active_tuples.clear();
                    iface.poll(now_smol(), &mut device, &mut sockets);
                    flush_tx(&tun, &mut device.tx_queue);
                }
                Some(dns_reply) = dns_rx.recv() => {
                    device.tx_queue.push_back(dns_reply);
                    flush_tx(&tun, &mut device.tx_queue);
                }
                _ = wakeup.notified() => {}
                _ = tokio::time::sleep(poll_wait) => {}
                guard_res = tun.readable() => {
                    if let Ok(mut guard) = guard_res {
                        loop {
                            let mut f = guard.get_inner();
                            let n = match f.read(&mut read_buf) {
                                Ok(0) => break,
                                Ok(n) => n,
                                Err(ref e) if e.kind() == io::ErrorKind::WouldBlock => {
                                    guard.clear_ready();
                                    break;
                                }
                                Err(e) => return Err(e),
                            };

                            let pkt = &read_buf[..n];
                            if pkt.len() < 20 || (pkt[0] >> 4) != 4 {
                                continue;
                            }
                            let ihl = ((pkt[0] & 0x0f) as usize) * 4;
                            if ihl < 20 || pkt.len() < ihl {
                                continue;
                            }
                            let proto = pkt[9];
                            let src_ip = Ipv4Addr::new(pkt[12], pkt[13], pkt[14], pkt[15]);
                            let dst_ip = Ipv4Addr::new(pkt[16], pkt[17], pkt[18], pkt[19]);

                            if proto == 17 && pkt.len() >= ihl + 8 {
                                // UDP: intercept DNS (port 53)
                                let src_port = u16::from_be_bytes([pkt[ihl], pkt[ihl + 1]]);
                                let dst_port = u16::from_be_bytes([pkt[ihl + 2], pkt[ihl + 3]]);
                                if dst_port == 53 {
                                    let query = pkt[ihl + 8..].to_vec();
                                    let dns_tx_c = dns_tx.clone();
                                    tokio::spawn(async move {
                                        if let Some(resp) = forward_dns_query(&query).await {
                                            let ip_pkt = build_ipv4_udp_packet(
                                                dst_ip, dst_port, src_ip, src_port, &resp,
                                            );
                                            let _ = dns_tx_c.send(ip_pkt).await;
                                        }
                                    });
                                }
                                continue;
                            }

                            if proto != 6 || pkt.len() < ihl + 20 {
                                continue;
                            }

                            let src_port = u16::from_be_bytes([pkt[ihl], pkt[ihl + 1]]);
                            let dst_port = u16::from_be_bytes([pkt[ihl + 2], pkt[ihl + 3]]);
                            let tcp_flags = pkt[ihl + 13];
                            let is_syn = (tcp_flags & 0x02) != 0 && (tcp_flags & 0x10) == 0;
                            let tuple = (src_ip, src_port, dst_ip, dst_port);

                            if is_syn && !active_tuples.contains_key(&tuple) && sessions.len() < MAX_TUN_SOCKETS {
                                let rx_buf = tcp::SocketBuffer::new(vec![0u8; TCP_BUF_SIZE]);
                                let tx_buf = tcp::SocketBuffer::new(vec![0u8; TCP_BUF_SIZE]);
                                let mut sock = tcp::Socket::new(rx_buf, tx_buf);
                                sock.set_nagle_enabled(false);
                                sock.set_keep_alive(Some(SmolDuration::from_secs(30)));
                                let listen_ep = IpListenEndpoint {
                                    addr: Some(IpAddress::Ipv4(Ipv4Address::from(dst_ip))),
                                    port: dst_port,
                                };
                                if sock.listen(listen_ep).is_ok() {
                                    let handle = sockets.add(sock);
                                    let (to_up_tx, to_up_rx) = mpsc::channel::<Vec<u8>>(32);
                                    let (from_up_tx, from_up_rx) = mpsc::channel::<Vec<u8>>(32);
                                    sessions.insert(
                                        handle,
                                        TcpSession {
                                            tuple,
                                            to_upstream: Some(to_up_tx),
                                            from_upstream: from_up_rx,
                                            pending_to_app: Vec::new(),
                                            pending_offset: 0,
                                            remote_closed: false,
                                            created_at: Instant::now(),
                                        },
                                    );
                                    active_tuples.insert(tuple, handle);

                                    let wakeup_c = Arc::clone(&wakeup);
                                    tokio::spawn(async move {
                                        run_upstream_bridge(
                                            dst_ip,
                                            dst_port,
                                            local_socks_port,
                                            to_up_rx,
                                            from_up_tx,
                                            wakeup_c,
                                        )
                                        .await;
                                    });
                                }
                            }

                            // Feed one packet and poll immediately so newly listening sockets
                            // transition to SynReceived bound to this exact 4-tuple.
                            device.rx_queue.push_back(pkt.to_vec());
                            iface.poll(now_smol(), &mut device, &mut sockets);
                        }
                    }
                }
            }

            // Pump data between smoltcp sockets and async upstream tasks
            let mut to_remove: Vec<SocketHandle> = Vec::new();
            for (&handle, sess) in sessions.iter_mut() {
                let sock = sockets.get_mut::<tcp::Socket>(handle);

                // App -> Upstream
                if let Some(tx) = &sess.to_upstream {
                    while sock.can_recv() {
                        match tx.try_reserve() {
                            Ok(permit) => match sock.recv_slice(&mut rx_scratch) {
                                Ok(n) if n > 0 => {
                                    permit.send(rx_scratch[..n].to_vec());
                                }
                                _ => break,
                            },
                            Err(mpsc::error::TrySendError::Full(_)) => break,
                            Err(mpsc::error::TrySendError::Closed(_)) => {
                                sess.remote_closed = true;
                                sock.close();
                                break;
                            }
                        }
                    }
                }

                // Upstream -> App
                while sock.can_send() {
                    if sess.pending_offset < sess.pending_to_app.len() {
                        match sock.send_slice(&sess.pending_to_app[sess.pending_offset..]) {
                            Ok(0) | Err(_) => break,
                            Ok(n) => {
                                sess.pending_offset += n;
                                if sess.pending_offset >= sess.pending_to_app.len() {
                                    sess.pending_to_app.clear();
                                    sess.pending_offset = 0;
                                }
                            }
                        }
                    } else if !sess.remote_closed {
                        match sess.from_upstream.try_recv() {
                            Ok(chunk) if !chunk.is_empty() => {
                                sess.pending_to_app = chunk;
                                sess.pending_offset = 0;
                            }
                            Ok(_) => {}
                            Err(mpsc::error::TryRecvError::Empty) => break,
                            Err(mpsc::error::TryRecvError::Disconnected) => {
                                sess.remote_closed = true;
                                sock.close();
                                break;
                            }
                        }
                    } else {
                        break;
                    }
                }

                // Propagate app-side FIN
                if matches!(sock.state(), tcp::State::CloseWait | tcp::State::Closing | tcp::State::LastAck | tcp::State::Closed) {
                    sess.to_upstream.take();
                }

                let stale_syn = matches!(sock.state(), tcp::State::Listen | tcp::State::SynReceived)
                    && sess.created_at.elapsed() > Duration::from_secs(15);
                if stale_syn {
                    sock.abort();
                }

                if sock.state() == tcp::State::Closed {
                    to_remove.push(handle);
                }
            }

            for h in to_remove {
                if let Some(sess) = sessions.remove(&h) {
                    active_tuples.remove(&sess.tuple);
                }
                sockets.remove(h);
            }

            iface.poll(now_smol(), &mut device, &mut sockets);
            flush_tx(&tun, &mut device.tx_queue);
        }

        info!("[tun] direct Telegram TUN engine stopped");
        Ok(())
    }

    fn flush_tx(tun: &AsyncFd<File>, tx_queue: &mut VecDeque<Vec<u8>>) {
        while let Some(pkt) = tx_queue.pop_front() {
            let mut f = tun.get_ref();
            if let Err(e) = f.write_all(&pkt)
                && e.kind() != io::ErrorKind::WouldBlock
            {
                debug!("[tun] write_all error: {}", e);
            }
        }
    }

    /// Official Telegram IPv4 ranges (matches core.telegram.org/resources/cidr.txt).
    pub(super) fn is_telegram_ipv4(ip: Ipv4Addr) -> bool {
        let o = ip.octets();
        // 149.154.160.0/20 (160..=175)
        if o[0] == 149 && o[1] == 154 && (160..=175).contains(&o[2]) {
            return true;
        }
        // 91.108.4.0/22, 8.0/22, 12.0/22, 16.0/22, 20.0/22, 56.0/22
        if o[0] == 91 && o[1] == 108 && ((4..=23).contains(&o[2]) || (56..=59).contains(&o[2])) {
            return true;
        }
        // 91.105.192.0/23
        if o[0] == 91 && o[1] == 105 && (192..=193).contains(&o[2]) {
            return true;
        }
        // 185.76.151.0/24
        if o[0] == 185 && o[1] == 76 && o[2] == 151 {
            return true;
        }
        false
    }

    async fn run_upstream_bridge(
        dst_ip: Ipv4Addr,
        dst_port: u16,
        local_socks_port: u16,
        mut from_app: mpsc::Receiver<Vec<u8>>,
        to_app: mpsc::Sender<Vec<u8>>,
        wakeup: Arc<Notify>,
    ) {
        // Wait for initial payload from Telegram so VLESS seq=0 carries it in 0 extra RTT
        let first_chunk = match tokio::time::timeout(Duration::from_secs(15), from_app.recv()).await {
            Ok(Some(data)) if !data.is_empty() => data,
            _ => {
                wakeup.notify_one();
                return;
            }
        };

        let dst_str = dst_ip.to_string();

        // Route 1: Protected VLESS + XHTTP when Whitelist Bypass Mode is active
        if let Some(wl_cfg) = vless_xhttp::active_config() {
            let (mut rem_reader, mut rem_writer) = match vless_xhttp::connect(
                &wl_cfg,
                &dst_str,
                dst_port,
                &first_chunk,
                Duration::from_secs(10),
            )
            .await
            {
                Ok(pair) => pair,
                Err(e) => {
                    debug!("[tun] whitelist XHTTP connect failed: {}", e);
                    wakeup.notify_one();
                    return;
                }
            };

            STATS.record_route("Прямой TG (XHTTP)", "Protected CDN");
            STATS.add_up(first_chunk.len() as u64);
            let _guard = STATS.enter_connection();

            let up = tokio::spawn(async move {
                while let Ok(Some(chunk)) = tokio::time::timeout(IDLE_TIMEOUT, from_app.recv()).await {
                    if rem_writer.write_all(&chunk).await.is_err() {
                        break;
                    }
                    STATS.add_up(chunk.len() as u64);
                }
                rem_writer.finish().await;
            });

            let mut buf = vec![0u8; 16 * 1024];
            loop {
                let n = match tokio::time::timeout(IDLE_TIMEOUT, rem_reader.read(&mut buf)).await {
                    Ok(Ok(0)) | Ok(Err(_)) | Err(_) => break,
                    Ok(Ok(n)) => n,
                };
                STATS.add_down(n as u64);
                if to_app.send(buf[..n].to_vec()).await.is_err() {
                    break;
                }
                wakeup.notify_one();
            }
            up.abort();
            wakeup.notify_one();
            return;
        }

        // Route 2: Whitelist paused (e.g. Wi-Fi Auto mode) → use free local SOCKS5 proxy if running
        let stream_opt = if local_socks_port > 0 && is_telegram_ipv4(dst_ip) {
            dial_local_socks5(local_socks_port, dst_ip, dst_port).await.ok()
        } else {
            None
        };

        // Route 3: Direct TCP fallback (Wi-Fi with proxy stopped, or non-DC TCP)
        let mut stream = match stream_opt {
            Some(s) => s,
            None => match tokio::time::timeout(
                Duration::from_secs(8),
                TcpStream::connect(SocketAddr::V4(SocketAddrV4::new(dst_ip, dst_port))),
            )
            .await
            {
                Ok(Ok(s)) => {
                    let _ = s.set_nodelay(true);
                    s
                }
                _ => {
                    wakeup.notify_one();
                    return;
                }
            },
        };

        if stream.write_all(&first_chunk).await.is_err() {
            wakeup.notify_one();
            return;
        }
        let (mut r, mut w) = stream.into_split();

        let up = tokio::spawn(async move {
            while let Ok(Some(chunk)) = tokio::time::timeout(IDLE_TIMEOUT, from_app.recv()).await {
                if w.write_all(&chunk).await.is_err() {
                    break;
                }
            }
            let _ = w.shutdown().await;
        });

        let mut buf = vec![0u8; 16 * 1024];
        loop {
            let n = match tokio::time::timeout(IDLE_TIMEOUT, r.read(&mut buf)).await {
                Ok(Ok(0)) | Ok(Err(_)) | Err(_) => break,
                Ok(Ok(n)) => n,
            };
            if to_app.send(buf[..n].to_vec()).await.is_err() {
                break;
            }
            wakeup.notify_one();
        }
        up.abort();
        wakeup.notify_one();
    }

    async fn dial_local_socks5(
        port: u16,
        dst_ip: Ipv4Addr,
        dst_port: u16,
    ) -> io::Result<TcpStream> {
        let mut s = tokio::time::timeout(
            Duration::from_secs(3),
            TcpStream::connect(("127.0.0.1", port)),
        )
        .await
        .map_err(|_| io::Error::new(io::ErrorKind::TimedOut, "local socks5 connect timeout"))??;
        let _ = s.set_nodelay(true);

        // Greeting: SOCKS5, 1 method, NO AUTH
        s.write_all(&[0x05, 0x01, 0x00]).await?;
        let mut resp = [0u8; 2];
        s.read_exact(&mut resp).await?;
        if resp != [0x05, 0x00] {
            return Err(io::Error::new(io::ErrorKind::InvalidData, "socks5 auth rejected"));
        }

        // CONNECT IPv4
        let oct = dst_ip.octets();
        let pb = dst_port.to_be_bytes();
        let req = [0x05, 0x01, 0x00, 0x01, oct[0], oct[1], oct[2], oct[3], pb[0], pb[1]];
        s.write_all(&req).await?;
        let mut rep_hdr = [0u8; 10];
        s.read_exact(&mut rep_hdr).await?;
        if rep_hdr[1] != 0x00 {
            return Err(io::Error::new(io::ErrorKind::ConnectionRefused, "socks5 connect failed"));
        }
        Ok(s)
    }

    async fn forward_dns_query(query: &[u8]) -> Option<Vec<u8>> {
        let sock = UdpSocket::bind("0.0.0.0:0").await.ok()?;
        let mut buf = [0u8; 1500];
        for server in ["77.88.8.8:53", "1.1.1.1:53"] {
            if sock.send_to(query, server).await.is_ok()
                && let Ok(Ok((n, _))) =
                    tokio::time::timeout(Duration::from_secs(2), sock.recv_from(&mut buf)).await
            {
                return Some(buf[..n].to_vec());
            }
        }
        None
    }

    pub(super) fn build_ipv4_udp_packet(
        src_ip: Ipv4Addr,
        src_port: u16,
        dst_ip: Ipv4Addr,
        dst_port: u16,
        payload: &[u8],
    ) -> Vec<u8> {
        let udp_len = (8 + payload.len()) as u16;
        let total_len = (20 + udp_len as usize) as u16;
        let mut pkt = Vec::with_capacity(total_len as usize);

        // IPv4 header (20 bytes)
        pkt.push(0x45); // v4, IHL=5
        pkt.push(0x00); // DSCP/ECN
        pkt.extend_from_slice(&total_len.to_be_bytes());
        pkt.extend_from_slice(&[0x00, 0x00]); // ID
        pkt.extend_from_slice(&[0x40, 0x00]); // Don't Fragment
        pkt.push(64); // TTL
        pkt.push(17); // UDP
        pkt.extend_from_slice(&[0x00, 0x00]); // checksum placeholder
        pkt.extend_from_slice(&src_ip.octets());
        pkt.extend_from_slice(&dst_ip.octets());

        // Compute IPv4 header checksum
        let mut sum: u32 = 0;
        for chunk in pkt[..20].chunks_exact(2) {
            sum += u16::from_be_bytes([chunk[0], chunk[1]]) as u32;
        }
        while (sum >> 16) != 0 {
            sum = (sum & 0xffff) + (sum >> 16);
        }
        let csum = !(sum as u16);
        pkt[10..12].copy_from_slice(&csum.to_be_bytes());

        // UDP header (8 bytes; checksum 0 is valid in IPv4 RFC 768)
        pkt.extend_from_slice(&src_port.to_be_bytes());
        pkt.extend_from_slice(&dst_port.to_be_bytes());
        pkt.extend_from_slice(&udp_len.to_be_bytes());
        pkt.extend_from_slice(&[0x00, 0x00]);
        pkt.extend_from_slice(payload);
        pkt
    }
}

#[cfg(unix)]
pub use imp::{is_running, reset_connections, start, stop};

#[cfg(not(unix))]
pub fn start(_tun_fd: i32, _local_socks_port: u16) -> Result<(), String> {
    Err("TUN bridge is only supported on Unix/Android".to_string())
}

#[cfg(not(unix))]
pub fn stop() {}

#[cfg(not(unix))]
pub fn is_running() -> bool {
    false
}

#[cfg(not(unix))]
pub fn reset_connections() {}

#[cfg(all(test, unix))]
mod tests {
    use super::imp::{build_ipv4_udp_packet, is_telegram_ipv4};
    use std::net::Ipv4Addr;

    #[test]
    fn telegram_ipv4_matcher() {
        assert!(is_telegram_ipv4(Ipv4Addr::new(149, 154, 167, 51)));
        assert!(is_telegram_ipv4(Ipv4Addr::new(149, 154, 175, 50)));
        assert!(is_telegram_ipv4(Ipv4Addr::new(91, 108, 56, 130)));
        assert!(is_telegram_ipv4(Ipv4Addr::new(91, 108, 4, 10)));
        assert!(!is_telegram_ipv4(Ipv4Addr::new(1, 1, 1, 1)));
        assert!(!is_telegram_ipv4(Ipv4Addr::new(8, 8, 8, 8)));
    }

    #[test]
    fn ipv4_udp_packet_checksum_valid() {
        let pkt = build_ipv4_udp_packet(
            Ipv4Addr::new(77, 88, 8, 8),
            53,
            Ipv4Addr::new(10, 214, 0, 1),
            45000,
            b"dns-reply",
        );
        assert_eq!(pkt.len(), 20 + 8 + 9);
        let mut sum: u32 = 0;
        for c in pkt[..20].chunks_exact(2) {
            sum += u16::from_be_bytes([c[0], c[1]]) as u32;
        }
        while (sum >> 16) != 0 {
            sum = (sum & 0xffff) + (sum >> 16);
        }
        assert_eq!(sum as u16, 0xffff);
    }
}
