# StreamDeckMovil

Un Redmi Note 8T convertido en un Stream Deck dedicado. Se conecta por cable USB‑C a macOS (Mac con M4 Pro) o a Windows 11, arranca directamente en una única app y se configura desde el ordenador arrastrando y soltando.

**Estado:** planificación. El plan completo está en [`docs/PLAN.md`](docs/PLAN.md).

## Piezas

| Pieza | Qué es | Carpeta (se crea en la fase 0) |
|---|---|---|
| SDM OS | LineageOS mínimo, sin Google ni radios, en modo kiosko | `os/` |
| SDM Panel | App del móvil: dibuja las teclas y detecta los toques | `panel/` |
| SDM Hub | App del ordenador: ejecuta las acciones e incluye el editor | `hub/` |
| Protocolo SDM | Comunicación por USB entre las dos apps | `protocol/` |

> "Stream Deck" es una marca de Elgato. Este es un proyecto personal sin relación con Elgato.
