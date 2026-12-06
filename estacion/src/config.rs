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
}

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

pub fn carpeta_modelos() -> PathBuf { let d = carpeta().join("modelos"); let _ = std::fs::create_dir_all(&d); d }
pub fn carpeta_llama() -> PathBuf { let d = carpeta().join("llama"); let _ = std::fs::create_dir_all(&d); d }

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
