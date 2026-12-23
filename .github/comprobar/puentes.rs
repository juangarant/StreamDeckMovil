// ¿Se quedan guardadas las conexiones de los puentes con OBS que ya han terminado? (el mismo código que link.rs)
use std::io::{Read, Write};
use std::net::{Shutdown, TcpListener, TcpStream};
use std::sync::Mutex;
use std::time::Duration;
static BRIDGES: Mutex<Vec<TcpStream>> = Mutex::new(Vec::new());
fn join(mut a: TcpStream, mut b: TcpStream) {
    let (Ok(mut a2), Ok(mut b2)) = (a.try_clone(), b.try_clone()) else { return };
    let up = std::thread::spawn(move || { let _ = std::io::copy(&mut a2, &mut b2); let _ = b2.shutdown(Shutdown::Write); });
    let _ = std::io::copy(&mut b, &mut a);
    let _ = a.shutdown(Shutdown::Both);
    let _ = b.shutdown(Shutdown::Both);
    let _ = up.join();
}
/// Un puente: «quien» dice quién corta (OBS al cerrarse, o el móvil).
fn puente(obs_l: &TcpListener, tel_l: &TcpListener, corta_obs: bool) {
    let obs = TcpStream::connect(obs_l.local_addr().unwrap()).unwrap();
    let phone = TcpStream::connect(tel_l.local_addr().unwrap()).unwrap();
    let (mut o, _) = obs_l.accept().unwrap();
    let (mut t, _) = tel_l.accept().unwrap();
    if let (Ok(mut b), Ok(p)) = (BRIDGES.lock(), phone.try_clone()) { b.retain(|s| s.peer_addr().is_ok()); b.push(p); }
    let h = std::thread::spawn(move || join(obs, phone));
    t.write_all(b"hola").unwrap(); let mut x = [0u8; 4]; o.read_exact(&mut x).unwrap();
    o.write_all(b"adio").unwrap(); t.read_exact(&mut x).unwrap();
    if corta_obs { drop(o); let _ = t.read(&mut x); drop(t); } else { drop(t); let _ = o.read(&mut x); drop(o); }
    h.join().unwrap();
}
fn main() {
    let (o, t) = (TcpListener::bind("127.0.0.1:0").unwrap(), TcpListener::bind("127.0.0.1:0").unwrap());
    for (quien, c) in [("se cierra OBS", true), ("corta el móvil", false)] {
        BRIDGES.lock().unwrap().clear();
        for _ in 0..200 { puente(&o, &t, c); }
        std::thread::sleep(Duration::from_millis(500));
        let b = BRIDGES.lock().unwrap();
        println!("{} · {quien}: tras 200 puentes terminados quedan guardadas {} conexiones; peer_addr sigue bien en {}", std::env::consts::OS, b.len(), b.iter().filter(|s| s.peer_addr().is_ok()).count());
    }
}
