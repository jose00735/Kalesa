//! Configuración guardada en %LOCALAPPDATA%\KalesaIA\config.json
use serde::{Deserialize, Serialize};
use std::path::PathBuf;

pub const PUERTO_LAN: u16 = 8765;
pub const PUERTO_LLAMA: u16 = 8781;

#[derive(Clone, Serialize, Deserialize)]
pub struct Config {
    pub modelo: String,          // id del catálogo o "personalizado"
    pub repo_personalizado: String,
    pub cuant_personalizada: String,
    pub archivo_modelo: Option<String>, // ruta del .gguf ya descargado
    pub n_cpu_moe: Option<u32>,  // ajuste encontrado para esta GPU
    pub contexto: u32,
    pub codigo: String,          // código de emparejamiento de 6 dígitos
    pub token: String,           // secreto que recibe el teléfono
    pub inicio_automatico: bool,
    pub tps_medido: Option<f64>,
    /// «Ultimate anti crappy internet»: el modelo lo baja una instancia gratis de AWS y la estación trae pedazos de 1 GB.
    #[serde(default)] pub anti_crappy: bool,
    #[serde(default)] pub aws_llave: String,
    /// Clave secreta de AWS cifrada con DPAPI (solo este usuario de Windows la puede abrir).
    #[serde(default)] pub aws_secreto: String,
    #[serde(default = "region_aws")] pub aws_region: String,
    /// Dónde van los modelos y llama.cpp (subcarpetas `modelos` y `llama`). Vacío: %LOCALAPPDATA%\KalesaIA.
    #[serde(default)] pub carpeta_datos: Option<String>,
}

fn region_aws() -> String { "us-east-1".into() }

impl Default for Config {
    fn default() -> Self {
        Config {
            modelo: "maximo".into(),
            repo_personalizado: String::new(),
            cuant_personalizada: "Q4_K_M".into(),
            archivo_modelo: None,
            n_cpu_moe: None,
            contexto: 32768,
            codigo: nuevo_codigo(),
            token: nuevo_token(),
            inicio_automatico: true,
            tps_medido: None,
            anti_crappy: false,
            aws_llave: String::new(),
            aws_secreto: String::new(),
            aws_region: region_aws(),
            carpeta_datos: None,
        }
    }
}

pub fn nuevo_codigo() -> String {
    use rand::Rng;
    format!("{:06}", rand::thread_rng().gen_range(0..1_000_000))
}

pub fn nuevo_token() -> String {
    use rand::Rng;
    let mut r = rand::thread_rng();
    (0..40).map(|_| char::from(b"abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789"[r.gen_range(0..56)])).collect()
}

pub fn carpeta() -> PathBuf {
    let base = std::env::var("LOCALAPPDATA").map(PathBuf::from).unwrap_or_else(|_| {
        PathBuf::from(std::env::var("HOME").unwrap_or_else(|_| ".".into())).join(".local/share")
    });
    let d = base.join("KalesaIA");
    let _ = std::fs::create_dir_all(&d);
    d
}

/// Carpeta elegida para los datos grandes (modelos y llama.cpp). Se lee del config.json en
/// cada llamada (sin guardarlo) para que todos los módulos vean el cambio al momento.
pub fn raiz_datos() -> PathBuf {
    std::fs::read_to_string(carpeta().join("config.json"))
        .ok()
        .and_then(|s| serde_json::from_str::<serde_json::Value>(&s).ok())
        .and_then(|v| v["carpeta_datos"].as_str().map(str::trim).filter(|s| !s.is_empty()).map(PathBuf::from))
        .unwrap_or_else(carpeta)
}

pub fn carpeta_modelos() -> PathBuf { let d = raiz_datos().join("modelos"); let _ = std::fs::create_dir_all(&d); d }
pub fn carpeta_llama() -> PathBuf { let d = raiz_datos().join("llama"); let _ = std::fs::create_dir_all(&d); d }

impl Config {
    pub fn cargar() -> Config {
        std::fs::read_to_string(carpeta().join("config.json"))
            .ok()
            .and_then(|s| serde_json::from_str(&s).ok())
            .unwrap_or_else(|| { let c = Config::default(); c.guardar(); c })
    }
    pub fn guardar(&self) {
        if let Ok(s) = serde_json::to_string_pretty(self) {
            let _ = std::fs::write(carpeta().join("config.json"), s);
        }
    }
}

/// Cifra con DPAPI de Windows (atado al usuario actual) y devuelve base64.
pub fn cifrar(texto: &str) -> String {
    use base64::Engine;
    #[cfg(windows)]
    unsafe {
        use windows::Win32::Security::Cryptography::{CryptProtectData, CRYPT_INTEGER_BLOB};
        let mut datos = texto.as_bytes().to_vec();
        let entrada = CRYPT_INTEGER_BLOB { cbData: datos.len() as u32, pbData: datos.as_mut_ptr() };
        let mut salida = CRYPT_INTEGER_BLOB::default();
        if CryptProtectData(&entrada, windows::core::PCWSTR::null(), None, None, None, 0, &mut salida).is_ok() {
            let v = std::slice::from_raw_parts(salida.pbData, salida.cbData as usize).to_vec();
            let _ = windows::Win32::Foundation::LocalFree(windows::Win32::Foundation::HLOCAL(salida.pbData as _));
            return format!("dpapi:{}", base64::engine::general_purpose::STANDARD.encode(v));
        }
    }
    format!("b64:{}", base64::engine::general_purpose::STANDARD.encode(texto))
}

pub fn descifrar(guardado: &str) -> String {
    use base64::Engine;
    let b64 = |s: &str| base64::engine::general_purpose::STANDARD.decode(s).unwrap_or_default();
    if let Some(s) = guardado.strip_prefix("b64:") { return String::from_utf8(b64(s)).unwrap_or_default(); }
    #[cfg(windows)]
    if let Some(s) = guardado.strip_prefix("dpapi:") {
        unsafe {
            use windows::Win32::Security::Cryptography::{CryptUnprotectData, CRYPT_INTEGER_BLOB};
            let mut datos = b64(s);
            let entrada = CRYPT_INTEGER_BLOB { cbData: datos.len() as u32, pbData: datos.as_mut_ptr() };
            let mut salida = CRYPT_INTEGER_BLOB::default();
            if CryptUnprotectData(&entrada, None, None, None, None, 0, &mut salida).is_ok() {
                let v = std::slice::from_raw_parts(salida.pbData, salida.cbData as usize).to_vec();
                let _ = windows::Win32::Foundation::LocalFree(windows::Win32::Foundation::HLOCAL(salida.pbData as _));
                return String::from_utf8(v).unwrap_or_default();
            }
        }
    }
    String::new()
}
