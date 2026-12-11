# Punto8 Movil

Aplicación Android nativa e independiente para el sistema de punto de venta Punto8.

## Objetivo
Portar la operación comercial de Punto8 Windows a Android conservando sus reglas de negocio, pero con interfaz táctil nativa, almacenamiento SQLite local y funcionamiento offline. No requiere que la PC esté encendida ni conectada a la misma red.

## Stack
- Kotlin
- Jetpack Compose + Material 3
- SQLite local
- Gradle / Android Studio

## Referencia funcional
La aplicación Windows de referencia está en https://github.com/natopacheco28-oss/Punto8

## Estado actual
Incluye una base funcional inicial con dashboard, catálogo, carrito/cobro básico y apertura/cierre de caja. **No es todavía una versión comercial completa**. El agente debe completar los módulos y controles especificados en [AGENT_PROMPT.md](AGENT_PROMPT.md), probarlos y actualizar [TESTING.md](TESTING.md) con resultados reales.

## Diseño
Consulta [DESIGN.md](DESIGN.md): interfaz clara, azul marino, azul eléctrico y naranja, adaptada a móvil y tablet.

## Desarrollo
Abrir el proyecto en Android Studio con JDK 17. Sincronizar Gradle. Si se requiere wrapper, generarlo y versionarlo. La acción de GitHub `Android debug APK` genera un APK debug como artefacto cuando el proyecto ya compile.

## Importante
No se ha ejecutado compilación ni pruebas de Android en esta entrega. La impresión térmica Bluetooth/USB, escaneo por cámara, autenticación avanzada, reportes, compras, proveedores, permisos, migraciones y respaldo deben validarse/terminarse antes de producción.
