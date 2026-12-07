//! Lo que el modelo está escribiendo, en vivo.
//!
//! La pasarela le pide a llama-server la respuesta por partes (`stream`), aunque el teléfono
//! la quiera completa: así la ventana muestra cada palabra según llega (y lo que el modelo
//! "piensa", y las herramientas que pide). Al teléfono se le entrega lo mismo de siempre:
//! si pidió la respuesta completa, se arma aquí con las partes; si pidió partes, pasan tal cual.
//! Cada pedido deja su rastro en el registro: cuánto tardó en leer el pedido, en dar la primera
//! palabra, cuántas escribió y por qué terminó.
use crate::config::PUERTO_LLAMA;
use crate::estado::Estado;
use serde_json::{json, Value};
use std::io::{BufRead, BufReader, Read};
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};
use tiny_http::{Header, Response};

pub type Despertar = Arc<dyn Fn() + Send + Sync>;
pub type Respuesta = Response<Box<dyn Read + Send>>;

static SIGUIENTE: AtomicU64 = AtomicU64::new(1);
/// Cuántos pedidos terminados se siguen mostrando.
const GUARDADOS: usize = 4;

#[derive(Clone, Debug, PartialEq)]
pub enum Etapa { Esperando, Leyendo(u64, u64), Pensando, Escribiendo, Herramienta, Listo, Fallo, Cancelado }

#[derive(Clone, Debug, Default)]
pub struct Llamada { pub id: String, pub nombre: String, pub argumentos: String }

#[derive(Clone, Debug)]
pub struct Sesion {
    pub id: u64,
    pub origen: String,
    pub pedido: String,
    pub inicio: Instant,
    pub etapa: Etapa,
    pub primer_texto: Option<Duration>,
    pub razonamiento: String,
    pub texto: String,
    pub herramientas: Vec<Llamada>,
    pub tokens: u64,
    pub duracion: Option<Duration>,
    pub motivo: String,
    pub tps: Option<f64>,
    pub cancelar: Arc<AtomicBool>,
}

impl Sesion {
    pub fn activa(&self) -> bool { self.duracion.is_none() }
    pub fn transcurrido(&self) -> Duration { self.duracion.unwrap_or_else(|| self.inicio.elapsed()) }
    /// Velocidad: la que reporta llama-server al final, o la estimada mientras escribe.
    pub fn velocidad(&self) -> Option<f64> {
        self.tps.or_else(|| {
            let desde = self.primer_texto?;
            let s = self.transcurrido().saturating_sub(desde).as_secs_f64();
            (s > 1.0 && self.tokens > 1).then(|| self.tokens as f64 / s)
        })
    }
}

fn cortar(s: &str, n: usize) -> String {
    let s = s.split_whitespace().collect::<Vec<_>>().join(" ");
    if s.chars().count() <= n { s } else { format!("{}…", s.chars().take(n).collect::<String>()) }
}

/// Lo último que escribió quien pide (para reconocer el pedido).
fn resumen_pedido(v: &Value) -> String {
    let ultimo = v["messages"].as_array().and_then(|m| m.iter().rev().find(|x| x["role"] == "user")).map(|m| &m["content"]);
    let texto = match ultimo {
        Some(Value::String(s)) => s.clone(),
        Some(Value::Array(partes)) => partes.iter().filter_map(|p| p["text"].as_str()).collect::<Vec<_>>().join(" "),
        _ => String::new(),
    };
    cortar(&texto, 160)
}

/// El seguimiento de un pedido: arma la respuesta y actualiza la ventana.
struct Seguimiento {
    est: Arc<Mutex<Estado>>,
    despertar: Despertar,
    id: u64,
    inicio: Instant,
    ultimo_aviso: Instant,
    ultimo_registro: Instant,
    cancelar: Arc<AtomicBool>,
    cerrado: bool,
    // la respuesta armada
    rid: String,
    modelo: String,
    creado: u64,
    contenido: String,
    razonamiento: String,
    llamadas: Vec<Llamada>,
    motivo: Option<String>,
    usage: Value,
    timings: Value,
    leido: bool,
}

