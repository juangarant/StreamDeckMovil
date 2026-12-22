# SDM Escritorio (app opcional del ordenador)

El móvil funciona solo, sin instalar nada. **SDM Escritorio** añade lo que el móvil no puede hacer por sí mismo:

- **Aplicación**: abrir cualquier programa al instante, sin que se vea nada (lista con buscador en el editor).
- **Web** y **carpetas**: se abren en el ordenador al momento.
- **Sonidos por tus auriculares** (la salida de audio por defecto), como la Soundboard de Elgato. Sin la app, suenan por OBS.
- **Perfiles automáticos**: una página se muestra sola cuando tienes delante una app (un juego, Photoshop…).
- **Micrófono del ordenador**: silenciar/activar con una tecla.

Consume muy poco: un solo ejecutable de ~2 MB, unos 5 MB de memoria y 0 % de CPU en reposo (sin ventana ni motor web;
la salida de audio solo se abre mientras suena algo y la app activa solo se vigila si hay perfiles).

## Instalar (una vez)

Descarga desde [la página de versiones](https://github.com/juangarant/StreamDeckMovil/releases/tag/desktop-dev)
(también desde el editor del móvil abierto en el ordenador: `http://192.168.77.1` → Ajustes → App del ordenador).

- **Windows**: `sdm-escritorio-windows.exe` → ábrelo. Si sale «Windows protegió su PC», pulsa *Más información →
  Ejecutar de todas formas* (la app no está firmada por una empresa).
- **Mac**: `SDM-mac.zip` → descomprime y **mueve SDM a Aplicaciones** → ábrelo. La primera vez macOS no deja:
  ve a *Ajustes del Sistema → Privacidad y seguridad → Abrir igualmente*. Cuando pregunte por la **red local**, pulsa *Permitir*
  (es para hablar con el móvil por el cable).
- **Linux**: `sdm-escritorio-linux` → `chmod +x sdm-escritorio-linux && ./sdm-escritorio-linux`.

Al abrirla se instala sola, se abre al encender el ordenador y se conecta al móvil cuando lo enchufas.
No hay que configurar nada. Se actualiza sola (Windows y Linux; en Mac, descargando la app de nuevo).

## Quitarla

`sdm-escritorio --desinstalar` (en Windows, desde la carpeta `%LOCALAPPDATA%\SDM`).

## Si algo falla

Registro: Windows `%LOCALAPPDATA%\SDM\sdm.log` · Mac `~/Library/Application Support/SDM/sdm.log` · Linux `~/.local/share/sdm/sdm.log`.
Perfiles automáticos en Linux: solo con apps X11 (en Wayland, GNOME no dice qué app está delante).

## Editor en localhost

Con SDM Escritorio, «Abrir el editor» usa `http://localhost:7880`: la app pasa los datos al móvil por el
cable y el navegador no muestra «No es seguro». Solo escucha en el propio ordenador. Sin la app, el editor
sigue estando en `http://192.168.77.1`. El móvil solo atiende conexiones que vengan de la red del cable.
