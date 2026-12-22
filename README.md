# StreamDeckMovil

Un Redmi Note 8T convertido en un Stream Deck dedicado. Se conecta por cable USB‑C a macOS (Mac con M4 Pro) o a Windows 11, arranca directamente en una única app y se configura desde el ordenador arrastrando y soltando.

Funciona **sin instalar nada en el ordenador**: el móvil es a la vez un teclado USB y una pequeña red por el cable, por la que controla OBS y sirve su propio editor. La app **SDM Escritorio** es opcional y añade abrir programas, sonidos y páginas que cambian solas.

- [La app del ordenador](docs/ESCRITORIO.md) · [OBS por el cable](docs/OBS-CABLE.md) · [Modo kiosco](docs/KIOSCO.md)
- [Seguridad](docs/SEGURIDAD.md) · [Comparativa con el Stream Deck de Elgato](docs/COMPARATIVA-ELGATO.md) · [Formato de la configuración](docs/CONFIG.md)

Proyecto personal y 100 % de código abierto (licencia propuesta: GPL‑3.0).

## Piezas

| Pieza | Qué es | Carpeta |
|---|---|---|
| SDM Panel | App del móvil (LineageOS con root): teclas, teclado USB, OBS y servidor del editor | `panel/` |
| Editor | La página donde se configuran las teclas; la sirve el móvil | `shared/` |
| SDM Escritorio | App opcional del ordenador (Windows, macOS y Linux) | `desktop/` |
| SDM Hub | El programa antiguo del ordenador. **Ya no se usa** ni el móvil habla con él | `hub-lite/` |

> "Stream Deck" es una marca de Elgato. Este es un proyecto personal sin relación con Elgato.
