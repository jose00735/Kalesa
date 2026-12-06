//! Llevar el modelo a otra PC: un .zip con el modelo GGUF, el motor llama.cpp y una ficha que dice qué es.
//! Va sin comprimir (los GGUF ya vienen cuantizados y no se achican) y en formato ZIP64 porque pesa muchos GB.
use crate::config::{carpeta_llama, carpeta_modelos, Config};
use crate::descargas::{buscar_server, partes_modelo, poner, Compartido, CATALOGO};
use serde::{Deserialize, Serialize};
use std::io::{Read, Write};
use std::path::{Path, PathBuf};

pub const FICHA: &str = "kalesa-modelo.json";

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq)]
pub struct Ficha {
    pub formato: u32,
    pub modelo: String,       // id del catálogo o "personalizado"
    pub nombre: String,
    pub repo: String,
    pub cuantizacion: String,
    pub primera: String,      // archivo que se le pasa a llama-server
    pub incluye_motor: bool,
}

/// Datos del modelo actual para el paquete.
pub fn ficha_de(cfg: &Config, primera: &Path, incluye_motor: bool) -> Ficha {
    let cat = CATALOGO.iter().find(|m| m.id == cfg.modelo);
    let archivo = primera.file_name().map(|n| n.to_string_lossy().to_string()).unwrap_or_default();
    Ficha {
        formato: 1,
        modelo: cfg.modelo.clone(),
        nombre: cat.map(|m| m.nombre.to_string()).unwrap_or_else(|| cfg.repo_personalizado.clone()),
        repo: cat.map(|m| m.repo.to_string()).unwrap_or_else(|| cfg.repo_personalizado.clone()),
        cuantizacion: if cat.is_some() { String::new() } else { cfg.cuant_personalizada.clone() },
        primera: archivo,
        incluye_motor,
    }
}

/// Carpeta donde se deja el paquete: el Escritorio (o Documentos) del usuario.
pub fn carpeta_destino() -> PathBuf {
    let casa = std::env::var("USERPROFILE").or_else(|_| std::env::var("HOME")).map(PathBuf::from).unwrap_or_else(|_| PathBuf::from("."));
    for d in ["Desktop", "Escritorio", "OneDrive/Desktop", "OneDrive/Escritorio", "Documents", "Documentos"] {
        let p = casa.join(d);
        if p.is_dir() { return p; }
    }
    casa
}

fn nombre_paquete(cfg: &Config) -> String {
    let id: String = cfg.modelo.chars().filter(|c| c.is_ascii_alphanumeric() || *c == '-').collect();
    format!("Kalesa-modelo-{}.zip", if id.is_empty() { "personalizado" } else { &id })
}

/// Copia con progreso en bloques de 8 MB.
fn copiar(de: &mut impl Read, a: &mut impl Write, p: &Compartido) -> Result<(), String> {
    let mut buf = vec![0u8; 8 << 20];
    loop {
        let n = de.read(&mut buf).map_err(|e| e.to_string())?;
        if n == 0 { return Ok(()); }
        a.write_all(&buf[..n]).map_err(|e| {
            if e.raw_os_error() == Some(112) || e.kind() == std::io::ErrorKind::StorageFull { "No queda espacio en el disco".to_string() } else { e.to_string() }
        })?;
        poner(p, |g| g.hecho += n as u64);
    }
}

/// Archivos del motor llama.cpp (relativos a su carpeta), para que la otra PC no tenga que descargarlo.
fn archivos_motor() -> Vec<(PathBuf, String)> {
    fn recorrer(base: &Path, d: &Path, v: &mut Vec<(PathBuf, String)>) {
        for e in std::fs::read_dir(d).into_iter().flatten().flatten() {
            let p = e.path();
            if p.is_dir() { recorrer(base, &p, v) }
            else if let Ok(rel) = p.strip_prefix(base) {
                let r = rel.to_string_lossy().replace('\\', "/");
                if !r.ends_with(".zip") { v.push((p.clone(), r)); }
            }
        }
    }
    let mut v = Vec::new();
    let base = carpeta_llama();
    if buscar_server(&base).is_some() { recorrer(&base, &base, &mut v); }
    v
}

