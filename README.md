# Kalesa Belleza Integral

App Android (Kotlin + Jetpack Compose) de gestión para el salón Kalesa: agenda, clientas, ventas, inventario, finanzas, historial con deshacer y reportes.

- Paquete: `com.klsbeauty.app` · versión 1.4 (versionCode 6)
- minSdk 26 · targetSdk 35 · Room · DataStore · WorkManager

> **Estado:** código fuente reconstruido a partir del APK 1.4, el manual en PDF y el kit de marca (el original se perdió). Compila y genera el APK. Es una reconstrucción fiel en funciones, textos y estilo, **no** una copia byte a byte: el diseño fino de cada pantalla puede diferir un poco del original y falta comparar en un dispositivo real.

## Qué incluye

- Acceso con usuario y contraseña (PBKDF2) y huella/rostro opcional
- Panel general configurable, Agenda, Clientas (ficha y fotos), Ventas, Pendientes
- Inventario, Finanzas, Retención GRR/NRR, Servicios y precios, Equipo, Mercado
- Ruta del negocio (11 etapas), Inversión, Reportes PDF y CSV, Glosario
- Historial de cambios con deshacer y «Volver atrás» (7 días), backups automáticos y restauración

## Inteligencia artificial (opcional)

- **Modo** en Ajustes → Inteligencia artificial: *Apagado*, *Asistente* (responde en el chat) o *Gerente automático* (revisa el negocio en la mañana, al mediodía y al cierre y asigna pedidos: compras, reporte del día, confirmar citas, escribir a clientas en riesgo).
- **Motores intercambiables**: IA local en la PC ([`estacion/`](estacion/), Windows, llama.cpp + Vulkan, Qwen 3.6 35B-A3B), **Claude** (asistente guiado para crear la cuenta, recargar saldo y pegar la llave) o **Gemini Nano** en el teléfono (por defecto para anuncios).
- El gerente solo **consulta** datos (cifras y primeros nombres) y **crea pedidos**; nunca cambia la base de datos. Lo que hace la dueña al responder (p. ej. registrar una compra) queda en el Historial y se puede deshacer.
- **Estudio de marca**: plantillas del Kit Gráfico (publicación 1080×1350, historia/estado 1080×1920, afiche A5 en PDF) con el logo, la corona y los fondos del kit. Lo que redacta la IA pasa por reglas de marca (largo, sin emojis en el diseño, sin mayúsculas sostenidas, vocabulario) y los descuentos se revisan contra el margen del servicio. Comparte directo a Instagram o WhatsApp.
- **Gerente experimentado**: maneja Finanzas y cuota, Mercadeo, Clientas, Agenda, Inventario y Equipo (cada área se puede apagar). Calcula cuántos servicios faltan para el punto de equilibrio y la meta del mes, hace una ronda cada mañana y un plan semanal los lunes, pregunta lo que los datos no dicen, propone promociones (bloqueadas si hacen perder plata) y mide sus resultados. Tiene memoria (bitácora).
- **Ruta, calendario y tablero de estrategias**: el gerente sabe en qué etapa de la *Ruta del negocio* van y qué tareas faltan; conoce el calendario comercial colombiano (Madre, Amor y Amistad, Semana Santa, primas de junio y diciembre, quincenas, temporadas turísticas de Santa Marta, grados, Halloween, cuesta de enero) y una semana antes de cada campaña la pone en el tablero. El tablero **Estrategias** (menú semanal) tiene columnas Ideas → En curso → Hechas, cada tarjeta con cómo se mide y su resultado; el gerente y la dueña las mueven, y se pueden importar 15 estrategias probadas para salones.
- **Intensidad** (Ligero, Equilibrado, Detallista) para moderar cuántos pedidos crea al día, y **tope semanal de tokens** para Claude.
- **WhatsApp**: diseño listo para hablar con el gerente por WhatsApp ([docs/whatsapp-gerente.md](docs/whatsapp-gerente.md)); falta montar el relay.
- La llave de Claude y el emparejamiento con la PC se guardan cifrados (Android Keystore) y no van en los backups.

## Pendiente

- Cámara directa en la ficha de clienta (hoy solo galería)
- Foto de factura en los motivos de cambio
- Gemini Nano está validado por Google en inglés y coreano; en español puede redactar peor (la app cae a la plantilla fija o se cambia el motor)
- Pruebas automáticas y comparación visual contra el APK original

## Compilar

```
./gradlew assembleDebug
```
