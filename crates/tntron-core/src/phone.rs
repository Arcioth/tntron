//! What tntron on a phone needs besides the usual commands: finding this PC in the network, linking
//! with a code the first time, and fetching songs and covers.

use std::collections::VecDeque;
use std::io::Read;
use std::net::{IpAddr, SocketAddr};
use std::path::{Path, PathBuf};
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};

use serde::{Deserialize, Serialize};
use tokio::io::{AsyncReadExt, AsyncSeekExt, AsyncWriteExt};
use tokio::net::{TcpStream, UdpSocket};

use crate::android::AndroidBridgeHandle;
use crate::library::browser::resolve_in_jail;
use crate::library::scanner::Scanner;
use crate::library::Track;
use crate::network;
use crate::storage::{AndroidLinkConfig, LinkedPhone};

/// What a phone calls into the network to find PCs.
const CALL: &[u8] = b"tntron?";
/// How long a code can be used.
pub const CODE_LIFE: Duration = Duration::from_secs(120);
/// After this many wrong codes a new one is needed, and that takes [`CODE_PAUSE`].
const CODE_TRIES: u8 = 5;
const CODE_PAUSE: Duration = Duration::from_secs(30);

/// How this PC introduces itself.
#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
pub struct PcHello {
    pub id: String,
    pub name: String,
    pub version: String,
    pub port: u16,
    /// Whether this phone has to be linked with a code first.
    pub needs_code: bool,
    /// What this version offers beyond the first one with a link.
    pub can: Vec<String>,
}

impl PcHello {
    pub fn new(cfg: &AndroidLinkConfig, needs_code: bool) -> Self {
        let mut can = vec!["pair", "files", "lyrics", "favorites", "here", "play_list", "unlink"];
        if network::has_ytdlp() {
            can.push("youtube");
        }
        Self {
            id: cfg.pc_id.clone(),
            name: pc_name(),
            version: env!("CARGO_PKG_VERSION").to_string(),
            port: cfg.tcp_port,
            needs_code,
            can: can.into_iter().map(String::from).collect(),
        }
    }
}

fn pc_name() -> String {
    let mut buf = [0u8; 256];
    let ok = unsafe { libc::gethostname(buf.as_mut_ptr().cast(), buf.len() - 1) } == 0;
    let end = buf.iter().position(|b| *b == 0).unwrap_or(0);
    let name = String::from_utf8_lossy(&buf[..end]).trim().to_string();
    if ok && !name.is_empty() {
        name
    } else {
        "PC".to_string()
    }
}

/// Bytes nobody can guess, or an error on systems that have none to give.
fn random(buf: &mut [u8]) -> Result<(), String> {
    std::fs::File::open("/dev/urandom")
        .and_then(|mut f| f.read_exact(buf))
        .map_err(|e| format!("This PC has no random numbers to give: {e}"))
}

/// A key or name of `bytes` random bytes.
pub fn random_hex(bytes: usize) -> Result<String, String> {
    let mut b = vec![0u8; bytes];
    random(&mut b)?;
    Ok(b.iter().map(|x| format!("{x:02x}")).collect())
}

fn random_code() -> Result<String, String> {
    const TOP: u32 = u32::MAX - u32::MAX % 1_000_000;
    loop {
        let mut b = [0u8; 4];
        random(&mut b)?;
        let n = u32::from_ne_bytes(b);
        if n < TOP {
            return Ok(format!("{:06}", n % 1_000_000));
        }
    }
}

/// Compares without telling by the time it takes how much was right.
pub(crate) fn same(a: &str, b: &str) -> bool {
    a.len() == b.len() && a.bytes().zip(b.bytes()).fold(0, |d, (x, y)| d | (x ^ y)) == 0
}

#[derive(Debug, Clone)]
struct OpenCode {
    phone: String,
    name: String,
    code: String,
    until: Instant,
    wrong: u8,
}

/// Links new phones: this PC shows a code, and whoever can read it there may type it in on the phone.
#[derive(Debug, Default)]
pub struct Pairing {
    open: Option<OpenCode>,
    wait_until: Option<Instant>,
}

