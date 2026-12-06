# Kalesa IA · Estación (Windows)

Programa en Rust con interfaz [CPUI](https://github.com/DEEIX-AI/cpui) (se dibuja en la CPU, así la GPU queda libre para el modelo).

- Descarga llama.cpp para Windows con Vulkan (funciona en Radeon sin ROCm) y el modelo GGUF de Hugging Face con el **descargador por pedazos** (`descargador/`, tomado de Colomboracle): 4 conexiones con pedazos de 16 MB, muestra velocidad y tiempo restante, detecta conexiones colgadas (30 s), reintenta sin rendirse con espera creciente, sigue donde quedó aunque se cierre la estación o se apague la PC, verifica el SHA-256 que publican Hugging Face y GitHub, y se puede **pausar**. Los modelos ya bajados con versiones anteriores se adoptan sin volver a descargarlos (y un `.part` viejo se termina). Si un archivo no trae SHA-256, se usa la descarga simple de antes.
- **Dónde se guardan los modelos** (*Modelo → Dónde se guardan los modelos*): por defecto `%LOCALAPPDATA%\KalesaIA`; con «Cambiar carpeta…» se elige otra (por ejemplo `E:\IA\Kalesa`) y, con «Mover lo que ya tengo», se mueven `modelos` y `llama` (en el mismo disco, al instante; entre discos, copia con progreso, comprueba y borra el original; si se corta, retoma). El modelo se apaga mientras tanto y vuelve a encender solo. Se guarda en `config.json` como `carpeta_datos`.
- Ícono: el del kit gráfico (`icono_1N`) desde 48 px; en 16–32 px solo la corona sobre el mismo cuadro azul. Se arma con `python tools/hacer_icono.py <Kalesa_Kit_Grafico>` → `recursos/`.
- Modelo por defecto: **Qwen 3.6 35B-A3B** (`unsloth/Qwen3.6-35B-A3B-GGUF`, UD-Q4_K_M). Intermedio: **Qwen 3.8 27B** (`unsloth/Qwen3.8-27B-GGUF`, UD-Q3_K_XL, ≈ 12 GB, cabe entero en una GPU de 16 GB). Alternativa ligera: Qwen 3.5 9B.
- Ajuste automático a la GPU: todo lo que cabe va a la VRAM; el resto de los expertos del MoE se queda en la RAM (`--n-cpu-moe`), y si falta memoria lo reintenta solo.
- Pasarela en la red local (puerto 8765): el teléfono se empareja con un código de 6 números y recibe un token; se anuncia por mDNS como `_kalesa-ia._tcp`.
- Llevar el modelo a otra PC: en *Modelo → Llevar el modelo a otra PC* se exporta un `Kalesa-modelo-<id>.zip` (ZIP64 sin comprimir, con el GGUF, el motor llama.cpp y una ficha `kalesa-modelo.json`) al Escritorio; en la otra estación se importa desde el Escritorio, Descargas, Documentos o una memoria USB, sin volver a descargar.
- **Ultimate anti crappy internet** (interruptor en *Modelo*): para conexiones que se caen a cada rato. Con una clave de acceso de AWS (IAM, permiso `AmazonEC2FullAccess`; la clave secreta se guarda cifrada con DPAPI) la estación crea una instancia de **capa gratis** (el tipo lo elige AWS con el filtro `free-tier-eligible`, de preferencia t3.micro o t2.micro; Amazon Linux 2023, disco gp3 de 30 GB que se borra con ella). La instancia baja el modelo de Hugging Face por rangos de 1 GB, calcula el SHA-256 de cada pedazo y los sirve por HTTP (puerto 80, detrás de un token al azar) con un servidor mínimo en Python que acepta `Range` y `DELETE`. La estación trae los pedazos a medida que aparecen, reanudando cada uno si se corta, los verifica, los une comparando con el SHA-256 de Hugging Face y termina la instancia (y borra el grupo de seguridad). Si se cierra la estación, al volver retoma la misma instancia (`nube.json`) y no vuelve a bajar lo verificado. La instancia se apaga sola a los 7 días. Si la cuenta no tiene capa gratis en la región, no se crea nada. Todo queda en el detalle de *Estado de la estación* y en `anti-crappy.log`. Las llamadas a EC2 se firman con AWS Signature V4 dentro de la estación (no hace falta la AWS CLI).
- Modelos densos que no caben en la VRAM: se calcula cuántas capas van a la GPU (`-ngl`) y, si falta memoria, se bajan de a 4.
- Se enciende con Windows (opcional) y sigue funcionando con la ventana cerrada.

## Compilar

En Windows: `cargo build --release` (MSVC; `.cargo/config.toml` mete el runtime de C dentro del .exe, así la otra PC no necesita Visual C++). El instalador se arma con NSIS: `makensis instalador/kalesa-estacion.nsi`.

Desde Linux (sin la librería estándar de Windows instalada) se usó `-Zbuild-std` con mingw:

```
RUSTC_BOOTSTRAP=1 cargo build --release -Zbuild-std=std,panic_abort --target x86_64-pc-windows-gnu
```