impl Seguimiento {
    fn nuevo(est: Arc<Mutex<Estado>>, despertar: Despertar, origen: &str, pedido: &Value) -> Seguimiento {
        let id = SIGUIENTE.fetch_add(1, Ordering::SeqCst);
        let cancelar = Arc::new(AtomicBool::new(false));
        let herramientas = pedido["tools"].as_array().map(|t| t.len()).unwrap_or(0);
        let mensajes = pedido["messages"].as_array().map(|t| t.len()).unwrap_or(0);
        let maximo = pedido["max_tokens"].as_u64().map(|m| format!(", máximo {m} tokens")).unwrap_or_default();
        let resumen = resumen_pedido(pedido);
        {
            let mut e = est.lock().unwrap();
            e.registro(format!("→ Pedido #{id} ({origen}): {mensajes} mensajes, {herramientas} herramientas{maximo}. «{}»", cortar(&resumen, 90)));
            e.en_vivo.push(Sesion {
                id, origen: origen.into(), pedido: resumen, inicio: Instant::now(), etapa: Etapa::Esperando,
                primer_texto: None, razonamiento: String::new(), texto: String::new(), herramientas: Vec::new(),
                tokens: 0, duracion: None, motivo: String::new(), tps: None, cancelar: cancelar.clone(),
            });
            // Se quedan los activos y los últimos terminados.
            let terminados = e.en_vivo.iter().filter(|s| !s.activa()).count();
            if terminados > GUARDADOS {
                let mut sobran = terminados - GUARDADOS;
                e.en_vivo.retain(|s| if !s.activa() && sobran > 0 { sobran -= 1; false } else { true });
            }
        }
        despertar();
        let ahora = Instant::now();
        Seguimiento {
            est, despertar, id, inicio: ahora, ultimo_aviso: ahora, ultimo_registro: ahora, cancelar, cerrado: false,
            rid: String::new(), modelo: String::new(), creado: 0, contenido: String::new(), razonamiento: String::new(),
            llamadas: Vec::new(), motivo: None, usage: Value::Null, timings: Value::Null, leido: false,
        }
    }

    fn cancelado(&self) -> bool { self.cancelar.load(Ordering::SeqCst) }

    fn con_sesion(&self, f: impl FnOnce(&mut Sesion)) {
        if let Ok(mut e) = self.est.lock() {
            if let Some(s) = e.en_vivo.iter_mut().find(|s| s.id == self.id) { f(s); }
        }
    }

    fn registro(&self, l: String) {
        if let Ok(mut e) = self.est.lock() { e.registro(l); }
    }

    /// Una línea de la respuesta por partes (SSE) de llama-server.
    fn linea(&mut self, l: &str) {
        let Some(datos) = l.trim().strip_prefix("data:") else { return };
        let datos = datos.trim();
        if datos.is_empty() || datos == "[DONE]" { return; }
        let Ok(v) = serde_json::from_str::<Value>(datos) else { return };
        self.trozo(&v);
    }

