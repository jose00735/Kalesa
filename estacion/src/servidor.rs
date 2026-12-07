//! Arranca llama-server con los mejores parámetros para el equipo y lo vigila.
use crate::config::{Config, PUERTO_LLAMA};
use crate::descargas::{leer_gguf, tamano_modelo};
use crate::estado::{Estado, Fase};
use std::io::{BufRead, BufReader};
use std::path::{Path, PathBuf};
use std::process::{Child, Command, Stdio};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

pub type Proceso = Arc<Mutex<Option<Child>>>;

/// Cuántas capas de "expertos" del MoE van a la RAM para que el resto quepa en la VRAM.
pub fn estimar_cpu_moe(tamano: u64, vram: u64, capas: u32) -> u32 {
    let reserva: u64 = 2_700 << 20; // caché de contexto q8, búferes de cálculo y el escritorio
    let presupuesto = vram.saturating_sub(reserva);
    if tamano <= presupuesto || capas == 0 { return 0; }
    let sobra = (tamano - presupuesto) as f64 / tamano as f64;
    (((capas as f64) * sobra / 0.92).ceil() as u32 + 1).min(capas)
}

/// Modelos densos (sin expertos): cuántas capas caben en la VRAM; el resto lo atiende el procesador.
pub fn estimar_capas_gpu(tamano: u64, vram: u64, capas: u32) -> Option<u32> {
    let reserva: u64 = 2_700 << 20;
    let presupuesto = vram.saturating_sub(reserva);
    if tamano <= presupuesto || capas == 0 || vram == 0 { return None; }
    Some(((capas as f64) * presupuesto as f64 / tamano as f64 * 0.95).floor() as u32)
}

pub fn argumentos(modelo: &Path, cfg: &Config, nucleos: usize, moe: bool, n_cpu_moe: u32, capas_gpu: Option<u32>) -> Vec<String> {
    let mut a: Vec<String> = vec![
        "-m".into(), modelo.display().to_string(),
        "--host".into(), "127.0.0.1".into(), "--port".into(), PUERTO_LLAMA.to_string(),
        "-ngl".into(), capas_gpu.map(|n| n.to_string()).unwrap_or_else(|| "999".into()),
        // Una sola conversación a la vez: la memoria de contexto no se reparte en dos (la mitad
        // de caché en la GPU) y cada pedido cae donde quedó el anterior, así llama-server
        // reutiliza lo ya leído (instrucciones y herramientas) en vez de leerlo otra vez.
        // `contexto` era el total para dos; cada conversación conserva el mismo tamaño.
        "-c".into(), (cfg.contexto / 2).max(8192).to_string(),
        "-np".into(), "1".into(),
        "-fa".into(), "on".into(),
        "-ctk".into(), "q8_0".into(), "-ctv".into(), "q8_0".into(),
        "-t".into(), nucleos.to_string(),
        // Lotes de 512: búferes de cálculo más pequeños en la GPU (lo que hacía rebasar los 16 GB).
        "-b".into(), "512".into(), "-ub".into(), "512".into(),
        "--jinja".into(),
    ];
    if moe && n_cpu_moe > 0 { a.push("--n-cpu-moe".into()); a.push(n_cpu_moe.to_string()); }
    a
}

fn sin_ventana(c: &mut Command) {
    #[cfg(windows)]
    { use std::os::windows::process::CommandExt; c.creation_flags(0x0800_0000); }
    #[cfg(not(windows))]
    let _ = c;
}

pub fn detener(p: &Proceso) {
    if let Ok(mut g) = p.lock() {
        if let Some(mut c) = g.take() { let _ = c.kill(); let _ = c.wait(); }
    }
}

fn salud() -> bool {
    ureq::get(&format!("http://127.0.0.1:{PUERTO_LLAMA}/health"))
        .timeout(Duration::from_secs(3)).call().map(|r| r.status() == 200).unwrap_or(false)
}

fn sin_memoria(log: &[String]) -> bool {
    log.iter().rev().take(80).any(|l| {
        let l = l.to_lowercase();
        l.contains("out of memory") || l.contains("outofdevicememory") || l.contains("failed to allocate")
            || l.contains("unable to allocate") || l.contains("erroroutofdevicememory")
    })
}