impl Pairing {
    /// A phone wants to be linked. Returns its name and the code to show.
    pub fn ask(&mut self, phone: &str, name: &str, now: Instant) -> Result<(String, String), String> {
        if self.open.as_ref().is_some_and(|o| o.until <= now) {
            self.open = None;
        }
        if let Some(o) = &self.open {
            // Asking again shows the same code and gives no new tries.
            return if o.phone == phone {
                Ok((o.name.clone(), o.code.clone()))
            } else {
                Err("Another phone is being linked right now".into())
            };
        }
        if self.wait_until.is_some_and(|t| t > now) {
            return Err("Too many wrong codes. Try again in half a minute".into());
        }
        let name: String = name.chars().filter(|c| !c.is_control()).take(40).collect();
        let name = if name.trim().is_empty() { "A phone".to_string() } else { name.trim().to_string() };
        let code = random_code()?;
        self.open = Some(OpenCode { phone: phone.to_string(), name: name.clone(), code: code.clone(), until: now + CODE_LIFE, wrong: 0 });
        Ok((name, code))
    }

    /// The code as it was typed in on the phone. The right one links it.
    pub fn answer(&mut self, phone: &str, code: &str, now: Instant) -> Result<LinkedPhone, String> {
        let Some(o) = self.open.as_mut().filter(|o| o.until > now && o.phone == phone) else {
            return Err("The code has run out. Ask for a new one".into());
        };
        let typed: String = code.chars().filter(char::is_ascii_digit).collect();
        if !same(&typed, &o.code) {
            o.wrong += 1;
            if o.wrong < CODE_TRIES {
                return Err("This is not the code".into());
            }
            self.open = None;
            self.wait_until = Some(now + CODE_PAUSE);
            return Err("Too many wrong codes. Try again in half a minute".into());
        }
        let key = random_hex(16)?;
        let name = o.name.clone();
        self.open = None;
        let since = SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_secs()).unwrap_or(0);
        Ok(LinkedPhone { id: phone.to_string(), name, key, since })
    }

    /// Whose code is shown right now, the code, and the seconds that are left for it.
    pub fn shown(&self, now: Instant) -> Option<(&str, &str, u64)> {
        let o = self.open.as_ref().filter(|o| o.until > now)?;
        Some((&o.name, &o.code, o.until.saturating_duration_since(now).as_secs()))
    }

    pub fn stop(&mut self) {
        self.open = None;
    }
}

/// `482913` as `482 913`, which is easier to type.
pub fn spaced(code: &str) -> String {
    match code.len() {
        6 => format!("{} {}", &code[..3], &code[3..]),
        _ => code.to_string(),
    }
}

// ------------------------------------------------------------ finding

/// Only somebody in the same network gets an answer. Some networks hand out public addresses, so one
/// that looks like an address of this PC counts as well.
fn nearby(ip: IpAddr, own: &[String]) -> bool {
    match ip.to_canonical() {
        IpAddr::V4(a) => {
            let near = |o: std::net::Ipv4Addr| o.octets()[..2] == a.octets()[..2];
            a.is_private() || a.is_link_local() || a.is_loopback() || own.iter().filter_map(|o| o.parse().ok()).any(near)
        }
        IpAddr::V6(a) => a.is_loopback() || (a.segments()[0] & 0xffc0) == 0xfe80 || (a.segments()[0] & 0xfe00) == 0xfc00,
    }
}

fn only_here(host: &str) -> bool {
    host.trim() == "localhost" || host.trim().parse::<IpAddr>().is_ok_and(|ip| ip.is_loopback())
}

/// Answers phones that look for a PC, as long as the link is on.
pub async fn run_discovery(android: AndroidBridgeHandle) {
    let mut cfg_rx = android.subscribe_config();
    loop {
        let cfg = cfg_rx.borrow_and_update().clone();
        if cfg.enabled && cfg.lan_enabled && !only_here(&cfg.bind_host) {
            // Calls to everyone only arrive at a socket that listens on every address.
            match UdpSocket::bind(("0.0.0.0", cfg.tcp_port)).await {
                Ok(socket) => {
                    tokio::select! {
                        _ = answer_calls(&socket, &android) => {}
                        res = cfg_rx.wait_for(|c| !c.enabled || !c.lan_enabled || c.tcp_port != cfg.tcp_port || only_here(&c.bind_host)) => {
                            if res.is_err() {
                                return;
                            }
                        }
                    }
                    continue;
                }
                Err(e) => tracing::warn!("Phones cannot find this PC by themselves: port {} is taken ({e})", cfg.tcp_port),
            }
        }
        tokio::select! {
            _ = tokio::time::sleep(Duration::from_secs(20)) => {}
            res = cfg_rx.changed() => if res.is_err() { return; }
        }
    }
}

