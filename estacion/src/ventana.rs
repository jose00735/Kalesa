//! Interfaz de la estación (CPUI: se dibuja en la CPU y deja la GPU libre para el modelo).
use crate::config::{self, Config, PUERTO_LAN};
use crate::descargas::{self, CATALOGO};
use crate::estado::{Estado, Fase};
use crate::hw::{self, gb};
use crate::servidor::{self, Proceso};
use cpui::{App, AppControl, Bitmap, Color, FileDialog, FontKind, FontSet, FontSpec, FontStack, IconName, Options, Theme, Ui, Waker, Window};
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};

const AZUL: u32 = 0x133551;
const ORO: u32 = 0x8A6324;
const ORO_CLARO: u32 = 0xBC8743;
const ARENA: u32 = 0xF1E9DF;
const FONDO: u32 = 0xF7F4EF;
const TARJETA: u32 = 0xFFFDF9;
const LINEA: u32 = 0xE6DACB;
const TEXTO: u32 = 0x1E2A3C;
const GRIS: u32 = 0x6E6458;
const TITULO: FontKind = FontKind::Custom(0);

static JOST: &[u8] = include_bytes!("../../app/src/main/res/font/jost_regular.ttf");
static JOST_MEDIA: &[u8] = include_bytes!("../../app/src/main/res/font/jost_medium.ttf");
static JOST_SEMI: &[u8] = include_bytes!("../../app/src/main/res/font/jost_semibold.ttf");
static CORMORANT: &[u8] = include_bytes!("../../app/src/main/res/font/cormorant_semibold.ttf");
static CORMORANT_B: &[u8] = include_bytes!("../../app/src/main/res/font/cormorant_bold.ttf");

fn tema() -> Theme {
    let mut t = Theme::light().with_accent(Color::hex(AZUL)).with_radius(10.0).with_font_size(14.0);
    t.background = Color::hex(FONDO);
    t.surface = Color::hex(TARJETA);
    t.muted = Color::hex(ARENA);
    t.muted_foreground = Color::hex(GRIS);
    t.foreground = Color::hex(TEXTO);
    t.border = Color::hex(LINEA);
    t.border_strong = Color::hex(ORO_CLARO);
    t.ring = Color::hex(ORO_CLARO);
    t.success = Color::hex(0x2F6540);
    t.warning = Color::hex(0x7A5216);
    t.danger = Color::hex(0x9E2F2A);
    t
}

pub fn opciones() -> Options {
    let mut fuentes = FontSet::default();
    fuentes.ui = vec![FontSpec::Bytes(JOST), FontSpec::Bytes(JOST_MEDIA), FontSpec::Bytes(JOST_SEMI)];
    fuentes.add(FontStack::proportional(vec![FontSpec::Bytes(CORMORANT), FontSpec::Bytes(CORMORANT_B)]));
    let t = tema();
    let mut o = Options::new("Kalesa IA · Estación").size(980, 660).min_size(780, 540).themes(t.clone(), t).fonts(fuentes);
    // Corona del kit gráfico: el ícono completo no se lee en la barra de título.
    if let Some(b) = Bitmap::from_rgba(64, 64, include_bytes!("../recursos/ventana-64.rgba").to_vec()) { o = o.icon(b); }
    o
}

fn logo() -> Option<Bitmap> {
    Bitmap::from_rgba(96, 96, include_bytes!("../recursos/logo-96.rgba").to_vec())
}

/// «12.3 MB/s»
fn velocidad(bps: u64) -> String { format!("{:.1} MB/s", bps as f64 / 1_048_576.0) }

/// Tiempo que falta a la velocidad actual.
fn falta(restante: u64, bps: u64) -> String {
    let s = restante / bps.max(1);
    if s >= 3600 { format!("{} h {:02} min", s / 3600, s / 60 % 60) } else if s >= 60 { format!("{} min", s / 60) } else { format!("{s} s") }
}

/// Barra, «x % · a de b · v · faltan t» y el aviso de red, si lo hay.
fn barra(ui: &mut Ui<'_>, g: &descargas::Progreso) {
    let f = if g.total > 0 { g.hecho as f64 / g.total as f64 } else { 0.0 };
    ui.progress(f).w_fill();
    let mut linea = format!("{:.1} % · {} de {}", f * 100.0, gb(g.hecho), gb(g.total));
    if g.bps > 0 {
        linea += &format!(" · {}", velocidad(g.bps));
        if g.total > g.hecho { linea += &format!(" · faltan {}", falta(g.total - g.hecho, g.bps)); }
    }
    ui.text(linea).text_sm().muted();
    if let Some(n) = &g.nota { ui.text(n).text_sm().text_color(Color::hex(0x7A5216)); }
}

#[derive(Clone, Copy, PartialEq, Eq)]
enum Pagina { Inicio, Modelo, Telefono, Equipo, Avanzado }

pub struct Estacion {
    est: Arc<Mutex<Estado>>,
    proceso: Proceso,
    waker: Option<Waker>,
    abrir: bool,
    abierta: bool,
    pagina: Pagina,
    modelo_sel: String,
    repo: String,
    cuant: String,
    contexto: u32,
    autoinicio: bool,
    arrancado: bool,
    aviso: Option<String>,
    cerrar_todo: bool,
    // Llevar el modelo a otra PC
    traslado: descargas::Compartido,
    trasladando: Arc<AtomicBool>,
    resultado: Arc<Mutex<Option<Result<String, String>>>>,
    arrancar_luego: Arc<AtomicBool>,
    paquetes: Option<Vec<(PathBuf, Result<crate::paquete::Ficha, String>)>>,
    ruta_zip: String,
    error_traslado: Option<String>,
    // Ultimate anti crappy internet
    anti: bool,
    aws_llave: String,
    aws_secreto: String,
    aws_region: String,
    probando: Arc<AtomicBool>,
    prueba_aws: Arc<Mutex<Option<Result<String, String>>>>,
    nota_aws: Option<Result<String, String>>,
    // Carpeta de los modelos
    logo: Option<Bitmap>,
    mudanza: descargas::Compartido,
    moviendo: Arc<AtomicBool>,
    fin_mudanza: Arc<Mutex<Option<Result<String, String>>>>,
    mover_lo_que_hay: bool,
    ocupado_datos: Option<u64>,
    // Con el celular
    qrs: std::collections::HashMap<String, Option<Bitmap>>,
    cel_importando: Arc<AtomicBool>,
    cel_avance: descargas::Compartido,
    cel_sin_sha: bool,
    cel_preparando: Arc<AtomicBool>,
    cel_nota: Arc<Mutex<Option<Result<String, String>>>>,
    // En vivo
    prueba: String,
}

