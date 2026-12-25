//! Por dónde suena el ordenador (altavoces, cascos…): qué salidas hay, cuál está puesta y cambiarla.

use serde_json::{json, Value};

#[derive(Clone, Debug, PartialEq)]
pub struct Device {
    pub id: String,
    pub name: String,
}

pub fn current() -> Option<Device> {
    os::current()
}

/// Las salidas que hay ahora y la que está puesta, para elegirlas en el editor.
pub fn list() -> Value {
    let cur = current().map(|d| d.id);
    json!({ "ok": true, "outputs": os::all().into_iter().map(|d| json!({ "id": d.id, "name": d.name, "on": cur.as_ref() == Some(&d.id) })).collect::<Vec<_>>() })
}

/// Pasa a la salida siguiente de las que dice la tecla (o de todas, si no dice ninguna). Devuelve la que queda puesta.
pub fn switch(wanted: &[Value]) -> Result<String, String> {
    let all = os::all();
    let to = next(&all, current().as_ref(), wanted)?;
    os::set(&to)?;
    crate::live::poke();
    Ok(to.name)
}

fn next(all: &[Device], cur: Option<&Device>, wanted: &[Value]) -> Result<Device, String> {
    // El nombre también vale: la misma tecla sirve en otro ordenador, y Windows cambia el código al mudar de enchufe.
    let find = |w: &Value| all.iter().find(|d| w["id"] == d.id.as_str()).or_else(|| all.iter().find(|d| w["name"] == d.name.as_str()));
    let mut from: Vec<&Device> = Vec::new();
    for d in wanted.iter().filter_map(find) {
        if !from.contains(&d) {
            from.push(d);
        }
    }
    if from.is_empty() {
        if !wanted.is_empty() {
            return Err("no está conectada ninguna de las salidas de esta tecla".into());
        }
        from = all.iter().collect();
    }
    let at = cur.and_then(|c| from.iter().position(|d| d.id == c.id));
    match (at, from.len()) {
        (_, 0) => Err("este ordenador no tiene salidas de sonido".into()),
        (Some(_), 1) if wanted.len() > 1 => Err(format!("la otra salida no está conectada; sigue en «{}»", from[0].name)),
        (Some(i), n) => Ok(from[(i + 1) % n].clone()),
        (None, _) => Ok(from[0].clone()),
    }
}

// ---------------------------------------------------------------- Windows

#[cfg(windows)]
mod os {
    use super::Device;
    use windows::core::{IUnknown, Interface, GUID, HRESULT, HSTRING, PCWSTR};
    use windows::Win32::Devices::FunctionDiscovery::PKEY_Device_FriendlyName;
    use windows::Win32::Media::Audio::{eConsole, eMultimedia, eRender, ERole, IMMDevice, IMMDeviceEnumerator, MMDeviceEnumerator, DEVICE_STATE_ACTIVE};
    use windows::Win32::System::Com::{CoCreateInstance, CoTaskMemFree, CLSCTX_ALL, STGM_READ};

    fn devices() -> windows::core::Result<IMMDeviceEnumerator> {
        unsafe { CoCreateInstance(&MMDeviceEnumerator, None, CLSCTX_ALL) }
    }

    fn describe(d: &IMMDevice) -> windows::core::Result<Device> {
        unsafe {
            let p = d.GetId()?;
            let id = p.to_string().unwrap_or_default();
            CoTaskMemFree(Some(p.0 as *const _));
            let name = d.OpenPropertyStore(STGM_READ)?.GetValue(&PKEY_Device_FriendlyName)?.to_string();
            Ok(Device { id, name })
        }
    }

    pub fn current() -> Option<Device> {
        let _com = crate::system::Com::new();
        describe(&unsafe { devices().ok()?.GetDefaultAudioEndpoint(eRender, eConsole) }.ok()?).ok()
    }

    pub fn all() -> Vec<Device> {
        let _com = crate::system::Com::new();
        let get = || unsafe {
            let c = devices()?.EnumAudioEndpoints(eRender, DEVICE_STATE_ACTIVE)?;
            Ok::<_, windows::core::Error>((0..c.GetCount()?).filter_map(|i| describe(&c.Item(i).ok()?).ok()).collect())
        };
        get().unwrap_or_default()
    }