async fn answer_calls(socket: &UdpSocket, android: &AndroidBridgeHandle) {
    let mut buf = [0u8; 64];
    // One caller asks a few times in a row; a flood of calls gets no flood of answers.
    let mut lately: VecDeque<Instant> = VecDeque::new();
    loop {
        let (n, from): (usize, SocketAddr) = match socket.recv_from(&mut buf).await {
            Ok(x) => x,
            Err(_) => {
                tokio::time::sleep(Duration::from_millis(200)).await;
                continue;
            }
        };
        if &buf[..n] != CALL || !nearby(from.ip(), &android.status_snapshot().lan_ips) {
            continue;
        }
        let now = Instant::now();
        while lately.front().is_some_and(|t| now.duration_since(*t) > Duration::from_secs(1)) {
            lately.pop_front();
        }
        if lately.len() >= 40 {
            continue;
        }
        lately.push_back(now);
        let hello = PcHello::new(&android.config_snapshot(), true);
        let mut o = serde_json::to_value(&hello).unwrap_or_default();
        o["tntron"] = 1.into();
        let _ = socket.send_to(o.to_string().as_bytes(), from).await;
    }
}

// ------------------------------------------------------------ songs and covers

/// The first bytes of a connection tell a web request from the usual lines of JSON.
pub(crate) async fn is_http(stream: &TcpStream) -> bool {
    let mut b = [0u8; 1];
    matches!(stream.peek(&mut b).await, Ok(1) if b[0].is_ascii_uppercase())
}

fn decode(s: &str) -> String {
    let b = s.as_bytes();
    let mut out = Vec::with_capacity(b.len());
    let mut i = 0;
    while i < b.len() {
        let hex = |k: usize| b.get(k).and_then(|c| (*c as char).to_digit(16));
        match (b[i], hex(i + 1), hex(i + 2)) {
            (b'%', Some(h), Some(l)) => {
                out.push((h * 16 + l) as u8);
                i += 3;
                continue;
            }
            (b'+', ..) => out.push(b' '),
            (c, ..) => out.push(c),
        }
        i += 1;
    }
    String::from_utf8_lossy(&out).into_owned()
}

/// `bytes=a-b`, `bytes=a-` or `bytes=-n` as first byte and length. `Err` when there is nothing there.
fn range(header: &str, len: u64) -> Result<Option<(u64, u64)>, ()> {
    let Some((a, b)) = header.trim().strip_prefix("bytes=").and_then(|r| r.split_once('-')) else {
        return Ok(None);
    };
    if b.contains(',') {
        return Ok(None);
    }
    let (from, to) = match (a.trim().parse::<u64>(), b.trim().parse::<u64>()) {
        (Ok(a), Ok(b)) => (a, b.min(len.saturating_sub(1))),
        (Ok(a), Err(_)) => (a, len.saturating_sub(1)),
        (Err(_), Ok(n)) => (len.saturating_sub(n), len.saturating_sub(1)),
        _ => return Ok(None),
    };
    if from >= len || to < from {
        return Err(());
    }
    Ok(Some((from, to - from + 1)))
}

fn audio_type(path: &Path) -> &'static str {
    match path.extension().and_then(|e| e.to_str()).unwrap_or("").to_ascii_lowercase().as_str() {
        "mp3" => "audio/mpeg",
        "m4a" | "m4b" | "mp4" | "alac" => "audio/mp4",
        "aac" => "audio/aac",
        "flac" => "audio/flac",
        "ogg" | "oga" | "opus" => "audio/ogg",
        "wav" => "audio/wav",
        "webm" => "audio/webm",
        "wma" => "audio/x-ms-wma",
        "aif" | "aiff" => "audio/aiff",
        _ => "application/octet-stream",
    }
}

fn picture_type(b: &[u8]) -> &'static str {
    match b {
        [0xFF, 0xD8, ..] => "image/jpeg",
        [0x89, b'P', b'N', b'G', ..] => "image/png",
        [b'G', b'I', b'F', ..] => "image/gif",
        [b'R', b'I', b'F', b'F', ..] => "image/webp",
        _ => "application/octet-stream",
    }
}

/// The picture inside a song, else the one next to it; for a folder the other way round.
fn cover_of(path: &Path) -> Option<Vec<u8>> {
    if path.is_dir() {
        return Scanner::scan_folder_summary_blocking(path).1;
    }
    Scanner::extract_cover_art_blocking(path).or_else(|| Scanner::find_folder_image_blocking(path.parent()?))
}

