//! «Con el celular»: para cuando el internet de la casa no da.
//!
//! 1. Antes de salir, la estación prepara los enlaces oficiales del modelo elegido (y de
//!    llama.cpp si falta) con su tamaño y SHA-256, y los muestra como códigos QR. El celular
//!    los descarga en otra red. La lista queda guardada en `celular.json`.
//! 2. De vuelta en casa, los archivos se pasan a la PC (cable USB, memoria…) y se eligen con
//!    «Importar archivos descargados…». Cada uno se comprueba con su SHA-256 y se pone donde
//!    lo habría dejado la descarga: se mueve si está en el mismo disco; si no, se copia y el
//!    original queda donde estaba. Con todo en su lugar, la IA enciende sin consultar internet.
use std::ops::Not;
use crate::config::{carpeta_llama, carpeta_modelos, raiz_datos, Config};
use crate::descargas::{self, Archivo, CATALOGO};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::io::Read;
use std::path::{Path, PathBuf};
use std::sync::atomic::AtomicBool;

#[derive(Clone, Debug, Serialize, Deserialize, PartialEq)]
pub enum Destino { Modelo, Motor }

#[derive(Clone, Debug, Serialize, Deserialize)]
pub struct Esperado {
    pub nombre: String,
    pub url: String,
    pub tamano: u64,
    pub sha256: String,
    pub destino: Destino,
}

/// Lo que hay que traer en el celular para el modelo elegido.
#[derive(Clone, Debug, Default, Serialize, Deserialize)]
pub struct Pedido {
    pub repo: String,
    pub nombre_modelo: String,
    pub archivos: Vec<Esperado>,
}

/// Se importó todo lo que faltaba: la ventana enciende la IA.
pub static TODO_LISTO: AtomicBool = AtomicBool::new(false);

fn archivo_pedido() -> PathBuf { raiz_datos().join("celular.json") }
fn id_del_repo(repo: &str) -> String { repo.replace('/', "__") }

pub fn guardado() -> Option<Pedido> {
    serde_json::from_slice(&std::fs::read(archivo_pedido()).ok()?).ok()
}

/// El repositorio, el nombre y las cuantizaciones del modelo elegido en la configuración.
pub fn eleccion(cfg: &Config) -> (String, String, Vec<String>) {
    match CATALOGO.iter().find(|m| m.id == cfg.modelo) {
        Some(m) => (m.repo.into(), m.nombre.into(), m.cuantizaciones.iter().map(|s| s.to_string()).collect()),
        None => (cfg.repo_personalizado.clone(), cfg.repo_personalizado.clone(), vec![cfg.cuant_personalizada.clone()]),
    }
}

/// Consulta Hugging Face (y GitHub si falta el motor) y guarda la lista. Son unos pocos KB.
pub fn preparar(cfg: &Config) -> Result<Pedido, String> {
    let (repo, nombre_modelo, cuants) = eleccion(cfg);
    if repo.trim().is_empty() { return Err("Elige primero un modelo («Usar este modelo»).".into()); }
    let c: Vec<&str> = cuants.iter().map(String::as_str).collect();
    let mut archivos = Vec::new();
    for (n, t, sha) in descargas::archivos_con_firma(&repo, &c)? {
        let sha = sha.ok_or("Hugging Face no publica el SHA-256 de ese modelo; no se podría comprobar lo que traiga el celular.")?;
        archivos.push(Esperado {
            nombre: n.rsplit('/').next().unwrap_or(&n).to_string(),
            url: format!("https://huggingface.co/{repo}/resolve/main/{n}"),
            tamano: t,
            sha256: sha.to_lowercase(),
            destino: Destino::Modelo,
        });
    }
    if descargas::buscar_server(&carpeta_llama()).is_none() {
        let (url, tamano, sha) = descargas::buscar_llama(&Default::default())?;
        if let Some(sha) = sha.filter(|_| tamano > 0) {
            let nombre = url.rsplit('/').next().unwrap_or("llama.zip").to_string();
            archivos.push(Esperado { nombre, url, tamano, sha256: sha, destino: Destino::Motor });
        }
    }
    let p = Pedido { repo, nombre_modelo, archivos };
    let _ = std::fs::write(archivo_pedido(), serde_json::to_vec_pretty(&p).unwrap_or_default());
    Ok(p)
}

