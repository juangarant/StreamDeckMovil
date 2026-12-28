//! La red del cable. La app obedece al móvil (abre programas, webs…), así que tiene que estar segura de
//! hablar con él y no con otro aparato que use la misma dirección en un wifi ajeno. La señal que nadie de
//! otra red puede imitar es la propia tarjeta de red de este ordenador: la que crea el móvil al enchufarlo
//! tiene siempre la dirección física 02:5d:4d:00:00:02 (la fija el móvil).

use std::io;
use std::net::{IpAddr, Ipv4Addr, SocketAddr, TcpStream, UdpSocket};
use std::time::Duration;

const CABLE_MAC: [u8; 6] = [0x02, 0x5d, 0x4d, 0x00, 0x00, 0x02];

/// Dirección del móvil en la red del cable.
pub const PHONE: Ipv4Addr = Ipv4Addr::new(192, 168, 77, 1);

/// Móvil simulado para las pruebas automáticas (SDM_MOVIL=dirección).
fn test_phone() -> Option<IpAddr> {
    std::env::var("SDM_MOVIL").ok().and_then(|s| s.parse().ok())
}

pub fn phone_ip() -> IpAddr {
    test_phone().unwrap_or(IpAddr::V4(PHONE))
}

fn is_cable(ip: Ipv4Addr) -> bool {
    ip.octets()[..3] == PHONE.octets()[..3]
}

/// Desde qué dirección de este ordenador saldría algo hacia el móvil, si es la red del cable. Es una pregunta que no
/// cuesta nada: no se envía nada.
fn route() -> Option<Ipv4Addr> {
    let u = UdpSocket::bind(("0.0.0.0", 0)).ok()?;
    u.connect((PHONE, 9)).ok()?;
    match u.local_addr().ok()?.ip() {
        IpAddr::V4(ip) if is_cable(ip) => Some(ip),
        _ => None,
    }
}

/// Dirección de este ordenador en el cable, o None si el móvil no está enchufado. Primero la pregunta que no
/// cuesta nada y, solo si encaja, la tarjeta de red.
pub fn cable_ip() -> Option<Ipv4Addr> {
    let ip = route()?;
    cards().iter().any(|(mac, i)| *mac == CABLE_MAC && *i == ip).then_some(ip)
}

/// ¿Se ha desenchufado el móvil con el que se hablaba desde `ip`? Al quitar el cable, su tarjeta de red desaparece de
/// este ordenador al momento. Si el camino ha cambiado pero la tarjeta sigue ahí (una VPN recién puesta), no es eso.
pub fn unplugged(ip: IpAddr) -> bool {
    test_phone().is_none() && route().map(IpAddr::V4) != Some(ip) && !cards().iter().any(|(mac, _)| *mac == CABLE_MAC)
}

pub fn on_cable() -> bool {
    test_phone().is_some() || cable_ip().is_some()
}

/// Conexión con el móvil, solo si sale por la tarjeta de red del cable.
pub fn dial(port: u16, timeout: Duration) -> io::Result<TcpStream> {
    let err = |m: &str| io::Error::new(io::ErrorKind::NotConnected, m.to_string());
    if test_phone().is_some() {
        return TcpStream::connect_timeout(&SocketAddr::new(phone_ip(), port), timeout);
    }
    let ip = cable_ip().ok_or_else(|| err("el móvil no está enchufado"))?;
    let s = TcpStream::connect_timeout(&SocketAddr::new(phone_ip(), port), timeout)?;
    if s.local_addr()?.ip() != IpAddr::V4(ip) {
        return Err(err("otra red usa la misma dirección que el móvil"));
    }
    Ok(s)
}

/// Pide algo al servidor del móvil (http://192.168.77.1:7880). Solo vale si llega entero.
pub fn get(path: &str, max: u64) -> Result<Vec<u8>, String> {
    use std::io::{Read, Write};
    let mut s = dial(7880, Duration::from_secs(2)).map_err(|e| format!("no llego al móvil: {e}"))?;
    let _ = s.set_read_timeout(Some(Duration::from_secs(15)));
    write!(s, "GET {path} HTTP/1.1\r\nHost: 192.168.77.1:7880\r\nConnection: close\r\n\r\n").map_err(|e| e.to_string())?;
    let mut buf = Vec::new();
    s.take(max).read_to_end(&mut buf).map_err(|e| e.to_string())?;
    let split = buf.windows(4).position(|w| w == b"\r\n\r\n").ok_or("respuesta del móvil no válida")?;
    let head = String::from_utf8_lossy(&buf[..split]).to_ascii_lowercase();
    if !head.starts_with("http/1.1 200") && !head.starts_with("http/1.0 200") {
        return Err("el móvil no lo tiene".into());
    }
    let body = buf.split_off(split + 4);
    // Si el cable se suelta a mitad, llega cortado: no vale.
    let want = head.lines().find_map(|l| l.strip_prefix("content-length:")).and_then(|v| v.trim().parse::<usize>().ok());
    if want.is_some_and(|w| w != body.len()) {
        return Err("la copia se ha cortado".into());
    }
    Ok(body)
}

