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

## Pendiente

- Cámara directa en la ficha de clienta (hoy solo galería)
- Foto de factura en los motivos de cambio
- Pruebas automáticas y comparación visual contra el APK original

## Compilar

```
./gradlew assembleDebug
```