impl Estacion {
    pub fn nueva(abrir: bool) -> Estacion {
        let cfg = Config::cargar();
        let equipo = hw::detectar();
        let listo = cfg.archivo_modelo.as_ref().map(|p| std::path::Path::new(p).exists()).unwrap_or(false)
            && descargas::buscar_server(&config::carpeta_llama()).is_some();
        let est = Estado {
            config: cfg.clone(), equipo, fase: if listo { Fase::Detenido } else { Fase::Preparar },
            error: None, progreso: Default::default(), log: Vec::new(), emparejados: 0, mostrar: false, peticiones: 0,
            en_vivo: Vec::new(),
        };
        Estacion {
            est: Arc::new(Mutex::new(est)), proceso: Arc::new(Mutex::new(None)), waker: None, abrir, abierta: false,
            pagina: Pagina::Inicio, modelo_sel: cfg.modelo.clone(), repo: cfg.repo_personalizado.clone(),
            cuant: cfg.cuant_personalizada.clone(), contexto: cfg.contexto, autoinicio: cfg.inicio_automatico,
            arrancado: false, aviso: None, cerrar_todo: false,
            traslado: Default::default(), trasladando: Arc::new(AtomicBool::new(false)), resultado: Arc::new(Mutex::new(None)),
            arrancar_luego: Arc::new(AtomicBool::new(false)), paquetes: None, ruta_zip: String::new(), error_traslado: None,
            anti: cfg.anti_crappy, aws_llave: cfg.aws_llave.clone(), aws_secreto: String::new(), aws_region: cfg.aws_region.clone(),
            probando: Arc::new(AtomicBool::new(false)), prueba_aws: Arc::new(Mutex::new(None)), nota_aws: None,
            logo: logo(), mudanza: Default::default(), moviendo: Arc::new(AtomicBool::new(false)),
            fin_mudanza: Arc::new(Mutex::new(None)), mover_lo_que_hay: true, ocupado_datos: None,
            qrs: Default::default(), cel_importando: Arc::new(AtomicBool::new(false)), cel_avance: Default::default(), cel_sin_sha: false, cel_preparando: Arc::new(AtomicBool::new(false)), cel_nota: Arc::new(Mutex::new(None)),
            prueba: String::new(),
        }
    }

    fn despertador(&self) -> impl Fn() + Send + Sync + 'static {
        let w = self.waker.clone();
        move || { if let Some(w) = &w { w.wake() } }
    }

    /// Descarga lo que falte y arranca el servidor.
    fn preparar_y_arrancar(&self) {
        let est = self.est.clone();
        let proc_ = self.proceso.clone();
        let d = self.despertador();
        servidor::detener(&proc_);
        std::thread::spawn(move || {
            let (cfg, prog) = {
                let mut e = est.lock().unwrap();
                e.fase = Fase::Descargando; e.error = None;
                (e.config.clone(), e.progreso.clone())
            };
            d();
            let paso = || -> Result<(std::path::PathBuf, std::path::PathBuf), String> {
                let exe = descargas::instalar_llama(&prog)?;
                let modelo = match cfg.archivo_modelo.clone().map(std::path::PathBuf::from).filter(|p| p.exists()) {
                    Some(p) => p,
                    None => {
                        let (repo, cuants): (String, Vec<String>) = match CATALOGO.iter().find(|m| m.id == cfg.modelo) {
                            Some(m) => (m.repo.into(), m.cuantizaciones.iter().map(|s| s.to_string()).collect()),
                            None => (cfg.repo_personalizado.clone(), vec![cfg.cuant_personalizada.clone()]),
                        };
                        let c: Vec<&str> = cuants.iter().map(String::as_str).collect();
                        if let Some(p) = crate::celular::modelo_completo(&repo, &c) {
                            p // llegó desde el celular
                        } else if cfg.anti_crappy {
                            let dir = descargas::carpeta_del_repo(&repo);
                            std::fs::create_dir_all(&dir).map_err(|e| e.to_string())?;
                            crate::nube::bajar_por_aws(&cfg, &repo, &c, &dir, &prog)?
                        } else {
                            descargas::bajar_modelo(&repo, &c, &prog)?
                        }
                    }
                };
                Ok((exe, modelo))
            };
            match paso() {
                Ok((exe, modelo)) => {
                    { let mut e = est.lock().unwrap(); e.config.archivo_modelo = Some(modelo.display().to_string()); e.config.guardar(); }
                    servidor::iniciar(exe, modelo, est, proc_, d);
                }
                Err(m) => { est.lock().unwrap().falla(m); d(); }
            }
        });
    }

    fn poner_autoinicio(&self, si: bool) {
        #[cfg(windows)]
        {
            use std::os::windows::process::CommandExt;
            let exe = std::env::current_exe().map(|p| p.display().to_string()).unwrap_or_default();
            let clave = r"HKCU\Software\Microsoft\Windows\CurrentVersion\Run";
            let mut c = std::process::Command::new("reg");
            if si { c.args(["add", clave, "/v", "KalesaIA", "/t", "REG_SZ", "/d", &format!("\"{exe}\" --fondo"), "/f"]); }
            else { c.args(["delete", clave, "/v", "KalesaIA", "/f"]); }
            let _ = c.creation_flags(0x0800_0000).status();
        }
        let _ = si;
    }
}

impl App for Estacion {
    fn update(&mut self, app: &mut AppControl<'_>) {
        if self.waker.is_none() { self.waker = Some(app.waker()); }
        if !self.arrancado {
            self.arrancado = true;
            self.poner_autoinicio(self.autoinicio);
            let d = self.despertador();
            if !crate::pasarela::arrancar(self.est.clone(), d) {
                self.est.lock().unwrap().falla(format!("El puerto {PUERTO_LAN} está ocupado por otro programa."));
            }
            let fase = self.est.lock().unwrap().fase;
            if fase == Fase::Detenido { self.preparar_y_arrancar(); }
        }
        let pedir = std::mem::take(&mut self.est.lock().unwrap().mostrar);
        if (self.abrir || pedir) && !self.abierta {
            self.abrir = false;
            self.abierta = true;
            app.open_window(Window::named("principal"), opciones());
        }
        if self.arrancar_luego.swap(false, Ordering::SeqCst) { self.preparar_y_arrancar(); }
        // Llegó del celular todo lo que faltaba: se enciende la IA.
        if crate::celular::TODO_LISTO.swap(false, Ordering::SeqCst)
            && matches!(self.est.lock().unwrap().fase, Fase::Preparar | Fase::Error | Fase::Detenido) {
            self.preparar_y_arrancar();
        }
        if self.cerrar_todo { servidor::detener(&self.proceso); app.quit(); }
    }

    fn close_requested(&mut self, _w: Window) -> bool {
        // Cerrar la ventana no apaga el modelo: sigue atendiendo al teléfono en segundo plano.
        self.abierta = false;
        true
    }

