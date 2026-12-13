# StreamDeckMovil

Un Redmi Note 8T convertido en un Stream Deck dedicado. Se conecta por cable USB‑C a macOS (Mac con M4 Pro) o a Windows 11, arranca directamente en una única app y se configura desde el ordenador arrastrando y soltando.

**Estado:** MVP funcionando sobre MIUI (cuadrícula, cambio de páginas, volumen y multimedia, configuración en vivo y memoria en el móvil). Plan completo en [`docs/PLAN.md`](docs/PLAN.md); cómo configurar las teclas en [`docs/CONFIG.md`](docs/CONFIG.md).

Proyecto personal y 100 % de código abierto (licencia propuesta: GPL‑3.0).

## Piezas

| Pieza | Qué es | Carpeta (se crea en la fase 0) |
|---|---|---|
| SDM OS | LineageOS mínimo, sin Google ni radios, en modo kiosko | `os/` |
| SDM Panel | App del móvil: dibuja las teclas y detecta los toques | `panel/` |
| SDM Hub | App del ordenador: editor y acciones avanzadas. Lo básico funciona sin ella, porque el móvil hace de teclado USB | `hub/` |
| Protocolo SDM | Comunicación por USB entre las dos apps | `protocol/` |

> "Stream Deck" es una marca de Elgato. Este es un proyecto personal sin relación con Elgato.
