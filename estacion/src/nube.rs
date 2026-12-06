//! «Ultimate anti crappy internet».
//!
//! Para conexiones que se caen a cada rato: la estación crea una instancia de capa gratis en AWS (EC2) que baja el
//! modelo de Hugging Face con la conexión del centro de datos, lo parte en pedazos de 1 GB (cada uno con su SHA-256)
//! y los sirve por HTTP detrás de un token al azar. La estación trae los pedazos uno a uno (reanudando cada uno si se
//! corta), los verifica, los une y compara el archivo final con el SHA-256 de Hugging Face. Al terminar apaga y borra
//! la instancia. La instancia además se apaga sola a los 7 días por si la estación nunca vuelve.
//!
//! Las llamadas a EC2 se firman a mano (AWS Signature V4) para no depender de la AWS CLI.

use crate::config::{carpeta, Config};
use crate::descargas::{bajar, contar, poner, Compartido};
use crate::hw::gb;
use hmac::{Hmac, Mac};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::io::{Read, Write};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::{Duration, Instant};

pub const PIEZA: u64 = 1 << 30;
const GRUPO: &str = "kalesa-anti-crappy";
const DISCO_GB: u32 = 30; // lo máximo de la capa gratis de EBS
const VIDA_MIN: u32 = 7 * 24 * 60;

/// Se pone en true desde la ventana para cancelar (y apagar la instancia).
pub static CANCELAR: AtomicBool = AtomicBool::new(false);

pub const REGIONES: &[(&str, &str)] = &[
    ("us-east-1", "EE. UU. Este (Virginia) · recomendada"),
    ("us-east-2", "EE. UU. Este (Ohio)"),
    ("us-west-2", "EE. UU. Oeste (Oregón)"),
    ("sa-east-1", "Sudamérica (São Paulo)"),
    ("ca-central-1", "Canadá"),
    ("eu-west-1", "Europa (Irlanda)"),
];

// ───────────────────────────── AWS (EC2 Query API firmada con SigV4) ─────────────────────────────

pub struct Aws { llave: String, secreto: String, pub region: String }

fn hex(b: &[u8]) -> String { b.iter().map(|x| format!("{x:02x}")).collect() }
fn sha_hex(b: &[u8]) -> String { hex(&Sha256::digest(b)) }
fn hmac(k: &[u8], m: &str) -> Vec<u8> {
    let mut h = <Hmac<Sha256> as Mac>::new_from_slice(k).expect("hmac");
    h.update(m.as_bytes());
    h.finalize().into_bytes().to_vec()
}

/// Fecha UTC (AAAAMMDD, HHMMSS) sin depender de otra librería.
fn utc_ahora() -> (String, String) {
    let s = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_secs()).unwrap_or(0) as i64;
    let (dias, seg) = (s.div_euclid(86_400), s.rem_euclid(86_400));
    // Algoritmo de días civiles (H. Hinnant)
    let z = dias + 719_468;
    let era = z.div_euclid(146_097);
    let doe = z - era * 146_097;
    let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = doy - (153 * mp + 2) / 5 + 1;
    let m = if mp < 10 { mp + 3 } else { mp - 9 };
    let y = yoe + era * 400 + if m <= 2 { 1 } else { 0 };
    (format!("{y:04}{m:02}{d:02}"), format!("{:02}{:02}{:02}", seg / 3600, seg / 60 % 60, seg % 60))
}

/// Primer texto de una etiqueta en el XML de respuesta.
fn xml_texto(xml: &str, etiqueta: &str) -> Option<String> {
    let doc = roxmltree::Document::parse(xml).ok()?;
    doc.descendants().find(|n| n.has_tag_name(etiqueta)).and_then(|n| n.text()).map(str::to_string)
}

impl Aws {
    pub fn desde(cfg: &Config) -> Result<Aws, String> {
        let secreto = crate::config::descifrar(&cfg.aws_secreto);
        if cfg.aws_llave.trim().is_empty() || secreto.is_empty() {
            return Err("Falta la llave de acceso de AWS (ID y clave secreta) en Modelo → Ultimate anti crappy internet".into());
        }
        Ok(Aws { llave: cfg.aws_llave.trim().into(), secreto, region: cfg.aws_region.clone() })
    }

    /// Una llamada a EC2. Devuelve el XML o un error legible con el código de AWS.
    pub fn llamar(&self, accion: &str, params: &[(String, String)]) -> Result<String, String> {
        let host = format!("ec2.{}.amazonaws.com", self.region);
        let mut f = url::form_urlencoded::Serializer::new(String::new());
        f.append_pair("Action", accion).append_pair("Version", "2016-11-15");
        for (k, v) in params { f.append_pair(k, v); }
        let cuerpo = f.finish();
        let (dia, hora) = utc_ahora();
        let amz = format!("{dia}T{hora}Z");
        let tipo = "application/x-www-form-urlencoded; charset=utf-8";
        let firmados = "content-type;host;x-amz-date";
        let canonica = format!("POST\n/\n\ncontent-type:{tipo}\nhost:{host}\nx-amz-date:{amz}\n\n{firmados}\n{}", sha_hex(cuerpo.as_bytes()));
        let alcance = format!("{dia}/{}/ec2/aws4_request", self.region);
        let a_firmar = format!("AWS4-HMAC-SHA256\n{amz}\n{alcance}\n{}", sha_hex(canonica.as_bytes()));
        let k = hmac(format!("AWS4{}", self.secreto).as_bytes(), &dia);
        let k = hmac(&k, &self.region);
        let k = hmac(&k, "ec2");
        let k = hmac(&k, "aws4_request");
        let firma = hex(&hmac(&k, &a_firmar));
        let auth = format!("AWS4-HMAC-SHA256 Credential={}/{alcance}, SignedHeaders={firmados}, Signature={firma}", self.llave);
        let r = ureq::AgentBuilder::new().timeout_connect(Duration::from_secs(20)).timeout_read(Duration::from_secs(60)).build()
            .post(&format!("https://{host}/"))
            .set("Content-Type", tipo).set("X-Amz-Date", &amz).set("Authorization", &auth)
            .send_string(&cuerpo);
        match r {
            Ok(resp) => resp.into_string().map_err(|e| e.to_string()),
            Err(ureq::Error::Status(codigo, resp)) => {
                let x = resp.into_string().unwrap_or_default();
                let c = xml_texto(&x, "Code").unwrap_or_default();
                let m = xml_texto(&x, "Message").unwrap_or_else(|| x.chars().take(300).collect());
                Err(format!("AWS {accion} respondió {codigo} {c}: {m}{}", explicar(&c)))
            }
            Err(e) => Err(format!("Sin conexión con AWS ({accion}): {e}")),
        }
    }