    fn ui(&mut self, ui: &mut Ui<'_>) {
        let (fase, prog, error, cfg, equipo, peticiones, emparejados, log_n) = {
            let e = self.est.lock().unwrap();
            let p = e.progreso.lock().map(|g| g.clone()).unwrap_or_default();
            (e.fase, p, e.error.clone(), e.config.clone(), e.equipo.clone(), e.peticiones, e.emparejados, e.log.len())
        };
        if matches!(fase, Fase::Descargando | Fase::Iniciando) || self.trasladando.load(Ordering::SeqCst) || self.moviendo.load(Ordering::SeqCst) { ui.request_repaint_after(std::time::Duration::from_millis(400)); }
        let _ = log_n;
        ui.row().fill().children(|ui| {
            // Barra lateral
            ui.column().w(232).h_fill().p(14).gap(2).bg(Color::hex(ARENA)).children(|ui| {
                ui.row().px(8).pt(6).pb(14).gap(10).items_center().children(|ui| {
                    if let Some(b) = &self.logo { ui.image(b).w(48).h(48); }
                    ui.column().gap(0).children(|ui| {
                        ui.text("Kalesa").font(TITULO).text_size(30).text_color(Color::hex(AZUL));
                        ui.text("ESTACIÓN DE IA").text_sm().font_semibold().text_color(Color::hex(ORO));
                    });
                });
                ui.sidebar_item(&mut self.pagina, Pagina::Inicio, "Estado").icon(IconName::Home);
                ui.sidebar_item(&mut self.pagina, Pagina::Telefono, "Conectar teléfono").icon(IconName::Smartphone);
                ui.sidebar_item(&mut self.pagina, Pagina::Modelo, "Modelo").icon(IconName::Zap);
                ui.sidebar_item(&mut self.pagina, Pagina::Equipo, "Equipo").icon(IconName::Cpu);
                ui.sidebar_item(&mut self.pagina, Pagina::Avanzado, "Registro").icon(IconName::Terminal);
                ui.spacer();
                ui.column().px(8).gap(4).children(|ui| {
                    match fase {
                        Fase::Corriendo => { ui.badge("En línea").success(); }
                        Fase::Iniciando => { ui.badge("Cargando modelo").warning(); }
                        Fase::Descargando => { ui.badge("Descargando").warning(); }
                        Fase::Error => { ui.badge("Con error").danger(); }
                        _ => { ui.badge("Apagado"); }
                    }
                    ui.text("Cerrar esta ventana no apaga la IA.").text_sm().muted();
                });
            });
            // Contenido
            ui.scroll().fill().p(28).gap(16).children(|ui| {
                match self.pagina {
                    Pagina::Inicio => self.pagina_inicio(ui, fase, &prog, error, &cfg, peticiones, emparejados),
                    Pagina::Telefono => self.pagina_telefono(ui, &cfg, fase),
                    Pagina::Modelo => self.pagina_modelo(ui, &cfg),
                    Pagina::Equipo => self.pagina_equipo(ui, &equipo, &cfg),
                    Pagina::Avanzado => self.pagina_registro(ui),
                }
                if let Some(a) = self.aviso.take() { ui.toast(a).success(); }
            });
        });
    }
}

fn encabezado(ui: &mut Ui<'_>, etiqueta: &str, titulo: &str) {
    ui.column().gap(2).pb(4).children(|ui| {
        ui.text(etiqueta.to_uppercase()).text_sm().font_semibold().text_color(Color::hex(ORO));
        ui.text(titulo).font(TITULO).text_size(34).text_color(Color::hex(AZUL));
        ui.row().w(180).h(1).bg(Color::hex(ORO_CLARO)).children(|_| {});
    });
}

fn dato(ui: &mut Ui<'_>, k: &str, v: String) {
    ui.row().w_fill().justify_between().py(3).children(|ui| {
        ui.text(k).muted();
        ui.text(v).font_medium();
    });
}

impl Estacion {
    #[allow(clippy::too_many_arguments)]
    fn pagina_inicio(&mut self, ui: &mut Ui<'_>, fase: Fase, prog: &descargas::Progreso, error: Option<String>, cfg: &Config, peticiones: u64, emparejados: u32) {
        encabezado(ui, "Tu inteligencia artificial en casa", "Estado de la estación");
        match fase {
            Fase::Preparar => {
                ui.alert("La primera vez hay que descargar el motor (llama.cpp con Vulkan, ≈ 50 MB) y el modelo. El modelo Máximo pesa cerca de 20 GB: déjalo descargando con buena conexión. Si se corta, vuelve a pulsar y continúa donde quedó.")
                    .title("Falta preparar la estación").primary();
                if ui.button("Preparar todo").icon(IconName::Download).primary().large().clicked() { self.preparar_y_arrancar(); }
            }
            Fase::Descargando => {
                ui.card().children(|ui| {
                    ui.heading(if prog.etiqueta.is_empty() { "Preparando…".to_string() } else { prog.etiqueta.clone() });
                    barra(ui, prog);
                    if prog.pausable && ui.button("Pausar").icon(IconName::Pause).outline().small().clicked() {
                        descargas::pausar();
                    }
                    if let Some(id) = &prog.nube {
                        ui.row().gap(10).items_center().children(|ui| {
                            ui.text(format!("Ultimate anti crappy internet · instancia {id} en AWS")).text_sm().font_semibold().text_color(Color::hex(AZUL));
                            if ui.button("Cancelar y apagar la instancia").icon(IconName::Stop).outline().small().clicked() {
                                crate::nube::CANCELAR.store(true, Ordering::SeqCst);
                            }
                        });
                    }
                });
                self.detalle(ui, prog);
            }
            Fase::Iniciando => {
                ui.card().children(|ui| {
                    ui.row().gap(10).items_center().children(|ui| { ui.spinner(); ui.heading("Cargando el modelo en la GPU…"); });
                    ui.text("La primera vez tarda unos minutos: la estación prueba cuánta memoria de video usar y mide la velocidad.").muted();
                });
            }
            Fase::Error if error.as_deref() == Some(descargas::EN_PAUSA) => {
                ui.alert(format!("Lo descargado está guardado ({} de {}).", gb(prog.hecho), gb(prog.total))).title("Descarga en pausa").primary();
                if ui.button("Reanudar").icon(IconName::Play).primary().clicked() { self.preparar_y_arrancar(); }
            }
            Fase::Error => {
                ui.alert(error.unwrap_or_default()).title("Algo falló").danger();
                if ui.button("Reintentar").icon(IconName::Refresh).primary().clicked() { self.preparar_y_arrancar(); }
                self.detalle(ui, prog);
            }
            _ => {}
        }
        ui.row().w_fill().gap(14).children(|ui| {
            for (t, v) in [
                ("Modelo", self.est.lock().unwrap().nombre_modelo()),
                ("Velocidad", cfg.tps_medido.map(|t| format!("{t:.0} palabras/s aprox.")).unwrap_or_else(|| "Sin medir".into())),
                ("Pedidos atendidos", peticiones.to_string()),
            ] {
                ui.card().w_fill().children(|ui| {
                    ui.text(t.to_uppercase()).text_sm().font_semibold().muted();
                    ui.text(v).font(TITULO).text_size(22).text_color(Color::hex(AZUL));
                });
            }
        });
        ui.row().gap(10).children(|ui| {
            if fase == Fase::Corriendo || fase == Fase::Iniciando {
                if ui.button("Apagar el modelo").icon(IconName::Stop).outline().clicked() {
                    servidor::detener(&self.proceso);
                    let mut e = self.est.lock().unwrap();
                    e.fase = Fase::Detenido;
                    e.registro("■ Apagaste el modelo desde la ventana".into());
                }
                if ui.button("Reiniciar").icon(IconName::Refresh).outline().clicked() {
                    self.est.lock().unwrap().registro("↻ Reiniciaste el modelo desde la ventana".into());
                    self.preparar_y_arrancar();
                }
            } else if fase == Fase::Detenido && ui.button("Encender el modelo").icon(IconName::Play).primary().clicked() {
                self.preparar_y_arrancar();
            }
            if ui.button("Salir por completo").icon(IconName::Power).ghost().clicked() { self.cerrar_todo = true; }
        });
        if emparejados > 0 { ui.text(format!("Teléfonos emparejados en esta sesión: {emparejados}")).text_sm().muted(); }
        self.en_vivo(ui, fase);
    }