    /// Windows no tiene una función pública para esto. Es la que usa su propio panel de sonido (IPolicyConfig), igual
    /// desde Windows 7, y la que usan todos los programas que cambian de salida.
    pub(super) fn config() -> windows::core::Result<IUnknown> {
        const CLIENT: GUID = GUID::from_u128(0x870af99c_171d_4f9e_af0d_e63df40c2bc9);
        const CONFIG: GUID = GUID::from_u128(0xf8679f50_850a_41cf_9c72_430f290290c8);
        unsafe {
            let client: IUnknown = CoCreateInstance(&CLIENT, None, CLSCTX_ALL)?;
            let mut raw = std::ptr::null_mut();
            client.query(&CONFIG, &mut raw).ok()?;
            Ok(IUnknown::from_raw(raw))
        }
    }

    pub fn set(to: &Device) -> Result<(), String> {
        const SET_DEFAULT: usize = 13; // su sitio en la lista de funciones
        type SetDefault = unsafe extern "system" fn(*mut std::ffi::c_void, PCWSTR, ERole) -> HRESULT;
        let _com = crate::system::Com::new();
        let go = || {
            let (config, id) = (config()?, HSTRING::from(&to.id));
            unsafe {
                let table = *(config.as_raw() as *const *const usize);
                let set = std::mem::transmute::<usize, SetDefault>(*table.add(SET_DEFAULT));
                // La de las llamadas se deja como esté: hay quien la tiene aparte.
                set(config.as_raw(), PCWSTR(id.as_ptr()), eConsole).ok()?;
                set(config.as_raw(), PCWSTR(id.as_ptr()), eMultimedia).ok()
            }
        };
        go().map_err(|e| format!("Windows no ha podido cambiar la salida: {}", e.message()))
    }
}

// ---------------------------------------------------------------- Mac

#[cfg(target_os = "macos")]
mod os {
    use super::Device;
    use crate::system::core_audio::{code, get, list, set as put, text, Address, GLOBAL, SYSTEM};

    const OUTPUT: u32 = code(b"outp");
    const fn sys(s: &[u8; 4]) -> Address {
        Address { selector: code(s), scope: GLOBAL, element: 0 }
    }

    fn describe(id: u32) -> Option<Device> {
        Some(Device { id: text(id, &sys(b"uid "))?, name: text(id, &sys(b"lnam"))? })
    }

    fn ids() -> Vec<u32> {
        let mut v = list(SYSTEM, &sys(b"dev#"));
        // Solo las que tienen salida, pueden ser la principal y no están escondidas.
        v.retain(|d| {
            let out = |s| Address { selector: code(s), scope: OUTPUT, element: 0 };
            !list(*d, &out(b"stm#")).is_empty() && get::<u32>(*d, &out(b"dflt")).unwrap_or(1) != 0 && get::<u32>(*d, &sys(b"hidn")).unwrap_or(0) == 0
        });
        v
    }

    pub fn current() -> Option<Device> {
        describe(get::<u32>(SYSTEM, &sys(b"dOut")).filter(|d| *d != 0)?)
    }

    pub fn all() -> Vec<Device> {
        ids().into_iter().filter_map(describe).collect()
    }

    pub fn set(to: &Device) -> Result<(), String> {
        let id = ids().into_iter().find(|d| describe(*d).as_ref() == Some(to)).ok_or("esa salida ya no está conectada")?;
        // Los avisos del Mac van por la misma, como al elegirla en la barra de menús.
        set_default(b"sOut", id);
        if set_default(b"dOut", id) { Ok(()) } else { Err("el Mac no ha podido cambiar la salida".into()) }
    }

    fn set_default(what: &[u8; 4], id: u32) -> bool {
        put(SYSTEM, &sys(what), id)
    }
}

// ---------------------------------------------------------------- Linux (PipeWire o PulseAudio)

#[cfg(target_os = "linux")]
mod os {
    use super::Device;

    fn pactl(args: &[&str]) -> Option<String> {
        let out = crate::system::tool("pactl").env("LC_ALL", "C").args(args).output().ok()?;
        out.status.success().then(|| String::from_utf8_lossy(&out.stdout).into_owned())
    }