/// Answers one request for a song or a cover inside the music folder. `may` decides about a key.
pub(crate) async fn serve_http(mut stream: TcpStream, root: PathBuf, may: impl Fn(&str) -> bool) -> std::io::Result<()> {
    let mut head = Vec::new();
    let read = async {
        let mut b = [0u8; 1024];
        while !head.windows(4).any(|w| w == b"\r\n\r\n") && head.len() < 16 * 1024 {
            match stream.read(&mut b).await? {
                0 => break,
                n => head.extend_from_slice(&b[..n]),
            }
        }
        std::io::Result::Ok(())
    };
    match tokio::time::timeout(Duration::from_secs(10), read).await {
        Ok(r) => r?,
        Err(_) => return Ok(()),
    }
    let head = String::from_utf8_lossy(&head).into_owned();
    let mut lines = head.split("\r\n");
    let mut first = lines.next().unwrap_or("").split(' ');
    let (method, target) = (first.next().unwrap_or(""), first.next().unwrap_or(""));
    let header = |name: &str| {
        head.split("\r\n").skip(1).take_while(|l| !l.is_empty()).find_map(|l| l.split_once(':').filter(|(k, _)| k.trim().eq_ignore_ascii_case(name)).map(|(_, v)| v.trim().to_string()))
    };

    if method != "GET" && method != "HEAD" {
        return say(&mut stream, "405 Method Not Allowed", "Allow: GET, HEAD\r\n").await;
    }
    // Phones come by address. A name here means that a web page tries to get in through a browser.
    let host = header("Host").unwrap_or_default();
    let by_address = host.parse::<SocketAddr>().is_ok() || host.trim_matches(['[', ']']).parse::<IpAddr>().is_ok() || host.split(':').next() == Some("localhost");
    let (what, query) = target.split_once('?').unwrap_or((target, ""));
    let arg = |name: &str| query.split('&').find_map(|p| p.split_once('=').filter(|(k, _)| *k == name).map(|(_, v)| decode(v))).unwrap_or_default();
    if !by_address || !may(&arg("t")) {
        return say(&mut stream, "403 Forbidden", "").await;
    }
    let Some(path) = resolve_in_jail(&root, Path::new(&arg("path"))) else {
        return say(&mut stream, "404 Not Found", "").await;
    };
    let only_head = method == "HEAD";

    match what {
        "/cover" => {
            let found = tokio::task::spawn_blocking(move || cover_of(&path)).await.ok().flatten();
            let Some(b) = found else {
                return say(&mut stream, "404 Not Found", "").await;
            };
            let h = format!("HTTP/1.1 200 OK\r\nContent-Type: {}\r\nContent-Length: {}\r\nCache-Control: private, max-age=86400\r\nConnection: close\r\n\r\n", picture_type(&b), b.len());
            stream.write_all(h.as_bytes()).await?;
            if !only_head {
                stream.write_all(&b).await?;
            }
        }
        "/song" => {
            if !path.is_file() || !Track::is_audio_file(&path) {
                return say(&mut stream, "404 Not Found", "").await;
            }
            let mut file = tokio::fs::File::open(&path).await?;
            let len = file.metadata().await?.len();
            let part = match range(&header("Range").unwrap_or_default(), len) {
                Ok(p) => p,
                Err(()) => return say(&mut stream, "416 Range Not Satisfiable", &format!("Content-Range: bytes */{len}\r\n")).await,
            };
            let (from, n) = part.unwrap_or((0, len));
            let mut h = String::from(if part.is_some() { "HTTP/1.1 206 Partial Content\r\n" } else { "HTTP/1.1 200 OK\r\n" });
            if part.is_some() {
                h.push_str(&format!("Content-Range: bytes {from}-{}/{len}\r\n", from + n - 1));
            }
            h.push_str(&format!("Content-Type: {}\r\nContent-Length: {n}\r\nAccept-Ranges: bytes\r\nConnection: close\r\n\r\n", audio_type(&path)));
            stream.write_all(h.as_bytes()).await?;
            if !only_head {
                file.seek(std::io::SeekFrom::Start(from)).await?;
                tokio::io::copy(&mut file.take(n), &mut stream).await?;
            }
        }
        _ => return say(&mut stream, "404 Not Found", "").await,
    }
    stream.shutdown().await
}

