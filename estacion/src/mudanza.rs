//! Cambiar la carpeta de los modelos: mueve `modelos` y `llama` a la carpeta nueva.
//!
//! En el mismo disco es un cambio de nombre (instantáneo). Entre discos se copia archivo por
//! archivo con progreso, se comprueba el tamaño y solo entonces se borra el original. Si se
//! corta a la mitad, al volver a intentarlo salta lo que ya quedó copiado.
use crate::descargas::{poner, Compartido};
use std::io::{Read, Write};
use std::path::{Path, PathBuf};

const PARTES: [&str; 2] = ["modelos", "llama"];

fn tamano_dir(d: &Path) -> u64 {
    let Ok(rd) = std::fs::read_dir(d) else { return 0 };
    rd.flatten().map(|e| {
        let p = e.path();
        if p.is_dir() { tamano_dir(&p) } else { e.metadata().map(|m| m.len()).unwrap_or(0) }
    }).sum()
}

/// Lo que ocupan los modelos y el motor en `raiz`.
pub fn ocupado(raiz: &Path) -> u64 {
    PARTES.iter().map(|p| tamano_dir(&raiz.join(p))).sum()
}

fn archivos(d: &Path, out: &mut Vec<PathBuf>) {
    if let Ok(rd) = std::fs::read_dir(d) {
        for e in rd.flatten() {
            let p = e.path();
            if p.is_dir() { archivos(&p, out) } else { out.push(p) }
        }
    }
}

fn borrar_vacias(d: &Path) {
    if let Ok(rd) = std::fs::read_dir(d) {
        for e in rd.flatten() { if e.path().is_dir() { borrar_vacias(&e.path()); } }
    }
    let _ = std::fs::remove_dir(d); // solo si quedó vacía
}

fn copiar(src: &Path, dst: &Path, p: &Compartido, hecho: &mut u64) -> Result<(), String> {
    let largo = std::fs::metadata(src).map_err(|e| e.to_string())?.len();
    if std::fs::metadata(dst).map(|m| m.len() == largo).unwrap_or(false) {
        *hecho += largo; // ya copiado en un intento anterior
        poner(p, |g| g.hecho = *hecho);
        return Ok(());
    }
    if let Some(d) = dst.parent() { std::fs::create_dir_all(d).map_err(|e| format!("No se pudo crear {}: {e}", d.display()))?; }
    let tmp = dst.with_extension("mudanza");
    let mut r = std::fs::File::open(src).map_err(|e| format!("No se pudo leer {}: {e}", src.display()))?;
    let mut w = std::fs::File::create(&tmp).map_err(|e| format!("No se pudo escribir {}: {e}", tmp.display()))?;
    let mut buf = vec![0u8; 8 << 20];
    let mut medida = (std::time::Instant::now(), *hecho);
    loop {
        let n = r.read(&mut buf).map_err(|e| format!("Error leyendo {}: {e}", src.display()))?;
        if n == 0 { break; }
        w.write_all(&buf[..n]).map_err(|e| format!("Error escribiendo {}: {e}", tmp.display()))?;
        *hecho += n as u64;
        let bps = if medida.0.elapsed().as_millis() >= 1000 {
            let v = ((*hecho - medida.1) as f64 / medida.0.elapsed().as_secs_f64()) as u64;
            medida = (std::time::Instant::now(), *hecho);
            Some(v)
        } else { None };
        let h = *hecho;
        poner(p, |g| { g.hecho = h; if let Some(v) = bps { g.bps = v; } });
    }
    w.sync_all().map_err(|e| e.to_string())?;
    drop(w);
    if std::fs::metadata(&tmp).map(|m| m.len()).unwrap_or(0) != largo {
        let _ = std::fs::remove_file(&tmp);
        return Err(format!("La copia de {} quedó incompleta; no se borró el original.", src.display()));
    }
    let _ = std::fs::remove_file(dst);
    std::fs::rename(&tmp, dst).map_err(|e| e.to_string())
}

/// Mueve los modelos y el motor de `origen` a `destino`. El que llama guarda la carpeta
/// nueva en la configuración solo si esto termina bien.
pub fn mover(origen: &Path, destino: &Path, p: &Compartido) -> Result<(), String> {
    let origen = std::path::absolute(origen).map_err(|e| e.to_string())?;
    let destino = std::path::absolute(destino).map_err(|e| e.to_string())?;
    if origen == destino { return Ok(()); }
    for parte in PARTES {
        let (a, b) = (origen.join(parte), destino.join(parte));
        if b.starts_with(&a) || a.starts_with(&b) {
            return Err("La carpeta nueva no puede estar dentro de la anterior (ni al revés).".into());
        }
    }
    std::fs::create_dir_all(&destino).map_err(|e| format!("No se pudo crear {}: {e}", destino.display()))?;
    let total = ocupado(&origen);
    let libre = kalesa_descargas::fsutil::free_space(&destino).unwrap_or(u64::MAX);
    poner(p, |g| { g.etiqueta = "Moviendo los modelos…".into(); g.hecho = 0; g.total = total; g.bps = 0; g.nota = None; });
    let mut hecho = 0u64;
    for parte in PARTES {
        let (src, dst) = (origen.join(parte), destino.join(parte));
        if !src.exists() { continue; }
        // Mismo disco y destino libre: un solo cambio de nombre.
        if !dst.exists() && std::fs::rename(&src, &dst).is_ok() {
            hecho += tamano_dir(&dst);
            poner(p, |g| g.hecho = hecho);
            continue;
        }
        if libre < total.saturating_sub(hecho) {
            return Err(format!("No hay espacio en {}: hacen falta {} y hay {} libres.", destino.display(), crate::hw::gb(total - hecho), crate::hw::gb(libre)));
        }
        let mut lista = Vec::new();
        archivos(&src, &mut lista);
        for f in lista {
            let rel = f.strip_prefix(&src).map_err(|e| e.to_string())?;
            poner(p, |g| g.etiqueta = format!("Moviendo {}", rel.display()));
            copiar(&f, &dst.join(rel), p, &mut hecho)?;
            std::fs::remove_file(&f).map_err(|e| format!("Copiado, pero no se pudo borrar {}: {e}", f.display()))?;
        }
        borrar_vacias(&src);
    }
    poner(p, |g| { g.hecho = total; g.bps = 0; });
    Ok(())
}