    /// Lo que el modelo está escribiendo ahora (y los últimos pedidos), con su registro.
    fn en_vivo(&mut self, ui: &mut Ui<'_>, fase: Fase) {
        use crate::envivo::Etapa;
        let sesiones: Vec<crate::envivo::Sesion> = self.est.lock().unwrap().en_vivo.iter().rev().cloned().collect();
        if sesiones.iter().any(|s| s.activa()) { ui.request_repaint_after(std::time::Duration::from_millis(250)); }
        ui.card().gap(10).children(|ui| {
            ui.row().w_fill().gap(8).items_center().children(|ui| {
                ui.heading("En vivo");
                ui.spacer();
                if ui.button("Ver registro").icon(IconName::Terminal).outline().small().clicked() { self.pagina = Pagina::Avanzado; }
                if ui.button("Abrir archivo de registro").icon(IconName::HardDrive).ghost().small().clicked() {
                    #[cfg(windows)] { let _ = std::process::Command::new("explorer").arg(format!("/select,{}", crate::estado::archivo_registro().display())).spawn(); }
                }
            });
            if fase == Fase::Corriendo {
                ui.row().w_fill().gap(8).items_center().children(|ui| {
                    ui.text_input(&mut self.prueba).placeholder("Pregúntale algo al modelo para probarlo desde aquí");
                    let listo = !self.prueba.trim().is_empty();
                    if ui.button("Probar").icon(IconName::Play).primary().small().clicked() && listo {
                        crate::envivo::probar(std::mem::take(&mut self.prueba), self.est.clone(), Arc::new(self.despertador()));
                    }
                });
            }
            if sesiones.is_empty() {
                ui.text("Cuando el teléfono le pida algo a la IA, aquí verás lo que el modelo va escribiendo, palabra por palabra.").muted();
            }
            for s in &sesiones {
                let t = s.transcurrido().as_secs_f64();
                ui.column().w_fill().gap(4).p(10).rounded(8).bg(Color::hex(ARENA)).children(|ui| {
                    ui.row().w_fill().gap(8).items_center().children(|ui| {
                        if s.activa() { ui.spinner(); }
                        match &s.etapa {
                            Etapa::Esperando => { ui.badge("Esperando al modelo").warning(); }
                            Etapa::Leyendo(h, tot) => { ui.badge(format!("Leyendo el pedido {}%", h * 100 / (*tot).max(1))).warning(); }
                            Etapa::Pensando => { ui.badge("Pensando").primary(); }
                            Etapa::Escribiendo => { ui.badge("Escribiendo").primary(); }
                            Etapa::Herramienta => { ui.badge("Pidiendo una herramienta").primary(); }
                            Etapa::Listo => { ui.badge("Listo").success(); }
                            Etapa::Fallo => { ui.badge("Falló").danger(); }
                            Etapa::Cancelado => { ui.badge("Detenido"); }
                        }
                        ui.text(format!("#{} · {}", s.id, s.origen)).font_medium();
                        ui.spacer();
                        let mut d = vec![format!("{t:.0} s"), format!("{} tokens", s.tokens)];
                        if let Some(v) = s.velocidad() { d.push(format!("{v:.1} tokens/s")); }
                        if let Some(p) = s.primer_texto { d.push(format!("1.ª palabra a los {:.0} s", p.as_secs_f64())); }
                        ui.text(d.join(" · ")).text_sm().muted();
                        if s.activa() && ui.button("Detener").icon(IconName::Stop).outline().small().clicked() {
                            crate::envivo::detener(&self.est, s.id);
                        }
                    });
                    if !s.pedido.is_empty() { ui.text(format!("Pedido: «{}»", s.pedido)).text_sm().muted(); }
                    if s.activa() && s.primer_texto.is_none() && t > 20.0 {
                        ui.text("Todavía no escribe: el modelo está leyendo el pedido (con muchas herramientas o historial esto tarda). Si pasa mucho tiempo, mira el registro.").text_sm().text_color(Color::hex(ORO));
                    }
                    let ultimas = |txt: &str, n: usize| -> Vec<String> {
                        let mut v: Vec<String> = txt.lines().map(str::to_string).collect();
                        if v.len() > n { v.drain(..v.len() - n); }
                        v
                    };
                    if !s.razonamiento.is_empty() {
                        ui.text("Lo que piensa:").text_sm().font_semibold().muted();
                        for l in ultimas(&s.razonamiento, 6) { ui.text(l).text_sm().muted(); }
                    }
                    if !s.texto.is_empty() {
                        for l in ultimas(&s.texto, if s.activa() { 18 } else { 8 }) { ui.text(l); }
                    }
                    for h in &s.herramientas {
                        ui.text(format!("🔧 {}({})", h.nombre, h.argumentos)).mono().text_sm().text_color(Color::hex(AZUL));
                    }
                    if matches!(s.etapa, Etapa::Fallo) { ui.text(&s.motivo).text_sm().text_color(Color::hex(0xB3261E)); }
                });
            }
        });
    }

    fn pagina_telefono(&mut self, ui: &mut Ui<'_>, cfg: &Config, fase: Fase) {
        encabezado(ui, "Paso a paso", "Conectar el teléfono");
        let ip = hw::ip_local().map(|i| i.to_string()).unwrap_or_else(|| "sin red".into());
        if fase != Fase::Corriendo { ui.alert("Puedes emparejar ya, pero el teléfono solo podrá usar la IA cuando el modelo esté en línea.").warning(); }
        ui.card().gap(10).children(|ui| {
            for (n, t) in [
                ("1", "El teléfono y esta PC deben estar en el mismo Wi-Fi."),
                ("2", "En Kalesa abre Ajustes y backups → Inteligencia artificial → IA local (esta PC)."),
                ("3", "Toca «Buscar estación». Si no aparece, escribe la dirección de abajo."),
                ("4", "Escribe el código de 6 números."),
            ] {
                ui.row().gap(12).items_center().children(|ui| {
                    ui.row().w(28).h(28).rounded(14).bg(Color::hex(AZUL)).center().children(|ui| {
                        ui.text(n).font_semibold().text_color(Color::hex(0xF2D68F));
                    });
                    ui.text(t);
                });
            }
        });
        ui.row().w_fill().gap(14).children(|ui| {
            ui.card().w_fill().children(|ui| {
                ui.text("CÓDIGO").text_sm().font_semibold().muted();
                let c = &cfg.codigo;
                ui.text(format!("{} {}", &c[..3], &c[3..])).font(TITULO).text_size(52).text_color(Color::hex(AZUL));
            });
            ui.card().w_fill().children(|ui| {
                ui.text("DIRECCIÓN").text_sm().font_semibold().muted();
                let dir = format!("{ip}:{PUERTO_LAN}");
                ui.text(&dir).font(TITULO).text_size(30).text_color(Color::hex(AZUL));
                if ui.button("Copiar").icon(IconName::Copy).outline().small().clicked() { ui.copy_text(&dir); self.aviso = Some("Copiado".into()); }
            });
        });
        ui.text("¿Perdiste el teléfono o quieres sacar uno? Genera un código nuevo: los teléfonos emparejados tendrán que emparejarse otra vez.").text_sm().muted();
        if ui.button("Generar código nuevo").icon(IconName::Key).outline().clicked() {
            let mut e = self.est.lock().unwrap();
            e.config.codigo = config::nuevo_codigo();
            e.config.token = config::nuevo_token();
            e.config.guardar();
            e.registro("Se generó un código nuevo; los teléfonos anteriores quedaron desconectados".into());
        }
    }