async fn say(stream: &mut TcpStream, status: &str, more: &str) -> std::io::Result<()> {
    stream.write_all(format!("HTTP/1.1 {status}\r\n{more}Content-Length: 0\r\nConnection: close\r\n\r\n").as_bytes()).await?;
    stream.shutdown().await
}

#[cfg(test)]
mod tests {
    use super::*;
    use tokio::net::TcpListener;

    #[test]
    fn test_pairing_takes_the_right_code_once() {
        let (mut p, now) = (Pairing::default(), Instant::now());
        let (name, code) = p.ask("a", "  Galaxy\nS21 FE ", now).unwrap();
        assert_eq!(name, "GalaxyS21 FE");
        assert_eq!(code.len(), 6);
        assert_eq!(p.ask("a", "again", now).unwrap().1, code, "asking again keeps the code");
        assert!(p.ask("b", "Another", now).is_err(), "one at a time");
        assert_eq!(p.shown(now), Some(("GalaxyS21 FE", code.as_str(), 120)));
        assert!(p.answer("b", &code, now).is_err(), "the code is only good for the phone that asked");
        let phone = p.answer("a", &spaced(&code), now).unwrap();
        assert_eq!((phone.id.as_str(), phone.name.as_str(), phone.key.len()), ("a", "GalaxyS21 FE", 32));
        assert!(p.answer("a", &code, now).is_err(), "it works once");
        assert_eq!(p.shown(now), None);
    }

    #[test]
    fn test_pairing_ends_after_wrong_codes_and_after_a_while() {
        let (mut p, now) = (Pairing::default(), Instant::now());
        let (_, code) = p.ask("a", "Phone", now).unwrap();
        let wrong = if code == "000000" { "000001" } else { "000000" };
        for _ in 0..CODE_TRIES {
            assert!(p.answer("a", wrong, now).is_err());
        }
        assert!(p.answer("a", &code, now).is_err(), "the right code comes too late");
        assert!(p.ask("a", "Phone", now).is_err(), "and a new one takes a moment");
        let later = now + CODE_PAUSE + Duration::from_secs(1);
        let (_, code) = p.ask("a", "Phone", later).unwrap();
        assert!(p.answer("a", &code, later + CODE_LIFE).is_err());
        assert!(p.ask("b", "Another", later + CODE_LIFE).is_ok(), "a code that ran out blocks nobody");
    }

    #[test]
    fn test_ranges() {
        assert_eq!(range("", 100), Ok(None));
        assert_eq!(range("bytes=0-", 100), Ok(Some((0, 100))));
        assert_eq!(range("bytes=10-19", 100), Ok(Some((10, 10))));
        assert_eq!(range("bytes=90-500", 100), Ok(Some((90, 10))));
        assert_eq!(range("bytes=-5", 100), Ok(Some((95, 5))));
        assert_eq!(range("bytes=100-", 100), Err(()));
        assert_eq!(range("bytes=0-1,5-6", 100), Ok(None));
        assert_eq!(range("bytes=0-", 0), Err(()));
        assert_eq!(decode("%2Fhome%2Fa+b%2Bc%C3%A9%zz"), "/home/a b+cé%zz");
    }

    #[test]
    fn test_only_neighbours_are_answered() {
        for (ip, ok) in [("192.168.1.7", true), ("10.0.2.15", true), ("172.20.10.2", true), ("169.254.3.4", true), ("127.0.0.1", true), ("::ffff:192.168.1.7", true), ("8.8.8.8", false), ("172.33.0.1", false), ("2001:db8::1", false)] {
            assert_eq!(nearby(ip.parse().unwrap(), &["192.168.1.2".into()]), ok, "{ip}");
        }
        assert!(nearby("141.20.7.9".parse().unwrap(), &["fe80::1".into(), "141.20.3.4".into()]));
    }

    /// Sends one request and returns the head and the body of the answer.
    async fn fetch(root: &Path, request: String) -> (String, Vec<u8>) {
        let l = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let at = l.local_addr().unwrap();
        let root = root.to_path_buf();
        tokio::spawn(async move {
            let (s, _) = l.accept().await.unwrap();
            assert!(is_http(&s).await);
            let _ = serve_http(s, root, |t| t == "key").await;
        });
        let mut s = TcpStream::connect(at).await.unwrap();
        s.write_all(request.replace("HOST", &at.to_string()).as_bytes()).await.unwrap();
        let mut b = Vec::new();
        s.read_to_end(&mut b).await.unwrap();
        let cut = b.windows(4).position(|w| w == b"\r\n\r\n").unwrap();
        (String::from_utf8_lossy(&b[..cut]).into_owned(), b[cut + 4..].to_vec())
    }