    /// Tipos de instancia de capa gratis en la región (x86_64). Vacío: la cuenta ya no tiene capa gratis.
    pub fn tipos_gratis(&self) -> Result<Vec<String>, String> {
        let x = self.llamar("DescribeInstanceTypes", &p(&[
            ("Filter.1.Name", "free-tier-eligible"), ("Filter.1.Value.1", "true"),
            ("Filter.2.Name", "processor-info.supported-architecture"), ("Filter.2.Value.1", "x86_64"),
        ]))?;
        let doc = roxmltree::Document::parse(&x).map_err(|e| e.to_string())?;
        let mut v: Vec<String> = doc.descendants().filter(|n| n.has_tag_name("instanceType")).filter_map(|n| n.text().map(str::to_string)).collect();
        let pref = ["t3.micro", "t2.micro", "t3.small", "t4g.micro"];
        v.sort_by_key(|t| pref.iter().position(|q| q == t).unwrap_or(99));
        v.dedup();
        Ok(v)
    }

    /// Amazon Linux 2023 más reciente (x86_64): (id, dispositivo raíz).
    fn imagen(&self) -> Result<(String, String), String> {
        let x = self.llamar("DescribeImages", &p(&[
            ("Owner.1", "amazon"), ("Filter.1.Name", "name"), ("Filter.1.Value.1", "al2023-ami-2023*-x86_64"),
            ("Filter.2.Name", "state"), ("Filter.2.Value.1", "available"),
        ]))?;
        let doc = roxmltree::Document::parse(&x).map_err(|e| e.to_string())?;
        let hijo = |n: roxmltree::Node, t: &str| n.children().find(|c| c.has_tag_name(t)).and_then(|c| c.text()).unwrap_or("").to_string();
        doc.descendants().filter(|n| n.has_tag_name("item") && n.children().any(|c| c.has_tag_name("imageId")))
            .map(|n| (hijo(n, "creationDate"), hijo(n, "imageId"), hijo(n, "rootDeviceName")))
            .max().map(|(_, id, raiz)| (id, if raiz.is_empty() { "/dev/xvda".into() } else { raiz }))
            .ok_or_else(|| "No encontré la imagen de Amazon Linux 2023 en esta región".into())
    }

    /// Grupo de seguridad con el puerto 80 abierto (el modelo es público; el token evita curiosos).
    fn grupo(&self, pp: &Compartido) -> Result<String, String> {
        let x = self.llamar("DescribeSecurityGroups", &p(&[("Filter.1.Name", "group-name"), ("Filter.1.Value.1", GRUPO)]))?;
        if let Some(id) = xml_texto(&x, "groupId") { contar(pp, format!("Grupo de seguridad {GRUPO} ya existe ({id})")); return Ok(id); }
        let crear = || self.llamar("CreateSecurityGroup", &p(&[("GroupName", GRUPO), ("GroupDescription", "Kalesa: descarga de modelos por pedazos (puerto 80)")]));
        let x = match crear() {
            Ok(x) => x,
            Err(e) if e.contains("VPCIdNotSpecified") || e.contains("No default VPC") => {
                contar(pp, "La cuenta no tiene VPC por defecto: la creo (CreateDefaultVpc)");
                self.llamar("CreateDefaultVpc", &[])?;
                std::thread::sleep(Duration::from_secs(5));
                crear()?
            }
            Err(e) => return Err(e),
        };
        let id = xml_texto(&x, "groupId").ok_or("AWS no devolvió el grupo de seguridad")?;
        contar(pp, format!("Grupo de seguridad creado: {id}"));
        match self.llamar("AuthorizeSecurityGroupIngress", &p(&[
            ("GroupId", &id), ("IpPermissions.1.IpProtocol", "tcp"), ("IpPermissions.1.FromPort", "80"), ("IpPermissions.1.ToPort", "80"),
            ("IpPermissions.1.IpRanges.1.CidrIp", "0.0.0.0/0"), ("IpPermissions.1.IpRanges.1.Description", "Kalesa estacion"),
        ])) {
            Ok(_) => contar(pp, "Puerto 80 abierto en el grupo de seguridad"),
            Err(e) if e.contains("Duplicate") => {}
            Err(e) => return Err(e),
        }
        Ok(id)
    }