    fn pagina_modelo(&mut self, ui: &mut Ui<'_>, cfg: &Config) {
        encabezado(ui, "Qué tan inteligente y qué tan rápido", "Modelo");
        for m in CATALOGO {
            ui.card().children(|ui| {
                ui.radio(&mut self.modelo_sel, m.id.to_string(), m.nombre);
                ui.text(m.detalle).text_sm().muted();
            });
        }
        ui.card().gap(8).children(|ui| {
            ui.radio(&mut self.modelo_sel, "personalizado".to_string(), "Personalizado (avanzado)");
            ui.text("Cualquier modelo GGUF de Hugging Face, por ejemplo unsloth/gemma-4-26B-A4B-it-GGUF.").text_sm().muted();
            if self.modelo_sel == "personalizado" {
                ui.text_input(&mut self.repo).placeholder("usuario/repositorio-GGUF");
                ui.text_input(&mut self.cuant).placeholder("Cuantización, por ejemplo Q4_K_M");
            }
        });
        ui.card().gap(6).children(|ui| {
            ui.text("Memoria de conversación (contexto)").font_semibold();
            ui.select(&mut self.contexto, &[(16384u32, "8 000 tokens · más rápido"), (32768, "16 000 tokens · recomendado"), (65536, "32 000 tokens · más memoria")]);
            ui.text("Atiende una conversación a la vez; si llegan dos, la segunda espera su turno.").text_sm().muted();
        });
        let cambio = self.modelo_sel != cfg.modelo || self.contexto != cfg.contexto
            || (self.modelo_sel == "personalizado" && (self.repo != cfg.repo_personalizado || self.cuant != cfg.cuant_personalizada));
        if cambio && ui.button("Usar este modelo").icon(IconName::Check).primary().clicked() {
            {
                let mut e = self.est.lock().unwrap();
                let otro_modelo = e.config.modelo != self.modelo_sel || e.config.repo_personalizado != self.repo || e.config.cuant_personalizada != self.cuant;
                e.config.modelo = self.modelo_sel.clone();
                e.config.repo_personalizado = self.repo.trim().to_string();
                e.config.cuant_personalizada = self.cuant.trim().to_string();
                e.config.contexto = self.contexto;
                if otro_modelo { e.config.archivo_modelo = None; e.config.tps_medido = None; }
                e.config.n_cpu_moe = None;
                e.config.guardar();
                let m = e.nombre_modelo();
                e.registro(format!("↻ Cambiaste a {m} (contexto de {} tokens): se reinicia el modelo", (self.contexto / 2).max(8192)));
            }
            self.pagina = Pagina::Inicio;
            self.preparar_y_arrancar();
        }
        self.carpeta_de_modelos(ui, cfg);
        self.con_el_celular(ui, cfg);
        self.anti_crappy(ui, cfg);
        self.llevar_a_otra_pc(ui, cfg);
    }

    /// Dónde se guardan los modelos y el motor, con «Cambiar carpeta…» y mudanza.
    fn carpeta_de_modelos(&mut self, ui: &mut Ui<'_>, cfg: &Config) {
        let moviendo = self.moviendo.load(Ordering::SeqCst);
        if let Some(r) = self.fin_mudanza.lock().unwrap().take() {
            match r { Ok(m) => self.aviso = Some(m), Err(e) => self.error_traslado = Some(e) }
            self.ocupado_datos = None;
        }
        let raiz = config::raiz_datos();
        let ocupado = *self.ocupado_datos.get_or_insert_with(|| crate::mudanza::ocupado(&raiz));
        let fase = self.est.lock().unwrap().fase;
        ui.card().gap(10).children(|ui| {
            ui.heading("Dónde se guardan los modelos");
            ui.text(raiz.display().to_string()).font_medium();
            ui.text(format!("Modelos y motor: {}", gb(ocupado))).text_sm().muted();
            if moviendo {
                let g = self.mudanza.lock().map(|g| g.clone()).unwrap_or_default();
                ui.text(&g.etiqueta).font_medium();
                barra(ui, &g);
                ui.text("La IA se vuelve a encender sola al terminar.").text_sm().muted();
                return;
            }
            let descargando = fase == Fase::Descargando;
            ui.row().gap(10).items_center().children(|ui| {
                if ui.button("Cambiar carpeta…").icon(IconName::FolderOpen).outline().disabled(descargando).clicked() {
                    ui.show_file_dialog("carpeta-datos", FileDialog::open_folder().title("Elige dónde guardar los modelos de Kalesa"));
                }
                ui.checkbox(&mut self.mover_lo_que_hay, "Mover lo que ya tengo");
            });
            if descargando {
                ui.text("Espera a que termine (o pausa) la descarga para cambiar de carpeta.").text_sm().muted();
            } else if !self.mover_lo_que_hay {
                ui.text("Sin mover, la estación buscará los modelos en la carpeta nueva y descargará lo que falte.").text_sm().muted();
            }
        });
        let _ = cfg;
        if let Some([nueva]) = ui.file_dialog_result("carpeta-datos") {
            let nueva = nueva.clone();
            self.cambiar_carpeta(nueva, self.mover_lo_que_hay);
        }
    }