    #[tokio::test]
    async fn test_songs_are_served_only_with_a_key_and_from_the_music_folder() {
        let dir = std::env::temp_dir().join(format!("tntron_phone_files_{}", std::process::id()));
        let root = dir.join("music");
        std::fs::create_dir_all(root.join("A b")).unwrap();
        let song: Vec<u8> = (0..5000u32).map(|n| (n % 251) as u8).collect();
        std::fs::write(root.join("A b/one+two.mp3"), &song).unwrap();
        std::fs::write(root.join("A b/cover.png"), b"\x89PNG picture").unwrap();
        std::fs::write(root.join("notes.txt"), b"private").unwrap();
        std::fs::write(dir.join("outside.mp3"), b"outside").unwrap();
        let root = root.canonicalize().unwrap();
        let at = |p: &str| format!("{}/{p}", root.display()).replace('+', "%2B").replace(' ', "+");
        let get = |what: &str, path: &str, key: &str, more: &str| format!("GET /{what}?path={}&t={key} HTTP/1.1\r\nHost: HOST\r\n{more}\r\n", at(path));

        let (h, b) = fetch(&root, get("song", "A b/one+two.mp3", "key", "")).await;
        assert!(h.starts_with("HTTP/1.1 200 OK") && h.contains("Content-Type: audio/mpeg") && h.contains("Content-Length: 5000"), "{h}");
        assert_eq!(b, song);
        let (h, b) = fetch(&root, get("song", "A b/one+two.mp3", "key", "range: bytes=4990-\r\n")).await;
        assert!(h.starts_with("HTTP/1.1 206") && h.contains("Content-Range: bytes 4990-4999/5000"), "{h}");
        assert_eq!(b, &song[4990..]);
        for (whose, path) in [("a song's", "A b/one+two.mp3"), ("a folder's", "A b")] {
            let (h, b) = fetch(&root, get("cover", path, "key", "")).await;
            assert!(h.contains("image/png"), "{whose} picture: {h}");
            assert_eq!(b, b"\x89PNG picture");
        }

        for (what, request, status) in [
            ("a wrong key", get("song", "A b/one+two.mp3", "nope", ""), "403"),
            ("a file that is no song", get("song", "notes.txt", "key", ""), "404"),
            ("a song outside", get("song", "../outside.mp3", "key", ""), "404"),
            ("a range past the end", get("song", "A b/one+two.mp3", "key", "Range: bytes=5000-\r\n"), "416"),
            ("a web page in a browser", get("song", "A b/one+two.mp3", "key", "").replace("HOST", "evil.example:26263"), "403"),
            ("a posted form", "POST /song HTTP/1.1\r\nHost: HOST\r\n\r\n{\"cmd\":\"next\"}\n".to_string(), "405"),
        ] {
            let (h, b) = fetch(&root, request).await;
            assert!(h.starts_with(&format!("HTTP/1.1 {status}")) && b.is_empty(), "{what}: {h}");
        }
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[tokio::test]
    async fn test_a_phone_finds_the_pc() {
        let free = UdpSocket::bind("127.0.0.1:0").await.unwrap().local_addr().unwrap().port();
        let android = AndroidBridgeHandle::new(AndroidLinkConfig { enabled: true, tcp_port: free, pc_id: "abc".into(), ..Default::default() });
        tokio::spawn(run_discovery(android));
        let phone = UdpSocket::bind("127.0.0.1:0").await.unwrap();
        let mut buf = [0u8; 2048];
        let mut got = None;
        for _ in 0..20 {
            phone.send_to(CALL, ("127.0.0.1", free)).await.unwrap();
            if let Ok(Ok((n, _))) = tokio::time::timeout(Duration::from_millis(100), phone.recv_from(&mut buf)).await {
                got = Some(serde_json::from_slice::<serde_json::Value>(&buf[..n]).unwrap());
                break;
            }
        }
        let got = got.expect("an answer");
        assert_eq!(got["tntron"], 1);
        assert_eq!(got["id"], "abc");
        assert_eq!(got["port"], free);
        assert_eq!(got["needs_code"], true);
        assert!(got["can"].as_array().unwrap().iter().any(|c| c == "files"));
    }
}
