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
        detalle: "Más listo, pero en una GPU de 16 GB queda justo: con los pedidos largos del teléfono puede trabar el controlador de AMD (≈ 12 GB).",
        repo: "unsloth/Qwen3.8-27B-GGUF",
        cuantizaciones: &["UD-Q3_K_XL", "Q3_K_M"],
    },
    Modelo {
        id: "medio",
        nombre: "Medio · Qwen3 14B",
        detalle: "Cabe entero en una GPU de 16 GB con margen: rápido y bueno con herramientas. Si Colomboracle ya lo tiene en esta PC, se comparte sin descargar (≈ 9 GB).",
        repo: "unsloth/Qwen3-14B-GGUF",
        cuantizaciones: &["Q4_K_M"],
    },
    Modelo {
        id: "medio_mas",
        nombre: "Medio+ · Qwen3 14B (más preciso)",
        detalle: "El mismo modelo que Medio con más calidad (Q5_K_M): un poco más preciso con cifras y herramientas. Cabe en una GPU de 16 GB con 16k de contexto (≈ 10,5 GB, se descarga aparte).",
        repo: "unsloth/Qwen3-14B-GGUF",
        cuantizaciones: &["Q5_K_M"],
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
    /// Velocidad actual en bytes por segundo (0 si no se sabe).
    pub bps: u64,
    /// Aviso pasajero, por ejemplo «problema de red, reintento 3».
    pub nota: Option<String>,
    /// Hay una descarga que se puede pausar con [pausar].
    pub pausable: bool,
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
    let mut medida = (std::time::Instant::now(), inicio);
    let resultado = loop {
        match r.read(&mut buf) {
            Ok(0) => break Ok(()),
            Ok(n) => {
                if let Err(e) = f.write_all(&buf[..n]) { break Err(format!("No se pudo escribir en el disco: {e}")); }
                hecho += n as u64; desde_sync += n as u64;
                if desde_sync >= 64 << 20 { let _ = f.sync_data(); desde_sync = 0; }
                let bps = if medida.0.elapsed().as_millis() >= 1000 {
                    let v = ((hecho - medida.1) as f64 / medida.0.elapsed().as_secs_f64()) as u64;
                    medida = (std::time::Instant::now(), hecho);
                    Some(v)
                } else { None };
                poner(p, |g| { g.hecho = hecho; if let Some(v) = bps { g.bps = v; } });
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
    let (url, tamano, sha) = buscar_llama(p)?;
    let url = url.as_str();
    let zip = match sha {
        // GitHub publica el SHA-256 de cada archivo: descarga por pedazos y verificada.
        Some(sha) if tamano > 0 => {
            let a = Archivo { nombre: "llama.zip".into(), url: url.into(), tamano, sha256: sha };
            bajar_verificado(&carpeta_llama(), "paquete", "llama.cpp (Vulkan)", std::slice::from_ref(&a), p, "Motor llama.cpp (Vulkan)")?;
            carpeta_llama().join("paquete").join("llama.zip")
        }
        _ => {
            let zip = carpeta_llama().join("llama.zip");
            bajar(url, &zip, p, "Motor llama.cpp (Vulkan)")?;
            zip
        }
    };
    desempacar_llama(&zip)
}

/// El .zip más reciente de llama.cpp para Windows con Vulkan: (url, tamaño, SHA-256 si GitHub lo publica).
pub fn buscar_llama(p: &Compartido) -> Result<(String, u64, Option<String>), String> {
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
    let url = asset["browser_download_url"].as_str().unwrap_or_default().to_string();
    let sha = asset["digest"].as_str().and_then(|d| d.strip_prefix("sha256:")).map(str::to_lowercase);
    let tamano = asset["size"].as_u64().unwrap_or(0);
    Ok((url, tamano, sha))
}

/// Desempaca el .zip de llama.cpp en la carpeta del motor, lo borra y devuelve llama-server.
pub fn desempacar_llama(zip: &Path) -> Result<PathBuf, String> {
    let f = std::fs::File::open(zip).map_err(|e| e.to_string())?;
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
    let _ = std::fs::remove_file(zip);
    if let Ok(store) = kalesa_descargas::Store::open(carpeta_llama()) { let _ = store.remove("paquete"); }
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
///
/// Si Hugging Face publica el SHA-256 de cada parte (lo normal en los GGUF), usa el
/// descargador por pedazos ([kalesa_descargas]): 4 conexiones, velocidad visible, pausa y
/// verificación al final. Si no, la descarga simple de siempre.
pub fn bajar_modelo(repo: &str, cuants: &[&str], p: &Compartido) -> Result<PathBuf, String> {
    // Llegó completo desde el celular: no hace falta preguntarle nada a internet.
    if let Some(primera) = crate::celular::modelo_completo(repo, cuants) { return Ok(primera); }
    // Colomboracle (la otra app de esta PC) ya tiene el mismo archivo: se comparte.
    if let Some(cfg) = std::env::var_os("APPDATA").map(|a| PathBuf::from(a).join("Colomboracle").join("config").join("config.toml")) {
        if let Some(r) = compartir_de_colomboracle(&cfg, repo, cuants, &carpeta_modelos(), p) { return r; }
    }
    poner(p, |g| g.etiqueta = "Buscando el modelo en Hugging Face…".into());
    let con_firma = archivos_con_firma(repo, cuants)?;
    if con_firma.iter().all(|(_, t, sha)| sha.is_some() && *t > 0) {
        let id = repo.replace('/', "__");
        let archivos: Vec<Archivo> = con_firma
            .iter()
            .map(|(n, t, sha)| Archivo {
                nombre: n.rsplit('/').next().unwrap_or(n).to_string(),
                url: format!("https://huggingface.co/{repo}/resolve/main/{n}"),
                tamano: *t,
                sha256: sha.clone().unwrap_or_default().to_lowercase(),
            })
            .collect();
        bajar_verificado(&carpeta_modelos(), &id, repo, &archivos, p, "Modelo")?;
        return Ok(carpeta_modelos().join(&id).join(&archivos[0].nombre));
    }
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

/// ¿El archivo es de alguna de estas cuantizaciones? (vacío: cualquiera). «…-Q4_K_M.gguf» o «…-Q4_K_M-00001-of-…».
pub fn es_cuant(nombre: &str, cuants: &[&str]) -> bool {
    cuants.is_empty() || cuants.iter().any(|q| nombre.contains(&format!("-{q}.")) || nombre.contains(&format!("-{q}-")))
}

/// ¿El nombre dice que es de OTRA cuantización? (sin marca en el nombre, como un archivo que
/// renombró el celular, no se descarta: se reconoce por su firma).
pub fn otra_cuant(nombre: &str, cuants: &[&str]) -> bool {
    let marcado = nombre.split(['-', '.', '_']).any(|t| t.len() >= 2 && (t.starts_with('Q') || t.starts_with("IQ")) && t[1..].chars().next().is_some_and(|c| c.is_ascii_digit() || c == 'Q'));
    marcado && !es_cuant(nombre, cuants)
}

/// Modelos que Colomboracle descarga y verifica igual: (repo, archivo, tamaño, carpeta en Colomboracle).
const DE_COLOMBORACLE: &[(&str, &str, u64, &str)] = &[
    ("unsloth/Qwen3-14B-GGUF", "Qwen3-14B-Q4_K_M.gguf", 9_001_753_984, "qwen3-14b-q4km"),
];

/// Si Colomboracle tiene el archivo (según su `config.toml`), lo enlaza en la carpeta de la
/// estación: mismo disco, sin ocupar espacio de nuevo y sin quitárselo a Colomboracle (cada
/// app puede borrar el suyo sin afectar a la otra). En otro disco, lo copia.
pub fn compartir_de_colomboracle(config: &Path, repo: &str, cuants: &[&str], modelos: &Path, p: &Compartido) -> Option<Result<PathBuf, String>> {
    let (_, nombre, tamano, carpeta) = DE_COLOMBORACLE.iter().find(|(r, n, ..)| *r == repo && es_cuant(n, cuants))?;
    let texto = std::fs::read_to_string(config).ok()?;
    let dir = texto.lines().find_map(|l| {
        let (k, v) = l.split_once('=')?;
        (k.trim() == "models_dir").then(|| v.trim().trim_matches(['\'', '"']).to_string())
    })?;
    let origen = Path::new(&dir).join(carpeta).join(nombre);
    if std::fs::metadata(&origen).map(|m| m.len()).ok()? != *tamano { return None; }
    let destino = modelos.join(repo.replace('/', "__")).join(nombre);
    if std::fs::metadata(&destino).is_ok_and(|m| m.len() == *tamano) { return Some(Ok(destino)); }
    Some((|| {
        std::fs::create_dir_all(destino.parent().unwrap()).map_err(|e| e.to_string())?;
        let _ = std::fs::remove_file(&destino);
        if std::fs::hard_link(&origen, &destino).is_ok() { return Ok(destino.clone()); }
        poner(p, |g| { g.etiqueta = format!("Copiando {nombre} desde Colomboracle…"); g.hecho = 0; g.total = *tamano; });
        let tmp = destino.with_extension("copiando");
        std::fs::copy(&origen, &tmp).map_err(|e| format!("No se pudo copiar el modelo de Colomboracle: {e}"))?;
        if std::fs::metadata(&tmp).map(|m| m.len()).unwrap_or(0) != *tamano {
            let _ = std::fs::remove_file(&tmp);
            return Err("La copia del modelo de Colomboracle quedó incompleta (¿falta espacio?).".into());
        }
        std::fs::rename(&tmp, &destino).map_err(|e| e.to_string())?;
        Ok(destino.clone())
    })())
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

// ---------------------------------------------------------------------------------------
// Descargador por pedazos (el de Colomboracle): 4 conexiones, reanuda tras cortes, detecta
// conexiones colgadas, reintenta sin rendirse, verifica el SHA-256 y se puede pausar.

pub struct Archivo {
    pub nombre: String,
    pub url: String,
    pub tamano: u64,
    pub sha256: String,
}

/// La descarga en curso, para el botón «Pausar».
static EN_CURSO: Mutex<Option<tokio_util::sync::CancellationToken>> = Mutex::new(None);

/// Pausa la descarga en curso; lo ya bajado queda guardado y se continúa al reanudar.
pub fn pausar() {
    if let Some(t) = EN_CURSO.lock().unwrap().as_ref() { t.cancel(); }
}

pub const EN_PAUSA: &str = "Descarga en pausa. Pulsa «Reanudar» y continúa donde quedó.";

fn en_espanol(e: kalesa_descargas::Error) -> String {
    use kalesa_descargas::Error as E;
    match e {
        E::Cancelled => EN_PAUSA.into(),
        E::NoSpace { dir, need, free } => format!("No hay espacio en {dir}: faltan {} y hay {} libres.", crate::hw::gb(need), crate::hw::gb(free)),
        E::Busy(_) => "Esa descarga ya está en curso en otra ventana de la estación.".into(),
        E::Checksum { file, .. } => format!("{file} llegó dañado (no coincide el SHA-256). Pulsa «Reintentar»: se vuelve a bajar solo lo necesario."),
        E::Fatal { file, reason } => format!("No se puede descargar {file}: {reason}"),
        otro => otro.to_string(),
    }
}

/// Descarga (o termina de descargar) los archivos de `id` dentro de `raiz`, verificados.
/// Los archivos que ya estaban completos (bajados con la versión anterior) se adoptan
/// sin volver a bajarlos; un `.part` de la versión anterior se termina con la descarga simple.
pub fn bajar_verificado(raiz: &Path, id: &str, nombre: &str, archivos: &[Archivo], p: &Compartido, etiqueta: &str) -> Result<(), String> {
    use kalesa_descargas::download::{Downloader, Event};
    use kalesa_descargas::{DownloadSettings, FileSpec, ModelSpec, Store};

    let store = Store::open(raiz).map_err(en_espanol)?;
    let completo = |a: &Archivo| std::fs::metadata(store.final_path(id, &a.nombre)).map(|m| m.len() == a.tamano).unwrap_or(false);

    // Un .part de la versión anterior (descarga simple): se termina igual que antes.
    for (i, a) in archivos.iter().enumerate() {
        let final_ = store.final_path(id, &a.nombre);
        if !completo(a) && final_.with_extension("part").exists() {
            bajar(&a.url, &final_, p, &format!("{etiqueta} · parte {} de {}", i + 1, archivos.len()))?;
        }
    }
    let faltan: Vec<&Archivo> = archivos.iter().filter(|a| !completo(a)).collect();
    let registro = |store: &Store| registrar(store, id, nombre, archivos, "download");
    if faltan.is_empty() {
        registro(&store).map_err(en_espanol)?;
        return Ok(());
    }

    let spec = ModelSpec {
        id: id.into(),
        name: nombre.into(),
        role: String::new(),
        license: String::new(),
        files: faltan.iter().map(|a| FileSpec { name: a.nombre.clone(), url: a.url.clone(), mirrors: vec![], size: a.tamano, sha256: a.sha256.clone() }).collect(),
    };
    // Lo que ya está completo cuenta como hecho en la barra.
    let total: u64 = archivos.iter().map(|a| a.tamano).sum();
    let ya: u64 = archivos.iter().filter(|a| completo(a)).map(|a| a.tamano).sum();
    let antes: std::collections::HashMap<String, (usize, u64)> = {
        let mut acum = ya;
        faltan.iter().enumerate().map(|(i, a)| { let r = (a.nombre.clone(), (i, acum)); acum += a.tamano; r }).collect()
    };
    let n = faltan.len();

    let rt = tokio::runtime::Builder::new_multi_thread().worker_threads(2).enable_all().build().map_err(|e| e.to_string())?;
    let (tx, mut rx) = tokio::sync::mpsc::unbounded_channel::<Event>();
    let d = Downloader::new(store.clone(), DownloadSettings::default()).map_err(en_espanol)?.with_events(tx);
    *EN_CURSO.lock().unwrap() = Some(d.cancel_token());
    poner(p, |g| { g.pausable = true; g.hecho = ya; g.total = total; g.bps = 0; g.nota = None; g.etiqueta = format!("{etiqueta} · conectando…"); });

    let p2 = p.clone();
    let etq = etiqueta.to_string();
    let resultado = rt.block_on(async move {
        let eventos = tokio::spawn(async move {
            while let Some(e) = rx.recv().await {
                match e {
                    Event::FileStarted { file, resumed_from, .. } => {
                        let (i, base) = antes.get(&file).copied().unwrap_or((0, 0));
                        let parte = if n > 1 { format!(" · parte {} de {n}", i + 1) } else { String::new() };
                        let cont = if resumed_from > 0 { format!(" · continúa desde {}", crate::hw::gb(resumed_from)) } else { String::new() };
                        poner(&p2, |g| { g.etiqueta = format!("{etq}{parte}{cont}"); g.hecho = base + resumed_from; g.total = total; });
                    }
                    Event::Progress { file, done, bytes_per_sec, .. } => {
                        let base = antes.get(&file).map(|x| x.1).unwrap_or(0);
                        poner(&p2, |g| { g.hecho = base + done; g.bps = bytes_per_sec; g.nota = None; });
                    }
                    Event::Retrying { failures_in_row, wait, reason, .. } => {
                        poner(&p2, |g| g.nota = Some(format!("Problema de red (reintento {failures_in_row}, en {} s): {reason}. Lo bajado no se pierde.", wait.as_secs().max(1))));
                    }
                    Event::Restarting { reason, .. } => {
                        poner(&p2, |g| g.nota = Some(format!("Se vuelve a pedir un pedazo: {reason}")));
                    }
                    Event::Verifying { file, done, total: t, .. } => {
                        poner(&p2, |g| { g.etiqueta = format!("Verificando {file} (SHA-256)…"); g.hecho = done; g.total = t; g.bps = 0; g.nota = None; });
                    }
                    Event::FileDone { .. } | Event::ModelDone { .. } => {}
                }
            }
        });
        let r = d.download_model(&spec).await;
        drop(d); // cierra el canal de eventos
        let _ = eventos.await;
        r
    });
    *EN_CURSO.lock().unwrap() = None;
    poner(p, |g| { g.pausable = false; g.bps = 0; g.nota = None; });
    resultado.map_err(en_espanol)?;
    // download_model registró solo lo que faltaba: se registra el modelo completo.
    registro(&store).map_err(en_espanol)?;
    Ok(())
}

/// Anota el modelo completo en el registro de la carpeta (con el SHA-256 de cada archivo).
pub fn registrar(store: &kalesa_descargas::Store, id: &str, nombre: &str, archivos: &[Archivo], origen: &str) -> Result<(), kalesa_descargas::Error> {
    use kalesa_descargas::store::{InstalledFile, InstalledModel};
    store.register(InstalledModel {
        id: id.into(),
        name: nombre.into(),
        role: String::new(),
        license: String::new(),
        files: archivos.iter().map(|a| InstalledFile { name: a.nombre.clone(), size: a.tamano, sha256: a.sha256.clone() }).collect(),
        source: origen.into(),
        installed_at: kalesa_descargas::store::now_rfc3339(),
    })
}