/// Arma el paquete con el modelo en uso. Devuelve la ruta del .zip.
pub fn exportar(cfg: &Config, destino: &Path, p: &Compartido) -> Result<PathBuf, String> {
    let primera = cfg.archivo_modelo.as_ref().map(PathBuf::from).filter(|x| x.exists())
        .ok_or("Todavía no hay un modelo descargado en esta PC")?;
    let partes = partes_modelo(&primera);
    let motor = archivos_motor();
    let total: u64 = partes.iter().chain(motor.iter().map(|(p, _)| p)).filter_map(|x| std::fs::metadata(x).ok()).map(|m| m.len()).sum();
    poner(p, |g| { g.etiqueta = "Armando el paquete del modelo…".into(); g.hecho = 0; g.total = total; });

    let zip_final = destino.join(nombre_paquete(cfg));
    let temporal = zip_final.with_extension("zip.parcial");
    let r = (|| -> Result<(), String> {
        let f = std::fs::File::create(&temporal).map_err(|e| format!("No se pudo crear {}: {e}", temporal.display()))?;
        let mut z = zip::ZipWriter::new(std::io::BufWriter::with_capacity(1 << 20, f));
        let op = zip::write::SimpleFileOptions::default().compression_method(zip::CompressionMethod::Stored).large_file(true);
        let ficha = ficha_de(cfg, &primera, !motor.is_empty());
        z.start_file(FICHA, zip::write::SimpleFileOptions::default()).map_err(|e| e.to_string())?;
        z.write_all(serde_json::to_string_pretty(&ficha).unwrap_or_default().as_bytes()).map_err(|e| e.to_string())?;
        for parte in &partes {
            let nombre = parte.file_name().map(|n| n.to_string_lossy().to_string()).unwrap_or_default();
            poner(p, |g| g.etiqueta = format!("Empaquetando el modelo · {nombre}"));
            z.start_file(format!("modelo/{nombre}"), op).map_err(|e| e.to_string())?;
            copiar(&mut std::fs::File::open(parte).map_err(|e| e.to_string())?, &mut z, p)?;
        }
        poner(p, |g| g.etiqueta = "Empaquetando el motor llama.cpp…".into());
        for (ruta, rel) in &motor {
            z.start_file(format!("motor/{rel}"), op).map_err(|e| e.to_string())?;
            copiar(&mut std::fs::File::open(ruta).map_err(|e| e.to_string())?, &mut z, p)?;
        }
        z.finish().map_err(|e| e.to_string())?.flush().map_err(|e| e.to_string())?;
        Ok(())
    })();
    if let Err(e) = r { let _ = std::fs::remove_file(&temporal); return Err(e); }
    let _ = std::fs::remove_file(&zip_final);
    std::fs::rename(&temporal, &zip_final).map_err(|e| e.to_string())?;
    poner(p, |g| g.etiqueta = "Paquete listo".into());
    Ok(zip_final)
}

/// Lee solo la ficha de un paquete (para mostrar qué modelo trae antes de importarlo).
pub fn leer_ficha(zip_: &Path) -> Result<Ficha, String> {
    let f = std::fs::File::open(zip_).map_err(|e| e.to_string())?;
    let mut z = zip::ZipArchive::new(f).map_err(|_| "No es un paquete válido (el .zip está dañado o incompleto)".to_string())?;
    let mut s = String::new();
    z.by_name(FICHA).map_err(|_| "Este .zip no es un paquete de modelo de Kalesa".to_string())?
        .read_to_string(&mut s).map_err(|e| e.to_string())?;
    serde_json::from_str(&s).map_err(|_| "La ficha del paquete no se entiende".into())
}

