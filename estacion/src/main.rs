//! Kalesa IA · Estación: sirve un modelo local (llama.cpp + Vulkan) a la app Kalesa por la red de la casa.
#![cfg_attr(all(windows, not(debug_assertions)), windows_subsystem = "windows")]

mod config;
mod descargas;
mod envivo;
mod estado;
mod hw;
mod celular;
mod mudanza;
mod nube;
mod paquete;
mod pasarela;
mod servidor;
mod ventana;
#[cfg(test)]
mod pruebas;

fn main() {
    let args: Vec<String> = std::env::args().collect();
    // Si ya hay una estación abierta, solo pide que muestre su ventana.
    if pasarela::avisar_instancia() { return; }
    let fondo = args.iter().any(|a| a == "--fondo");
    let app = ventana::Estacion::nueva(!fondo);
    if let Err(e) = cpui::run_in_background(ventana::opciones(), app) {
        eprintln!("Error de la ventana: {e}");
    }
}
