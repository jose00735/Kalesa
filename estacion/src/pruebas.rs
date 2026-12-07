use crate::config::{Config, PUERTO_LAN, PUERTO_LLAMA};
use crate::estado::Estado;
use std::io::Write;
use std::sync::{Arc, Mutex};

/// Las pruebas que cambian %LOCALAPPDATA% no pueden correr a la vez.
static AMBIENTE: Mutex<()> = Mutex::new(());

fn llama_falso() {
    let s = tiny_http::Server::http(("127.0.0.1", PUERTO_LLAMA)).unwrap();
    std::thread::spawn(move || for mut r in s.incoming_requests() {
        let mut b = String::new(); let _ = std::io::Read::read_to_string(r.as_reader(), &mut b);
        let cuerpo = if r.url() == "/health" { "{\"status\":\"ok\"}".to_string() }
            else if b.contains("\"stream\":true") {
                // como llama-server: la respuesta por partes
                format!("data: {{\"choices\":[{{\"index\":0,\"delta\":{{\"content\":\"eco \"}}}}]}}

data: {{\"choices\":[{{\"index\":0,\"delta\":{{\"content\":\"{}\"}}}}]}}

data: {{\"choices\":[{{\"index\":0,\"delta\":{{}},\"finish_reason\":\"stop\"}}]}}

data: [DONE]

", b.len())
            } else { format!("{{\"choices\":[{{\"message\":{{\"content\":\"eco {}\"}}}}]}}", b.len()) };
        let _ = r.respond(tiny_http::Response::from_string(cuerpo));
    });
}

#[test]
fn pasarela_empareja_y_reenvia() {
    llama_falso();
    let mut cfg = Config::default();
    cfg.codigo = "123456".into(); cfg.token = "secreto".into();
    let est = Estado { config: cfg, ..Estado::de_prueba() };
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
        .send_string("{\"messages\":[{\"role\":\"user\",\"content\":\"hola\"}]}").unwrap().into_json().unwrap();
    assert!(r["choices"][0]["message"]["content"].as_str().unwrap().starts_with("eco "), "{r}");
    assert!(est.lock().unwrap().log.iter().any(|l| l.starts_with("✓ #")), "el pedido queda en el registro");
    assert_eq!(est.lock().unwrap().emparejados, 1);
}

#[test]
fn comparte_el_modelo_de_colomboracle_sin_quitarselo() {
    let d = std::env::temp_dir().join(format!("kalesa-compartir-{}", std::process::id()));
    let _ = std::fs::remove_dir_all(&d);
    let colombo = d.join("IA Colombo");
    std::fs::create_dir_all(colombo.join("qwen3-14b-q4km")).unwrap();
    let origen = colombo.join("qwen3-14b-q4km").join("Qwen3-14B-Q4_K_M.gguf");
    let f = std::fs::File::create(&origen).unwrap();
    f.set_len(9_001_753_984).unwrap(); // archivo disperso: no ocupa 9 GB de verdad
    let cfg = d.join("config.toml");
    std::fs::write(&cfg, format!("models_dir = '{}'

[download]
connections = 4
", colombo.display())).unwrap();
    let modelos = d.join("modelos");
    let p: crate::descargas::Compartido = Default::default();
    let r = crate::descargas::compartir_de_colomboracle(&cfg, "unsloth/Qwen3-14B-GGUF", &["Q4_K_M"], &modelos, &p).unwrap().unwrap();
    assert_eq!(r, modelos.join("unsloth__Qwen3-14B-GGUF").join("Qwen3-14B-Q4_K_M.gguf"));
    assert_eq!(std::fs::metadata(&r).unwrap().len(), 9_001_753_984);
    assert!(origen.is_file(), "Colomboracle conserva su archivo");
    // Medio+ (Q5_K_M, mismo repositorio) no se lleva el Q4 de Colomboracle.
    assert!(crate::descargas::compartir_de_colomboracle(&cfg, "unsloth/Qwen3-14B-GGUF", &["Q5_K_M"], &modelos, &p).is_none());
    assert!(crate::descargas::es_cuant("Qwen3-14B-UD-Q4_K_XL-00001-of-00002.gguf", &["UD-Q4_K_XL"]) && !crate::descargas::es_cuant("Qwen3-14B-Q4_K_M.gguf", &["Q5_K_M"]));
    assert!(crate::descargas::otra_cuant("Qwen3-14B-Q4_K_M.gguf", &["Q5_K_M"]) && !crate::descargas::otra_cuant("m-00001-of-00002.gguf", &["Q5_K_M"]) && !crate::descargas::otra_cuant("Qwen3-14B-Q5_K_M.gguf", &["Q5_K_M"]));
    // Otro modelo, o un archivo incompleto: no se comparte.
    assert!(crate::descargas::compartir_de_colomboracle(&cfg, "unsloth/Qwen3.5-9B-GGUF", &["Q4_K_M"], &modelos, &p).is_none());
    std::fs::OpenOptions::new().write(true).open(&origen).unwrap().set_len(10).unwrap();
    let _ = std::fs::remove_file(&r);
    assert!(crate::descargas::compartir_de_colomboracle(&cfg, "unsloth/Qwen3-14B-GGUF", &["Q4_K_M"], &modelos, &p).is_none());
    let _ = std::fs::remove_dir_all(&d);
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
    let _turno = AMBIENTE.lock().unwrap_or_else(|e| e.into_inner());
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
    // Nunca borrar los modelos de verdad: solo la carpeta temporal de la prueba.
    let modelos = crate::config::carpeta_modelos();
    assert!(modelos.starts_with(&base), "la prueba iba a borrar {} (fuera de la carpeta temporal)", modelos.display());
    std::fs::remove_dir_all(modelos).unwrap();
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

/// Servidor de prueba para el descargador por pedazos: entiende «Range: bytes=a-b»,
/// redirige a un "CDN" y corta una de cada tres respuestas a la mitad.
fn servidor_por_rangos(datos: Vec<u8>) -> (u16, Arc<Mutex<u32>>) {
    use std::io::{BufRead, BufReader};
    let l = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
    let puerto = l.local_addr().unwrap().port();
    let pedidos = Arc::new(Mutex::new(0u32));
    let reg = pedidos.clone();
    std::thread::spawn(move || {
        for (n, s) in l.incoming().enumerate() {
            let Ok(mut s) = s else { continue };
            let datos = datos.clone();
            let reg = reg.clone();
            std::thread::spawn(move || {
                let mut r = BufReader::new(s.try_clone().unwrap());
                let mut linea = String::new();
                if r.read_line(&mut linea).is_err() { return; }
                let ruta = linea.split_whitespace().nth(1).unwrap_or("").to_string();
                let mut rango: Option<(usize, Option<usize>)> = None;
                loop {
                    let mut h = String::new();
                    if r.read_line(&mut h).is_err() || h.trim().is_empty() { break; }
                    if let Some(v) = h.to_lowercase().strip_prefix("range: bytes=") {
                        let (a, b) = v.trim().split_once('-').unwrap_or((v.trim(), ""));
                        rango = Some((a.parse().unwrap_or(0), b.parse().ok()));
                    }
                }
                if ruta.starts_with("/modelo") {
                    let _ = write!(s, "HTTP/1.1 302 Found\r\nLocation: /cdn{ruta}\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
                    return;
                }
                *reg.lock().unwrap() += 1;
                let total = datos.len();
                let (a, b) = match rango { Some((a, b)) => (a, b.unwrap_or(total - 1).min(total - 1)), None => (0, total - 1) };
                let cuerpo = &datos[a..=b];
                let _ = write!(s, "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes {a}-{b}/{total}\r\nAccept-Ranges: bytes\r\nContent-Length: {}\r\nConnection: close\r\n\r\n", cuerpo.len());
                let corte = if n % 3 == 1 { cuerpo.len() / 2 } else { cuerpo.len() };
                let _ = s.write_all(&cuerpo[..corte]);
            });
        }
    });
    (puerto, pedidos)
}

fn sha_hex(d: &[u8]) -> String {
    use sha2::Digest;
    sha2::Sha256::digest(d).iter().map(|b| format!("{b:02x}")).collect()
}

#[test]
fn descargador_por_pedazos_adopta_y_termina_lo_viejo() {
    let datos: Vec<u8> = (0..5_000_000u32).map(|i| (i * 13 % 251) as u8).collect();
    let (puerto, pedidos) = servidor_por_rangos(datos.clone());
    let raiz = std::env::temp_dir().join(format!("kalesa_pedazos_{}", std::process::id()));
    let _ = std::fs::remove_dir_all(&raiz);
    let archivo = |nombre: &str| crate::descargas::Archivo {
        nombre: nombre.into(),
        url: format!("http://127.0.0.1:{puerto}/modelo/{nombre}"),
        tamano: datos.len() as u64,
        sha256: sha_hex(&datos),
    };
    let p: crate::descargas::Compartido = Default::default();

    // 1. Descarga nueva, con cortes: llega completa y verificada.
    crate::descargas::bajar_verificado(&raiz, "repo__a", "A", &[archivo("a.gguf")], &p, "Modelo").unwrap();
    assert_eq!(std::fs::read(raiz.join("repo__a").join("a.gguf")).unwrap(), datos);

    // 2. Un archivo que ya estaba completo (bajado con la versión anterior) se adopta sin pedir nada.
    std::fs::create_dir_all(raiz.join("repo__b")).unwrap();
    std::fs::write(raiz.join("repo__b").join("b.gguf"), &datos).unwrap();
    let antes = *pedidos.lock().unwrap();
    crate::descargas::bajar_verificado(&raiz, "repo__b", "B", &[archivo("b.gguf")], &p, "Modelo").unwrap();
    assert_eq!(*pedidos.lock().unwrap(), antes, "no debe volver a descargar lo que ya está");
    let store = kalesa_descargas::Store::open(&raiz).unwrap();
    assert!(store.get_installed("repo__b").unwrap().is_some());

    // 3. Un .part de la versión anterior se termina (no se tira lo bajado).
    std::fs::create_dir_all(raiz.join("repo__c")).unwrap();
    std::fs::write(raiz.join("repo__c").join("c.part"), &datos[..2_000_000]).unwrap();
    crate::descargas::bajar_verificado(&raiz, "repo__c", "C", &[archivo("c.gguf")], &p, "Modelo").unwrap();
    assert_eq!(std::fs::read(raiz.join("repo__c").join("c.gguf")).unwrap(), datos);
    assert!(!raiz.join("repo__c").join("c.part").exists());
    let _ = std::fs::remove_dir_all(&raiz);
}

#[test]
fn mudanza_mueve_y_retoma() {
    let base = std::env::temp_dir().join(format!("kalesa_mudanza_{}", std::process::id()));
    let _ = std::fs::remove_dir_all(&base);
    let (vieja, nueva) = (base.join("vieja"), base.join("nueva"));
    let grande: Vec<u8> = (0..3_000_000u32).map(|i| (i % 253) as u8).collect();
    std::fs::create_dir_all(vieja.join("modelos/repo__x")).unwrap();
    std::fs::create_dir_all(vieja.join("llama/bin")).unwrap();
    std::fs::write(vieja.join("modelos/repo__x/m.gguf"), &grande).unwrap();
    std::fs::write(vieja.join("modelos/installed.json"), b"{}").unwrap();
    std::fs::write(vieja.join("llama/bin/llama-server.exe"), b"exe").unwrap();
    // Una mudanza anterior que se cortó: el destino ya tiene parte de los modelos,
    // así que no se puede renombrar la carpeta entera y se copia archivo por archivo.
    std::fs::create_dir_all(nueva.join("modelos/repo__x")).unwrap();
    std::fs::write(nueva.join("modelos/installed.json"), b"{}").unwrap();
    let p: crate::descargas::Compartido = Default::default();
    crate::mudanza::mover(&vieja, &nueva, &p).unwrap();
    assert_eq!(std::fs::read(nueva.join("modelos/repo__x/m.gguf")).unwrap(), grande);
    assert_eq!(std::fs::read(nueva.join("llama/bin/llama-server.exe")).unwrap(), b"exe");
    assert!(!vieja.join("modelos").exists() && !vieja.join("llama").exists(), "el origen queda vacío");
    assert!(crate::mudanza::mover(&nueva, &nueva.join("modelos").join("x"), &p).is_err(), "no dentro de sí misma");
    let _ = std::fs::remove_dir_all(&base);
}

#[test]
fn celular_importa_modelo_y_motor() {
    use crate::celular::{Destino, Esperado, Pedido};
    use sha2::{Digest, Sha256};
    let _turno = AMBIENTE.lock().unwrap_or_else(|e| e.into_inner());
    let base_dir = std::env::temp_dir().join(format!("kalesa_celular_{}", std::process::id()));
    let _ = std::fs::remove_dir_all(&base_dir);
    unsafe { std::env::set_var("LOCALAPPDATA", &base_dir); }
    assert!(crate::config::raiz_datos().starts_with(&base_dir));
    let sha = |d: &[u8]| Sha256::digest(d).iter().map(|b| format!("{b:02x}")).collect::<String>();

    let parte1: Vec<u8> = (0..1_300_000u32).map(|i| (i % 251) as u8).collect();
    let parte2: Vec<u8> = (0..900_000u32).map(|i| (i % 239) as u8).collect();
    let motor = {
        let mut z = zip::ZipWriter::new(std::io::Cursor::new(Vec::new()));
        z.start_file("llama-server.exe", zip::write::SimpleFileOptions::default()).unwrap();
        z.write_all(b"exe falso").unwrap();
        z.finish().unwrap().into_inner()
    };
    let esperado = |nombre: &str, d: &[u8], destino| Esperado { nombre: nombre.into(), url: format!("https://ejemplo.invalid/{nombre}"), tamano: d.len() as u64, sha256: sha(d), destino };
    let pedido = Pedido {
        repo: "u/prueba-GGUF".into(),
        nombre_modelo: "Prueba".into(),
        archivos: vec![
            esperado("m-00001-of-00002.gguf", &parte1, Destino::Modelo),
            esperado("m-00002-of-00002.gguf", &parte2, Destino::Modelo),
            esperado("llama-b1-bin-win-vulkan-x64.zip", &motor, Destino::Motor),
        ],
    };
    std::fs::write(crate::config::raiz_datos().join("celular.json"), serde_json::to_vec(&pedido).unwrap()).unwrap();
    let mut cfg = Config::default();
    cfg.modelo = "personalizado".into();
    cfg.repo_personalizado = "u/prueba-GGUF".into();
    let descargas_dir = base_dir.join("Descargas");
    std::fs::create_dir_all(&descargas_dir).unwrap();
    let poner = |n: &str, d: &[u8]| { let r = descargas_dir.join(n); std::fs::write(&r, d).unwrap(); r };
    let prog = Default::default();

    // Dañado: no se instala y el archivo queda donde estaba.
    let mut danada = parte2.clone();
    danada[123_456] ^= 0xFF;
    let r = poner("m-00002-of-00002.gguf", &danada);
    assert!(crate::celular::importar(&cfg, &r, true, &prog).unwrap_err().contains("SHA-256"));
    assert!(r.exists());
    // Desconocido: igual.
    let otro = poner("otra-cosa.gguf", b"hola");
    assert!(crate::celular::importar(&cfg, &otro, true, &prog).is_err());
    assert!(otro.exists());

    // La parte 2 bien (con el nombre cambiado por el celular: se reconoce por tamaño).
    let r = poner("m-00002-of-00002 (1).gguf", &parte2);
    crate::celular::importar(&cfg, &r, true, &prog).unwrap();
    assert!(!r.exists(), "mismo disco: se mueve");
    assert!(crate::celular::modelo_completo("u/prueba-GGUF", &[]).is_none(), "falta la parte 1");
    crate::celular::importar(&cfg, &poner("m-00001-of-00002.gguf", &parte1), true, &prog).unwrap();
    assert!(!crate::celular::TODO_LISTO.load(std::sync::atomic::Ordering::SeqCst), "falta el motor");
    let m = crate::celular::importar(&cfg, &poner("llama-b1-bin-win-vulkan-x64.zip", &motor), true, &prog).unwrap();
    assert!(m.contains("Ya está todo"), "{m}");

    let primera = crate::celular::modelo_completo("u/prueba-GGUF", &[]).expect("modelo completo");
    // Sin comprobar: un archivo corto se rechaza igual (el tamaño sí se revisa).
    let corto = poner("m-00001-of-00002.gguf", &parte1[..1000]);
    assert!(crate::celular::importar(&cfg, &corto, false, &prog).is_err());
    assert_eq!(std::fs::read(&primera).unwrap(), parte1);
    assert!(crate::descargas::buscar_server(&crate::config::carpeta_llama()).is_some());
    assert!(crate::celular::TODO_LISTO.swap(false, std::sync::atomic::Ordering::SeqCst));
    // bajar_modelo ya no necesita internet para este repositorio.
    let p = crate::descargas::bajar_modelo("u/prueba-GGUF", &["Q4_K_M"], &Default::default()).unwrap();
    assert_eq!(p, primera);
    assert!(base_dir.starts_with(std::env::temp_dir()));
    let _ = std::fs::remove_dir_all(&base_dir);
}