/// Desempaca el modelo (y el motor si falta) y deja la configuración apuntando a él.
pub fn importar(zip_: &Path, cfg: &mut Config, p: &Compartido) -> Result<Ficha, String> {
    let ficha = leer_ficha(zip_)?;
    let f = std::fs::File::open(zip_).map_err(|e| e.to_string())?;
    let mut z = zip::ZipArchive::new(f).map_err(|e| e.to_string())?;
    let poner_motor = buscar_server(&carpeta_llama()).is_none();
    let dir = carpeta_modelos().join(if ficha.repo.is_empty() { "importado".to_string() } else { ficha.repo.replace('/', "__") });
    std::fs::create_dir_all(&dir).map_err(|e| e.to_string())?;

    let mut total = 0u64;
    for i in 0..z.len() {
        if let Ok(e) = z.by_index_raw(i) {
            let n = e.name().map(|n| n.to_string()).unwrap_or_default();
            if n.starts_with("modelo/") || (poner_motor && n.starts_with("motor/")) { total += e.size(); }
        }
    }
    poner(p, |g| { g.etiqueta = format!("Importando {}…", ficha.nombre); g.hecho = 0; g.total = total; });

    let mut primera = None;
    for i in 0..z.len() {
        let mut e = z.by_index(i).map_err(|e| e.to_string())?;
        if e.is_dir() { continue; }
        let Some(rel) = e.enclosed_name() else { continue };
        let rel_txt = rel.to_string_lossy().replace('\\', "/");
        let destino = if let Some(r) = rel_txt.strip_prefix("modelo/") {
            let base = Path::new(r).file_name().map(PathBuf::from).ok_or("Nombre de archivo raro en el paquete")?;
            dir.join(base)
        } else if let Some(r) = rel_txt.strip_prefix("motor/") {
            if !poner_motor { continue; }
            carpeta_llama().join(r)
        } else { continue };
        // Si el archivo ya está completo (mismo tamaño), no se vuelve a copiar.
        if std::fs::metadata(&destino).map(|m| m.len() == e.size()).unwrap_or(false) {
            poner(p, |g| g.hecho += e.size());
        } else {
            if let Some(d) = destino.parent() { std::fs::create_dir_all(d).map_err(|e| e.to_string())?; }
            let tmp = destino.with_extension("parcial");
            let mut o = std::io::BufWriter::with_capacity(1 << 20, std::fs::File::create(&tmp).map_err(|e| e.to_string())?);
            let r = copiar(&mut e, &mut o, p).and_then(|_| o.flush().map_err(|e| e.to_string()));
            drop(o);
            if let Err(err) = r { let _ = std::fs::remove_file(&tmp); return Err(err); }
            let _ = std::fs::remove_file(&destino);
            std::fs::rename(&tmp, &destino).map_err(|e| e.to_string())?;
        }
        if rel_txt.starts_with("modelo/") && destino.file_name().map(|n| n.to_string_lossy() == ficha.primera).unwrap_or(false) {
            primera = Some(destino);
        }
    }
    let primera = primera.ok_or("El paquete no trae el archivo del modelo")?;
    cfg.modelo = if CATALOGO.iter().any(|m| m.id == ficha.modelo) { ficha.modelo.clone() } else { "personalizado".into() };
    if cfg.modelo == "personalizado" { cfg.repo_personalizado = ficha.repo.clone(); cfg.cuant_personalizada = ficha.cuantizacion.clone(); }
    cfg.archivo_modelo = Some(primera.display().to_string());
    // El ajuste de memoria y la velocidad son de la otra PC: aquí se vuelven a calcular.
    cfg.n_cpu_moe = None;
    cfg.tps_medido = None;
    cfg.guardar();
    poner(p, |g| g.etiqueta = "Modelo importado".into());
    Ok(ficha)
}

/// Busca paquetes en Escritorio, Descargas, Documentos y en la raíz de las memorias USB y discos.
pub fn buscar_paquetes() -> Vec<PathBuf> {
    let casa = std::env::var("USERPROFILE").or_else(|_| std::env::var("HOME")).map(PathBuf::from).ok();
    let mut dirs: Vec<PathBuf> = Vec::new();
    if let Some(c) = &casa {
        for d in ["Desktop", "Escritorio", "OneDrive/Desktop", "OneDrive/Escritorio", "Downloads", "Descargas", "Documents", "Documentos"] { dirs.push(c.join(d)); }
    }
    if cfg!(windows) { for l in b'D'..=b'Z' { dirs.push(PathBuf::from(format!("{}:\\", l as char))); } }
    let mut v: Vec<PathBuf> = dirs.iter().filter(|d| d.is_dir())
        .flat_map(|d| std::fs::read_dir(d).into_iter().flatten().flatten().map(|e| e.path()))
        .filter(|p| p.file_name().map(|n| { let n = n.to_string_lossy(); n.starts_with("Kalesa-modelo-") && n.ends_with(".zip") }).unwrap_or(false))
        .collect();
    v.sort(); v.dedup();
    v
}