    fn trozo(&mut self, v: &Value) {
        if let Some(s) = v["id"].as_str() { self.rid = s.into(); }
        if let Some(s) = v["model"].as_str() { self.modelo = s.into(); }
        if let Some(n) = v["created"].as_u64() { self.creado = n; }
        if !v["usage"].is_null() { self.usage = v["usage"].clone(); }
        if !v["timings"].is_null() { self.timings = v["timings"].clone(); }
        let t = self.inicio.elapsed();
        // Mientras lee el pedido (prompt), llama-server avisa cuánto lleva.
        if let (Some(hecho), Some(total)) = (v["prompt_progress"]["processed"].as_u64(), v["prompt_progress"]["total"].as_u64()) {
            if !self.leido {
                self.con_sesion(|s| s.etapa = Etapa::Leyendo(hecho, total));
                if hecho >= total {
                    self.leido = true;
                    self.registro(format!("  #{} leyó el pedido ({total} tokens) en {:.0} s", self.id, t.as_secs_f64()));
                } else if self.ultimo_registro.elapsed() > Duration::from_secs(20) {
                    self.ultimo_registro = Instant::now();
                    self.registro(format!("  #{} sigue leyendo el pedido: {hecho} de {total} tokens ({:.0} s)", self.id, t.as_secs_f64()));
                }
            }
        }
        let Some(c) = v["choices"].get(0) else { return self.avisar(false) };
        let d = &c["delta"];
        let mut nuevo = String::new();
        let mut pensado = String::new();
        if let Some(s) = d["content"].as_str() { nuevo.push_str(s); }
        if let Some(s) = d["reasoning_content"].as_str() { pensado.push_str(s); }
        let mut uso_herramienta = false;
        if let Some(tc) = d["tool_calls"].as_array() {
            for x in tc {
                let i = x["index"].as_u64().unwrap_or(0) as usize;
                while self.llamadas.len() <= i { self.llamadas.push(Llamada::default()); }
                let ll = &mut self.llamadas[i];
                if let Some(s) = x["id"].as_str() { ll.id = s.into(); }
                if let Some(s) = x["function"]["name"].as_str() { ll.nombre.push_str(s); }
                if let Some(s) = x["function"]["arguments"].as_str() { ll.argumentos.push_str(s); }
                uso_herramienta = true;
            }
        }
        if let Some(m) = c["finish_reason"].as_str() { self.motivo = Some(m.into()); }
        let hubo = !nuevo.is_empty() || !pensado.is_empty() || uso_herramienta;
        if hubo {
            self.contenido.push_str(&nuevo);
            self.razonamiento.push_str(&pensado);
            let primera = self.con_sesion_primera(t);
            if primera {
                self.leido = true;
                self.registro(format!("  #{} empezó a escribir a los {:.1} s", self.id, t.as_secs_f64()));
            }
            let llamadas = uso_herramienta.then(|| self.llamadas.clone());
            self.con_sesion(|s| {
                s.texto.push_str(&nuevo);
                s.razonamiento.push_str(&pensado);
                s.tokens += 1;
                if let Some(ll) = llamadas { s.herramientas = ll; }
                s.etapa = if uso_herramienta { Etapa::Herramienta } else if !nuevo.is_empty() { Etapa::Escribiendo } else { Etapa::Pensando };
            });
        }
        self.avisar(false);
    }

    /// Marca la primera palabra; true si lo era.
    fn con_sesion_primera(&self, t: Duration) -> bool {
        let mut primera = false;
        self.con_sesion(|s| if s.primer_texto.is_none() { s.primer_texto = Some(t); primera = true; });
        primera
    }

    /// Repinta la ventana como mucho 8 veces por segundo.
    fn avisar(&mut self, ya: bool) {
        if ya || self.ultimo_aviso.elapsed() > Duration::from_millis(120) {
            self.ultimo_aviso = Instant::now();
            (self.despertar)();
        }
    }

    fn cerrar(&mut self, etapa: Etapa, motivo: String) {
        if self.cerrado { return; }
        self.cerrado = true;
        let dur = self.inicio.elapsed();
        let tps = self.timings["predicted_per_second"].as_f64();
        let fichas = self.timings["predicted_n"].as_u64();
        let leidos = self.timings["prompt_n"].as_u64();
        let mut tokens = 0;
        self.con_sesion(|s| {
            s.etapa = etapa.clone();
            s.duracion = Some(dur);
            s.motivo = motivo.clone();
            s.tps = tps;
            if let Some(n) = fichas { s.tokens = n; }
            tokens = s.tokens;
        });
        let detalle = [
            Some(format!("{tokens} tokens")),
            tps.map(|t| format!("{t:.1} tokens/s")),
            leidos.map(|n| format!("pedido de {n} tokens")),
            (!self.llamadas.is_empty()).then(|| format!("herramientas: {}", self.llamadas.iter().map(|l| l.nombre.as_str()).collect::<Vec<_>>().join(", "))),
        ].into_iter().flatten().collect::<Vec<_>>().join(", ");
        let l = match etapa {
            Etapa::Listo => format!("✓ #{} terminó en {:.1} s: {detalle} (motivo: {motivo})", self.id, dur.as_secs_f64()),
            Etapa::Cancelado => format!("■ #{} detenido desde la estación a los {:.1} s ({detalle})", self.id, dur.as_secs_f64()),
            _ => format!("✗ #{} falló a los {:.1} s: {motivo}", self.id, dur.as_secs_f64()),
        };
        self.registro(l);
        self.avisar(true);
    }