/// Si el modelo `repo` está completo y comprobado según la lista guardada, la ruta de su
/// primera parte (así no hace falta preguntarle nada a internet).
/// Solo si es de alguna de las cuantizaciones `cuants` (vacío: cualquiera): Medio y Medio+ comparten repositorio.
pub fn modelo_completo(repo: &str, cuants: &[&str]) -> Option<PathBuf> {
    let p = guardado().filter(|p| p.repo == repo)?;
    let store = kalesa_descargas::Store::open(carpeta_modelos()).ok()?;
    let id = id_del_repo(repo);
    let m = store.get_installed(&id).ok()??;
    let del_modelo: Vec<_> = p.archivos.iter().filter(|a| a.destino == Destino::Modelo).collect();
    let ok = !del_modelo.is_empty()
        && del_modelo.iter().all(|a| m.files.iter().any(|f| f.name == a.nombre && f.sha256 == a.sha256))
        && del_modelo.iter().all(|a| std::fs::metadata(store.final_path(&id, &a.nombre)).is_ok_and(|x| x.len() == a.tamano));
    (ok && crate::descargas::otra_cuant(&del_modelo[0].nombre, cuants).not()).then(|| store.final_path(&id, &del_modelo[0].nombre))
}

pub fn instalado(p: &Pedido, a: &Esperado) -> bool {
    match a.destino {
        Destino::Motor => descargas::buscar_server(&carpeta_llama()).is_some(),
        Destino::Modelo => kalesa_descargas::Store::open(carpeta_modelos()).ok()
            .and_then(|s| s.get_installed(&id_del_repo(&p.repo)).ok().flatten())
            .is_some_and(|m| m.files.iter().any(|f| f.name == a.nombre && f.sha256 == a.sha256)),
    }
}

/// Lo que todavía falta traer.
pub fn faltantes(p: &Pedido) -> Vec<Esperado> {
    p.archivos.iter().filter(|a| !instalado(p, a)).cloned().collect()
}

/// Mueve (mismo disco) o copia (otro disco; el original queda) `origen` a `destino`.
fn mover_o_copiar(origen: &Path, destino: &Path, tamano: u64) -> Result<bool, String> {
    if origen == destino { return Ok(true); }
    let _ = std::fs::remove_file(destino);
    if std::fs::rename(origen, destino).is_ok() { return Ok(true); }
    let tmp = destino.with_extension("importando");
    std::fs::copy(origen, &tmp).map_err(|e| format!("No se pudo copiar: {e}"))?;
    if std::fs::metadata(&tmp).map(|m| m.len()).unwrap_or(0) != tamano {
        let _ = std::fs::remove_file(&tmp);
        return Err("La copia quedó incompleta (¿falta espacio?).".into());
    }
    std::fs::rename(&tmp, destino).map_err(|e| e.to_string())?;
    Ok(false)
}

