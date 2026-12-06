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
        id: "equilibrado",
        nombre: "Equilibrado · Qwen 3.8 27B",
        detalle: "El punto medio: bastante más listo que el Ligero y cabe entero en una GPU de 16 GB, sin ocupar la RAM (≈ 12 GB).",
        repo: "unsloth/Qwen3.8-27B-GGUF",
        cuantizaciones: &["UD-Q3_K_XL", "Q3_K_M"],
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
    /// Detalle paso a paso (modo «Ultimate anti crappy internet»), con hora.
    pub lineas: Vec<String>,
    /// Instancia de AWS en uso, si la hay.
    pub nube: Option<String>,
}

/// Agrega una línea al detalle (y al archivo anti-crappy.log para revisar después).
pub fn contar(p: &Compartido, linea: impl Into<String>) {
    let l = format!("{} {}", crate::hw::hora_local(), linea.into());
    if let Ok(mut f) = std::fs::OpenOptions::new().create(true).append(true).open(crate::config::carpeta().join("anti-crappy.log")) {
        let _ = writeln!(f, "{l}");
    }
    poner(p, |g| { g.lineas.push(l); if g.lineas.len() > 300 { g.lineas.drain(..100); } });
}

pub type Compartido = Arc<Mutex<Progreso>>;

/// Modo resiliente: si se cae el internet, espera y vuelve a intentar sin perder lo descargado.
pub fn con_reintentos<T>(p: &Compartido, que: &str, mut f: impl FnMut() -> Result<T, String>) -> Result<T, String> {
    let esperas = [5u64, 10, 20, 30, 60, 60, 120, 120, 300, 300];
    let mut ultimo = String::new();
    for (i, s) in std::iter::once(0).chain(esperas).enumerate() {
        if s > 0 {
            for falta in (1..=s).rev() {
                poner(p, |g| g.etiqueta = format!("{que}: sin conexión, reintento {i} de {} en {falta} s (no se pierde lo ya descargado)", esperas.len()));
                std::thread::sleep(std::time::Duration::from_secs(1));
            }
        }
        match f() { Ok(v) => return Ok(v), Err(e) => ultimo = e }
    }
    Err(format!("No hay internet para {que}. Revisa la conexión y pulsa Reintentar: continúa donde quedó. ({ultimo})"))
}

/// Descarga con reanudación y reintentos automáticos si se cae la conexión.
pub fn bajar(url: &str, destino: &Path, p: &Compartido, etiqueta: &str) -> Result<(), String> {
    con_reintentos(p, etiqueta, || bajar_una_vez(url, destino, p, etiqueta))
}

fn agente() -> ureq::Agent {
    ureq::AgentBuilder::new()
        .user_agent("KalesaEstacion/1.0")
        .timeout_connect(std::time::Duration::from_secs(20))
        .timeout_read(std::time::Duration::from_secs(60))
        .build()
}

pub fn poner(p: &Compartido, f: impl FnOnce(&mut Progreso)) { if let Ok(mut g) = p.lock() { f(&mut g) } }

/// Pide `url` con el encabezado Range siguiendo las redirecciones a mano, para que el Range llegue
/// hasta el servidor final (Hugging Face y GitHub redirigen a su CDN). Devuelve la respuesta final.
fn pedir(url: &str, desde: u64) -> Result<ureq::Response, String> {
    let agente = ureq::AgentBuilder::new()
        .user_agent("KalesaEstacion/1.0")
        .timeout_connect(std::time::Duration::from_secs(20))
        .timeout_read(std::time::Duration::from_secs(60))
        .redirects(0)
        .build();
    let mut actual = url.to_string();
    for _ in 0..10 {
        let mut req = agente.get(&actual);
        if desde > 0 { req = req.set("Range", &format!("bytes={desde}-")); }
        let resp = match req.call() {
            Ok(r) => r,
            Err(ureq::Error::Status(_, r)) => r,
            Err(e) => return Err(format!("Sin conexión: {e}")),
        };
        if (300..400).contains(&resp.status()) {
            let loc = resp.header("Location").ok_or("Redirección sin destino")?.to_string();
            actual = if loc.starts_with("http") { loc } else {
                let base = url::Url::parse(&actual).map_err(|e| e.to_string())?;
                base.join(&loc).map_err(|e| e.to_string())?.to_string()
            };
            continue;
        }
        return Ok(resp);
    }
    Err("Demasiadas redirecciones".into())
}

