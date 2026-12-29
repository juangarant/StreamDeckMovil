// Icono y datos del .exe en Windows (el resto de sistemas no necesita nada al compilar).
fn main() {
    println!("cargo:rerun-if-changed=../assets/icono/sdm.ico");
    println!("cargo:rerun-if-env-changed=SDM_BUILD");
    // Solo para las pruebas: de dónde se bajan las actualizaciones, y el relevo del Mac (launcher.rs) en Linux.
    println!("cargo:rerun-if-env-changed=SDM_BASE");
    println!("cargo:rerun-if-env-changed=SDM_RELEVO");
    println!("cargo:rustc-check-cfg=cfg(relevo)");
    if std::env::var("CARGO_CFG_TARGET_OS").as_deref() == Ok("macos") {
        println!("cargo:rustc-cfg=relevo");
        // El programa de una actualización no está dentro de una .app: lleva estos datos dentro.
        let plist = std::path::Path::new(&std::env::var("CARGO_MANIFEST_DIR").unwrap_or_default()).join("mac/programa.plist");
        println!("cargo:rerun-if-changed={}", plist.display());
        println!("cargo:rustc-link-arg-bins=-Wl,-sectcreate,__TEXT,__info_plist,{}", plist.display());
    } else if std::env::var_os("SDM_RELEVO").is_some() {
        println!("cargo:rustc-cfg=relevo");
    }
    // Las bibliotecas de Windows, solo de la carpeta del sistema (también las que se cargan al arrancar).
    if std::env::var("CARGO_CFG_TARGET_ENV").as_deref() == Ok("msvc") {
        println!("cargo:rustc-link-arg-bins=/DEPENDENTLOADFLAG:0x800");
    }
    #[cfg(windows)]
    if std::env::var("CARGO_CFG_TARGET_OS").as_deref() == Ok("windows") {
        let mut res = winresource::WindowsResource::new();
        res.set_icon("../assets/icono/sdm.ico")
            .set("ProductName", "SDM Escritorio")
            .set("FileDescription", "SDM Escritorio") // el nombre que enseña Windows en los avisos y en las aplicaciones de inicio: si es largo, lo corta
            .set("CompanyName", "SDM")
            // Nítido en pantallas con escala (iconos y avisos), con los carteles de Windows de ahora y sin pedir nunca permisos de administrador.
            .set_manifest(r#"<assembly xmlns="urn:schemas-microsoft-com:asm.v1" manifestVersion="1.0">
<trustInfo xmlns="urn:schemas-microsoft-com:asm.v3"><security><requestedPrivileges>
<requestedExecutionLevel level="asInvoker" uiAccess="false"/></requestedPrivileges></security></trustInfo>
<dependency><dependentAssembly><assemblyIdentity type="win32" name="Microsoft.Windows.Common-Controls" version="6.0.0.0"
processorArchitecture="*" publicKeyToken="6595b64144ccf1df" language="*"/></dependentAssembly></dependency>
<compatibility xmlns="urn:schemas-microsoft-com:compatibility.v1"><application>
<supportedOS Id="{8e0f7a12-bfb3-4fe8-b9a5-48fd50a15a9a}"/></application></compatibility>
<application xmlns="urn:schemas-microsoft-com:asm.v3"><windowsSettings>
<dpiAwareness xmlns="http://schemas.microsoft.com/SMI/2016/WindowsSettings">PerMonitorV2</dpiAwareness>
</windowsSettings></application></assembly>"#);
        if let Err(e) = res.compile() {
            println!("cargo:warning=no se pudo poner el icono al .exe: {e}");
        }
    }
}
