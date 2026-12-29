use std::collections::{HashMap, VecDeque};
use std::io::{self, Read, Write};
use std::net::{Ipv4Addr, Shutdown, SocketAddr, TcpListener, TcpStream, UdpSocket};
use std::time::{Duration, Instant};

use boringtun::noise::{Tunn, TunnResult};
use boringtun::x25519::{PublicKey, StaticSecret};
use smoltcp::iface::{Config as IfaceConfig, Interface, SocketHandle, SocketSet};
use smoltcp::phy::{Device, DeviceCapabilities, Medium, RxToken, TxToken};
use smoltcp::socket::dns::{self, DnsQuery, QueryHandle};
use smoltcp::socket::tcp::{self, SocketBuffer};
use smoltcp::time::Instant as SmolInstant;
use smoltcp::wire::{DnsQueryType, HardwareAddress, IpAddress, IpCidr, Ipv4Address};

const MTU: usize = 1280;
const BUF_SIZE: usize = 65536;

struct WgDevice {
    rx: VecDeque<Vec<u8>>,
    tx: VecDeque<Vec<u8>>,
}

impl WgDevice {
    fn new() -> Self {
        Self { rx: VecDeque::new(), tx: VecDeque::new() }
    }
}

struct RxBuf(Vec<u8>);
impl RxToken for RxBuf {
    fn consume<R, F>(self, f: F) -> R
    where
        F: FnOnce(&[u8]) -> R,
    {
        f(&self.0)
    }
}

struct TxBuf<'a>(&'a mut VecDeque<Vec<u8>>);
impl<'a> TxToken for TxBuf<'a> {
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

impl Device for WgDevice {
    type RxToken<'a> = RxBuf where Self: 'a;
    type TxToken<'a> = TxBuf<'a> where Self: 'a;

    fn receive(&mut self, _timestamp: SmolInstant) -> Option<(Self::RxToken<'_>, Self::TxToken<'_>)> {
        let pkt = self.rx.pop_front()?;
        Some((RxBuf(pkt), TxBuf(&mut self.tx)))
    }

    fn transmit(&mut self, _timestamp: SmolInstant) -> Option<Self::TxToken<'_>> {
        Some(TxBuf(&mut self.tx))
    }

    fn capabilities(&self) -> DeviceCapabilities {
        let mut caps = DeviceCapabilities::default();
        caps.medium = Medium::Ip;
        caps.max_transmission_unit = MTU;
        caps
    }
}

#[derive(Clone, Copy, PartialEq, Eq)]
enum Proto {
    Unknown,
    Socks5,
    HttpConnect,
    HttpForward,
}

enum Stage {
    Handshaking,
    Resolving { host: String, port: u16, qh: QueryHandle },
    Connecting { handle: SocketHandle, started: Instant },
    Tunneling { handle: SocketHandle },
    Closed,
}

struct Conn {
    client: TcpStream,
    proto: Proto,
    socks_greeted: bool,
    stage: Stage,
    in_buf: Vec<u8>,
    to_tun: VecDeque<u8>,
    to_client: VecDeque<u8>,
    client_eof: bool,
    created: Instant,
}

fn encode_b64_32(bytes: &[u8; 32]) -> String {
    const TBL: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    let mut out = String::with_capacity(44);
    let mut i = 0;
    while i < 32 {
        let b0 = bytes[i] as u32;
        let b1 = if i + 1 < 32 { bytes[i + 1] as u32 } else { 0 };
        let b2 = if i + 2 < 32 { bytes[i + 2] as u32 } else { 0 };
        let n = (b0 << 16) | (b1 << 8) | b2;
        out.push(TBL[((n >> 18) & 63) as usize] as char);
        out.push(TBL[((n >> 12) & 63) as usize] as char);
        out.push(if i + 1 < 32 { TBL[((n >> 6) & 63) as usize] as char } else { '=' });
        out.push(if i + 2 < 32 { TBL[(n & 63) as usize] as char } else { '=' });
        i += 3;
    }
    out
}

fn run_keygen() -> ! {
    let mut raw = [0u8; 32];
    let mut f = match std::fs::File::open("/dev/urandom") {
        Ok(f) => f,
        Err(e) => { eprintln!("urandom: {e}"); std::process::exit(1); }
    };
    if let Err(e) = f.read_exact(&mut raw) {
        eprintln!("urandom read: {e}");
        std::process::exit(1);
    }
    let secret = StaticSecret::from(raw);
    let pubkey = PublicKey::from(&secret);
    println!("{} {}", encode_b64_32(&secret.to_bytes()), encode_b64_32(pubkey.as_bytes()));
    std::process::exit(0);
}

