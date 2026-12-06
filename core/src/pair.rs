//! Tautan pairing untuk QR: `warp://pair?v=1&c=KODE&p=PORT&h=ip,ip`.
use crate::secure::{format_code, parse_code};
use std::net::Ipv4Addr;

const PREFIX: &str = "warp://pair?";
const MAX_HOSTS: usize = 8;

/// Hanya alamat jaringan lokal, agar QR asing tidak bisa mengarahkan file ke internet.
pub fn is_local(ip: &str) -> bool {
    ip.parse::<Ipv4Addr>().is_ok_and(|a| {
        let o = a.octets();
        a.is_private() || a.is_link_local() || (o[0] == 100 && (64..128).contains(&o[1]))
    })
}
pub fn make_link(hosts: &[String], port: u16, secret: &[u8; 10]) -> String {
    let h: Vec<&str> = hosts.iter().map(String::as_str).filter(|h| is_local(h)).take(MAX_HOSTS).collect();
    format!("{PREFIX}v=1&c={}&p={port}&h={}", format_code(secret), h.join(","))
}
/// Hasil: (alamat "ip:port,ip:port", kode). None bila tautan tidak sah.
pub fn parse_link(link: &str) -> Option<(String, String)> {
    if link.len() > 512 { return None; }
    let (mut v, mut c, mut p, mut h) = (None, None, None, None);
    for pair in link.trim().strip_prefix(PREFIX)?.split('&') {
        let (key, value) = pair.split_once('=')?;
        let slot = match key { "v" => &mut v, "c" => &mut c, "p" => &mut p, "h" => &mut h, _ => continue };
        if slot.replace(value).is_some() { return None; }
    }
    if v? != "1" { return None; }
    let code = format_code(&parse_code(c?)?);
    let port: u16 = p?.parse().ok().filter(|&p| p != 0)?;
    let hosts: Vec<&str> = h?.split(',').collect();
    if hosts.len() > MAX_HOSTS || !hosts.iter().all(|h| is_local(h)) { return None; }
    Some((hosts.iter().map(|h| format!("{h}:{port}")).collect::<Vec<_>>().join(","), code))
}
