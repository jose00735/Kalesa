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
}

impl Estado {
    pub fn registro(&mut self, l: String) {
        if l.trim().is_empty() { return; }
        self.log.push(l);
        if self.log.len() > 400 { let n = self.log.len() - 400; self.log.drain(..n); }
    }
    pub fn falla(&mut self, m: String) { self.registro(format!("ERROR: {m}")); self.error = Some(m); self.fase = Fase::Error; }
    pub fn listo(&self) -> bool { self.fase == Fase::Corriendo }
    pub fn nombre_modelo(&self) -> String {
        crate::descargas::CATALOGO.iter().find(|m| m.id == self.config.modelo).map(|m| m.nombre.to_string())
            .unwrap_or_else(|| self.config.repo_personalizado.clone())
    }
}