fn decode_b64_32(input: &str) -> Result<[u8; 32], String> {
    let s = input.trim();
    let mut vals = Vec::with_capacity(36);
    let mut buf: u32 = 0;
    let mut bits: u32 = 0;
    for b in s.bytes() {
        let v = match b {
            b'A'..=b'Z' => b - b'A',
            b'a'..=b'z' => b - b'a' + 26,
            b'0'..=b'9' => b - b'0' + 52,
            b'+' => 62,
            b'/' => 63,
            b'=' => break,
            b'\r' | b'\n' | b' ' => continue,
            _ => return Err(format!("invalid base64 char: {}", b as char)),
        };
        buf = (buf << 6) | (v as u32);
        bits += 6;
        if bits >= 8 {
            bits -= 8;
            vals.push(((buf >> bits) & 0xff) as u8);
        }
    }
    if vals.len() != 32 {
        return Err(format!("expected 32 bytes, got {}", vals.len()));
    }
    let mut out = [0u8; 32];
    out.copy_from_slice(&vals);
    Ok(out)
}

fn parse_host_port(raw: &str, default_port: u16) -> Option<(String, u16)> {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return None;
    }
    if let Some((h, p)) = trimmed.rsplit_once(':') {
        if !h.is_empty() {
            if let Ok(port) = p.parse::<u16>() {
                return Some((h.trim_matches(['[', ']']).to_string(), port));
            }
        }
    }
    Some((trimmed.trim_matches(['[', ']']).to_string(), default_port))
}

fn flush_tunn_queue(tunn: &mut Tunn, udp: &UdpSocket, peer_addr: SocketAddr, dst: &mut [u8]) {
    loop {
        match tunn.decapsulate(Some(peer_addr.ip()), &[], dst) {
            TunnResult::WriteToNetwork(pkt) => {
                let _ = udp.send(pkt);
            }
            _ => break,
        }
    }
}

fn start_connect(
    conn: &mut Conn,
    ip: Ipv4Addr,
    port: u16,
    iface: &mut Interface,
    sockets: &mut SocketSet<'_>,
    ephemeral: &mut u16,
) -> Result<(), String> {
    let rx = SocketBuffer::new(vec![0u8; BUF_SIZE]);
    let tx = SocketBuffer::new(vec![0u8; BUF_SIZE]);
    let mut tcp = tcp::Socket::new(rx, tx);
    tcp.set_timeout(Some(smoltcp::time::Duration::from_secs(60)));
    let lport = *ephemeral;
    *ephemeral = if *ephemeral >= 64000 { 49152 } else { *ephemeral + 1 };
    let target = IpAddress::Ipv4(Ipv4Address::from(ip));
    tcp.connect(iface.context(), (target, port), lport)
        .map_err(|e| format!("tcp connect failed: {e:?}"))?;
    let handle = sockets.add(tcp);
    conn.stage = Stage::Connecting { handle, started: Instant::now() };
    Ok(())
}

fn begin_target(
    conn: &mut Conn,
    host: String,
    port: u16,
    iface: &mut Interface,
    sockets: &mut SocketSet<'_>,
    dns_handle: SocketHandle,
    dns_cache: &HashMap<String, (Ipv4Addr, Instant)>,
    ephemeral: &mut u16,
) -> Result<(), String> {
    if let Ok(ip) = host.parse::<Ipv4Addr>() {
        return start_connect(conn, ip, port, iface, sockets, ephemeral);
    }
    let key = host.to_ascii_lowercase();
    if let Some((ip, expires)) = dns_cache.get(&key) {
        if Instant::now() < *expires {
            return start_connect(conn, *ip, port, iface, sockets, ephemeral);
        }
    }
    let dns = sockets.get_mut::<dns::Socket>(dns_handle);
    let qh = dns
        .start_query(iface.context(), &host, DnsQueryType::A)
        .map_err(|e| format!("dns start_query failed: {e:?}"))?;
    conn.stage = Stage::Resolving { host, port, qh };
    Ok(())
}

