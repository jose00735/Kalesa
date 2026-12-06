//! Interfaz de la estación (CPUI: se dibuja en la CPU y deja la GPU libre para el modelo).
use crate::config::{self, Config, PUERTO_LAN};
use crate::descargas::{self, CATALOGO};
use crate::estado::{Estado, Fase};
use crate::hw::{self, gb};
use crate::servidor::{self, Proceso};
use cpui::{App, AppControl, Color, FontKind, FontSet, FontSpec, FontStack, IconName, Options, Theme, Ui, Waker, Window};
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
    Options::new("Kalesa IA · Estación").size(980, 660).min_size(780, 540).themes(t.clone(), t).fonts(fuentes)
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
        };
        Estacion {
            est: Arc::new(Mutex::new(est)), proceso: Arc::new(Mutex::new(None)), waker: None, abrir, abierta: false,
            pagina: Pagina::Inicio, modelo_sel: cfg.modelo.clone(), repo: cfg.repo_personalizado.clone(),
            cuant: cfg.cuant_personalizada.clone(), contexto: cfg.contexto, autoinicio: cfg.inicio_automatico,
            arrancado: false, aviso: None, cerrar_todo: false,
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
                        descargas::bajar_modelo(&repo, &c, &prog)?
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
        if matches!(fase, Fase::Descargando | Fase::Iniciando) { ui.request_repaint_after(std::time::Duration::from_millis(400)); }
        let _ = log_n;
        ui.row().fill().children(|ui| {
            // Barra lateral
            ui.column().w(232).h_fill().p(14).gap(2).bg(Color::hex(ARENA)).children(|ui| {
                ui.column().px(8).pt(6).pb(14).gap(0).children(|ui| {
                    ui.text("Kalesa").font(TITULO).text_size(30).text_color(Color::hex(AZUL));
                    ui.text("ESTACIÓN DE IA").text_sm().font_semibold().text_color(Color::hex(ORO));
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
                    let f = if prog.total > 0 { prog.hecho as f64 / prog.total as f64 } else { 0.0 };
                    ui.progress(f).w_fill();
                    ui.text(format!("{} de {}", gb(prog.hecho), gb(prog.total))).text_sm().muted();
                });
            }
            Fase::Iniciando => {
                ui.card().children(|ui| {
                    ui.row().gap(10).items_center().children(|ui| { ui.spinner(); ui.heading("Cargando el modelo en la GPU…"); });
                    ui.text("La primera vez tarda unos minutos: la estación prueba cuánta memoria de video usar y mide la velocidad.").muted();
                });
            }
            Fase::Error => {
                ui.alert(error.unwrap_or_default()).title("Algo falló").danger();
                if ui.button("Reintentar").icon(IconName::Refresh).primary().clicked() { self.preparar_y_arrancar(); }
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
                    self.est.lock().unwrap().fase = Fase::Detenido;
                }
                if ui.button("Reiniciar").icon(IconName::Refresh).outline().clicked() { self.preparar_y_arrancar(); }
            } else if fase == Fase::Detenido && ui.button("Encender el modelo").icon(IconName::Play).primary().clicked() {
                self.preparar_y_arrancar();
            }
            if ui.button("Salir por completo").icon(IconName::Power).ghost().clicked() { self.cerrar_todo = true; }
        });
        if emparejados > 0 { ui.text(format!("Teléfonos emparejados en esta sesión: {emparejados}")).text_sm().muted(); }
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
            ui.select(&mut self.contexto, &[(16384u32, "16 000 tokens · más rápido"), (32768, "32 000 tokens · recomendado"), (65536, "64 000 tokens · más RAM")]);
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
            }
            self.pagina = Pagina::Inicio;
            self.preparar_y_arrancar();
        }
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

    fn pagina_registro(&mut self, ui: &mut Ui<'_>) {
        encabezado(ui, "Para revisar si algo falla", "Registro");
        let lineas: Vec<String> = self.est.lock().unwrap().log.iter().rev().take(250).rev().cloned().collect();
        ui.row().gap(8).children(|ui| {
            if ui.button("Copiar registro").icon(IconName::Copy).outline().small().clicked() { ui.copy_text(lineas.join("\n")); self.aviso = Some("Registro copiado".into()); }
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