/// Importa un archivo descargado en el celular. `p` muestra el avance de la comprobación.
/// Si algo no cuadra, el archivo queda como estaba. Con `verificar = false` no se calcula el
/// SHA-256 (solo nombre y tamaño): más rápido, pero un archivo dañado fallaría después, al cargarlo.
pub fn importar(cfg: &Config, ruta: &Path, verificar: bool, p: &descargas::Compartido) -> Result<String, String> {
    let (repo, _, _) = eleccion(cfg);
    let pedido = match guardado().filter(|x| x.repo == repo) {
        Some(x) => x,
        None => {
            descargas::poner(p, |g| g.etiqueta = "Consultando la lista de archivos…".into());
            preparar(cfg)?
        }
    };
    let nombre = ruta.file_name().and_then(|n| n.to_str()).unwrap_or_default().to_string();
    let tamano = std::fs::metadata(ruta).map_err(|e| format!("{nombre}: {e}"))?.len();
    let por_nombre: Vec<_> = pedido.archivos.iter().filter(|a| a.nombre == nombre).collect();
    let por_tamano: Vec<_> = pedido.archivos.iter().filter(|a| a.tamano == tamano).collect();
    let a = match (por_nombre.as_slice(), por_tamano.as_slice()) {
        ([uno], _) | ([], [uno]) => (*uno).clone(),
        _ => return Err(format!("«{nombre}» no es un archivo de «{}» ni del motor llama.cpp.", pedido.nombre_modelo)),
    };
    if tamano != a.tamano {
        return Err(format!("«{nombre}» pesa {} y debería pesar {}: parece que la descarga no terminó.", crate::hw::gb(tamano), crate::hw::gb(a.tamano)));
    }

    // 1. Comprobar antes de tocar nada.
    if verificar {
    let mut f = std::fs::File::open(ruta).map_err(|e| format!("{nombre}: {e}"))?;
    let mut h = Sha256::new();
    let mut buf = vec![0u8; 4 << 20];
    let mut hecho = 0u64;
    let mut ultimo = std::time::Instant::now();
    loop {
        let n = f.read(&mut buf).map_err(|e| format!("{nombre}: {e}"))?;
        if n == 0 { break; }
        h.update(&buf[..n]);
        hecho += n as u64;
        if ultimo.elapsed().as_millis() > 300 {
            ultimo = std::time::Instant::now();
            descargas::poner(p, |g| { g.etiqueta = format!("Comprobando {nombre} (SHA-256)…"); g.hecho = hecho; g.total = tamano; g.bps = 0; });
        }
    }
    drop(f);
    let hex: String = h.finalize().iter().map(|b| format!("{b:02x}")).collect();
    if hex != a.sha256 {
        return Err(format!("«{nombre}» no coincide con el original (SHA-256 distinto): está dañado o incompleto. No se instaló; descárgalo otra vez."));
    }
    }

    // 2. Ponerlo donde lo habría dejado la descarga.
    descargas::poner(p, |g| { g.etiqueta = format!("Instalando {nombre}…"); g.hecho = tamano; g.total = tamano; });
    let movido = match a.destino {
        Destino::Motor => {
            let zip = carpeta_llama().join("llama.zip");
            let movido = mover_o_copiar(ruta, &zip, a.tamano)?;
            descargas::desempacar_llama(&zip)?;
            movido
        }
        Destino::Modelo => {
            let store = kalesa_descargas::Store::open(carpeta_modelos()).map_err(|e| e.to_string())?;
            let id = id_del_repo(&pedido.repo);
            let _cerrojo = store.lock_model(&id).map_err(|_| "La estación está descargando ese mismo modelo. Pausa la descarga y vuelve a intentarlo.".to_string())?;
            std::fs::create_dir_all(store.model_dir(&id)).map_err(|e| e.to_string())?;
            let movido = mover_o_copiar(ruta, &store.final_path(&id, &a.nombre), a.tamano)?;
            let _ = std::fs::remove_file(store.part_path(&id, &a.nombre));
            let _ = std::fs::remove_file(store.state_path(&id, &a.nombre));
            // Se registran las partes comprobadas: esta y las que ya estaban registradas.
            let mut lista = vec![Archivo { nombre: a.nombre.clone(), url: a.url.clone(), tamano: a.tamano, sha256: a.sha256.clone() }];
            for f in store.get_installed(&id).ok().flatten().map(|m| m.files).unwrap_or_default() {
                if f.name != a.nombre { lista.push(Archivo { nombre: f.name, url: String::new(), tamano: f.size, sha256: f.sha256 }); }
            }
            descargas::registrar(&store, &id, &pedido.repo, &lista, if verificar { "celular" } else { "celular-sin-verificar" }).map_err(|e| e.to_string())?;
            movido
        }
    };
    let quedan = faltantes(&pedido).len();
    if quedan == 0 { TODO_LISTO.store(true, std::sync::atomic::Ordering::SeqCst); }
    let como = if movido { "movido" } else { "copiado (el original sigue donde estaba; ya lo puedes borrar)" };
    let resto = if quedan == 0 { " Ya está todo: la IA se enciende sola.".to_string() } else { format!(" Faltan {quedan} archivo(s).") };
    let que = if verificar { "comprobado e instalado" } else { "instalado sin comprobar el SHA-256" };
    Ok(format!("{nombre} {que} ({como}).{resto}"))
}

/// Código QR (negro sobre blanco, con su borde) como imagen para la ventana.
pub fn qr(texto: &str, escala: usize) -> Option<cpui::Bitmap> {
    let code = qrcode::QrCode::with_error_correction_level(texto.as_bytes(), qrcode::EcLevel::M).ok()?;
    let w = code.width();
    let borde = 4;
    let n = (w + 2 * borde) * escala;
    let mut rgba = vec![255u8; n * n * 4];
    for (i, c) in code.to_colors().iter().enumerate() {
        if *c != qrcode::Color::Dark { continue; }
        let (mx, my) = (i % w + borde, i / w + borde);
        for y in my * escala..(my + 1) * escala {
            for x in mx * escala..(mx + 1) * escala {
                let o = (y * n + x) * 4;
                rgba[o..o + 3].copy_from_slice(&[0, 0, 0]);
            }
        }
    }
    cpui::Bitmap::from_rgba(n as u32, n as u32, rgba)
}