    /// (estado, IP pública)
    pub fn instancia(&self, id: &str) -> Result<(String, Option<String>), String> {
        let x = self.llamar("DescribeInstances", &p(&[("InstanceId.1", id)]))?;
        let doc = roxmltree::Document::parse(&x).map_err(|e| e.to_string())?;
        let estado = doc.descendants().find(|n| n.has_tag_name("instanceState"))
            .and_then(|n| n.children().find(|c| c.has_tag_name("name"))).and_then(|n| n.text()).unwrap_or("desconocido").to_string();
        Ok((estado, xml_texto(&x, "ipAddress")))
    }

    pub fn terminar(&self, id: &str) -> Result<(), String> { self.llamar("TerminateInstances", &p(&[("InstanceId.1", id)])).map(|_| ()) }
    fn borrar_grupo(&self, id: &str) -> Result<(), String> { self.llamar("DeleteSecurityGroup", &p(&[("GroupId", id)])).map(|_| ()) }
}

fn p(v: &[(&str, &str)]) -> Vec<(String, String)> { v.iter().map(|(a, b)| (a.to_string(), b.to_string())).collect() }

/// Pista en español para los errores de AWS más comunes.
fn explicar(codigo: &str) -> &'static str {
    match codigo {
        "AuthFailure" | "InvalidClientTokenId" => " → La llave de acceso no es válida. Revisa el ID y la clave secreta.",
        "SignatureDoesNotMatch" => " → La clave secreta no coincide (o la hora de la PC está mal).",
        "RequestExpired" => " → La hora de esta PC está desfasada. Sincroniza el reloj de Windows.",
        "UnauthorizedOperation" => " → El usuario de AWS no tiene permiso. Dale la política AmazonEC2FullAccess en IAM.",
        "OptInRequired" | "PendingVerification" => " → La cuenta de AWS aún no está activa (falta verificar la tarjeta o el correo).",
        "VcpuLimitExceeded" | "InstanceLimitExceeded" => " → La cuenta llegó a su límite de instancias. Apaga otras o pide más cupo.",
        "InsufficientInstanceCapacity" => " → AWS no tiene capacidad ahora en esa región. Prueba otra región o más tarde.",
        "Unsupported" => " → Ese tipo de instancia no está disponible en esa zona; prueba otra región.",
        _ => "",
    }
}

// ───────────────────────────── Lo que corre en la instancia ─────────────────────────────

/// Servidor HTTP mínimo (Python, viene en Amazon Linux): pedazos con Range, borrar pedazos y estado en JSON.
const SERVIDOR_PY: &str = r#"import sys, os, json, re, time, shutil
from http.server import ThreadingHTTPServer, BaseHTTPRequestHandler
TOKEN, D = sys.argv[1], sys.argv[2]
INICIO = time.time()
PIEZA = re.compile(r'\.pieza\d{3}$')
def leer(n, d=''):
    try:
        with open(os.path.join(D, n)) as f: return f.read()
    except OSError: return d
