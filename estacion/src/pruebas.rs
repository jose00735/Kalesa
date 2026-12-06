use crate::config::{Config, PUERTO_LAN, PUERTO_LLAMA};
use crate::estado::{Estado, Fase};
use std::io::Write;
use std::sync::{Arc, Mutex};

fn llama_falso() {
    let s = tiny_http::Server::http(("127.0.0.1", PUERTO_LLAMA)).unwrap();
    std::thread::spawn(move || for mut r in s.incoming_requests() {
        let mut b = String::new(); let _ = std::io::Read::read_to_string(r.as_reader(), &mut b);
        let cuerpo = if r.url() == "/health" { "{\"status\":\"ok\"}".to_string() }
            else { format!("{{\"choices\":[{{\"message\":{{\"content\":\"eco {}\"}}}}]}}", b.len()) };
        let _ = r.respond(tiny_http::Response::from_string(cuerpo));
    });
}

#[test]
fn pasarela_empareja_y_reenvia() {
    llama_falso();
    let mut cfg = Config::default();
    cfg.codigo = "123456".into(); cfg.token = "secreto".into();
    let est = Estado { config: cfg, equipo: Default::default(), fase: Fase::Corriendo, error: None,
        progreso: Default::default(), log: vec![], emparejados: 0, mostrar: false, peticiones: 0 };
    let est = Arc::new(Mutex::new(est));
    assert!(crate::pasarela::arrancar(est.clone(), || {}));
    let base = format!("http://127.0.0.1:{PUERTO_LAN}");
    let info: serde_json::Value = ureq::get(&format!("{base}/kalesa/info")).call().unwrap().into_json().unwrap();
    assert_eq!(info["listo"], true);
    let mal = ureq::post(&format!("{base}/kalesa/emparejar")).send_json(serde_json::json!({"codigo":"000000"}));
    assert!(matches!(mal, Err(ureq::Error::Status(401, _))));
    let ok: serde_json::Value = ureq::post(&format!("{base}/kalesa/emparejar")).send_json(serde_json::json!({"codigo":"123456","dispositivo":"Prueba"})).unwrap().into_json().unwrap();
    assert_eq!(ok["token"], "secreto");
    let sin = ureq::post(&format!("{base}/v1/chat/completions")).send_string("{}");
    assert!(matches!(sin, Err(ureq::Error::Status(401, _))));
    let r: serde_json::Value = ureq::post(&format!("{base}/v1/chat/completions")).set("Authorization", "Bearer secreto")
        .send_string("{\"x\":1}").unwrap().into_json().unwrap();
    assert_eq!(r["choices"][0]["message"]["content"], "eco 7");
    assert_eq!(est.lock().unwrap().emparejados, 1);
}

#[test]
fn estima_expertos_en_ram() {
    let gib = 1u64 << 30;
    assert_eq!(crate::servidor::estimar_cpu_moe(6 * gib, 16 * gib, 40), 0);
    let n = crate::servidor::estimar_cpu_moe(21 * gib, 16 * gib, 40);
    assert!(n > 10 && n < 25, "n = {n}");
}

#[test]
fn lee_cabecera_gguf() {
    let p = std::env::temp_dir().join("prueba.gguf");
    let mut f = std::fs::File::create(&p).unwrap();
    let cad = |f: &mut std::fs::File, s: &str| { f.write_all(&(s.len() as u64).to_le_bytes()).unwrap(); f.write_all(s.as_bytes()).unwrap(); };
    f.write_all(b"GGUF").unwrap(); f.write_all(&3u32.to_le_bytes()).unwrap();
    f.write_all(&0u64.to_le_bytes()).unwrap(); f.write_all(&4u64.to_le_bytes()).unwrap();
    cad(&mut f, "general.architecture"); f.write_all(&8u32.to_le_bytes()).unwrap(); cad(&mut f, "qwen35moe");
    cad(&mut f, "qwen35moe.block_count"); f.write_all(&4u32.to_le_bytes()).unwrap(); f.write_all(&40u32.to_le_bytes()).unwrap();
    cad(&mut f, "qwen35moe.expert_count"); f.write_all(&4u32.to_le_bytes()).unwrap(); f.write_all(&256u32.to_le_bytes()).unwrap();
    cad(&mut f, "tokenizer.ggml.model"); f.write_all(&8u32.to_le_bytes()).unwrap(); cad(&mut f, "gpt2");
    drop(f);
    assert_eq!(crate::descargas::leer_gguf(&p), Some(("qwen35moe".into(), 40, true)));
}
