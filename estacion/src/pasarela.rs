//! Pasarela en la red local: el teléfono se empareja con un código y luego habla con el modelo.
use crate::config::{PUERTO_LAN, PUERTO_LLAMA};
use crate::estado::Estado;
use std::io::Read;
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};
use tiny_http::{Header, Method, Request, Response, Server};

pub const SERVICIO: &str = "_kalesa-ia._tcp.local.";

fn json(code: u16, v: serde_json::Value) -> crate::envivo::Respuesta {
    Response::from_data(v.to_string().into_bytes()).with_status_code(code)
        .with_header(Header::from_bytes("Content-Type", "application/json; charset=utf-8").unwrap()).boxed()
}

/// Devuelve false si el puerto ya está ocupado (otra copia de la estación abierta).
pub fn arrancar(est: Arc<Mutex<Estado>>, despertar: impl Fn() + Send + Sync + 'static) -> bool {
    let Ok(server) = Server::http(("0.0.0.0", PUERTO_LAN)) else { return false };
    let despertar = Arc::new(despertar);
    let fallos = Arc::new(Mutex::new((0u32, Instant::now())));
    std::thread::spawn(move || {
        for req in server.incoming_requests() {
            let (est, d, f) = (est.clone(), despertar.clone(), fallos.clone());
            std::thread::spawn(move || atender(req, est, d, f));
        }
    });
    anunciar();
    true
}

fn atender(mut req: Request, est: Arc<Mutex<Estado>>, despertar: Arc<impl Fn() + Send + Sync + 'static>, fallos: Arc<Mutex<(u32, Instant)>>) {
    let ruta = req.url().split('?').next().unwrap_or("").to_string();
    let local = req.remote_addr().map(|a| a.ip().is_loopback()).unwrap_or(false);
    let mut cuerpo = Vec::new();
    let _ = req.as_reader().take(8 << 20).read_to_end(&mut cuerpo);
    let respuesta = match (req.method(), ruta.as_str()) {
        (Method::Get, "/kalesa/info") => {
            let e = est.lock().unwrap();
            json(200, serde_json::json!({
                "app": "kalesa-estacion", "version": env!("CARGO_PKG_VERSION"),
                "nombre": crate::hw::nombre_pc(), "modelo": e.nombre_modelo(),
                "listo": e.listo(), "tps": e.config.tps_medido,
            }))
        }
        (Method::Post, "/kalesa/mostrar") if local => {
            est.lock().unwrap().mostrar = true; despertar(); json(200, serde_json::json!({"ok": true}))
        }
        (Method::Post, "/kalesa/emparejar") => {
            let mut f = fallos.lock().unwrap();
            if f.0 >= 5 && f.1.elapsed() < Duration::from_secs(60) {
                json(429, serde_json::json!({"error": "Demasiados intentos. Espera un minuto."}))
            } else {
                if f.1.elapsed() >= Duration::from_secs(60) { *f = (0, Instant::now()); }
                let v: serde_json::Value = serde_json::from_slice(&cuerpo).unwrap_or_default();
                let mut e = est.lock().unwrap();
                if v["codigo"].as_str().map(str::trim) == Some(e.config.codigo.as_str()) {
                    e.emparejados += 1;
                    let nombre = v["dispositivo"].as_str().unwrap_or("teléfono").to_string();
                    e.registro(format!("Teléfono emparejado: {nombre}"));
                    drop(e); despertar();
                    let e = est.lock().unwrap();
                    json(200, serde_json::json!({"token": e.config.token, "nombre": crate::hw::nombre_pc(), "modelo": e.nombre_modelo()}))
                } else {
                    *f = (f.0 + 1, Instant::now());
                    json(401, serde_json::json!({"error": "Código incorrecto"}))
                }
            }
        }
        (m, r) if r.starts_with("/v1/") => {
            let token = est.lock().unwrap().config.token.clone();
            let autorizado = req.headers().iter().any(|h| h.field.equiv("Authorization") && h.value.as_str() == format!("Bearer {token}"));
            if !autorizado { json(401, serde_json::json!({"error": "No autorizado: empareja el teléfono otra vez"})) }
            else if !est.lock().unwrap().listo() { json(503, serde_json::json!({"error": "El modelo todavía no está listo en la PC"})) }
            else {
                est.lock().unwrap().peticiones += 1;
                if *m == Method::Post && r == "/v1/chat/completions" {
                    // Por partes, para ver en la ventana lo que el modelo va escribiendo.
                    let d = despertar.clone();
                    crate::envivo::chat(&cuerpo, "Teléfono", est.clone(), Arc::new(move || d()))
                } else {
                    reenviar(m.clone(), r, cuerpo)
                }
            }
        }
        _ => json(404, serde_json::json!({"error": "No encontrado"})),
    };
    let _ = req.respond(respuesta);
}

fn reenviar(m: Method, ruta: &str, cuerpo: Vec<u8>) -> crate::envivo::Respuesta {
    let url = format!("http://127.0.0.1:{PUERTO_LLAMA}{ruta}");
    let peticion = ureq::request(m.as_str(), &url).timeout(Duration::from_secs(600)).set("Content-Type", "application/json");
    let r = if cuerpo.is_empty() { peticion.call() } else { peticion.send_bytes(&cuerpo) };
    let (codigo, resp) = match r {
        Ok(r) => (r.status(), r),
        Err(ureq::Error::Status(c, r)) => (c, r),
        Err(e) => return json(502, serde_json::json!({"error": format!("El modelo no respondió: {e}")})),
    };
    let mut datos = Vec::new();
    let _ = resp.into_reader().take(64 << 20).read_to_end(&mut datos);
    Response::from_data(datos).with_status_code(codigo)
        .with_header(Header::from_bytes("Content-Type", "application/json; charset=utf-8").unwrap()).boxed()
}

/// Anuncia la estación por mDNS para que el teléfono la encuentre solo.
fn anunciar() {
    let Ok(d) = mdns_sd::ServiceDaemon::new() else { return };
    let nombre = crate::hw::nombre_pc();
    let ip = crate::hw::ip_local().map(|i| i.to_string()).unwrap_or_default();
    let host = format!("{}.local.", nombre.to_lowercase().replace(' ', "-"));
    let props = [("version", env!("CARGO_PKG_VERSION"))];
    if let Ok(info) = mdns_sd::ServiceInfo::new(SERVICIO, &nombre, &host, ip.as_str(), PUERTO_LAN, &props[..]) {
        let _ = d.register(info.enable_addr_auto());
    }
    std::mem::forget(d); // vive mientras viva el programa
}

/// Si ya hay una estación abierta, le pide que muestre su ventana.
pub fn avisar_instancia() -> bool {
    ureq::post(&format!("http://127.0.0.1:{PUERTO_LAN}/kalesa/mostrar"))
        .timeout(Duration::from_secs(2)).call().is_ok()
}