/// "bytes 100-199/1000" → (100, 1000)
fn content_range(v: &str) -> Option<(u64, u64)> {
    let (rango, total) = v.trim().strip_prefix("bytes ")?.split_once('/')?;
    Some((rango.split('-').next()?.parse().ok()?, total.parse().ok()?))
}

/// Un intento de descarga. Lo bajado se guarda en "archivo.part" y nunca se borra por un corte:
/// el siguiente intento (o la próxima vez que abras la estación) pide solo lo que falta.
/// El archivo solo se da por terminado cuando llegó completo.
fn bajar_una_vez(url: &str, destino: &Path, p: &Compartido, etiqueta: &str) -> Result<(), String> {
    if destino.exists() { return Ok(()); }
    let parcial = destino.with_extension("part");
    let ya = std::fs::metadata(&parcial).map(|m| m.len()).unwrap_or(0);
    let resp = pedir(url, ya)?;
    let estado = resp.status();
    // Ya estaba todo: el servidor dice que no hay nada más desde "ya".
    if estado == 416 && ya > 0 {
        let total = resp.header("Content-Range").and_then(|v| v.rsplit('/').next()?.parse::<u64>().ok());
        if total == Some(ya) { return std::fs::rename(&parcial, destino).map_err(|e| e.to_string()); }
        return Err("El servidor no aceptó continuar la descarga".into());
    }
    if !(200..300).contains(&estado) { return Err(format!("El servidor respondió {estado}")); }
    let (inicio, total) = if estado == 206 {
        match resp.header("Content-Range").and_then(content_range) {
            Some((desde, total)) if desde == ya => (ya, total),
            _ => return Err("El servidor devolvió un pedazo distinto al pedido; reintento".into()),
        }
    } else {
        // 200: el servidor no permite continuar; solo entonces se empieza de nuevo.
        let t: u64 = resp.header("Content-Length").and_then(|v| v.parse().ok()).unwrap_or(0);
        (0, t)
    };
    poner(p, |g| {
        g.etiqueta = if inicio > 0 { format!("{etiqueta} · continuando desde {}", crate::hw::gb(inicio)) } else { etiqueta.into() };
        g.hecho = inicio; g.total = total;
    });
    let mut f = std::fs::OpenOptions::new().create(true).write(true).append(inicio > 0).truncate(inicio == 0)
        .open(&parcial).map_err(|e| e.to_string())?;
    let mut r = resp.into_reader();
    let mut buf = vec![0u8; 1 << 20];
    let mut hecho = inicio;
    let mut desde_sync = 0u64;
    let resultado = loop {
        match r.read(&mut buf) {
            Ok(0) => break Ok(()),
            Ok(n) => {
                if let Err(e) = f.write_all(&buf[..n]) { break Err(format!("No se pudo escribir en el disco: {e}")); }
                hecho += n as u64; desde_sync += n as u64;
                if desde_sync >= 64 << 20 { let _ = f.sync_data(); desde_sync = 0; }
                poner(p, |g| g.hecho = hecho);
            }
            Err(e) => break Err(format!("Se cortó la descarga en {} (se continúa desde ahí): {e}", crate::hw::gb(hecho))),
        }
    };
    let _ = f.sync_all();
    drop(f);
    resultado?;
    if total > 0 && hecho < total {
        return Err(format!("La conexión se cerró en {} de {}; se continúa desde ahí", crate::hw::gb(hecho), crate::hw::gb(total)));
    }
    std::fs::rename(&parcial, destino).map_err(|e| e.to_string())
}

