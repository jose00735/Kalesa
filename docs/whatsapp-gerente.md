# Gerente IA por WhatsApp — diseño para integrarlo

Estado: **diseño listo, no activado.** El código del lado de la app ya existe (`ai/Canales.kt`): la interfaz
`CanalGerente`, el `Despachador` (atiende solo números autorizados, guarda historial por remitente) y el cliente
`RelayWhatsApp`. Falta montar el relay y la cuenta de WhatsApp.

## Por qué hace falta un "relay"

WhatsApp Cloud API (la API oficial de Meta) entrega los mensajes por **webhook**: llama a una dirección HTTPS pública.
Un teléfono no puede recibir webhooks, y los datos del negocio viven en el teléfono. Por eso:

```
Dueña (WhatsApp) ──► Meta WhatsApp Cloud API ──webhook──► Relay (HTTPS público)
                                                            │  guarda en cola
App Kalesa (teléfono) ◄──── GET /mensajes ─────────────────┘
App Kalesa ──► gerente (atenderMensaje) ──► POST /enviar ──► Relay ──► Cloud API ──► Dueña
```

El gerente es el mismo de la app (mismas herramientas, memoria, intensidad, áreas y tope de gasto).

## Opciones para el relay

1. **Función en la nube** (Cloudflare Workers, Firebase Functions): gratis o casi a este volumen; siempre en línea.
2. **La Estación de IA de la PC** + un túnel HTTPS (Cloudflare Tunnel): sin servidor extra, pero la PC debe estar prendida.

## Contrato del relay (lo que espera `RelayWhatsApp`)

Todas las rutas piden `Authorization: Bearer <token>`.

| Método | Ruta | Cuerpo / respuesta |
|---|---|---|
| GET | `/mensajes` | `[{"id","de","texto","at"}]` mensajes no confirmados |
| POST | `/enviar` | `{"a": "57300…", "texto": "…"}` → el relay llama a Cloud API `/messages` |
| POST | `/confirmar` | `{"ids": ["…"]}` → se borran de la cola |
| POST | `/webhook` | lo llama Meta; el relay **verifica la firma** `X-Hub-Signature-256` con el App Secret y encola |
| GET | `/webhook` | verificación inicial de Meta (`hub.verify_token`, devuelve `hub.challenge`) |

## Seguridad

- Solo números autorizados (la dueña y la administradora) llegan al gerente; el resto se ignora.
- El relay verifica la firma de Meta en cada webhook y no guarda mensajes más de 24 h.
- El token del relay se guarda cifrado en el teléfono, como la llave de Claude.
- No se envían datos de clientas por WhatsApp: el gerente sigue trabajando con primeros nombres.

## Reglas de WhatsApp a tener en cuenta

- Responder dentro de las 24 h siguientes a un mensaje de la dueña es texto libre.
- Para que el gerente **escriba primero** (avisos de la mañana, plan del lunes) fuera de esa ventana, Meta exige
  **plantillas aprobadas**. Plantillas sugeridas: `gerente_buenos_dias` ("Buenos días. Cuota de hoy: {{1}}. Pedidos: {{2}}")
  y `gerente_plan_semana`. Revisar el costo de mensajes de plantilla en la tarifa vigente de Meta.

## Comandos que funcionan sin IA

`cuota` · `pedidos` · `hecho 12` · `responder 15 las clientas piden más diseños de temporada`.
Cualquier otro texto va al gerente con IA.

## Pasos para activarlo

1. Crear la app en Meta for Developers, agregar WhatsApp, registrar el número del salón y obtener token y App Secret.
2. Desplegar el relay con las rutas de arriba y configurar el webhook en Meta.
3. En la app: agregar los campos de URL del relay, token y números autorizados (Ajustes → Inteligencia artificial),
   y programar `Despachador.ronda()` cada pocos minutos con WorkManager mientras el modo Gerente esté encendido.
4. Enviar los avisos del `GerenteWorker` también por `canal.enviar` (con plantilla si la ventana de 24 h está cerrada).