class H(BaseHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'
    def log_message(self, *a): pass
    def nombre(self):
        partes = self.path.split('?')[0].strip('/').split('/')
        if len(partes) != 2 or partes[0] != TOKEN or partes[1].startswith('.'): return None
        return partes[1]
    def mandar(self, codigo, cuerpo=b'', tipo='text/plain', extra=()):
        self.send_response(codigo)
        self.send_header('Content-Type', tipo); self.send_header('Content-Length', str(len(cuerpo)))
        for k, v in extra: self.send_header(k, v)
        self.end_headers(); self.wfile.write(cuerpo)
    def do_GET(self):
        n = self.nombre()
        if n is None: return self.mandar(404)
        if n == 'estado': return self.estado()
        f = os.path.join(D, n)
        if not PIEZA.search(n) or not os.path.isfile(f): return self.mandar(404)
        tam = os.path.getsize(f); ini, fin, cod = 0, tam - 1, 200
        m = re.match(r'bytes=(\d+)-(\d*)$', self.headers.get('Range') or '')
        if m:
            ini = int(m.group(1))
            if ini >= tam: return self.mandar(416, extra=[('Content-Range', 'bytes */%d' % tam)])
            fin = min(int(m.group(2)) if m.group(2) else tam - 1, tam - 1); cod = 206
        self.send_response(cod)
        self.send_header('Content-Type', 'application/octet-stream'); self.send_header('Accept-Ranges', 'bytes')
        self.send_header('Content-Length', str(fin - ini + 1))
        if cod == 206: self.send_header('Content-Range', 'bytes %d-%d/%d' % (ini, fin, tam))
        self.end_headers()
        with open(f, 'rb') as h:
            h.seek(ini); falta = fin - ini + 1
            while falta > 0:
                b = h.read(min(1 << 20, falta))
                if not b: break
                self.wfile.write(b); falta -= len(b)
    def do_DELETE(self):
        n = self.nombre()
        if n is None or not PIEZA.search(n): return self.mandar(404)
        try: os.remove(os.path.join(D, n))
        except FileNotFoundError: pass
        self.mandar(204)
    def estado(self):
        piezas = []
        for l in leer('piezas.txt').splitlines():
            c = l.split()
            if len(c) == 6:
                piezas.append({'nombre': c[0], 'tam': int(c[1]), 'sha256': c[2], 'archivo': c[3], 'i': int(c[4]), 'de': int(c[5]),
                               'en_nube': os.path.exists(os.path.join(D, c[0]))})
        bajando = [{'nombre': n, 'bytes': os.path.getsize(os.path.join(D, n))} for n in os.listdir(D) if n.endswith('.tmp')]
        try:
            with open('/var/log/kalesa.log') as f: log = f.read().splitlines()[-12:]
        except OSError: log = []
        cuerpo = json.dumps({'fase': leer('fase.txt').strip(), 'listo': os.path.exists(os.path.join(D, 'listo')), 'piezas': piezas,
            'bajando': bajando, 'disco_libre': shutil.disk_usage(D).free, 'segundos': int(time.time() - INICIO),
            'carga': os.getloadavg()[0] if hasattr(os, 'getloadavg') else 0, 'log': log}).encode()
        self.mandar(200, cuerpo, 'application/json')
ThreadingHTTPServer(('', int(sys.argv[3]) if len(sys.argv) > 3 else 80), H).serve_forever()
"#;

/// Script de arranque (cloud-init): levanta el servidor, baja de Hugging Face por rangos de 1 GB y verifica.
fn script(token: &str, archivos: &[(String, String, u64)]) -> String {
    let lista: String = archivos.iter().map(|(n, u, t)| format!("{}|{u}|{t}\n", n.rsplit('/').next().unwrap_or(n))).collect();
    format!(r#"#!/bin/bash
# Kalesa · Ultimate anti crappy internet
exec >> /var/log/kalesa.log 2>&1
echo "$(date -u +%H:%M:%S) Arranque de la instancia"
shutdown -h +{VIDA_MIN} "Kalesa: se apaga sola a los 7 dias"
TOKEN='{token}'
PIEZA={PIEZA}
D=/srv/kalesa; mkdir -p $D; cd $D
fase() {{ echo "$*" > $D/fase.txt; echo "$(date -u +%H:%M:%S) $*"; }}
fase "Levantando el servidor de pedazos"
cat > /srv/servidor.py <<'PYEOF'
{SERVIDOR_PY}PYEOF
nohup python3 /srv/servidor.py "$TOKEN" "$D" > /var/log/kalesa-http.log 2>&1 &
cat > lista.txt <<'LEOF'
{lista}LEOF
touch piezas.txt
while IFS='|' read -r nombre url tam; do
  [ -z "$nombre" ] && continue
  n=$(( (tam + PIEZA - 1) / PIEZA ))
  fase "Archivo $nombre: $n pedazos de 1 GB"
  for ((i=0; i<n; i++)); do
    ini=$((i*PIEZA)); fin=$((ini+PIEZA-1)); [ $fin -ge $tam ] && fin=$((tam-1)); largo=$((fin-ini+1))
    p=$(printf '%s.pieza%03d' "$nombre" "$i")
    awk -v p="$p" '$1==p{{f=1}} END{{exit !f}}' piezas.txt && continue
    while [ $(df --output=avail -B1 $D | tail -1) -lt $((largo + 1073741824)) ]; do
      fase "Disco de la nube lleno: espero a que la estacion se lleve pedazos"; sleep 15
    done
    fase "Bajando de Hugging Face el pedazo $((i+1)) de $n ($nombre)"
    intento=0
    until [ -f "$p.tmp" ] && [ $(stat -c%s "$p.tmp") -eq $largo ]; do
      intento=$((intento+1))
      rm -f "$p.tmp"
      curl -sSL --fail --connect-timeout 20 --retry 5 --retry-delay 5 -r $ini-$fin -o "$p.tmp" "$url" || {{ echo "curl fallo en el pedazo $((i+1)), intento $intento"; sleep 10; }}
    done
    sha=$(sha256sum "$p.tmp" | cut -d' ' -f1)
    mv "$p.tmp" "$p"
    echo "$p $largo $sha $nombre $i $n" >> piezas.txt
    fase "Pedazo $((i+1)) de $n listo en la nube (sha256 ${{sha:0:12}}...)"
  done
done < lista.txt
touch listo
fase "Listo: todos los pedazos estan en la nube"
"#)
}

// ───────────────────────────── Lo que hace la estación ─────────────────────────────

/// Sesión guardada para continuar si se cierra la estación (y para no dejar instancias olvidadas).
#[derive(Serialize, Deserialize, Clone)]
pub struct Sesion { pub region: String, pub instancia: String, pub grupo: String, pub token: String, pub repo: String, pub archivos: Vec<String> }

fn ruta_sesion() -> PathBuf { carpeta().join("nube.json") }
pub fn sesion() -> Option<Sesion> { std::fs::read_to_string(ruta_sesion()).ok().and_then(|s| serde_json::from_str(&s).ok()) }
fn guardar_sesion(s: &Sesion) { if let Ok(t) = serde_json::to_string_pretty(s) { let _ = std::fs::write(ruta_sesion(), t); } }

#[derive(Deserialize, Default)]
struct EstadoNube { fase: String, listo: bool, piezas: Vec<PiezaNube>, bajando: Vec<Bajando>, disco_libre: u64, segundos: u64, log: Vec<String> }
#[derive(Deserialize, Clone)]
struct PiezaNube { nombre: String, tam: u64, sha256: String, archivo: String, i: u32, de: u32, en_nube: bool }
#[derive(Deserialize)]
struct Bajando { nombre: String, bytes: u64 }

fn token_nuevo() -> String {
    use rand::Rng;
    let mut r = rand::thread_rng();
    (0..32).map(|_| char::from(b"abcdefghijkmnpqrstuvwxyz23456789"[r.gen_range(0..32)])).collect()
}

fn cancelado() -> Result<(), String> { if CANCELAR.load(Ordering::SeqCst) { Err("Cancelado".into()) } else { Ok(()) } }

/// Espera `s` segundos revisando si se canceló.
fn esperar(s: u64) -> Result<(), String> { for _ in 0..s * 4 { cancelado()?; std::thread::sleep(Duration::from_millis(250)); } Ok(()) }

fn leer_estado(ip: &str, token: &str) -> Result<EstadoNube, String> {
    ureq::AgentBuilder::new().timeout_connect(Duration::from_secs(10)).timeout_read(Duration::from_secs(20)).build()
        .get(&format!("http://{ip}/{token}/estado")).call().map_err(|e| e.to_string())?
        .into_json::<EstadoNube>().map_err(|e| e.to_string())
}

fn sha_archivo(f: &Path) -> Result<String, String> {
    let mut h = Sha256::new();
    let mut r = std::fs::File::open(f).map_err(|e| e.to_string())?;
    let mut buf = vec![0u8; 4 << 20];
    loop { let n = r.read(&mut buf).map_err(|e| e.to_string())?; if n == 0 { break; } h.update(&buf[..n]); }
    Ok(hex(&h.finalize()))
}

/// Crea (o retoma) la instancia y devuelve (sesión, IP).
fn levantar(aws: &Aws, repo: &str, archivos: &[(String, u64, Option<String>)], p: &Compartido) -> Result<(Sesion, String), String> {
    let nombres: Vec<String> = archivos.iter().map(|a| a.0.clone()).collect();
    if let Some(s) = sesion() {
        if s.repo == repo && s.archivos == nombres && s.region == aws.region {
            contar(p, format!("Hay una instancia de una vez anterior ({}); reviso si sigue viva", s.instancia));
            match aws.instancia(&s.instancia) {
                Ok((e, Some(ip))) if e == "running" || e == "pending" => { contar(p, format!("La instancia sigue {e} en {ip}: continúo con ella")); return Ok((s, ip)); }
                Ok((e, _)) => contar(p, format!("La instancia anterior está «{e}»: creo una nueva (lo ya traído no se vuelve a bajar)")),
                Err(e) => contar(p, format!("No pude revisar la anterior ({e}); creo una nueva")),
            }
        } else {
            contar(p, format!("Queda una instancia de otro modelo ({}): la apago", s.instancia));
            if let Ok(a) = Aws::desde_region(aws, &s.region) { let _ = a.terminar(&s.instancia); }
        }
    }
    poner(p, |g| g.etiqueta = "AWS: revisando la capa gratis…".into());
    contar(p, format!("Conectando con AWS en {} (EC2)", aws.region));
    let tipos = aws.tipos_gratis()?;
    let tipo = tipos.first().cloned().ok_or_else(|| format!(
        "Tu cuenta no tiene tipos de instancia de capa gratis en {}. Se acabó la capa gratis o la región no la ofrece: prueba otra región. No creé nada para que no te cobren.", aws.region))?;
    contar(p, format!("Capa gratis disponible: {} → uso {tipo}", tipos.join(", ")));
    let (ami, raiz) = aws.imagen()?;
    contar(p, format!("Imagen: Amazon Linux 2023 ({ami}), disco raíz {raiz}"));
    let grupo = aws.grupo(p)?;
    let token = token_nuevo();
    let urls: Vec<(String, String, u64)> = archivos.iter().map(|(n, t, _)| (n.clone(), format!("https://huggingface.co/{repo}/resolve/main/{n}"), *t)).collect();
    use base64::Engine;
    let datos = base64::engine::general_purpose::STANDARD.encode(script(&token, &urls));
    poner(p, |g| g.etiqueta = "AWS: creando la instancia…".into());
    let x = aws.llamar("RunInstances", &p_(&[
        ("ImageId", ami.as_str()), ("InstanceType", tipo.as_str()), ("MinCount", "1"), ("MaxCount", "1"),
        ("UserData", datos.as_str()), ("SecurityGroupId.1", grupo.as_str()), ("InstanceInitiatedShutdownBehavior", "terminate"),
        ("BlockDeviceMapping.1.DeviceName", raiz.as_str()), ("BlockDeviceMapping.1.Ebs.VolumeSize", &DISCO_GB.to_string()),
        ("BlockDeviceMapping.1.Ebs.VolumeType", "gp3"), ("BlockDeviceMapping.1.Ebs.DeleteOnTermination", "true"),
        ("TagSpecification.1.ResourceType", "instance"),
        ("TagSpecification.1.Tag.1.Key", "Name"), ("TagSpecification.1.Tag.1.Value", "Kalesa · Ultimate anti crappy internet"),
        ("TagSpecification.1.Tag.2.Key", "kalesa"), ("TagSpecification.1.Tag.2.Value", "anti-crappy"),
    ]))?;
    let id = xml_texto(&x, "instanceId").ok_or("AWS no devolvió el id de la instancia")?;
    let s = Sesion { region: aws.region.clone(), instancia: id.clone(), grupo, token, repo: repo.into(), archivos: nombres };
    guardar_sesion(&s);
    poner(p, |g| g.nube = Some(id.clone()));
    contar(p, format!("Instancia creada: {id} ({tipo}, disco de {DISCO_GB} GB que se borra con ella, se apaga sola a los 7 días)"));
    // Esperar IP pública
    let t0 = Instant::now();
    let mut ultimo = String::new();
    loop {
        esperar(5)?;
        match aws.instancia(&id) {
            Ok((e, ip)) => {
                if e != ultimo { contar(p, format!("Instancia {id}: {e}")); ultimo = e.clone(); }
                poner(p, |g| g.etiqueta = format!("AWS: instancia {e} · {} s", t0.elapsed().as_secs()));
                if e == "running" { if let Some(ip) = ip { contar(p, format!("IP pública: {ip}")); return Ok((s, ip)); } }
                if e == "terminated" || e == "shutting-down" { return Err(format!("La instancia {id} se apagó sola al arrancar; revisa la consola de EC2")); }
            }
            Err(e) => contar(p, format!("No pude consultar la instancia (reintento): {e}")),
        }
        if t0.elapsed() > Duration::from_secs(600) { return Err("La instancia no arrancó en 10 minutos".into()); }
    }
}

fn p_(v: &[(&str, &str)]) -> Vec<(String, String)> { p(v) }

impl Aws {
    fn desde_region(a: &Aws, region: &str) -> Result<Aws, String> { Ok(Aws { llave: a.llave.clone(), secreto: a.secreto.clone(), region: region.into() }) }
}

/// Baja el modelo por AWS. Devuelve la ruta de la primera parte (la que se le pasa a llama-server).
pub fn bajar_por_aws(cfg: &Config, repo: &str, cuants: &[&str], dir: &Path, p: &Compartido) -> Result<PathBuf, String> {
    CANCELAR.store(false, Ordering::SeqCst);
    poner(p, |g| g.lineas.clear());
    contar(p, "Ultimate anti crappy internet: el modelo lo baja una instancia de AWS y aquí llegan pedazos de 1 GB");
    let aws = Aws::desde(cfg)?;
    poner(p, |g| g.etiqueta = "Buscando el modelo en Hugging Face…".into());
    let archivos = crate::descargas::archivos_con_firma(repo, cuants)?;
    let total: u64 = archivos.iter().map(|a| a.1).sum();
    contar(p, format!("Modelo {repo}: {} archivo(s), {} en total, {} pedazos", archivos.len(), gb(total),
        archivos.iter().map(|a| a.1.div_ceil(PIEZA)).sum::<u64>()));
    // ¿Ya está todo aquí?
    let finales: Vec<PathBuf> = archivos.iter().map(|(n, _, _)| dir.join(n.rsplit('/').next().unwrap_or(n))).collect();
    if finales.iter().all(|f| f.exists()) { contar(p, "El modelo ya estaba completo en esta PC"); return Ok(finales[0].clone()); }

    let piezas_dir = dir.join("pedazos");
    std::fs::create_dir_all(&piezas_dir).map_err(|e| e.to_string())?;
    let verificadas_txt = piezas_dir.join("verificadas.txt");
    let mut verificadas: std::collections::HashMap<String, String> = std::fs::read_to_string(&verificadas_txt).unwrap_or_default()
        .lines().filter_map(|l| l.split_once(' ').map(|(a, b)| (a.to_string(), b.to_string()))).collect();
    verificadas.retain(|n, _| piezas_dir.join(format!("{n}.bin")).exists());
    if !verificadas.is_empty() { contar(p, format!("Ya hay {} pedazos verificados en esta PC de una vez anterior", verificadas.len())); }

    let resultado = (|| -> Result<PathBuf, String> {
        let (s, ip) = levantar(&aws, repo, &archivos, p)?;
        poner(p, |g| g.nube = Some(s.instancia.clone()));
        // Esperar a que el servidor de la instancia responda
        let t0 = Instant::now();
        let mut estado = loop {
            cancelado()?;
            poner(p, |g| g.etiqueta = format!("AWS: la instancia está instalando su servidor · {} s", t0.elapsed().as_secs()));
            match leer_estado(&ip, &s.token) {
                Ok(e) => { contar(p, format!("El servidor de la instancia responde: «{}»", e.fase)); break e; }
                Err(_) if t0.elapsed() < Duration::from_secs(900) => esperar(10)?,
                Err(e) => return Err(format!("La instancia no responde en http://{ip}/ después de 15 minutos: {e}")),
            }
        };
        let mut log_visto: Vec<String> = Vec::new();
        let mut antes: Option<(Instant, u64)> = None;
        let mut sin_red = 0u32;
        let mut fase_vista = String::new();
        loop {
            cancelado()?;
            // Detalle de lo que pasa en la nube
            for l in &estado.log { if !log_visto.contains(l) { contar(p, format!("☁ {l}")); log_visto.push(l.clone()); } }
            if log_visto.len() > 400 { log_visto.drain(..200); }
            if estado.fase != fase_vista { fase_vista = estado.fase.clone(); }
            let en_nube_bytes: u64 = estado.piezas.iter().map(|x| x.tam).sum::<u64>() + estado.bajando.iter().map(|b| b.bytes).sum::<u64>();
            let vel = antes.map(|(t, b)| (en_nube_bytes.saturating_sub(b)) as f64 / t.elapsed().as_secs_f64().max(1.0) / 1e6);
            antes = Some((Instant::now(), en_nube_bytes));
            let aqui: u64 = estado.piezas.iter().filter(|x| verificadas.contains_key(&x.nombre)).map(|x| x.tam).sum();
            poner(p, |g| {
                g.etiqueta = format!("Nube: {} de {} en AWS{} · aquí {} verificados · disco nube libre {} · instancia arriba {} min",
                    gb(en_nube_bytes.min(total)), gb(total), vel.map(|v| format!(" ({v:.0} MB/s)")).unwrap_or_default(),
                    gb(aqui), gb(estado.disco_libre), estado.segundos / 60);
                g.hecho = aqui; g.total = total;
            });
            for b in &estado.bajando {
                poner(p, |g| g.etiqueta = format!("{} · AWS está bajando {} ({})", g.etiqueta, b.nombre.trim_end_matches(".tmp"), gb(b.bytes)));
            }
            // Traer los pedazos que ya están en la nube
            let mut pendientes: Vec<PiezaNube> = estado.piezas.iter().filter(|x| !verificadas.contains_key(&x.nombre) && x.en_nube).cloned().collect();
            pendientes.sort_by(|a, b| (a.archivo.as_str(), a.i).cmp(&(b.archivo.as_str(), b.i)));
            if let Some(x) = pendientes.first() {
                let destino = piezas_dir.join(format!("{}.bin", x.nombre));
                let url = format!("http://{ip}/{}/{}", s.token, x.nombre);
                contar(p, format!("Trayendo el pedazo {} de {} de {} ({})", x.i + 1, x.de, x.archivo, gb(x.tam)));
                let t = Instant::now();
                match bajar(&url, &destino, p, &format!("Pedazo {} de {} · {}", x.i + 1, x.de, x.archivo)) {
                    Ok(()) => {
                        let tam = std::fs::metadata(&destino).map(|m| m.len()).unwrap_or(0);
                        let sha = sha_archivo(&destino)?;
                        if tam == x.tam && sha == x.sha256 {
                            verificadas.insert(x.nombre.clone(), sha.clone());
                            if let Ok(mut f) = std::fs::OpenOptions::new().create(true).append(true).open(&verificadas_txt) { let _ = writeln!(f, "{} {sha}", x.nombre); }
                            let s_ = t.elapsed().as_secs_f64().max(1.0);
                            contar(p, format!("✔ Pedazo {} de {} verificado (sha256 {}…) en {:.0} s, {:.1} MB/s", x.i + 1, x.de, &sha[..12], s_, x.tam as f64 / s_ / 1e6));
                        } else {
                            contar(p, format!("✘ El pedazo {} llegó dañado ({} bytes, sha {}…, se esperaba {}…): lo borro y lo pido otra vez", x.i + 1, tam, &sha[..12], &x.sha256[..12.min(x.sha256.len())]));
                            let _ = std::fs::remove_file(&destino);
                        }
                    }
                    Err(e) => { contar(p, format!("Se cortó el pedazo {} ({e}); sigo intentando, no se pierde lo ya bajado", x.i + 1)); esperar(10)?; }
                }
            } else if estado.listo && estado.piezas.iter().all(|x| verificadas.contains_key(&x.nombre)) {
                contar(p, format!("Los {} pedazos están aquí y verificados", estado.piezas.len()));
                break;
            } else {
                esperar(5)?;
            }
            // Si el disco de la nube se llena (modelos grandes), se borran allá los pedazos que ya están aquí
            if estado.disco_libre < 3 << 30 {
                for x in estado.piezas.iter().filter(|x| x.en_nube && verificadas.contains_key(&x.nombre)) {
                    let _ = ureq::delete(&format!("http://{ip}/{}/{}", s.token, x.nombre)).call();
                    contar(p, format!("Borré en la nube el pedazo {} de {} (ya está aquí) para hacer espacio", x.i + 1, x.archivo));
                }
            }
            estado = loop {
                match leer_estado(&ip, &s.token) {
                    Ok(e) => { if sin_red > 0 { contar(p, format!("Volvió la conexión con la instancia tras {sin_red} intentos")); } sin_red = 0; break e; }
                    Err(e) => {
                        sin_red += 1;
                        if sin_red == 1 || sin_red % 12 == 0 { contar(p, format!("Sin conexión con la instancia ({e}); sigo intentando")); }
                        poner(p, |g| g.etiqueta = format!("Sin conexión con la instancia de AWS · intento {sin_red} (lo traído está a salvo)"));
                        esperar(10)?;
                        if sin_red % 30 == 0 {
                            if let Ok((est, _)) = aws.instancia(&s.instancia) {
                                if est != "running" { return Err(format!("La instancia quedó «{est}». Pulsa Reintentar: se crea otra y lo ya traído se conserva")); }
                            }
                        }
                    }
                }
            };
        }
        // Unir pedazos y verificar contra Hugging Face
        for ((nombre, tam, sha_hf), destino) in archivos.iter().zip(&finales) {
            if destino.exists() { continue; }
            let base = nombre.rsplit('/').next().unwrap_or(nombre);
            let mut mias: Vec<&PiezaNube> = estado.piezas.iter().filter(|x| x.archivo == base).collect();
            mias.sort_by_key(|x| x.i);
            let parcial = destino.with_extension("uniendo");
            contar(p, format!("Uniendo {} pedazos en {base}", mias.len()));
            let mut out = std::io::BufWriter::with_capacity(8 << 20, std::fs::File::create(&parcial).map_err(|e| e.to_string())?);
            let mut h = Sha256::new();
            let mut hecho = 0u64;
            let mut buf = vec![0u8; 4 << 20];
            for x in &mias {
                cancelado()?;
                let mut r = std::fs::File::open(piezas_dir.join(format!("{}.bin", x.nombre))).map_err(|e| format!("Falta el pedazo {}: {e}", x.nombre))?;
                loop {
                    let n = r.read(&mut buf).map_err(|e| e.to_string())?;
                    if n == 0 { break; }
                    out.write_all(&buf[..n]).map_err(|e| format!("No se pudo escribir (¿disco lleno?): {e}"))?;
                    h.update(&buf[..n]); hecho += n as u64;
                    poner(p, |g| { g.etiqueta = format!("Uniendo {base} · pedazo {} de {}", x.i + 1, x.de); g.hecho = hecho; g.total = *tam; });
                }
            }
            out.flush().map_err(|e| e.to_string())?;
            drop(out);
            let sha = hex(&h.finalize());
            if hecho != *tam { return Err(format!("{base} quedó de {} y debía ser de {}", gb(hecho), gb(*tam))); }
            match sha_hf {
                Some(esperado) if *esperado != sha => {
                    let _ = std::fs::remove_file(&parcial);
                    return Err(format!("{base} no coincide con el SHA-256 de Hugging Face ({}… ≠ {}…). Se borró; pulsa Reintentar", &sha[..12], &esperado[..12]));
                }
                Some(_) => contar(p, format!("✔ {base} coincide con el SHA-256 de Hugging Face ({}…)", &sha[..12])),
                None => contar(p, format!("{base} unido (Hugging Face no publica SHA-256 de este archivo; cada pedazo sí se verificó)")),
            }
            std::fs::rename(&parcial, destino).map_err(|e| e.to_string())?;
            for x in &mias { let _ = std::fs::remove_file(piezas_dir.join(format!("{}.bin", x.nombre))); }
        }
        let _ = std::fs::remove_dir_all(&piezas_dir);
        Ok(finales[0].clone())
    })();

    // Pase lo que pase (salvo un corte de internet a mitad), no dejar la instancia prendida si ya no sirve
    match &resultado {
        Ok(_) => apagar(&aws, p),
        Err(e) if e == "Cancelado" => { contar(p, "Cancelado: apago la instancia"); apagar(&aws, p); }
        Err(e) => contar(p, format!("Se detuvo: {e}. La instancia queda encendida para continuar al reintentar (o apágala en Modelo)")),
    }
    resultado
}

/// Apaga y borra la instancia de la sesión guardada y su grupo de seguridad.
pub fn apagar(aws_base: &Aws, p: &Compartido) {
    let Some(s) = sesion() else { return };
    let aws = Aws::desde_region(aws_base, &s.region).unwrap_or(Aws { llave: aws_base.llave.clone(), secreto: aws_base.secreto.clone(), region: s.region.clone() });
    match aws.terminar(&s.instancia) {
        Ok(()) => contar(p, format!("Instancia {} terminada: su disco se borra con ella", s.instancia)),
        Err(e) => { contar(p, format!("No pude terminar la instancia {}: {e}. Apágala en la consola de EC2", s.instancia)); return; }
    }
    let _ = std::fs::remove_file(ruta_sesion());
    poner(p, |g| g.nube = None);
    // El grupo de seguridad solo se puede borrar cuando la instancia terminó del todo
    let grupo = s.grupo.clone();
    let p2 = p.clone();
    std::thread::spawn(move || {
        for _ in 0..36 {
            std::thread::sleep(Duration::from_secs(10));
            if matches!(aws.instancia(&s.instancia), Ok((e, _)) if e == "terminated") {
                match aws.borrar_grupo(&grupo) { Ok(()) => contar(&p2, format!("Grupo de seguridad {grupo} borrado")), Err(e) => contar(&p2, format!("El grupo {grupo} queda (no cuesta nada): {e}")) }
                return;
            }
        }
    });
}

/// Prueba la cuenta: devuelve un texto con lo que encontró.
pub fn probar(cfg: &Config) -> Result<String, String> {
    let aws = Aws::desde(cfg)?;
    let tipos = aws.tipos_gratis()?;
    if tipos.is_empty() {
        return Err(format!("La cuenta responde, pero no tiene instancias de capa gratis en {}. Prueba otra región.", aws.region));
    }
    let (ami, _) = aws.imagen()?;
    Ok(format!("Cuenta lista en {}: capa gratis con {} · imagen {ami}", aws.region, tipos.join(", ")))
}

#[cfg(test)]
mod pruebas {
    use super::*;

    #[test]
    fn firma_y_fecha() {
        let (d, h) = utc_ahora();
        assert_eq!(d.len(), 8); assert_eq!(h.len(), 6);
        // Vector de prueba de AWS para la llave derivada (documentación de SigV4)
        let k = hmac(b"AWS4wJalrXUtnFEMI/K7MDENG+bPxRfiCYEXAMPLEKEY", "20120215");
        let k = hmac(&k, "us-east-1"); let k = hmac(&k, "iam"); let k = hmac(&k, "aws4_request");
        assert_eq!(hex(&k), "f4780e2d9f65fa895f9c67b32ce1baf0b0d8a43505a000a1a9e090d414db404d");
    }

    #[test]
    fn script_lista_y_servidor() {
        let s = script("tok", &[("carpeta/m-00001-of-00002.gguf".into(), "https://huggingface.co/a/b/resolve/main/carpeta/m-00001-of-00002.gguf".into(), 5)]);
        assert!(s.contains("m-00001-of-00002.gguf|https://huggingface.co/a/b/resolve/main/carpeta/m-00001-of-00002.gguf|5"));
        assert!(s.contains("ThreadingHTTPServer")); assert!(s.contains("shutdown -h +10080"));
        assert!(s.contains("PIEZA=1073741824"));
        // Para revisar la sintaxis con bash -n y python (ver pruebas de la estación)
        let d = std::env::temp_dir().join("kalesa-nube"); let _ = std::fs::create_dir_all(&d);
        std::fs::write(d.join("arranque.sh"), &s).unwrap();
        std::fs::write(d.join("servidor.py"), SERVIDOR_PY).unwrap();
    }
}