/// Busca la versión más reciente de llama.cpp para Windows con Vulkan (funciona en Radeon sin ROCm).
/// llama.cpp publica sus compilaciones como "pre-release", así que se revisan las últimas y no solo "latest".
pub fn instalar_llama(p: &Compartido) -> Result<PathBuf, String> {
    if let Some(exe) = buscar_server(&carpeta_llama()) { return Ok(exe); }
    poner(p, |g| g.etiqueta = "Buscando llama.cpp…".into());
    let rels: serde_json::Value = con_reintentos(p, "Buscando llama.cpp", || {
        agente().get("https://api.github.com/repos/ggml-org/llama.cpp/releases?per_page=20")
            .set("Accept", "application/vnd.github+json").call()
            .map_err(|e| e.to_string())?.into_json::<serde_json::Value>().map_err(|e| e.to_string())
    })?;
    let asset = rels.as_array().into_iter().flatten()
        .flat_map(|r| r["assets"].as_array().cloned().unwrap_or_default())
        .find(|x| {
            let n = x["name"].as_str().unwrap_or("");
            n.starts_with("llama-") && n.contains("win-vulkan-x64") && n.ends_with(".zip")
        })
        .ok_or("No encontré la versión Vulkan de llama.cpp para Windows en las últimas publicaciones")?;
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
    Ok(archivos_con_firma(repo, cuants)?.into_iter().map(|(n, t, _)| (n, t)).collect())
}

/// Como [archivos_del_modelo], con el SHA-256 que publica Hugging Face (para verificar al final).
pub fn archivos_con_firma(repo: &str, cuants: &[&str]) -> Result<Vec<(String, u64, Option<String>)>, String> {
    let info: serde_json::Value = con_reintentos(&Default::default(), "Consultando Hugging Face", || {
        agente().get(&format!("https://huggingface.co/api/models/{repo}?blobs=true"))
            .call().map_err(|e| e.to_string())?.into_json::<serde_json::Value>().map_err(|e| e.to_string())
    })?;
    let sib: Vec<(String, u64, Option<String>)> = info["siblings"].as_array().ok_or("Repositorio no encontrado")?
        .iter().filter_map(|s| {
            let n = s["rfilename"].as_str()?.to_string();
            let t = s["size"].as_u64().or_else(|| s["lfs"]["size"].as_u64()).unwrap_or(0);
            let sha = s["lfs"]["sha256"].as_str().map(str::to_string);
            (n.ends_with(".gguf") && !n.to_lowercase().contains("mmproj")).then_some((n, t, sha))
        }).collect();
    for q in cuants {
        let qq = format!("{q}.gguf"); let qp = format!("{q}-0000");
        let mut v: Vec<_> = sib.iter().filter(|(n, _, _)| {
            let base = n.rsplit('/').next().unwrap_or(n);
            base.ends_with(&qq) || base.contains(&qp) || (n.contains(&format!("{q}/")) && base.contains(q))
        }).cloned().collect();
        if !v.is_empty() { v.sort(); return Ok(v); }
    }
    Err(format!("No hay archivo {} en {repo}", cuants.join(" / ")))
}

pub fn carpeta_del_repo(repo: &str) -> PathBuf { carpeta_modelos().join(repo.replace('/', "__")) }

/// Descarga todas las partes y devuelve la ruta de la primera (la que se le pasa a llama-server).
pub fn bajar_modelo(repo: &str, cuants: &[&str], p: &Compartido) -> Result<PathBuf, String> {
    poner(p, |g| g.etiqueta = "Buscando el modelo en Hugging Face…".into());
    let archivos = archivos_del_modelo(repo, cuants)?;
    let dir = carpeta_del_repo(repo);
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

/// Todas las partes de un modelo a partir de la primera (un solo archivo o «-00001-of-0000N»).
pub fn partes_modelo(primera: &Path) -> Vec<PathBuf> {
    let base = primera.file_name().and_then(|n| n.to_str()).unwrap_or("");
    match base.find("-00001-of-") {
        Some(i) => {
            let prefijo = &base[..i];
            let mut v: Vec<PathBuf> = std::fs::read_dir(primera.parent().unwrap_or(Path::new("."))).map(|rd| rd.flatten()
                .map(|e| e.path())
                .filter(|p| p.file_name().map(|n| n.to_string_lossy().starts_with(prefijo) && n.to_string_lossy().ends_with(".gguf")).unwrap_or(false))
                .collect()).unwrap_or_default();
            v.sort();
            v
        }
        None => vec![primera.to_path_buf()],
    }
}

/// Tamaño total de un modelo en disco (todas sus partes).
pub fn tamano_modelo(primera: &Path) -> u64 {
    partes_modelo(primera).iter().filter_map(|p| std::fs::metadata(p).ok()).map(|m| m.len()).sum()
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
