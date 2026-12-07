//! Estado compartido entre la ventana, la pasarela y el servidor.
use crate::config::Config;
use crate::descargas::Compartido;
use crate::hw::Equipo;

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Fase { Preparar, Descargando, Detenido, Iniciando, Corriendo, Error }

pub struct Estado {
    pub config: Config,
    pub equipo: Equipo,
    pub fase: Fase,
    pub error: Option<String>,
    pub progreso: Compartido,
    pub log: Vec<String>,
    pub emparejados: u32,
    pub mostrar: bool,
    pub peticiones: u64,
    /// Lo que el modelo está escribiendo (y los últimos pedidos terminados).
    pub en_vivo: Vec<crate::envivo::Sesion>,
}

/// El registro también queda en `registro.log` (en la carpeta de datos), con la hora.
fn al_archivo(l: &str) {
    use std::io::Write;
    use std::sync::{Mutex, OnceLock};
    static ARCHIVO: OnceLock<Mutex<Option<std::fs::File>>> = OnceLock::new();
    let a = ARCHIVO.get_or_init(|| {
        let p = archivo_registro();
        // Uno solo por arranque si crece demasiado: el anterior queda como registro.anterior.log.
        if std::fs::metadata(&p).is_ok_and(|m| m.len() > 8 << 20) {
            let _ = std::fs::rename(&p, p.with_file_name("registro.anterior.log"));
        }
        Mutex::new(std::fs::OpenOptions::new().create(true).append(true).open(p).ok())
    });
    let hora = time::OffsetDateTime::now_local().unwrap_or_else(|_| time::OffsetDateTime::now_utc())
        .format(time::macros::format_description!("[year]-[month]-[day] [hour]:[minute]:[second]")).unwrap_or_default();
    if let Ok(mut g) = a.lock() {
        if let Some(f) = g.as_mut() { let _ = writeln!(f, "{hora}  {l}"); }
    }
}

pub fn archivo_registro() -> std::path::PathBuf { crate::config::carpeta().join("registro.log") }

impl Estado {
    pub fn registro(&mut self, l: String) {
        if l.trim().is_empty() { return; }
        al_archivo(&l);
        self.log.push(l);
        if self.log.len() > 1000 { let n = self.log.len() - 1000; self.log.drain(..n); }
    }
    pub fn falla(&mut self, m: String) { self.registro(format!("ERROR: {m}")); self.error = Some(m); self.fase = Fase::Error; }
    #[cfg(test)]
    pub fn de_prueba() -> Estado {
        Estado { config: Config::default(), equipo: Default::default(), fase: Fase::Corriendo, error: None,
            progreso: Default::default(), log: vec![], emparejados: 0, mostrar: false, peticiones: 0, en_vivo: vec![] }
    }
    pub fn listo(&self) -> bool { self.fase == Fase::Corriendo }
    pub fn nombre_modelo(&self) -> String {
        crate::descargas::CATALOGO.iter().find(|m| m.id == self.config.modelo).map(|m| m.nombre.to_string())
            .unwrap_or_else(|| self.config.repo_personalizado.clone())
    }
}
