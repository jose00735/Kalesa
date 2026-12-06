//! Descarga de llama.cpp (Vulkan para Windows) y de los modelos GGUF de Hugging Face.
use crate::config::{carpeta_llama, carpeta_modelos};
use std::io::{Read, Write};
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};

pub struct Modelo {
    pub id: &'static str,
    pub nombre: &'static str,
    pub detalle: &'static str,
    pub repo: &'static str,
    pub cuantizaciones: &'static [&'static str],
}

pub const CATALOGO: &[Modelo] = &[
    Modelo {
        id: "maximo",
        nombre: "Máximo · Qwen 3.6 35B-A3B",
        detalle: "Recomendado. El mejor en español y en usar herramientas. Usa la GPU y parte de la RAM (≈ 20 GB de descarga).",
        repo: "unsloth/Qwen3.6-35B-A3B-GGUF",
        cuantizaciones: &["UD-Q4_K_M", "Q4_K_M", "UD-Q4_K_XL"],
    },
    Modelo {
        id: "ligero",
        nombre: "Ligero · Qwen 3.5 9B",
        detalle: "Cabe entero en la GPU y deja la PC libre. Bueno para avisos y textos cortos (≈ 6 GB).",
        repo: "unsloth/Qwen3.5-9B-GGUF",
        cuantizaciones: &["UD-Q4_K_XL", "Q4_K_M"],
    },
];

#[derive(Clone, Default)]
pub struct Progreso {
    pub etiqueta: String,
    pub hecho: u64,
    pub total: u64,
}

pub type Compartido = Arc<Mutex<Progreso>>;

fn agente() -> ureq::Agent {
    ureq::AgentBuilder::new()
        .user_agent("KalesaEstacion/1.0")
        .timeout_connect(std::time::Duration::from_secs(20))
        .build()
}

fn poner(p: &Compartido, f: impl FnOnce(&mut Progreso)) { if let Ok(mut g) = p.lock() { f(&mut g) } }

/// Descarga con reanudación: si existe "archivo.part" continúa donde quedó.
pub fn bajar(url: &str, destino: &Path, p: &Compartido, etiqueta: &str) -> Result<(), String> {
    if destino.exists() { return Ok(()); }
    let parcial = destino.with_extension("part");
    let ya = std::fs::metadata(&parcial).map(|m| m.len()).unwrap_or(0);
    let mut req = agente().get(url);
    if ya > 0 { req = req.set("Range", &format!("bytes={ya}-")); }
    let resp = req.call().map_err(|e| format!("No se pudo descargar: {e}"))?;
    let reanuda = resp.status() == 206;
    let resto: u64 = resp.header("Content-Length").and_then(|v| v.parse().ok()).unwrap_or(0);
    let inicio = if reanuda { ya } else { 0 };
    poner(p, |g| { g.etiqueta = etiqueta.into(); g.hecho = inicio; g.total = inicio + resto; });
    let mut f = std::fs::OpenOptions::new().create(true).write(true).append(reanuda).truncate(!reanuda)
        .open(&parcial).map_err(|e| e.to_string())?;
    let mut r = resp.into_reader();
    let mut buf = vec![0u8; 1 << 20];
    let mut hecho = inicio;
    loop {
        let n = r.read(&mut buf).map_err(|e| format!("Se cortó la descarga (puedes reintentar): {e}"))?;
        if n == 0 { break; }
        f.write_all(&buf[..n]).map_err(|e| e.to_string())?;
        hecho += n as u64;
        poner(p, |g| g.hecho = hecho);
    }
    drop(f);
    std::fs::rename(&parcial, destino).map_err(|e| e.to_string())
}