fn main() {
    let mut listen_arg = "127.0.0.1:0".to_string();
    let mut priv_arg = std::env::var("WARP_PRIV").unwrap_or_default();
    let mut peer_arg = std::env::var("WARP_PEER").unwrap_or_default();
    let mut endpoint_arg = std::env::var("WARP_ENDPOINT").unwrap_or_default();
    let mut v4_arg = std::env::var("WARP_V4").unwrap_or_else(|_| "172.16.0.2".to_string());

    let args: Vec<String> = std::env::args().collect();
    if args.get(1).map(|s| s.as_str()) == Some("--keygen") {
        run_keygen();
    }
    let mut i = 1;
    while i < args.len() {
        match args[i].as_str() {
            "--listen" if i + 1 < args.len() => { listen_arg = args[i + 1].clone(); i += 2; }
            "--priv" if i + 1 < args.len() => { priv_arg = args[i + 1].clone(); i += 2; }
            "--peer" if i + 1 < args.len() => { peer_arg = args[i + 1].clone(); i += 2; }
            "--endpoint" if i + 1 < args.len() => { endpoint_arg = args[i + 1].clone(); i += 2; }
            "--v4" if i + 1 < args.len() => { v4_arg = args[i + 1].clone(); i += 2; }
            _ => {
                eprintln!("unknown arg: {}", args[i]);
                std::process::exit(2);
            }
        }
    }

    let priv_bytes = match decode_b64_32(&priv_arg) {
        Ok(b) => b,
        Err(e) => { eprintln!("invalid priv key: {e}"); std::process::exit(2); }
    };
    let peer_bytes = match decode_b64_32(&peer_arg) {
        Ok(b) => b,
        Err(e) => { eprintln!("invalid peer key: {e}"); std::process::exit(2); }
    };
    let peer_addr: SocketAddr = match endpoint_arg.parse() {
        Ok(a) => a,
        Err(e) => { eprintln!("invalid endpoint '{endpoint_arg}': {e}"); std::process::exit(2); }
    };
    let local_v4: Ipv4Addr = match v4_arg.parse() {
        Ok(a) => a,
        Err(e) => { eprintln!("invalid v4 '{v4_arg}': {e}"); std::process::exit(2); }
    };

    let listener = match TcpListener::bind(&listen_arg) {
        Ok(l) => l,
        Err(e) => { eprintln!("bind {listen_arg}: {e}"); std::process::exit(1); }
    };
    let listen_port = listener.local_addr().unwrap().port();
    let _ = listener.set_nonblocking(true);

    let udp = match UdpSocket::bind("0.0.0.0:0") {
        Ok(u) => u,
        Err(e) => { eprintln!("udp bind: {e}"); std::process::exit(1); }
    };
    if let Err(e) = udp.connect(peer_addr) {
        eprintln!("udp connect {peer_addr}: {e}");
        std::process::exit(1);
    }
    let _ = udp.set_nonblocking(true);

    let static_priv = StaticSecret::from(priv_bytes);
    let peer_pub = PublicKey::from(peer_bytes);
    let mut tunn = Tunn::new(static_priv, peer_pub, None, Some(25), 1, None);

    let mut device = WgDevice::new();
    let boot = Instant::now();
    let smol_now = || {
        let elapsed = boot.elapsed();
        SmolInstant::from_millis(elapsed.as_millis() as i64)
    };

    let mut iface = Interface::new(IfaceConfig::new(HardwareAddress::Ip), &mut device, smol_now());
    iface.update_ip_addrs(|addrs| {
        let _ = addrs.push(IpCidr::new(IpAddress::Ipv4(local_v4), 32));
    });
    let _ = iface.routes_mut().add_default_ipv4_route(Ipv4Address::new(0, 0, 0, 0));

    let mut sockets = SocketSet::new(vec![]);
    let dns_queries: Vec<Option<DnsQuery>> = (0..16).map(|_| None).collect();
    let dns_sock = dns::Socket::new(&[IpAddress::Ipv4(Ipv4Address::new(1, 1, 1, 1))], dns_queries);
    let dns_handle = sockets.add(dns_sock);

    let mut wg_buf = vec![0u8; 4096];
    let mut udp_buf = vec![0u8; 4096];
    if let TunnResult::WriteToNetwork(pkt) = tunn.format_handshake_initiation(&mut wg_buf, false) {
        let _ = udp.send(pkt);
    }

    let mut ready_printed = false;
    let handshake_deadline = Instant::now() + Duration::from_secs(10);
    let mut last_handshake = Instant::now();
    let mut last_timer = Instant::now();
    let mut conns: Vec<Conn> = Vec::new();
    let mut dns_cache: HashMap<String, (Ipv4Addr, Instant)> = HashMap::new();
    let mut ephemeral: u16 = 49152;
    let mut io_buf = [0u8; 16384];

    loop {
        // 1. Drain incoming WireGuard UDP datagrams
        for _ in 0..64 {
            match udp.recv(&mut udp_buf) {
                Ok(n) if n > 0 => {
                    match tunn.decapsulate(Some(peer_addr.ip()), &udp_buf[..n], &mut wg_buf) {
                        TunnResult::WriteToNetwork(pkt) => {
                            let _ = udp.send(pkt);
                            flush_tunn_queue(&mut tunn, &udp, peer_addr, &mut wg_buf);
                        }
                        TunnResult::WriteToTunnelV4(pkt, _) => {
                            device.rx.push_back(pkt.to_vec());
                        }
                        _ => {}
                    }
                }
                _ => break,
            }
        }

        if !ready_printed {
            if tunn.stats().0.is_some() {
                println!("READY {listen_port}");
                let _ = io::stdout().flush();
                ready_printed = true;
            } else if Instant::now() >= handshake_deadline {
                eprintln!("WARP WireGuard handshake timed out");
                std::process::exit(1);
            } else if last_handshake.elapsed() >= Duration::from_secs(1) {
                last_handshake = Instant::now();
                if let TunnResult::WriteToNetwork(pkt) = tunn.format_handshake_initiation(&mut wg_buf, false) {
                    let _ = udp.send(pkt);
                }
            }
        }

        // 2. Periodic WireGuard timers
        if last_timer.elapsed() >= Duration::from_millis(200) {
            last_timer = Instant::now();
            match tunn.update_timers(&mut wg_buf) {
                TunnResult::WriteToNetwork(pkt) => {
                    let _ = udp.send(pkt);
                    flush_tunn_queue(&mut tunn, &udp, peer_addr, &mut wg_buf);
                }
                _ => {}
            }
        }

        // 3. Accept local proxy clients once tunnel is ready
        if ready_printed {
            for _ in 0..16 {
                match listener.accept() {
                    Ok((stream, _)) => {
                        let _ = stream.set_nonblocking(true);
                        let _ = stream.set_nodelay(true);
                        conns.push(Conn {
                            client: stream,
                            proto: Proto::Unknown,
                            socks_greeted: false,
                            stage: Stage::Handshaking,
                            in_buf: Vec::new(),
                            to_tun: VecDeque::new(),
                            to_client: VecDeque::new(),
                            client_eof: false,
                            created: Instant::now(),
                        });
                    }
                    Err(_) => break,
                }
            }
        }

        // 4. Advance local client state machines
        let mut idx = 0;
        while idx < conns.len() {
            let mut drop_conn = false;
            {
                let c = &mut conns[idx];
                // Read from local client when appropriate
                if !c.client_eof && c.to_tun.len() < 128 * 1024 {
                    match c.client.read(&mut io_buf) {
                        Ok(0) => c.client_eof = true,
                        Ok(n) => match c.stage {
                            Stage::Handshaking => c.in_buf.extend_from_slice(&io_buf[..n]),
                            Stage::Tunneling { .. } => c.to_tun.extend(&io_buf[..n]),
                            _ => c.in_buf.extend_from_slice(&io_buf[..n]),
                        },
                        Err(ref e) if e.kind() == io::ErrorKind::WouldBlock => {}
                        Err(_) => c.client_eof = true,
                    }
                }

                match &c.stage {
                    Stage::Handshaking => {
                        if c.created.elapsed() > Duration::from_secs(10) || (c.client_eof && c.in_buf.is_empty()) {
                            drop_conn = true;
                        } else if !c.in_buf.is_empty() {
                            if c.proto == Proto::Unknown {
                                c.proto = if c.in_buf[0] == 0x05 { Proto::Socks5 } else { Proto::HttpConnect };
                            }
                            match c.proto {
                                Proto::Socks5 => {
                                    if !c.socks_greeted && c.in_buf.len() >= 2 {
                                        let nmethods = c.in_buf[1] as usize;
                                        if c.in_buf.len() >= 2 + nmethods {
                                            if c.in_buf[0] != 0x05 {
                                                drop_conn = true;
                                            } else {
                                                c.in_buf.drain(..2 + nmethods);
                                                c.to_client.extend([0x05, 0x00]);
                                                c.socks_greeted = true;
                                            }
                                        }
                                    }
                                    if !drop_conn && c.socks_greeted && c.in_buf.len() >= 4 {
                                        if c.in_buf[0] != 0x05 || c.in_buf[1] != 0x01 {
                                            c.to_client.extend([0x05, 0x07, 0x00, 0x01, 0, 0, 0, 0, 0, 0]);
                                            drop_conn = true;
                                        } else {
                                            let atyp = c.in_buf[3];
                                            let parsed: Option<(String, u16, usize)> = match atyp {
                                                0x01 if c.in_buf.len() >= 10 => {
                                                    let ip = Ipv4Addr::new(c.in_buf[4], c.in_buf[5], c.in_buf[6], c.in_buf[7]);
                                                    let port = u16::from_be_bytes([c.in_buf[8], c.in_buf[9]]);
                                                    Some((ip.to_string(), port, 10))
                                                }
                                                0x03 if c.in_buf.len() >= 5 => {
                                                    let dlen = c.in_buf[4] as usize;
                                                    if c.in_buf.len() >= 5 + dlen + 2 {
                                                        let host = String::from_utf8_lossy(&c.in_buf[5..5 + dlen]).into_owned();
                                                        let port = u16::from_be_bytes([c.in_buf[5 + dlen], c.in_buf[6 + dlen]]);
                                                        Some((host, port, 5 + dlen + 2))
                                                    } else {
                                                        None
                                                    }
                                                }
                                                0x04 => {
                                                    c.to_client.extend([0x05, 0x08, 0x00, 0x01, 0, 0, 0, 0, 0, 0]);
                                                    drop_conn = true;
                                                    None
                                                }
                                                _ => None,
                                            };
                                            if let Some((host, port, used)) = parsed {
                                                c.in_buf.drain(..used);
                                                if begin_target(c, host, port, &mut iface, &mut sockets, dns_handle, &dns_cache, &mut ephemeral).is_err() {
                                                    c.to_client.extend([0x05, 0x04, 0x00, 0x01, 0, 0, 0, 0, 0, 0]);
                                                    drop_conn = true;
                                                }
                                            }
                                        }
                                    }
                                }
                                Proto::HttpConnect | Proto::HttpForward => {
                                    if let Some(pos) = c.in_buf.windows(4).position(|w| w == b"\r\n\r\n") {
                                        let head_bytes: Vec<u8> = c.in_buf.drain(..pos + 4).collect();
                                        let head_str = String::from_utf8_lossy(&head_bytes);
                                        let first_line = head_str.lines().next().unwrap_or("");
                                        let mut parts = first_line.split_whitespace();
                                        let method = parts.next().unwrap_or("");
                                        let target = parts.next().unwrap_or("");
                                        if method.eq_ignore_ascii_case("CONNECT") {
                                            c.proto = Proto::HttpConnect;
                                            if let Some((host, port)) = parse_host_port(target, 443) {
                                                if begin_target(c, host, port, &mut iface, &mut sockets, dns_handle, &dns_cache, &mut ephemeral).is_err() {
                                                    drop_conn = true;
                                                }
                                            } else {
                                                drop_conn = true;
                                            }
                                        } else if let Some(rest) = target.strip_prefix("http://") {
                                            c.proto = Proto::HttpForward;
                                            let (host_port, path) = match rest.find('/') {
                                                Some(idx) => (&rest[..idx], &rest[idx..]),
                                                None => (rest, "/"),
                                            };
                                            if let Some((host, port)) = parse_host_port(host_port, 80) {
                                                let ver = parts.next().unwrap_or("HTTP/1.1");
                                                let mut rebuilt = format!("{method} {path} {ver}\r\n");
                                                for line in head_str.lines().skip(1) {
                                                    if line.is_empty() { continue; }
                                                    let lower = line.to_ascii_lowercase();
                                                    if lower.starts_with("proxy-connection:") || lower.starts_with("connection:") {
                                                        continue;
                                                    }
                                                    rebuilt.push_str(line);
                                                    rebuilt.push_str("\r\n");
                                                }
                                                rebuilt.push_str("Connection: close\r\n\r\n");
                                                c.to_tun.extend(rebuilt.as_bytes());
                                                c.to_tun.extend(c.in_buf.drain(..));
                                                if begin_target(c, host, port, &mut iface, &mut sockets, dns_handle, &dns_cache, &mut ephemeral).is_err() {
                                                    drop_conn = true;
                                                }
                                            } else {
                                                drop_conn = true;
                                            }
                                        } else {
                                            drop_conn = true;
                                        }
                                    } else if c.in_buf.len() > 32 * 1024 {
                                        drop_conn = true;
                                    }
                                }
                                Proto::Unknown => {}
                            }
                        }
                    }
                    Stage::Resolving { host, port, qh } => {
                        let dns = sockets.get_mut::<dns::Socket>(dns_handle);
                        match dns.get_query_result(*qh) {
                            Ok(addrs) => {
                                let ipv4 = addrs.iter().find_map(|a| match a {
                                    IpAddress::Ipv4(v4) => Some(Ipv4Addr::from(*v4)),
                                });
                                if let Some(ip) = ipv4 {
                                    dns_cache.insert(host.to_ascii_lowercase(), (ip, Instant::now() + Duration::from_secs(120)));
                                    let port_val = *port;
                                    if start_connect(c, ip, port_val, &mut iface, &mut sockets, &mut ephemeral).is_err() {
                                        drop_conn = true;
                                    }
                                } else {
                                    drop_conn = true;
                                }
                            }
                            Err(dns::GetQueryResultError::Pending) => {
                                if c.created.elapsed() > Duration::from_secs(8) {
                                    drop_conn = true;
                                }
                            }
                            Err(dns::GetQueryResultError::Failed) => {
                                c.stage = Stage::Closed;
                                drop_conn = true;
                            }
                        }
                    }
                    Stage::Connecting { handle, started } => {
                        let h = *handle;
                        let st = sockets.get::<tcp::Socket>(h).state();
                        if st == tcp::State::Established {
                            match c.proto {
                                Proto::Socks5 => c.to_client.extend([0x05, 0x00, 0x00, 0x01, 0, 0, 0, 0, 0, 0]),
                                Proto::HttpConnect => c.to_client.extend(b"HTTP/1.1 200 Connection Established\r\n\r\n"),
                                Proto::HttpForward | Proto::Unknown => {}
                            }
                            if !c.in_buf.is_empty() {
                                c.to_tun.extend(c.in_buf.drain(..));
                            }
                            c.stage = Stage::Tunneling { handle: h };
                        } else if st == tcp::State::Closed || st == tcp::State::TimeWait || started.elapsed() > Duration::from_secs(12) {
                            drop_conn = true;
                        }
                    }
                    Stage::Tunneling { handle } => {
                        let h = *handle;
                        let tcp = sockets.get_mut::<tcp::Socket>(h);
                        if !c.to_tun.is_empty() && tcp.can_send() {
                            let (a, _) = c.to_tun.as_slices();
                            if let Ok(sent) = tcp.send_slice(a) {
                                c.to_tun.drain(..sent);
                            }
                        }
                        if c.client_eof && c.to_tun.is_empty() && tcp.is_open() {
                            tcp.close();
                        }
                        if tcp.can_recv() && c.to_client.len() < 128 * 1024 {
                            if let Ok(n) = tcp.recv_slice(&mut io_buf) {
                                if n > 0 {
                                    c.to_client.extend(&io_buf[..n]);
                                }
                            }
                        }
                        if !tcp.may_recv() && c.to_client.is_empty() {
                            drop_conn = true;
                        }
                    }
                    Stage::Closed => {
                        drop_conn = true;
                    }
                }

                // Flush outbound bytes to local client
                if !c.to_client.is_empty() {
                    let (a, _) = c.to_client.as_slices();
                    match c.client.write(a) {
                        Ok(n) if n > 0 => { c.to_client.drain(..n); }
                        Err(ref e) if e.kind() == io::ErrorKind::WouldBlock => {}
                        Err(_) => drop_conn = true,
                        _ => {}
                    }
                }
            }

            if drop_conn {
                let removed = conns.swap_remove(idx);
                let _ = removed.client.shutdown(Shutdown::Both);
                match removed.stage {
                    Stage::Connecting { handle, .. } | Stage::Tunneling { handle } => {
                        sockets.remove(handle);
                    }
                    Stage::Resolving { qh, .. } => {
                        sockets.get_mut::<dns::Socket>(dns_handle).cancel_query(qh);
                    }
                    Stage::Handshaking | Stage::Closed => {}
                }
            } else {
                idx += 1;
            }
        }

        // 5. Poll smoltcp interface
        iface.poll(smol_now(), &mut device, &mut sockets);

        // 6. Encrypt outbound tunnel packets and send over UDP
        while let Some(ip_pkt) = device.tx.pop_front() {
            match tunn.encapsulate(&ip_pkt, &mut wg_buf) {
                TunnResult::WriteToNetwork(pkt) => {
                    let _ = udp.send(pkt);
                }
                _ => {}
            }
        }

        // Sleep briefly when idle
        std::thread::sleep(Duration::from_millis(2));
    }
}
