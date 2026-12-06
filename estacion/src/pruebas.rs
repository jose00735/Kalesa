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

/// Servidor de prueba: redirige a un "CDN", corta la primera descarga a la mitad y respeta Range.
fn servidor_que_se_cae(datos: Vec<u8>) -> (u16, Arc<Mutex<Vec<String>>>) {
    use std::io::{BufRead, BufReader};
    let l = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
    let puerto = l.local_addr().unwrap().port();
    let pedidos = Arc::new(Mutex::new(Vec::<String>::new()));
    let reg = pedidos.clone();
    std::thread::spawn(move || {
        let mut cortes = 2; // las dos primeras descargas se cortan
        for s in l.incoming() {
            let mut s = s.unwrap();
            let mut r = BufReader::new(s.try_clone().unwrap());
            let mut linea = String::new(); r.read_line(&mut linea).unwrap();
            let ruta = linea.split_whitespace().nth(1).unwrap_or("").to_string();
            let mut rango: Option<u64> = None;
            loop {
                let mut h = String::new(); r.read_line(&mut h).unwrap();
                if h.trim().is_empty() { break; }
                if let Some(v) = h.to_lowercase().strip_prefix("range: bytes=") { rango = v.trim().trim_end_matches('-').parse().ok(); }
            }
            reg.lock().unwrap().push(format!("{ruta} {}", rango.map(|x| x.to_string()).unwrap_or("-".into())));
            if ruta == "/modelo.gguf" {
                let _ = write!(s, "HTTP/1.1 302 Found\r\nLocation: /cdn/modelo.gguf\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
                continue;
            }
            let desde = rango.unwrap_or(0) as usize;
            let total = datos.len();
            if desde > 0 {
                let _ = write!(s, "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes {desde}-{}/{total}\r\nContent-Length: {}\r\nConnection: close\r\n\r\n", total - 1, total - desde);
            } else {
                let _ = write!(s, "HTTP/1.1 200 OK\r\nContent-Length: {total}\r\nConnection: close\r\n\r\n");
            }
            let fin = if cortes > 0 { cortes -= 1; (desde + (total - desde) / 3).min(total) } else { total };
            let _ = s.write_all(&datos[desde..fin]);
            let _ = s.flush();
            // al soltar el socket la conexión se cierra: para el cliente es un corte de internet
        }
    });
    (puerto, pedidos)
}

#[test]
fn descarga_continua_donde_quedo() {
    let datos: Vec<u8> = (0..6_000_000u32).map(|i| (i * 7 % 251) as u8).collect();
    let (puerto, pedidos) = servidor_que_se_cae(datos.clone());
    let destino = std::env::temp_dir().join(format!("kalesa_prueba_{}.gguf", std::process::id()));
    let _ = std::fs::remove_file(&destino); let _ = std::fs::remove_file(destino.with_extension("part"));
    let p: crate::descargas::Compartido = Default::default();
    crate::descargas::bajar(&format!("http://127.0.0.1:{puerto}/modelo.gguf"), &destino, &p, "Prueba").unwrap();
    assert_eq!(std::fs::read(&destino).unwrap(), datos, "el archivo final debe ser idéntico");
    let pedidos = pedidos.lock().unwrap().clone();
    println!("{pedidos:?}");
    let al_cdn: Vec<&String> = pedidos.iter().filter(|x| x.starts_with("/cdn/")).collect();
    assert_eq!(al_cdn.len(), 3, "dos cortes y un final");
    assert!(al_cdn[0].ends_with(" -"), "la primera vez empieza de cero");
    // Después de cada corte pide desde donde quedó, nunca desde 0
    assert!(al_cdn[1..].iter().all(|x| !x.ends_with(" -") && !x.ends_with(" 0")), "{al_cdn:?}");
    assert!(pedidos.iter().filter(|x| x.starts_with("/modelo")).all(|x| x.ends_with(" -") || x.split(' ').nth(1).unwrap().parse::<u64>().unwrap() > 0));
    let _ = std::fs::remove_file(&destino);
}

#[test]
fn paquete_ida_y_vuelta() {
    // Todo en una carpeta temporal: la estación usa %LOCALAPPDATA%\KalesaIA.
    let base = std::env::temp_dir().join(format!("kalesa_paquete_{}", std::process::id()));
    unsafe { std::env::set_var("LOCALAPPDATA", &base); }
    let dir = crate::config::carpeta_modelos().join("unsloth__Qwen3.8-27B-GGUF");
    std::fs::create_dir_all(&dir).unwrap();
    let a = dir.join("m-00001-of-00002.gguf");
    let b = dir.join("m-00002-of-00002.gguf");
    std::fs::write(&a, vec![7u8; 3_000_000]).unwrap();
    std::fs::write(&b, vec![9u8; 1_234_567]).unwrap();
    let mut cfg = crate::config::Config::default();
    cfg.modelo = "equilibrado".into();
    cfg.archivo_modelo = Some(a.display().to_string());
    cfg.n_cpu_moe = Some(12);
    let salida = base.join("usb"); std::fs::create_dir_all(&salida).unwrap();
    let p: crate::descargas::Compartido = Default::default();
    let zip = crate::paquete::exportar(&cfg, &salida, &p).unwrap();
    assert!(zip.file_name().unwrap().to_string_lossy() == "Kalesa-modelo-equilibrado.zip");
    let f = crate::paquete::leer_ficha(&zip).unwrap();
    assert_eq!(f.primera, "m-00001-of-00002.gguf");
    assert_eq!(f.nombre, "Equilibrado · Qwen 3.8 27B");

    // "Otra PC": sin modelos y con otra configuración.
    std::fs::remove_dir_all(crate::config::carpeta_modelos()).unwrap();
    let mut otra = crate::config::Config::default();
    let f2 = crate::paquete::importar(&zip, &mut otra, &p).unwrap();
    assert_eq!(f2, f);
    assert_eq!(otra.modelo, "equilibrado");
    assert_eq!(otra.n_cpu_moe, None);
    let nueva = std::path::PathBuf::from(otra.archivo_modelo.unwrap());
    assert_eq!(std::fs::read(&nueva).unwrap().len(), 3_000_000);
    assert_eq!(crate::descargas::tamano_modelo(&nueva), 3_000_000 + 1_234_567);
    let _ = std::fs::remove_dir_all(&base);
}

#[test]
fn capas_densas_en_gpu() {
    let gib = 1u64 << 30;
    assert_eq!(crate::servidor::estimar_capas_gpu(12 * gib, 16 * gib, 64), None);
    let n = crate::servidor::estimar_capas_gpu(12 * gib, 8 * gib, 64).unwrap();
    assert!(n > 20 && n < 40, "{n}");
}