    /// La respuesta completa, como si llama-server la hubiera dado de una vez.
    fn completa(&self) -> Value {
        let mut msg = json!({"role": "assistant", "content": if self.contenido.is_empty() && !self.llamadas.is_empty() { Value::Null } else { Value::String(self.contenido.clone()) }});
        if !self.razonamiento.is_empty() { msg["reasoning_content"] = Value::String(self.razonamiento.clone()); }
        if !self.llamadas.is_empty() {
            msg["tool_calls"] = Value::Array(self.llamadas.iter().map(|l| json!({
                "id": l.id, "type": "function", "function": {"name": l.nombre, "arguments": l.argumentos}
            })).collect());
        }
        let mut r = json!({
            "id": self.rid, "object": "chat.completion", "created": self.creado, "model": self.modelo,
            "choices": [{"index": 0, "message": msg, "finish_reason": self.motivo.clone().unwrap_or_else(|| "stop".into())}],
        });
        if !self.usage.is_null() { r["usage"] = self.usage.clone(); }
        if !self.timings.is_null() { r["timings"] = self.timings.clone(); }
        r
    }
}

impl Drop for Seguimiento {
    fn drop(&mut self) {
        // Si el teléfono colgó a mitad de camino, queda anotado.
        if !self.cerrado { self.cerrar(Etapa::Fallo, "la conexión se cerró antes de terminar".into()); }
    }
}

fn json_resp(code: u16, v: Value) -> Respuesta {
    Response::from_data(v.to_string().into_bytes()).with_status_code(code)
        .with_header(Header::from_bytes("Content-Type", "application/json; charset=utf-8").unwrap()).boxed()
}

/// Atiende un `/v1/chat/completions` mostrando en vivo lo que el modelo escribe.
pub fn chat(cuerpo: &[u8], origen: &str, est: Arc<Mutex<Estado>>, despertar: Despertar) -> Respuesta {
    chat_en(&format!("http://127.0.0.1:{PUERTO_LLAMA}"), cuerpo, origen, est, despertar)
}

fn chat_en(base: &str, cuerpo: &[u8], origen: &str, est: Arc<Mutex<Estado>>, despertar: Despertar) -> Respuesta {
    let Ok(mut pedido) = serde_json::from_slice::<Value>(cuerpo) else {
        return json_resp(400, json!({"error": "El pedido no es JSON válido"}));
    };
    let quiere_partes = pedido["stream"].as_bool() == Some(true);
    let mut seg = Seguimiento::nuevo(est, despertar, origen, &pedido);
    pedido["stream"] = Value::Bool(true);
    if !quiere_partes {
        // Solo cuando la respuesta se arma aquí: así el teléfono no recibe partes que no espera.
        pedido["stream_options"] = json!({"include_usage": true});
        pedido["return_progress"] = Value::Bool(true);
    }
    let agente = ureq::AgentBuilder::new().timeout_connect(Duration::from_secs(5)).timeout_read(Duration::from_secs(900)).build();
    let r = agente.post(&format!("{base}/v1/chat/completions"))
        .set("Content-Type", "application/json").send_string(&pedido.to_string());
    let resp = match r {
        Ok(r) => r,
        Err(ureq::Error::Status(codigo, r)) => {
            let texto = r.into_string().unwrap_or_default();
            seg.cerrar(Etapa::Fallo, format!("llama-server respondió {codigo}: {}", cortar(&texto, 300)));
            return Response::from_data(texto.into_bytes()).with_status_code(codigo)
                .with_header(Header::from_bytes("Content-Type", "application/json; charset=utf-8").unwrap()).boxed();
        }
        Err(e) => {
            seg.cerrar(Etapa::Fallo, format!("el modelo no respondió: {e}"));
            return json_resp(502, json!({"error": format!("El modelo no respondió: {e}")}));
        }
    };
    let lector = BufReader::new(resp.into_reader());
    if quiere_partes {
        return Response::new(200.into(), vec![
            Header::from_bytes("Content-Type", "text/event-stream; charset=utf-8").unwrap(),
            Header::from_bytes("Cache-Control", "no-cache").unwrap(),
        ], Box::new(Grifo { lector, seg, pendiente: Vec::new(), pos: 0, fin: false }) as Box<dyn Read + Send>, None, None);
    }
    let mut lector = lector;
    let mut l = String::new();
    loop {
        if seg.cancelado() {
            seg.cerrar(Etapa::Cancelado, "detenido".into());
            return json_resp(503, json!({"error": "Pedido detenido desde la estación"}));
        }
        l.clear();
        match lector.read_line(&mut l) {
            Ok(0) => break,
            Ok(_) => seg.linea(&l),
            Err(e) => {
                seg.cerrar(Etapa::Fallo, format!("se cortó la lectura: {e}"));
                return json_resp(502, json!({"error": format!("Se cortó la respuesta del modelo: {e}")}));
            }
        }
    }
    let motivo = seg.motivo.clone().unwrap_or_else(|| "fin".into());
    seg.cerrar(Etapa::Listo, motivo);
    json_resp(200, seg.completa())
}

