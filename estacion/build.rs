//! Pone el ícono de Kalesa (recursos/icono.ico, hecho con tools/hacer_icono.py) en el .exe.
fn main() {
    println!("cargo:rerun-if-changed=recursos/icono.ico");
    if std::env::var("CARGO_CFG_TARGET_OS").as_deref() == Ok("windows") {
        let mut r = winresource::WindowsResource::new();
        r.set_icon("recursos/icono.ico");
        r.set("ProductName", "Kalesa IA Estación");
        r.set("FileDescription", "Kalesa IA Estación");
        r.set("CompanyName", "Kalesa Belleza Integral");
        if let Err(e) = r.compile() {
            println!("cargo:warning=no se pudo poner el ícono: {e}");
        }
    }
}