/// Busca la última versión de llama.cpp para Windows con Vulkan (funciona en Radeon sin ROCm).
pub fn instalar_llama(p: &Compartido) -> Result<PathBuf, String> {
    if let Some(exe) = buscar_server(&carpeta_llama()) { return Ok(exe); }
    poner(p, |g| g.etiqueta = "Buscando llama.cpp…".into());
    let rel: serde_json::Value = agente().get("https://api.github.com/repos/ggml-org/llama.cpp/releases/latest")
        .call().map_err(|e| format!("GitHub no respondió: {e}"))?
        .into_json().map_err(|e| e.to_string())?;
    let asset = rel["assets"].as_array().and_then(|a| a.iter().find(|x| {
        let n = x["name"].as_str().unwrap_or("");
        n.contains("win-vulkan-x64") && n.ends_with(".zip")
    })).ok_or("No encontré la versión Vulkan de llama.cpp para Windows")?;
    let url = asset["browser_download_url"].as_str().unwrap_or_default();
    let zip = carpeta_llama().join("llama.zip");
    bajar(url, &zip, p, "Motor llama.cpp (Vulkan)")?;
    let f = std::fs::File::open(&zip).map_err(|e| e.to_string())?;
    let mut z = zip::ZipArchive::new(f).map_err(|e| e.to_string())?;
    for i in 0..z.len() {
        let mut e = z.by_index(i).map_err(|e| e.to_string())?;
        let Some(rel) = e.enclosed_name() else { continue };
        let out = carpeta_llama().join(rel);
        if e.is_dir() { let _ = std::fs::create_dir_all(&out); continue; }
        if let Some(d) = out.parent() { let _ = std::fs::create_dir_all(d); }
        let mut o = std::fs::File::create(&out).map_err(|e| e.to_string())?;
        std::io::copy(&mut e, &mut o).map_err(|e| e.to_string())?;
    }
    let _ = std::fs::remove_file(&zip);
    buscar_server(&carpeta_llama()).ok_or_else(|| "El paquete de llama.cpp no trae llama-server".into())
}

pub fn buscar_server(d: &Path) -> Option<PathBuf> {
    let nombre = if cfg!(windows) { "llama-server.exe" } else { "llama-server" };
    let rd = std::fs::read_dir(d).ok()?;
    for e in rd.flatten() {
        let p = e.path();
        if p.is_dir() { if let Some(x) = buscar_server(&p) { return Some(x); } }
        else if p.file_name().and_then(|n| n.to_str()) == Some(nombre) { return Some(p); }
    }
    None
}

/// Elige el archivo .gguf (o sus partes) según las cuantizaciones preferidas.
pub fn archivos_del_modelo(repo: &str, cuants: &[&str]) -> Result<Vec<(String, u64)>, String> {
    let info: serde_json::Value = agente().get(&format!("https://huggingface.co/api/models/{repo}?blobs=true"))
        .call().map_err(|e| format!("Hugging Face no respondió: {e}"))?
        .into_json().map_err(|e| e.to_string())?;
    let sib: Vec<(String, u64)> = info["siblings"].as_array().ok_or("Repositorio no encontrado")?
        .iter().filter_map(|s| {
            let n = s["rfilename"].as_str()?.to_string();
            let t = s["size"].as_u64().or_else(|| s["lfs"]["size"].as_u64()).unwrap_or(0);
            (n.ends_with(".gguf") && !n.to_lowercase().contains("mmproj")).then_some((n, t))
        }).collect();
    for q in cuants {
        let qq = format!("{q}.gguf"); let qp = format!("{q}-0000");
        let mut v: Vec<_> = sib.iter().filter(|(n, _)| {
            let base = n.rsplit('/').next().unwrap_or(n);
            base.ends_with(&qq) || base.contains(&qp) || (n.contains(&format!("{q}/")) && base.contains(q))
        }).cloned().collect();
        if !v.is_empty() { v.sort(); return Ok(v); }
    }
    Err(format!("No hay archivo {} en {repo}", cuants.join(" / ")))
}

