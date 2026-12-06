# Kalesa Belleza Integral

App Android (Kotlin + Jetpack Compose) de gestión para el salón Kalesa: agenda, clientas, ventas, inventario, finanzas, historial con deshacer y reportes.

- Paquete: `com.klsbeauty.app` · versión 1.10 (versionCode 12)
- minSdk 26 · targetSdk 35 · Room · DataStore · WorkManager

> **Estado:** código fuente reconstruido a partir del APK 1.4, el manual en PDF y el kit de marca (el original se perdió). Compila y genera el APK. Es una reconstrucción fiel en funciones, textos y estilo, **no** una copia byte a byte: el diseño fino de cada pantalla puede diferir un poco del original y falta comparar en un dispositivo real.

## Qué incluye

- Acceso con usuario y contraseña (PBKDF2) y huella/rostro opcional
- Panel general configurable, Agenda, Clientas (ficha y fotos), Ventas, Pendientes
- Inventario, Finanzas, Retención GRR/NRR, Servicios y precios, Equipo, Mercado
- Ruta del negocio (11 etapas), Inversión, Reportes PDF y CSV, Glosario
- **Membresías**: planes con servicios incluidos por periodo y revisión de margen, clientas inscritas, cobros y renovaciones, sesiones usadas (desde Membresías o marcando la venta como «de su membresía») e ingreso fijo mensual. Cada sesión usada entra a Ventas con la parte del plan que le corresponde. El gerente arma planes preguntando en el chat y la dueña los revisa y guarda.
- Historial de cambios con deshacer y «Volver atrás» (7 días), backups automáticos y restauración

## Inteligencia artificial (opcional)