    /// Descargar el modelo con el celular en otra red, pasarlo por cable e importarlo.
    fn con_el_celular(&mut self, ui: &mut Ui<'_>, cfg: &Config) {
        if let Some(r) = self.cel_nota.lock().unwrap().take() {
            match r { Ok(m) => self.aviso = Some(m), Err(e) => self.error_traslado = Some(e) }
        }
        let preparando = self.cel_preparando.load(Ordering::SeqCst);
        let importando = self.cel_importando.load(Ordering::SeqCst);
        let (repo, nombre, _) = crate::celular::eleccion(cfg);
        let pedido = crate::celular::guardado().filter(|p| p.repo == repo);
        let mut qrs = std::mem::take(&mut self.qrs);
        ui.card().gap(10).children(|ui| {
            ui.row().gap(8).items_center().children(|ui| {
                ui.icon(IconName::Smartphone);
                ui.heading("Con el celular");
            });
            ui.text("¿El internet de aquí no da? Descarga el modelo con el celular en otra red, pásalo a la PC por cable USB e impórtalo aquí.").text_sm().muted();

            ui.text(format!("1. Antes de salir: descarga en el celular «{nombre}»")).font_medium();
            match &pedido {
                None => {
                    ui.text("La estación consulta una sola vez la lista de archivos (unos pocos KB) y la guarda.").text_sm().muted();
                    if preparando {
                        ui.row().gap(8).items_center().children(|ui| { ui.spinner(); ui.text("Consultando Hugging Face…").text_sm(); });
                    } else if ui.button("Preparar los enlaces").icon(IconName::Smartphone).outline().clicked() {
                        let (c, fl, nota, d) = (cfg.clone(), self.cel_preparando.clone(), self.cel_nota.clone(), self.despertador());
                        fl.store(true, Ordering::SeqCst);
                        std::thread::spawn(move || {
                            let r = crate::celular::preparar(&c).map(|p| format!("Enlaces listos: {} archivo(s), {} en total.", p.archivos.len(), gb(p.archivos.iter().map(|a| a.tamano).sum())));
                            *nota.lock().unwrap() = Some(r);
                            fl.store(false, Ordering::SeqCst);
                            d();
                        });
                    }
                }
                Some(p) => {
                    let faltan = crate::celular::faltantes(p);
                    if faltan.is_empty() {
                        ui.text("✓ Ya está todo en esta PC.").text_sm().text_color(Color::hex(0x2EB872));
                    } else {
                        let total: u64 = faltan.iter().map(|a| a.tamano).sum();
                        ui.text(format!("Escanea cada código y descárgalo. Necesitas {} libres en el celular.", gb(total))).text_sm().muted();
                    }
                    for a in faltan {
                        ui.row().gap(14).items_center().children(|ui| {
                            if let Some(b) = qrs.entry(a.url.clone()).or_insert_with(|| crate::celular::qr(&a.url, 4)) {
                                ui.image(b).w(200).h(200);
                            }
                            ui.column().gap(4).children(|ui| {
                                ui.text(&a.nombre).font_medium();
                                let que = if a.destino == crate::celular::Destino::Motor { "Motor llama.cpp" } else { "Modelo" };
                                ui.text(format!("{que} · {}", gb(a.tamano))).text_sm().muted();
                                ui.text(&a.url).text_sm().selectable();
                                if ui.button("Copiar enlace").icon(IconName::Copy).ghost().small().clicked() { ui.copy_text(&a.url); }
                            });
                        });
                    }
                }
            }

            ui.separator();
            ui.text("2. De vuelta en casa: pásalos a la PC (cable USB) e impórtalos").font_medium();
            ui.text("Cada archivo se comprueba con su SHA-256 oficial antes de instalarlo. Si está en el mismo disco que la carpeta de modelos se mueve al instante; si no, se copia y el original queda donde estaba.").text_sm().muted();
            ui.checkbox(&mut self.cel_sin_sha, "Importar sin comprobar el SHA-256");
            if self.cel_sin_sha {
                ui.text("Más rápido, pero un archivo dañado se instalaría igual y fallaría después, al cargar el modelo. Igual se revisan el nombre y el tamaño.").text_sm().muted();
            }
            if importando {
                ui.request_repaint_after(std::time::Duration::from_millis(400));
                let g = self.cel_avance.lock().map(|g| g.clone()).unwrap_or_default();
                ui.text(&g.etiqueta).font_medium();
                barra(ui, &g);
            } else if ui.button("Importar archivos descargados…").icon(IconName::Upload).primary().clicked() {
                ui.show_file_dialog("celular-importar", FileDialog::open_files().title("Elige los archivos descargados").filter("Modelo o motor", &["gguf", "zip"]));
            }
        });
        self.qrs = qrs;
        if let Some(rutas) = ui.file_dialog_result("celular-importar") {
            let rutas = rutas.to_vec();
            let (c, fl, avance, nota, est, d) = (cfg.clone(), self.cel_importando.clone(), self.cel_avance.clone(), self.cel_nota.clone(), self.est.clone(), self.despertador());
            let verificar = !self.cel_sin_sha;
            fl.store(true, Ordering::SeqCst);
            std::thread::spawn(move || {
                let (mut bien, mut mal) = (Vec::new(), Vec::new());
                for r in &rutas {
                    match crate::celular::importar(&c, r, verificar, &avance) {
                        Ok(m) => { est.lock().unwrap().registro(m.clone()); bien.push(m) }
                        Err(m) => { est.lock().unwrap().registro(format!("ERROR al importar: {m}")); mal.push(m) }
                    }
                    d();
                }
                *nota.lock().unwrap() = Some(if mal.is_empty() { Ok(bien.join("\n")) } else { Err(mal.join("\n")) });
                fl.store(false, Ordering::SeqCst);
                d();
            });
        }
    }

    fn cambiar_carpeta(&mut self, nueva: PathBuf, mover: bool) {
        let est = self.est.clone();
        let proc_ = self.proceso.clone();
        let prog = self.mudanza.clone();
        let moviendo = self.moviendo.clone();
        let fin = self.fin_mudanza.clone();
        let luego = self.arrancar_luego.clone();
        let d = self.despertador();
        moviendo.store(true, Ordering::SeqCst);
        std::thread::spawn(move || {
            let origen = config::raiz_datos();
            // El modelo tiene abiertos sus archivos: se apaga mientras se mueven.
            let estaba = matches!(est.lock().unwrap().fase, Fase::Corriendo | Fase::Iniciando);
            servidor::detener(&proc_);
            if estaba { est.lock().unwrap().fase = Fase::Detenido; }
            d();
            let r = if mover { crate::mudanza::mover(&origen, &nueva, &prog) } else { Ok(()) };
            let r = r.map(|()| {
                let mut e = est.lock().unwrap();
                e.config.carpeta_datos = Some(nueva.display().to_string());
                // La ruta del modelo apunta a la carpeta vieja: se pasa a la nueva.
                if let Some(a) = e.config.archivo_modelo.clone() {
                    let a = PathBuf::from(a);
                    let nuevo = a.strip_prefix(origen.join("modelos")).ok().map(|rel| nueva.join("modelos").join(rel));
                    e.config.archivo_modelo = nuevo.filter(|p| p.exists()).map(|p| p.display().to_string());
                }
                let hay_modelo = e.config.archivo_modelo.is_some();
                if !hay_modelo { e.fase = Fase::Preparar; }
                e.config.guardar();
                e.registro(format!("Carpeta de modelos: {}", nueva.display()));
                if hay_modelo && estaba { luego.store(true, Ordering::SeqCst); }
                if mover { format!("Modelos movidos a {}", nueva.display()) } else { format!("Ahora los modelos se guardan en {}", nueva.display()) }
            });
            if let Err(m) = &r { est.lock().unwrap().registro(format!("ERROR al mover los modelos: {m}")); if estaba { luego.store(true, Ordering::SeqCst); } }
            *fin.lock().unwrap() = Some(r);
            moviendo.store(false, Ordering::SeqCst);
            d();
        });
    }