/// Corta una conexión y despierta al hilo que la estuviera leyendo. En Windows no basta con cerrarla: la lectura a medias
/// seguía esperando a que el otro lado dijera algo (al despertar el ordenador, de 2 a 8 s para volver a conectar; medido).
pub fn cut(s: &TcpStream) {
    let _ = s.shutdown(std::net::Shutdown::Both);
    #[cfg(windows)]
    unsafe {
        use std::os::windows::io::AsRawSocket;
        let _ = windows::Win32::System::IO::CancelIoEx(windows::Win32::Foundation::HANDLE(s.as_raw_socket() as _), None);
    }
}

/// Tarjetas de red de este ordenador: (dirección física, dirección IPv4).
#[cfg(unix)]
fn cards() -> Vec<([u8; 6], Ipv4Addr)> {
    use std::collections::HashMap;
    use std::ffi::CStr;
    let mut macs: HashMap<Vec<u8>, [u8; 6]> = HashMap::new();
    let mut ips: Vec<(Vec<u8>, Ipv4Addr)> = Vec::new();
    unsafe {
        let mut first: *mut libc::ifaddrs = std::ptr::null_mut();
        if libc::getifaddrs(&mut first) != 0 {
            return Vec::new();
        }
        let mut p = first;
        while !p.is_null() {
            let i = &*p;
            p = i.ifa_next;
            if i.ifa_addr.is_null() || i.ifa_name.is_null() {
                continue;
            }
            let name = CStr::from_ptr(i.ifa_name).to_bytes().to_vec();
            match (*i.ifa_addr).sa_family as i32 {
                libc::AF_INET => {
                    let a = std::ptr::read_unaligned(i.ifa_addr as *const libc::sockaddr_in);
                    ips.push((name, Ipv4Addr::from(u32::from_be(a.sin_addr.s_addr))));
                }
                #[cfg(target_os = "macos")]
                libc::AF_LINK => {
                    // sockaddr_dl: 8 bytes de cabecera, el nombre y, detrás, la dirección física.
                    let raw = i.ifa_addr as *const u8;
                    let (len, nlen, alen) = (*raw as usize, *raw.add(5) as usize, *raw.add(6) as usize);
                    if alen == 6 && 8 + nlen + 6 <= len {
                        let mut m = [0u8; 6];
                        std::ptr::copy_nonoverlapping(raw.add(8 + nlen), m.as_mut_ptr(), 6);
                        macs.insert(name, m);
                    }
                }
                #[cfg(target_os = "linux")]
                libc::AF_PACKET => {
                    let a = std::ptr::read_unaligned(i.ifa_addr as *const libc::sockaddr_ll);
                    if a.sll_halen == 6 {
                        let mut m = [0u8; 6];
                        m.copy_from_slice(&a.sll_addr[..6]);
                        macs.insert(name, m);
                    }
                }
                _ => {}
            }
        }
        libc::freeifaddrs(first);
    }
    ips.into_iter().filter_map(|(n, ip)| macs.get(&n).map(|m| (*m, ip))).collect()
}

#[cfg(windows)]
fn cards() -> Vec<([u8; 6], Ipv4Addr)> {
    use windows::Win32::NetworkManagement::IpHelper::{
        GetAdaptersAddresses, GAA_FLAG_SKIP_ANYCAST, GAA_FLAG_SKIP_DNS_SERVER, GAA_FLAG_SKIP_MULTICAST, IP_ADAPTER_ADDRESSES_LH,
    };
    use windows::Win32::Networking::WinSock::{AF_INET, SOCKADDR_IN};
    let mut out = Vec::new();
    unsafe {
        let mut size = 16 * 1024u32;
        // u64: la lista tiene que empezar en una dirección alineada.
        let mut buf: Vec<u64> = Vec::new();
        let mut ok = false;
        for _ in 0..4 {
            buf.resize(size as usize / 8 + 1, 0);
            let flags = GAA_FLAG_SKIP_ANYCAST | GAA_FLAG_SKIP_MULTICAST | GAA_FLAG_SKIP_DNS_SERVER;
            match GetAdaptersAddresses(AF_INET.0 as u32, flags, None, Some(buf.as_mut_ptr() as *mut IP_ADAPTER_ADDRESSES_LH), &mut size) {
                0 => {
                    ok = true;
                    break;
                }
                111 => continue, // no cabía: «size» trae ahora el tamaño necesario
                _ => break,
            }
        }
        if !ok {
            return out;
        }
        let mut p = buf.as_ptr() as *const IP_ADAPTER_ADDRESSES_LH;
        while !p.is_null() {
            let a = &*p;
            p = a.Next;
            if a.PhysicalAddressLength != 6 {
                continue;
            }
            let mut m = [0u8; 6];
            m.copy_from_slice(&a.PhysicalAddress[..6]);
            let mut u = a.FirstUnicastAddress;
            while !u.is_null() {
                let ua = &*u;
                u = ua.Next;
                let sa = ua.Address.lpSockaddr;
                if !sa.is_null() && (*sa).sa_family == AF_INET {
                    let s = std::ptr::read_unaligned(sa as *const SOCKADDR_IN);
                    out.push((m, Ipv4Addr::from(u32::from_be(s.sin_addr.S_un.S_addr))));
                }
            }
        }
    }
    out
}

/// Para las pruebas automáticas (`--red`): lo que ve la app.
pub fn describe() -> String {
    let list: Vec<String> = cards()
        .iter()
        .map(|(m, ip)| format!("{} {ip}", m.iter().map(|b| format!("{b:02x}")).collect::<Vec<_>>().join(":")))
        .collect();
    format!("cable: {:?}\n{}", cable_ip(), list.join("\n"))
}