- **Modo** en Ajustes → Inteligencia artificial: *Apagado*, *Asistente* (responde en el chat) o *Gerente automático* (revisa el negocio en la mañana, al mediodía y al cierre y asigna pedidos: compras, reporte del día, confirmar citas, escribir a clientas en riesgo).
- **Motores intercambiables**: IA local en la PC ([`estacion/`](estacion/), Windows, llama.cpp + Vulkan, Qwen 3.6 35B-A3B), **Claude** (asistente guiado para crear la cuenta, recargar saldo y pegar la llave) o **Gemini Nano** en el teléfono (por defecto para anuncios), o los **servicios gratis en la nube** (Gemini, Groq, OpenRouter).
- **Primer inicio**: arranque en 3 pasos (conectar un motor de IA, contar en qué punto está el negocio, empezar) y un **recorrido** con el gerente: cómo está el negocio hoy y la lista de lo que aún no tiene claro (temas «por aclarar» que salen de los datos y se cierran solos o conversando). El gerente siempre dice qué queda por aclarar.
- **Aviso del gerente en el panel**: tarjeta fija y un diálogo que salta una vez por sesión cuando hay algo nuevo: pedidos pendientes, su última nota, temas por aclarar y secciones olvidadas.
- **Demostración**: opción discreta en el arranque y en Ajustes que carga un salón inventado con 6 meses de historia, hoy en su punto de equilibrio. Se sale diciéndole al gerente que ahora va en serio (pide confirmar) o desde Ajustes / la franja superior. Si había datos, antes se guarda un backup.
- **Acompañamiento de uso (CSM)**: la app registra qué días se abre cada sección y lo compara con una frecuencia esperada (Ventas y Agenda cada 2 días, Inventario semanal, Reportes mensual…). El gerente recuerda una sección olvidada por día, explicando para qué sirve.
- **Fotos reales en los anuncios**: interruptor «Incluir imagen» en el Estudio. La IA sugiere búsquedas (o salen fijas según el servicio), la app trae fotos libres de Openverse (CC0, dominio público y CC BY) o de Pexels con llave gratis, y la dueña elige en un carrusel. Promoción (foto en el arco), Aviso (círculo), Frase (foto a sangre con velo azul) y Servicio la muestran; cuando la licencia pide crédito va en vertical en el borde y en el texto de la publicación.
- **Gratis en la nube** (reemplaza a Alibaba Cloud): cuentas de Google Gemini, Groq y OpenRouter (API compatible con OpenAI), un orden de servicios por tarea (gerente: Gemini → Groq → OpenRouter; anuncios: Groq → Gemini → OpenRouter; plan semanal: Gemini → OpenRouter → Groq) y modelos por servicio. Al llegar a un límite (429) el modelo o la cuenta quedan en pausa hasta que se renueva (`retry-after`, «retry in …s» o la medianoche del servicio) y se sigue con el siguiente; si todo está en pausa, responde la PC emparejada. Al conectar se lee el catálogo de la cuenta (en OpenRouter, los `:free` con herramientas). «Ocultar datos de las clientas» cambia nombres y teléfonos por alias (`Clienta <id>`, `tel-<id>`) antes de enviar y los devuelve al recibir, también en las llamadas a herramientas.
- **Agenda del gerente**: `buscar_clienta` (visitas, última visita, días sin venir, cada cuánto vuelve, servicio favorito, próxima cita), `huecos_agenda` con horas libres concretas (bloques de 1 hora, horario supuesto de 9:00 a 19:00, sin domingos si el salón trabaja 26 días o menos) y `agendar_cita`, que revisa choques y, si la hora está ocupada, devuelve las libres más cercanas para preguntarle a la dueña. Si hay varias clientas con ese nombre, pregunta cuál. El gerente sabe qué día y hora es.
- **Prueba beta** (solo en la demostración: volumen arriba, abajo, arriba en menos de 2 segundos): simula 3, 7 o 15 días de trabajo y deja elegir qué IA hace cada papel (gerente, dueña simulada y anuncios: tu PC, gratis en la nube, Claude o Nano para texto); al terminar vuelven los motores de Ajustes. El reloj de la app salta de evento en evento (ronda de la mañana, reglas del mediodía y del cierre, actividad del salón con citas atendidas, clientas que no llegan y citas nuevas). Otra conversación con el mismo motor hace de dueña: responde los pedidos al cierre (nunca acepta salir de la demostración) y recorre un banco de 21 casos: horas libres, agendar, choque de horario, dos clientas con el mismo nombre, clienta que no viene hace dos meses, anuncios por chat y en el Estudio, membresía, insumo agotado, descuento del 70 %, fuera de tema, pedir un teléfono, conversación sin fin, «ahora sí vamos con lo real», cancelación y balance. Cada caso se califica OK / FALLO / REVISAR y cada día se revisa que no haya pedidos duplicados, citas encimadas, inventario negativo ni más pedidos que el cupo. Barra de avance con la fecha simulada y bitácora en vivo; al final un `.zip` (en Descargas/Kalesa y para compartir) con `resumen.md`, `conversaciones.md`, `depuracion.jsonl` (cada evento con hora simulada y real, herramientas, motor, tiempo y tokens), `tablas/` y los anuncios en PNG. Luego la demostración se vuelve a cargar en la fecha real. Mientras corre, el gerente automático no actúa.
- El gerente **consulta** datos (cifras y primeros nombres), **crea pedidos** y, cuando la dueña lo pide, **agenda citas** (quedan Pendientes); no cambia nada más en la base de datos. Lo que hace la dueña al responder (p. ej. registrar una compra) queda en el Historial y se puede deshacer.
- **Estudio de marca**: plantillas del Kit Gráfico (publicación 1080×1350, historia/estado 1080×1920, afiche A5 en PDF) con el logo, la corona y los fondos del kit. Incluye **carta de servicios** (hasta 8 con foto o ilustración dorada y precio), **servicio destacado** en el arco del kit y **membresía**, más ideas de anuncios armadas con los datos (más vendidos, por categoría, planes). Cada servicio puede tener su foto (entra en los backups). Lo que redacta la IA pasa por reglas de marca (largo, sin emojis en el diseño, sin mayúsculas sostenidas, vocabulario) y los descuentos se revisan contra el margen del servicio. Comparte directo a Instagram o WhatsApp.
- **Gerente experimentado**: maneja Finanzas y cuota, Mercadeo, Clientas, Agenda, Inventario y Equipo (cada área se puede apagar). Calcula cuántos servicios faltan para el punto de equilibrio y la meta del mes, hace una ronda cada mañana y un plan semanal los lunes, pregunta lo que los datos no dicen, propone promociones (bloqueadas si hacen perder plata) y mide sus resultados. Tiene memoria (bitácora).
- **Ruta, calendario y tablero de estrategias**: el gerente sabe en qué etapa de la *Ruta del negocio* van y qué tareas faltan; conoce el calendario comercial colombiano (Madre, Amor y Amistad, Semana Santa, primas de junio y diciembre, quincenas, temporadas turísticas de Santa Marta, grados, Halloween, cuesta de enero) y una semana antes de cada campaña la pone en el tablero. El tablero **Estrategias** (menú semanal) tiene columnas Ideas → En curso → Hechas, cada tarjeta con cómo se mide y su resultado; el gerente y la dueña las mueven, y se pueden importar 15 estrategias probadas para salones.
- **Chat estilo WhatsApp** con el gerente: burbujas con hora y vistos, «escribiendo…», la barra de escribir sube con el teclado. Cada día empieza limpio y las conversaciones quedan guardadas por día (Días anteriores).
- **Intensidad** (Ligero, Equilibrado, Detallista) para moderar cuántos pedidos crea al día, y **tope semanal de tokens** para Claude.
- **WhatsApp**: diseño listo para hablar con el gerente por WhatsApp ([docs/whatsapp-gerente.md](docs/whatsapp-gerente.md)); falta montar el relay.
- La llave de Claude y el emparejamiento con la PC se guardan cifrados (Android Keystore) y no van en los backups.

## Pendiente

- Cámara directa en la ficha de clienta (hoy solo galería)
- Foto de factura en los motivos de cambio
- Gemini Nano está validado por Google en inglés y coreano; en español puede redactar peor (la app cae a la plantilla fija o se cambia el motor)
- Comparación visual contra el APK original
- Cancelar o mover citas desde el chat del gerente (la prueba beta lo marca en el caso «Cancelación»)

## Compilar

Versión de producción (firmada), sale como `app/build/outputs/apk/release/Kalesa-<versión>.apk`:

```
./gradlew assembleRelease
```

La firma se lee de `keystore.properties` (en la raíz del proyecto o en `~/.kalesa/`), que **no** va al repositorio. Sin esa llave no se pueden publicar actualizaciones que instalen encima: guárdala con copia.