    /// Exportar el modelo a un .zip y traerlo desde otra PC, sin volver a descargar 12–20 GB.
    fn llevar_a_otra_pc(&mut self, ui: &mut Ui<'_>, cfg: &Config) {
        let ocupado = self.trasladando.load(Ordering::SeqCst);
        if let Some(r) = self.resultado.lock().unwrap().take() {
            match r { Ok(m) => { self.aviso = Some(m); self.error_traslado = None; } Err(e) => self.error_traslado = Some(e) }
        }
        ui.card().gap(10).children(|ui| {
            ui.heading("Llevar el modelo a otra PC");
            ui.text("Exporta el modelo (y el motor) en un solo .zip, cópialo a una memoria USB o disco externo e impórtalo en la otra estación: no tiene que volver a descargar nada.").text_sm().muted();
            if let Some(e) = &self.error_traslado { ui.alert(e.clone()).danger(); }
            if ocupado {
                let g = self.traslado.lock().map(|g| g.clone()).unwrap_or_default();
                ui.text(&g.etiqueta).font_medium();
                ui.progress(if g.total > 0 { g.hecho as f64 / g.total as f64 } else { 0.0 }).w_fill();
                ui.text(format!("{} de {}", gb(g.hecho), gb(g.total))).text_sm().muted();
                return;
            }
            let hay_modelo = cfg.archivo_modelo.as_ref().map(|p| std::path::Path::new(p).exists()).unwrap_or(false);
            ui.row().gap(10).items_center().children(|ui| {
                if hay_modelo {
                    let tam = cfg.archivo_modelo.as_ref().map(|p| descargas::tamano_modelo(std::path::Path::new(p))).unwrap_or(0);
                    if ui.button(format!("Exportar a un .zip ({})", gb(tam))).icon(IconName::Download).outline().clicked() { self.exportar(cfg.clone()); }
                    ui.text(format!("Se guarda en {}", crate::paquete::carpeta_destino().display())).text_sm().muted();
                } else {
                    ui.text("Cuando el modelo termine de descargarse lo podrás exportar.").text_sm().muted();
                }
            });
            ui.row().w_fill().h(1).bg(Color::hex(LINEA)).children(|_| {});
            ui.row().gap(10).items_center().children(|ui| {
                ui.text("Importar un paquete").font_semibold();
                if ui.button("Buscar paquetes").icon(IconName::Search).outline().small().clicked() || self.paquetes.is_none() {
                    self.paquetes = Some(crate::paquete::buscar_paquetes().into_iter().map(|p| { let f = crate::paquete::leer_ficha(&p); (p, f) }).collect());
                }
            });
            let lista = self.paquetes.clone().unwrap_or_default();
            if lista.is_empty() {
                ui.text("No encontré archivos Kalesa-modelo-….zip en el Escritorio, Descargas, Documentos ni en memorias USB. Conecta la memoria y pulsa «Buscar paquetes», o escribe la ruta.").text_sm().muted();
            }
            for (ruta, ficha) in lista {
                ui.row().w_fill().gap(10).items_center().justify_between().children(|ui| {
                    ui.column().gap(0).children(|ui| {
                        match &ficha { Ok(f) => { ui.text(&f.nombre).font_medium(); } Err(e) => { ui.text(e).text_sm().text_color(Color::hex(0x9E2F2A)); } }
                        let tam = std::fs::metadata(&ruta).map(|m| m.len()).unwrap_or(0);
                        ui.text(format!("{} · {}", ruta.display(), gb(tam))).text_sm().muted();
                    });
                    if ficha.is_ok() && ui.button("Importar").icon(IconName::Check).primary().small().clicked() { self.importar(ruta.clone()); }
                });
            }
            ui.row().w_fill().gap(8).items_center().children(|ui| {
                ui.text_input(&mut self.ruta_zip).placeholder("O pega la ruta, por ejemplo E:\\Kalesa-modelo-maximo.zip");
                if !self.ruta_zip.trim().is_empty() && ui.button("Importar").outline().small().clicked() {
                    let r = PathBuf::from(self.ruta_zip.trim().trim_matches('"'));
                    match crate::paquete::leer_ficha(&r) { Ok(_) => self.importar(r), Err(e) => self.error_traslado = Some(e) }
                }
            });
        });
    }

    fn exportar(&mut self, cfg: Config) {
        let (p, ocupado, res, d) = (self.traslado.clone(), self.trasladando.clone(), self.resultado.clone(), self.despertador());
        ocupado.store(true, Ordering::SeqCst);
        std::thread::spawn(move || {
            let r = crate::paquete::exportar(&cfg, &crate::paquete::carpeta_destino(), &p);
            if let Ok(z) = &r {
                #[cfg(windows)] { let _ = std::process::Command::new("explorer").arg(format!("/select,{}", z.display())).spawn(); }
                let _ = z;
            }
            *res.lock().unwrap() = Some(r.map(|z| format!("Listo: {}", z.display())).map_err(|e| format!("No se pudo exportar: {e}")));
            ocupado.store(false, Ordering::SeqCst);
            d();
        });
    }

    fn importar(&mut self, zip_: PathBuf) {
        servidor::detener(&self.proceso);
        let (p, ocupado, res, d, est, luego) = (self.traslado.clone(), self.trasladando.clone(), self.resultado.clone(), self.despertador(), self.est.clone(), self.arrancar_luego.clone());
        { let mut e = est.lock().unwrap(); if e.fase == Fase::Corriendo || e.fase == Fase::Iniciando { e.fase = Fase::Detenido; } }
        ocupado.store(true, Ordering::SeqCst);
        std::thread::spawn(move || {
            let mut cfg = est.lock().unwrap().config.clone();
            let r = crate::paquete::importar(&zip_, &mut cfg, &p);
            match &r {
                Ok(f) => {
                    let mut e = est.lock().unwrap();
                    e.config = cfg;
                    e.registro(format!("Modelo importado desde {}: {}", zip_.display(), f.nombre));
                    luego.store(true, Ordering::SeqCst);
                }
                Err(err) => { est.lock().unwrap().registro(format!("ERROR al importar: {err}")); }
            }
            *res.lock().unwrap() = Some(r.map(|f| format!("{} importado; se está encendiendo", f.nombre)).map_err(|e| format!("No se pudo importar: {e}")));
            ocupado.store(false, Ordering::SeqCst);
            d();
        });
    }

    fn pagina_equipo(&mut self, ui: &mut Ui<'_>, eq: &hw::Equipo, cfg: &Config) {
        encabezado(ui, "Lo que encontró la estación", "Tu equipo");
        ui.card().children(|ui| {
            dato(ui, "Tarjeta de video", eq.gpu.clone());
            dato(ui, "Memoria de video", gb(eq.vram));
            dato(ui, "Memoria RAM", gb(eq.ram));
            dato(ui, "Procesador", format!("{} núcleos · {} hilos", eq.nucleos, eq.hilos));
        });
        ui.card().gap(6).children(|ui| {
            ui.heading("Cómo se aprovecha");
            ui.text("Todo el modelo que cabe va a la tarjeta de video (Vulkan). En el modelo Máximo, una parte de los «expertos» se queda en la RAM y la atiende el procesador con todos sus núcleos: así un modelo de 35 mil millones de parámetros funciona con 16 GB de video.").muted();
            dato(ui, "Capas de expertos en la RAM", cfg.n_cpu_moe.map(|n| n.to_string()).unwrap_or_else(|| "se calcula al encender".into()));
            dato(ui, "Hilos del procesador para el modelo", eq.nucleos.to_string());
            dato(ui, "Conversaciones a la vez", "2".into());
        });
        ui.card().children(|ui| {
            if ui.switch(&mut self.autoinicio, "Encender la estación al iniciar Windows (sin abrir la ventana)").changed() {
                let mut e = self.est.lock().unwrap(); e.config.inicio_automatico = self.autoinicio; e.config.guardar(); drop(e);
                self.poner_autoinicio(self.autoinicio);
            }
        });
    }