    /// Cambia pocas veces y preguntar cuesta abrir un programa: la lista se guarda mientras la salida puesta esté en ella.
    static SEEN: std::sync::Mutex<Vec<Device>> = std::sync::Mutex::new(Vec::new());

    pub fn current() -> Option<Device> {
        let id = pactl(&["get-default-sink"])?.trim().to_string();
        let find = |l: &[Device]| l.iter().find(|d| d.id == id).cloned();
        let seen = SEEN.lock().ok().and_then(|l| find(&l));
        seen.or_else(|| find(&all()))
    }

    pub fn all() -> Vec<Device> {
        let l = parse(&pactl(&["list", "sinks"]).unwrap_or_default());
        if let Ok(mut s) = SEEN.lock() {
            s.clone_from(&l);
        }
        l
    }

    pub(super) fn parse(text: &str) -> Vec<Device> {
        let mut out: Vec<Device> = Vec::new();
        for l in text.lines() {
            // Solo las líneas propias de cada salida: las de dentro llevan más sangría.
            let Some(l) = l.strip_prefix('\t').filter(|l| !l.starts_with(['\t', ' '])) else { continue };
            if let Some(id) = l.strip_prefix("Name: ") {
                out.push(Device { id: id.trim().into(), name: id.trim().into() });
            } else if let (Some(n), Some(d)) = (l.strip_prefix("Description: "), out.last_mut()) {
                d.name = n.trim().into();
            }
        }
        out.retain(|d| d.id != "auto_null"); // la de mentira que hay cuando no hay ninguna
        out
    }

    pub fn set(to: &Device) -> Result<(), String> {
        pactl(&["set-default-sink", &to.id]).map(|_| ()).ok_or_else(|| "no se ha podido cambiar la salida (hace falta «pactl»)".into())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn siguiente() {
        let d = |i: &str, n: &str| Device { id: i.into(), name: n.into() };
        let all = [d("a", "Altavoces"), d("b", "Cascos"), d("c", "Tele")];
        let w = |v: Value| v.as_array().unwrap().clone();
        let name = |cur: usize, wanted: Value| next(&all, all.get(cur), &w(wanted)).map(|d| d.name);
        assert_eq!(name(0, json!([])).unwrap(), "Cascos");
        assert_eq!(name(2, json!([])).unwrap(), "Altavoces");
        let two = json!([{ "id": "c", "name": "Tele" }, { "id": "x", "name": "Altavoces" }]); // la segunda, por su nombre
        assert_eq!(name(0, two.clone()).unwrap(), "Tele");
        assert_eq!(name(2, two.clone()).unwrap(), "Altavoces");
        assert_eq!(name(1, two).unwrap(), "Tele");
        assert_eq!(name(0, json!([{ "id": "b" }])).unwrap(), "Cascos");
        assert_eq!(name(1, json!([{ "id": "b" }])).unwrap(), "Cascos");
        assert!(name(1, json!([{ "id": "b" }, { "id": "z", "name": "No está" }])).unwrap_err().contains("Cascos"));
        assert!(name(0, json!([{ "id": "z", "name": "No está" }, 5])).is_err());
        assert!(next(&[], None, &[]).is_err());
    }

    #[cfg(windows)]
    #[test]
    fn windows_deja_cambiarla() {
        let _com = crate::system::Com::new();
        os::config().unwrap();
        // Con una salida que no existe, la función contesta que no (y no que se ha llamado mal).
        let e = os::set(&Device { id: "{0.0.0.00000000}.{no-existe}".into(), name: String::new() }).unwrap_err();
        assert!(!e.trim_end().ends_with(':'), "{e}");
    }

    #[cfg(target_os = "linux")]
    #[test]
    fn lista() {
        let t = "Sink #56\n\tState: RUNNING\n\tName: alsa_output.pci\n\tDescription: Altavoces de casa\n\tPorts:\n\t\tName: no\n\nSink #57\n\tName: bluez\n\tDescription: Cascos: BT\nSink #1\n\tName: auto_null\n";
        let l = os::parse(t);
        assert_eq!(l.iter().map(|d| (d.id.as_str(), d.name.as_str())).collect::<Vec<_>>(), [("alsa_output.pci", "Altavoces de casa"), ("bluez", "Cascos: BT")]);
    }
}