/// Descarga todas las partes y devuelve la ruta de la primera (la que se le pasa a llama-server).
pub fn bajar_modelo(repo: &str, cuants: &[&str], p: &Compartido) -> Result<PathBuf, String> {
    poner(p, |g| g.etiqueta = "Buscando el modelo en Hugging Face…".into());
    let archivos = archivos_del_modelo(repo, cuants)?;
    let dir = carpeta_modelos().join(repo.replace('/', "__"));
    std::fs::create_dir_all(&dir).map_err(|e| e.to_string())?;
    let total = archivos.len();
    let mut primera = None;
    for (i, (nombre, _)) in archivos.iter().enumerate() {
        let base = nombre.rsplit('/').next().unwrap_or(nombre);
        let destino = dir.join(base);
        let url = format!("https://huggingface.co/{repo}/resolve/main/{nombre}");
        bajar(&url, &destino, p, &format!("Modelo · parte {} de {}", i + 1, total))?;
        if primera.is_none() { primera = Some(destino); }
    }
    primera.ok_or_else(|| "Sin archivos".into())
}

/// Tamaño total de un modelo en disco (todas sus partes).
pub fn tamano_modelo(primera: &Path) -> u64 {
    let base = primera.file_name().and_then(|n| n.to_str()).unwrap_or("");
    match base.find("-00001-of-") {
        Some(i) => {
            let prefijo = &base[..i];
            std::fs::read_dir(primera.parent().unwrap_or(Path::new("."))).map(|rd| rd.flatten()
                .filter(|e| e.file_name().to_string_lossy().starts_with(prefijo))
                .filter_map(|e| e.metadata().ok()).map(|m| m.len()).sum()).unwrap_or(0)
        }
        None => std::fs::metadata(primera).map(|m| m.len()).unwrap_or(0),
    }
}

/// Lee de la cabecera GGUF la arquitectura, el número de capas y si es MoE.
pub fn leer_gguf(ruta: &Path) -> Option<(String, u32, bool)> {
    let mut r = std::io::BufReader::new(std::fs::File::open(ruta).ok()?);
    fn u32_(r: &mut impl Read) -> Option<u32> { let mut b = [0; 4]; r.read_exact(&mut b).ok()?; Some(u32::from_le_bytes(b)) }
    fn u64_(r: &mut impl Read) -> Option<u64> { let mut b = [0; 8]; r.read_exact(&mut b).ok()?; Some(u64::from_le_bytes(b)) }
    fn cadena(r: &mut impl Read) -> Option<String> {
        let n = u64_(r)? as usize; if n > 1 << 24 { return None; }
        let mut b = vec![0; n]; r.read_exact(&mut b).ok()?; Some(String::from_utf8_lossy(&b).into())
    }
    fn saltar(r: &mut impl Read, t: u32) -> Option<u64> {
        let tam = |t| match t { 0 | 1 | 7 => 1, 2 | 3 => 2, 4 | 5 | 6 => 4, 10 | 11 | 12 => 8, _ => 0 };
        match t {
            8 => { cadena(r)?; Some(0) }
            9 => { let ti = u32_(r)?; let n = u64_(r)?; for _ in 0..n { saltar(r, ti)?; } Some(0) }
            _ => { let n = tam(t); let mut b = vec![0u8; n]; r.read_exact(&mut b).ok()?;
                   Some(match n { 4 => u32::from_le_bytes(b[..4].try_into().ok()?) as u64, 8 => u64::from_le_bytes(b[..8].try_into().ok()?), 2 => u16::from_le_bytes(b[..2].try_into().ok()?) as u64, _ => b[0] as u64 }) }
        }
    }
    if u32_(&mut r)? != 0x4655_4747 { return None; } // "GGUF"
    let _version = u32_(&mut r)?; let _tensores = u64_(&mut r)?; let n = u64_(&mut r)?;
    let (mut arq, mut capas, mut moe) = (String::new(), 0u32, false);
    for _ in 0..n {
        let k = cadena(&mut r)?; let t = u32_(&mut r)?;
        if k == "general.architecture" && t == 8 { arq = cadena(&mut r)?; continue; }
        let v = saltar(&mut r, t)?;
        if k.ends_with(".block_count") { capas = v as u32; }
        if k.ends_with(".expert_count") && v > 0 { moe = true; }
        if !arq.is_empty() && capas > 0 && k.starts_with("tokenizer") { break; }
    }
    Some((arq, capas, moe))
}
