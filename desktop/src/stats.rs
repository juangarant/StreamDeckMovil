//! Cómo va el ordenador: procesador, memoria y temperatura. Con las funciones del propio sistema y sin permisos.
//! La temperatura en grados solo la da Linux sin ser administrador; el Mac dice si está caliente, y Windows, nada.

use serde_json::{json, Value};

/// Para el uso del procesador hay que comparar dos momentos: aquí se guarda el anterior (ocupado, total).
#[derive(Default)]
pub struct Cpu(u64, u64);

impl Cpu {
    /// Uso desde la última vez que se miró, en %.
    pub fn look(&mut self) -> Option<u64> {
        let (busy, total) = times()?;
        let (b, t) = (busy.saturating_sub(self.0), total.saturating_sub(self.1));
        *self = Cpu(busy, total);
        (t > 0).then(|| (b * 100 / t).min(100))
    }
}

pub fn message(cpu: &mut Cpu) -> Value {
    let mut m = json!({ "t": "stats" });
    if let Some(v) = cpu.look() {
        m["cpu"] = json!(v);
    }
    if let Some((used, total)) = memory().filter(|m| m.1 > 0) {
        m["mem"] = json!((used * 100 / total).min(100));
    }
    if let Some(t) = temperature() {
        m["temp"] = json!(t);
    }
    if let Some(h) = heat() {
        m["heat"] = json!(h);
    }
    m
}

/// Calor según el Mac: 0 normal, 1 templado, 2 caliente (va frenado), 3 muy caliente.
fn heat() -> Option<u64> {
    #[cfg(target_os = "macos")]
    {
        Some((objc2_foundation::NSProcessInfo::processInfo().thermalState().0 as u64).min(3))
    }
    #[cfg(not(target_os = "macos"))]
    None
}

#[cfg(any(windows, target_os = "macos"))]
fn temperature() -> Option<u64> {
    None
}

// ---------------------------------------------------------------- Windows

#[cfg(windows)]
fn times() -> Option<(u64, u64)> {
    use windows::Win32::Foundation::FILETIME;
    use windows::Win32::System::Threading::GetSystemTimes;
    let (mut idle, mut kernel, mut user) = (FILETIME::default(), FILETIME::default(), FILETIME::default());
    unsafe { GetSystemTimes(Some(&mut idle), Some(&mut kernel), Some(&mut user)) }.ok()?;
    let n = |t: FILETIME| (t.dwHighDateTime as u64) << 32 | t.dwLowDateTime as u64;
    let total = n(kernel) + n(user); // el del sistema ya lleva dentro el tiempo sin hacer nada
    Some((total.saturating_sub(n(idle)), total))
}

#[cfg(windows)]
fn memory() -> Option<(u64, u64)> {
    use windows::Win32::System::SystemInformation::{GlobalMemoryStatusEx, MEMORYSTATUSEX};
    let mut m = MEMORYSTATUSEX { dwLength: std::mem::size_of::<MEMORYSTATUSEX>() as u32, ..Default::default() };
    unsafe { GlobalMemoryStatusEx(&mut m) }.ok()?;
    Some((m.ullTotalPhys.saturating_sub(m.ullAvailPhys), m.ullTotalPhys))
}

// ---------------------------------------------------------------- Mac

#[cfg(target_os = "macos")]
#[allow(deprecated)] // libc prefiere que se use otra biblioteca para esto; no hace falta
fn host() -> libc::mach_port_t {
    // Cada vez que se pide, el sistema apunta una más: con una basta.
    static HOST: std::sync::OnceLock<libc::mach_port_t> = std::sync::OnceLock::new();
    *HOST.get_or_init(|| unsafe { libc::mach_host_self() })
}

#[cfg(target_os = "macos")]
fn times() -> Option<(u64, u64)> {
    let mut t = [0u32; 4]; // usuario, sistema, nada, usuario con poca prioridad
    let mut n = t.len() as u32;
    if unsafe { libc::host_statistics64(host(), libc::HOST_CPU_LOAD_INFO, t.as_mut_ptr() as *mut i32, &mut n) } != 0 {
        return None;
    }
    // Son contadores de 32 bits y dan la vuelta (cada 50 días con 10 núcleos): esa vez se salta.
    let total: u64 = t.iter().map(|v| *v as u64).sum();
    Some((total - t[2] as u64, total))
}

