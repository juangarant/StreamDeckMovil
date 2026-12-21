// Icono y datos del .exe en Windows (el resto de sistemas no necesita nada al compilar).
fn main() {
    println!("cargo:rerun-if-changed=../assets/icono/sdm.ico");
    println!("cargo:rerun-if-env-changed=SDM_BUILD");
    #[cfg(windows)]
    if std::env::var("CARGO_CFG_TARGET_OS").as_deref() == Ok("windows") {
        let mut res = winresource::WindowsResource::new();
        res.set_icon("../assets/icono/sdm.ico")
            .set("ProductName", "SDM Escritorio")
            .set("FileDescription", "SDM Escritorio: complemento del panel SDM del móvil")
            .set("CompanyName", "SDM")
            // Nítido en pantallas con escala (iconos y avisos).
            .set_manifest(r#"<assembly xmlns="urn:schemas-microsoft-com:asm.v1" manifestVersion="1.0">
<application xmlns="urn:schemas-microsoft-com:asm.v3"><windowsSettings>
<dpiAwareness xmlns="http://schemas.microsoft.com/SMI/2016/WindowsSettings">PerMonitorV2</dpiAwareness>
</windowsSettings></application></assembly>"#);
        if let Err(e) = res.compile() {
            println!("cargo:warning=no se pudo poner el icono al .exe: {e}");
        }
    }
}