/// Deja pasar las partes al teléfono mientras las anota.
struct Grifo { lector: BufReader<Box<dyn Read + Send + Sync + 'static>>, seg: Seguimiento, pendiente: Vec<u8>, pos: usize, fin: bool }

impl Read for Grifo {
    fn read(&mut self, buf: &mut [u8]) -> std::io::Result<usize> {
        while self.pos >= self.pendiente.len() {
            if self.fin { return Ok(0); }
            if self.seg.cancelado() {
                self.fin = true;
                self.seg.cerrar(Etapa::Cancelado, "detenido".into());
                return Ok(0);
            }
            let mut l = String::new();
            match self.lector.read_line(&mut l) {
                Ok(0) => {
                    self.fin = true;
                    let m = self.seg.motivo.clone().unwrap_or_else(|| "fin".into());
                    self.seg.cerrar(Etapa::Listo, m);
                    return Ok(0);
                }
                Ok(_) => { self.seg.linea(&l); self.pendiente = l.into_bytes(); self.pos = 0; }
                Err(e) => { self.fin = true; self.seg.cerrar(Etapa::Fallo, format!("se cortó la lectura: {e}")); return Err(e); }
            }
        }
        let n = buf.len().min(self.pendiente.len() - self.pos);
        buf[..n].copy_from_slice(&self.pendiente[self.pos..self.pos + n]);
        self.pos += n;
        Ok(n)
    }
}

/// Una pregunta de prueba desde la propia estación (para ver si el modelo responde).
pub fn probar(texto: String, est: Arc<Mutex<Estado>>, despertar: Despertar) {
    std::thread::spawn(move || {
        let cuerpo = json!({
            "messages": [{"role": "user", "content": texto}],
            "max_tokens": 1024,
            "chat_template_kwargs": {"enable_thinking": false}
        });
        let _ = chat(cuerpo.to_string().as_bytes(), "Prueba en la estación", est, despertar);
    });
}

/// Pide detener un pedido en curso (llama-server deja de escribir al cerrarse la conexión).
pub fn detener(est: &Arc<Mutex<Estado>>, id: u64) {
    if let Some(s) = est.lock().unwrap().en_vivo.iter().find(|s| s.id == id) { s.cancelar.store(true, Ordering::SeqCst); }
}

#[cfg(test)]
mod pruebas {
    use super::*;

    fn seguimiento() -> (Seguimiento, Arc<Mutex<Estado>>) {
        let est = Arc::new(Mutex::new(crate::estado::Estado::de_prueba()));
        let pedido = json!({"messages": [{"role": "user", "content": "Hola"}], "tools": [{}]});
        (Seguimiento::nuevo(est.clone(), Arc::new(|| {}), "Teléfono", &pedido), est)
    }