    /// Detalle paso a paso de la descarga (sobre todo en el modo anti crappy internet).
    fn detalle(&mut self, ui: &mut Ui<'_>, prog: &descargas::Progreso) {
        if prog.lineas.is_empty() { return; }
        ui.row().gap(8).items_center().children(|ui| {
            ui.text("Detalle").font_semibold();
            if ui.button("Copiar detalle").icon(IconName::Copy).outline().small().clicked() { ui.copy_text(prog.lineas.join("\n")); self.aviso = Some("Detalle copiado".into()); }
        });
        ui.column().w_fill().p(12).gap(1).rounded(8).bg(Color::hex(0x0B1F33)).children(|ui| {
            for l in prog.lineas.iter().rev().take(22).rev() { ui.text(l).mono().text_sm().text_color(Color::hex(0xE3D0BF)); }
        });
    }

    /// Ultimate anti crappy internet: interruptor, llave de AWS y prueba de la cuenta.
    fn anti_crappy(&mut self, ui: &mut Ui<'_>, cfg: &Config) {
        if let Some(r) = self.prueba_aws.lock().unwrap().take() { self.nota_aws = Some(r); }
        let probando = self.probando.load(Ordering::SeqCst);
        ui.card().gap(10).children(|ui| {
            ui.heading("Ultimate anti crappy internet");
            ui.text("Para internet que se cae a cada rato. Una instancia gratis de AWS baja el modelo con la conexión del centro de datos, lo parte en pedazos de 1 GB y la estación trae uno por uno: si se corta, solo se repite lo que falta de ese pedazo. Cada pedazo se verifica con SHA-256, y el modelo completo con el de Hugging Face. Al terminar la instancia se apaga y se borra sola (y a los 7 días pase lo que pase).").text_sm().muted();
            if ui.switch(&mut self.anti, "Usar AWS para descargar el modelo").changed() {
                let mut e = self.est.lock().unwrap(); e.config.anti_crappy = self.anti; e.config.guardar();
                e.registro(format!("Ultimate anti crappy internet {}", if self.anti { "encendido" } else { "apagado" }));
            }
            if self.anti {
                ui.text("Necesitas una cuenta de AWS con capa gratis. En la consola: IAM → Usuarios → crear usuario → permiso AmazonEC2FullAccess → Credenciales de seguridad → Crear clave de acceso. Pega aquí el ID y la clave secreta (se guarda cifrada para tu usuario de Windows).").text_sm().muted();
                ui.text_input(&mut self.aws_llave).placeholder("ID de la clave de acceso (AKIA…)");
                ui.text_input(&mut self.aws_secreto).password().placeholder(if cfg.aws_secreto.is_empty() { "Clave secreta" } else { "Clave secreta guardada (cifrada). Escribe otra para cambiarla" });
                let regiones: Vec<(String, &str)> = crate::nube::REGIONES.iter().map(|(r, t)| (r.to_string(), *t)).collect();
                ui.select(&mut self.aws_region, &regiones);
                ui.text("Usa: 1 instancia de capa gratis (t3.micro o t2.micro), disco de 30 GB (el máximo gratis) y la transferencia de salida (100 GB al mes gratis). Si tu cuenta ya no tiene capa gratis en esa región, la estación no crea nada.").text_sm().muted();
                ui.row().gap(8).children(|ui| {
                    let cambio = self.aws_llave.trim() != cfg.aws_llave || !self.aws_secreto.is_empty() || self.aws_region != cfg.aws_region;
                    if cambio && ui.button("Guardar").icon(IconName::Check).primary().small().clicked() {
                        let mut e = self.est.lock().unwrap();
                        e.config.aws_llave = self.aws_llave.trim().to_string();
                        if !self.aws_secreto.is_empty() { e.config.aws_secreto = config::cifrar(self.aws_secreto.trim()); }
                        e.config.aws_region = self.aws_region.clone();
                        e.config.guardar();
                        self.aws_secreto.clear();
                        self.aviso = Some("Cuenta de AWS guardada".into());
                    }
                    if !probando && !cambio && ui.button("Probar la cuenta").icon(IconName::Refresh).outline().small().clicked() {
                        let c = self.est.lock().unwrap().config.clone();
                        let (fl, r, d) = (self.probando.clone(), self.prueba_aws.clone(), self.despertador());
                        fl.store(true, Ordering::SeqCst); self.nota_aws = None;
                        std::thread::spawn(move || { let x = crate::nube::probar(&c); *r.lock().unwrap() = Some(x); fl.store(false, Ordering::SeqCst); d(); });
                    }
                    if probando { ui.spinner(); ui.text("Consultando AWS…").text_sm(); }
                });
                match &self.nota_aws { Some(Ok(m)) => { ui.alert(m.clone()).success(); } Some(Err(m)) => { ui.alert(m.clone()).danger(); } None => {} }
            }
            if let Some(s) = crate::nube::sesion() {
                let descargando = self.est.lock().unwrap().fase == Fase::Descargando;
                ui.alert(format!("Hay una instancia de AWS de una descarga anterior: {} ({}, {}). Se retoma al pulsar Reintentar o Preparar.", s.instancia, s.region, s.repo)).warning();
                if !descargando && ui.button("Apagar y borrar esa instancia").icon(IconName::Stop).outline().small().clicked() {
                    let c = self.est.lock().unwrap().config.clone();
                    let prog = self.est.lock().unwrap().progreso.clone();
                    let d = self.despertador();
                    std::thread::spawn(move || { if let Ok(a) = crate::nube::Aws::desde(&c) { crate::nube::apagar(&a, &prog); } d(); });
                    self.aviso = Some("Apagando la instancia…".into());
                }
            }
        });
    }

    fn pagina_registro(&mut self, ui: &mut Ui<'_>) {
        encabezado(ui, "Para revisar si algo falla", "Registro");
        let lineas: Vec<String> = self.est.lock().unwrap().log.iter().rev().take(400).rev().cloned().collect();
        ui.request_repaint_after(std::time::Duration::from_secs(1)); // se ve llegar lo nuevo
        ui.row().gap(8).children(|ui| {
            if ui.button("Copiar registro").icon(IconName::Copy).outline().small().clicked() { ui.copy_text(lineas.join("\n")); self.aviso = Some("Registro copiado".into()); }
            if ui.button("Abrir archivo de registro").icon(IconName::Terminal).outline().small().clicked() {
                #[cfg(windows)] { let _ = std::process::Command::new("explorer").arg(format!("/select,{}", crate::estado::archivo_registro().display())).spawn(); }
            }
            if ui.button("Abrir carpeta de datos").icon(IconName::HardDrive).outline().small().clicked() {
                #[cfg(windows)] { let _ = std::process::Command::new("explorer").arg(config::carpeta()).spawn(); }
            }
        });
        ui.column().w_fill().p(12).gap(1).rounded(8).bg(Color::hex(0x0B1F33)).children(|ui| {
            if lineas.is_empty() { ui.text("Sin mensajes todavía.").mono().text_sm().text_color(Color::hex(0xE3D0BF)); }
            for l in &lineas { ui.text(l).mono().text_sm().text_color(Color::hex(0xE3D0BF)); }
        });
    }
}