/// Como el Monitor de Actividad: lo de las apps, lo del sistema y lo comprimido.
#[cfg(target_os = "macos")]
fn memory() -> Option<(u64, u64)> {
    unsafe {
        let mut v: libc::vm_statistics64 = std::mem::zeroed();
        let mut n = (std::mem::size_of_val(&v) / 4) as u32;
        if libc::host_statistics64(host(), libc::HOST_VM_INFO64, &mut v as *mut _ as *mut i32, &mut n) != 0 {
            return None;
        }
        let mut total = 0u64;
        let mut size = 8usize;
        if libc::sysctlbyname(c"hw.memsize".as_ptr(), &mut total as *mut _ as *mut _, &mut size, std::ptr::null_mut(), 0) != 0 {
            return None;
        }
        let pages = (v.internal_page_count as u64).saturating_sub(v.purgeable_count as u64) + v.wire_count as u64 + v.compressor_page_count as u64;
        Some((pages * libc::sysconf(libc::_SC_PAGESIZE) as u64, total))
    }
}

// ---------------------------------------------------------------- Linux

#[cfg(target_os = "linux")]
fn times() -> Option<(u64, u64)> {
    cpu_line(&std::fs::read_to_string("/proc/stat").ok()?)
}

/// «cpu  usuario nice sistema nada esperando_disco …»
#[cfg(target_os = "linux")]
fn cpu_line(text: &str) -> Option<(u64, u64)> {
    let v: Vec<u64> = text.lines().next()?.strip_prefix("cpu ")?.split_whitespace().take(8).map_while(|n| n.parse().ok()).collect();
    let total: u64 = v.iter().sum();
    Some((total - v.get(3)? - v.get(4)?, total))
}

#[cfg(target_os = "linux")]
fn memory() -> Option<(u64, u64)> {
    let t = std::fs::read_to_string("/proc/meminfo").ok()?;
    let get = |k: &str| t.lines().find_map(|l| l.strip_prefix(k)?.split_whitespace().next()?.parse::<u64>().ok());
    let total = get("MemTotal:")?;
    Some((total.saturating_sub(get("MemAvailable:")?), total))
}

#[cfg(target_os = "linux")]
fn temperature() -> Option<u64> {
    use std::path::PathBuf;
    use std::sync::OnceLock;
    static FILE: OnceLock<Option<PathBuf>> = OnceLock::new();
    let file = FILE.get_or_init(|| {
        let list = |d: &str| -> Vec<PathBuf> { std::fs::read_dir(d).map(|r| r.flatten().map(|e| e.path()).collect()).unwrap_or_default() };
        let is = |p: PathBuf, name: &str, kinds: &[&str], value: &str| {
            let kind = std::fs::read_to_string(p.join(name)).ok()?;
            Some(p.join(value)).filter(|v| kinds.contains(&kind.trim()) && v.exists())
        };
        let cpu = list("/sys/class/hwmon").into_iter().find_map(|p| is(p, "name", &["coretemp", "k10temp", "zenpower", "cpu_thermal"], "temp1_input"));
        cpu.or_else(|| list("/sys/class/thermal").into_iter().find_map(|p| is(p, "type", &["x86_pkg_temp", "cpu-thermal"], "temp")))
    });
    let v: u64 = std::fs::read_to_string(file.as_ref()?).ok()?.trim().parse().ok()?;
    Some(v / 1000).filter(|t| (1..150).contains(t))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn uso() {
        let mut c = Cpu::default();
        assert!(c.look().is_some_and(|v| v <= 100));
        let t = std::time::Instant::now();
        while t.elapsed().as_millis() < 700 {
            std::hint::spin_loop();
        }
        // Un núcleo entero trabajando: algo tiene que notarse.
        let n = std::thread::available_parallelism().map_or(1, |n| n.get() as u64);
        let v = c.look().unwrap();
        assert!(v <= 100 && v + 1 >= 60 / n, "{v} % con {n} núcleos");
        let (used, total) = memory().unwrap();
        assert!(used > 100 << 10 && used < total, "{used} de {total}");
    }

    #[cfg(target_os = "linux")]
    #[test]
    fn linea() {
        assert_eq!(cpu_line("cpu  10 1 5 80 4 0 0 0 99 0\ncpu0 1"), Some((16, 100)));
        assert_eq!(cpu_line("intr 5"), None);
    }
}
