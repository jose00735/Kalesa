//! Detección del equipo: GPU (VRAM dedicada), RAM y núcleos.

#[derive(Clone, Default)]
pub struct Equipo {
    pub gpu: String,
    pub vram: u64,
    pub ram: u64,
    pub nucleos: usize,
    pub hilos: usize,
}

pub fn detectar() -> Equipo {
    let hilos = std::thread::available_parallelism().map(|n| n.get()).unwrap_or(8);
    let (gpu, vram) = gpu();
    Equipo { gpu, vram, ram: ram(), nucleos: (hilos / 2).max(1), hilos }
}

#[cfg(windows)]
fn gpu() -> (String, u64) {
    use windows::Win32::Graphics::Dxgi::*;
    unsafe {
        let Ok(f) = CreateDXGIFactory1::<IDXGIFactory1>() else { return ("Desconocida".into(), 0) };
        let mut mejor = ("Desconocida".to_string(), 0u64);
        let mut i = 0;
        while let Ok(a) = f.EnumAdapters1(i) {
            if let Ok(d) = a.GetDesc1() {
                let nombre = String::from_utf16_lossy(&d.Description).trim_end_matches('\0').to_string();
                let v = d.DedicatedVideoMemory as u64;
                // Ignora el adaptador "Microsoft Basic Render" (flag de software = 2)
                if (d.Flags & 2) == 0 && v > mejor.1 { mejor = (nombre, v); }
            }
            i += 1;
        }
        mejor
    }
}

#[cfg(not(windows))]
fn gpu() -> (String, u64) {
    (std::env::var("KALESA_GPU").unwrap_or_else(|_| "GPU de prueba".into()),
     std::env::var("KALESA_VRAM_GB").ok().and_then(|v| v.parse::<u64>().ok()).unwrap_or(16) << 30)
}

#[cfg(windows)]
fn ram() -> u64 {
    use windows::Win32::System::SystemInformation::*;
    unsafe {
        let mut m = MEMORYSTATUSEX { dwLength: std::mem::size_of::<MEMORYSTATUSEX>() as u32, ..Default::default() };
        if GlobalMemoryStatusEx(&mut m).is_ok() { m.ullTotalPhys } else { 0 }
    }
}

#[cfg(not(windows))]
fn ram() -> u64 {
    std::fs::read_to_string("/proc/meminfo").ok()
        .and_then(|s| s.lines().next().and_then(|l| l.split_whitespace().nth(1)).and_then(|k| k.parse::<u64>().ok()))
        .map(|k| k * 1024).unwrap_or(0)
}

pub fn gb(b: u64) -> String { format!("{:.1} GB", b as f64 / (1u64 << 30) as f64) }

/// IP de esta PC en la red local (no envía nada: solo pregunta la ruta).
pub fn ip_local() -> Option<std::net::IpAddr> {
    let s = std::net::UdpSocket::bind("0.0.0.0:0").ok()?;
    s.connect("8.8.8.8:80").ok()?;
    s.local_addr().ok().map(|a| a.ip())
}

pub fn nombre_pc() -> String {
    std::env::var("COMPUTERNAME").or_else(|_| std::env::var("HOSTNAME")).unwrap_or_else(|_| "PC".into())
}

/// Hora local de la PC (HH:MM:SS) para el detalle de las descargas.
pub fn hora_local() -> String {
    #[cfg(windows)]
    {
        let t = unsafe { windows::Win32::System::SystemInformation::GetLocalTime() };
        return format!("{:02}:{:02}:{:02}", t.wHour, t.wMinute, t.wSecond);
    }
    #[allow(unreachable_code)]
    {
        let s = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_secs()).unwrap_or(0) % 86_400;
        format!("{:02}:{:02}:{:02} UTC", s / 3600, s / 60 % 60, s % 60)
    }
}