/// Hilo principal del servidor: intenta, mide y, si falta memoria, pasa más expertos a la RAM.
pub fn iniciar(exe: PathBuf, modelo: PathBuf, est: Arc<Mutex<Estado>>, proc_: Proceso, despertar: impl Fn() + Send + 'static) {
    std::thread::spawn(move || {
        let (cfg, equipo) = { let e = est.lock().unwrap(); (e.config.clone(), e.equipo.clone()) };
        let (arq, capas, moe) = leer_gguf(&modelo).unwrap_or_default();
        let tam = tamano_modelo(&modelo);
        let mut n = cfg.n_cpu_moe.unwrap_or_else(|| if moe { estimar_cpu_moe(tam, equipo.vram, capas) } else { 0 });
        let mut ngl = if moe { None } else { estimar_capas_gpu(tam, equipo.vram, capas) };
        for intento in 1..=8 {
            {
                let mut e = est.lock().unwrap();
                e.fase = Fase::Iniciando;
                e.registro(format!("Intento {intento}: {arq}, {capas} capas, MoE: {}, expertos en RAM: {n}, capas en GPU: {}", if moe { "sí" } else { "no" },
                    ngl.map(|g| g.to_string()).unwrap_or_else(|| "todas".into())));
            }
            despertar();
            let mut c = Command::new(&exe);
            c.args(argumentos(&modelo, &cfg, equipo.nucleos, moe, n, ngl))
                .current_dir(exe.parent().unwrap_or(Path::new(".")))
                .stdout(Stdio::piped()).stderr(Stdio::piped()).stdin(Stdio::null());
            sin_ventana(&mut c);
            let mut hijo = match c.spawn() {
                Ok(h) => h,
                Err(err) => { est.lock().unwrap().falla(format!("No se pudo abrir llama-server: {err}")); despertar(); return; }
            };
            for salida in [hijo.stdout.take().map(|s| Box::new(s) as Box<dyn std::io::Read + Send>),
                           hijo.stderr.take().map(|s| Box::new(s) as Box<dyn std::io::Read + Send>)].into_iter().flatten() {
                let est2 = est.clone();
                std::thread::spawn(move || {
                    for l in BufReader::new(salida).lines().map_while(Result::ok) {
                        if let Ok(mut e) = est2.lock() { e.registro(l); }
                    }
                });
            }
            *proc_.lock().unwrap() = Some(hijo);
            let inicio = Instant::now();
            let mut listo = false;
            loop {
                std::thread::sleep(Duration::from_millis(700));
                let vivo = proc_.lock().unwrap().as_mut().map(|h| matches!(h.try_wait(), Ok(None))).unwrap_or(false);
                if !vivo { break; }
                if salud() { listo = true; break; }
                if inicio.elapsed() > Duration::from_secs(900) { break; }
            }
            if listo {
                let tps = medir();
                {
                    let mut e = est.lock().unwrap();
                    e.config.n_cpu_moe = if moe { Some(n) } else { None };
                    e.config.tps_medido = tps;
                    e.config.guardar();
                    e.fase = Fase::Corriendo;
                    e.registro(match tps { Some(t) => format!("Listo · {t:.1} tokens por segundo"), None => "Listo".into() });
                }
                despertar();
                return;
            }
            detener(&proc_);
            let falta = { let e = est.lock().unwrap(); sin_memoria(&e.log) };
            if moe && falta && n < capas {
                n = (n + 4).min(capas);
                est.lock().unwrap().registro(format!("Faltó memoria de video: pruebo con {n} capas de expertos en la RAM"));
                continue;
            }
            if !moe && falta && ngl.unwrap_or(capas) > 4 {
                let g = ngl.unwrap_or(capas).saturating_sub(4);
                ngl = Some(g);
                est.lock().unwrap().registro(format!("Faltó memoria de video: pruebo con {g} capas en la GPU y el resto en el procesador"));
                continue;
            }
            est.lock().unwrap().falla(if falta {
                "No cupo en la memoria. Prueba un modelo más pequeño o reduce el contexto.".into()
            } else {
                "llama-server se cerró. Mira el registro en Avanzado.".into()
            });
            despertar();
            return;
        }
    });
}

/// Pide un texto corto y devuelve la velocidad que reporta llama-server.
pub fn medir() -> Option<f64> {
    let cuerpo = serde_json::json!({
        "messages": [{"role": "user", "content": "Escribe en español tres consejos cortos para un salón de uñas."}],
        "max_tokens": 160,
        "chat_template_kwargs": {"enable_thinking": false}
    });
    let r: serde_json::Value = ureq::post(&format!("http://127.0.0.1:{PUERTO_LLAMA}/v1/chat/completions"))
        .timeout(Duration::from_secs(180)).send_json(cuerpo).ok()?.into_json().ok()?;
    r["timings"]["predicted_per_second"].as_f64()
}