    #[test]
    fn arma_la_respuesta_completa_con_herramientas() {
        let (mut s, est) = seguimiento();
        for l in [
            r#"data: {"id":"c1","model":"q","created":5,"prompt_progress":{"processed":10,"total":40}}"#,
            r#"data: {"choices":[{"index":0,"delta":{"reasoning_content":"Pienso"}}]}"#,
            r#"data: {"choices":[{"index":0,"delta":{"content":"Ho"}}]}"#,
            r#"data: {"choices":[{"index":0,"delta":{"content":"la"}}]}"#,
            r#"data: {"choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"id":"t1","type":"function","function":{"name":"agenda","arguments":"{\"d"}}]}}]}"#,
            r#"data: {"choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"function":{"arguments":"ia\":1}"}}]}}]}"#,
            r#"data: {"choices":[{"index":0,"delta":{},"finish_reason":"tool_calls"}],"timings":{"predicted_per_second":7.5,"predicted_n":5}}"#,
            "data: [DONE]",
        ] { s.linea(l); }
        {
            let e = est.lock().unwrap();
            let v = &e.en_vivo[0];
            assert_eq!((v.texto.as_str(), v.razonamiento.as_str(), v.etapa.clone()), ("Hola", "Pienso", Etapa::Herramienta));
            assert!(v.primer_texto.is_some());
        }
        let r = s.completa();
        assert_eq!(r["choices"][0]["message"]["content"], "Hola");
        assert_eq!(r["choices"][0]["message"]["tool_calls"][0]["function"]["arguments"], "{\"dia\":1}");
        assert_eq!(r["choices"][0]["message"]["tool_calls"][0]["id"], "t1");
        assert_eq!(r["choices"][0]["finish_reason"], "tool_calls");
        s.cerrar(Etapa::Listo, "tool_calls".into());
        let e = est.lock().unwrap();
        assert_eq!((e.en_vivo[0].tps, e.en_vivo[0].tokens), (Some(7.5), 5));
        assert!(e.log.iter().any(|l| l.contains("✓ #") && l.contains("agenda")), "{:?}", e.log);
    }

    /// Un llama-server falso que responde por partes, despacio.
    fn llama_lento() -> String {
        let s = tiny_http::Server::http("127.0.0.1:0").unwrap();
        let base = format!("http://{}", s.server_addr().to_ip().unwrap());
        std::thread::spawn(move || for mut r in s.incoming_requests() {
            let mut b = String::new();
            let _ = r.as_reader().read_to_string(&mut b);
            assert!(b.contains("\"stream\":true"));
            let partes = ["Uno ", "dos ", "tres"].iter().map(|p| format!("data: {{\"choices\":[{{\"index\":0,\"delta\":{{\"content\":\"{p}\"}}}}]}}

"))
                .chain(["data: {\"choices\":[{\"index\":0,\"delta\":{},\"finish_reason\":\"stop\"}]}

data: [DONE]

".to_string()])
                .collect::<Vec<_>>();
            struct Lento(Vec<String>, usize);
            impl Read for Lento {
                fn read(&mut self, buf: &mut [u8]) -> std::io::Result<usize> {
                    let Some(p) = self.0.get(self.1) else { return Ok(0) };
                    std::thread::sleep(Duration::from_millis(60));
                    self.1 += 1;
                    buf[..p.len()].copy_from_slice(p.as_bytes());
                    Ok(p.len())
                }
            }
            let _ = r.respond(Response::new(200.into(), vec![], Lento(partes, 0), None, None));
        });
        base
    }

    #[test]
    fn de_punta_a_punta_completa_y_por_partes() {
        let base = llama_lento();
        let est = Arc::new(Mutex::new(crate::estado::Estado::de_prueba()));
        // El teléfono pide la respuesta completa: se arma aquí.
        let r = chat_en(&base, br#"{"messages":[{"role":"user","content":"cuenta"}]}"#, "Teléfono", est.clone(), Arc::new(|| {}));
        let mut b = String::new();
        r.into_reader().read_to_string(&mut b).unwrap();
        let v: Value = serde_json::from_str(&b).unwrap();
        assert_eq!(v["choices"][0]["message"]["content"], "Uno dos tres");
        // Pidió partes: pasan tal cual, y la ventana las ve.
        let r = chat_en(&base, br#"{"stream":true,"messages":[]}"#, "Teléfono", est.clone(), Arc::new(|| {}));
        let mut b = String::new();
        r.into_reader().read_to_string(&mut b).unwrap();
        assert_eq!(b.matches("data:").count(), 5);
        let e = est.lock().unwrap();
        assert!(e.en_vivo.iter().all(|s| s.etapa == Etapa::Listo && s.texto == "Uno dos tres" && s.tokens == 3), "{:?}", e.en_vivo);
    }

    #[test]
    fn colgar_a_mitad_queda_en_el_registro() {
        let (s, est) = seguimiento();
        drop(s);
        let e = est.lock().unwrap();
        assert_eq!(e.en_vivo[0].etapa, Etapa::Fallo);
        assert!(e.log.iter().any(|l| l.contains("se cerró antes de terminar")));
    }
}
