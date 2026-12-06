# Kalesa IA · Estación (Windows)

Programa en Rust con interfaz [CPUI](https://github.com/DEEIX-AI/cpui) (se dibuja en la CPU, así la GPU queda libre para el modelo).

- Descarga llama.cpp para Windows con Vulkan (funciona en Radeon sin ROCm) y el modelo GGUF de Hugging Face, con reanudación.
- Modelo por defecto: **Qwen 3.6 35B-A3B** (`unsloth/Qwen3.6-35B-A3B-GGUF`, UD-Q4_K_M). Alternativa ligera: Qwen 3.5 9B.
- Ajuste automático a la GPU: todo lo que cabe va a la VRAM; el resto de los expertos del MoE se queda en la RAM (`--n-cpu-moe`), y si falta memoria lo reintenta solo.
- Pasarela en la red local (puerto 8765): el teléfono se empareja con un código de 6 números y recibe un token; se anuncia por mDNS como `_kalesa-ia._tcp`.
- Se enciende con Windows (opcional) y sigue funcionando con la ventana cerrada.

## Compilar

En Windows: `cargo build --release`. El instalador se arma con NSIS: `makensis instalador/kalesa-estacion.nsi`.

Desde Linux (sin la librería estándar de Windows instalada) se usó `-Zbuild-std` con mingw:

```
RUSTC_BOOTSTRAP=1 cargo build --release -Zbuild-std=std,panic_abort --target x86_64-pc-windows-gnu
```
