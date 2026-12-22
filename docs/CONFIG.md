# Configurar las teclas (MVP)

La configuración es un archivo JSON. SDM Hub te dice dónde está al arrancar:

| Sistema | Ruta |
|---|---|
| Ubuntu | `~/.config/sdm/layout.json` |
| Mac | `~/Library/Application Support/SDM/layout.json` |
| Windows | `%APPDATA%\SDM\layout.json` |

Edítalo con cualquier editor y **guarda**: el móvil cambia al instante. Si el archivo tiene un
error, SDM Hub lo avisa y el móvil sigue con la versión anterior. El móvil guarda siempre la
última configuración buena: en un ordenador nuevo, SDM Hub la copia desde el móvil.
(El editor visual de arrastrar y soltar llega en la fase 3.)

## Estructura

```json
{
  "cols": 6, "rows": 3,
  "obs": { "host": "localhost", "port": 4455, "password": "" },
  "pages": [
    { "name": "Streaming", "keys": [
      { "pos": 0, "label": "Directo", "icon": "🔴", "color": "#C0392B",
        "action": { "type": "obs", "request": "ToggleStream" } }
    ] }
  ]
}
```

- `pos`: posición, contando desde 0 de izquierda a derecha y de arriba abajo (en 6×3: la fila
  de arriba es 0–5, la del medio 6–11, la de abajo 12–17).
- `w`, `h` (opcionales): cuántas celdas ocupa a lo ancho y a lo alto.
- `label` (`\n` para dos líneas), `icon` (un emoji), `color`, `text_color`.
- `obs.password`: déjalo vacío y SDM Hub lo lee de la configuración de OBS.

## Acciones

| `type` | Campos | Ejemplo |
|---|---|---|
| `obs` | `request`, `data` | `{"type":"obs","request":"SetCurrentProgramScene","data":{"sceneName":"Pausa"}}` |
| `hotkey` | `keys`, `mac` (opcional) | `{"type":"hotkey","keys":"ctrl+shift+m","mac":"cmd+shift+m"}` |
| `media` | `key`: `play_pause`, `next`, `previous`, `volume_up`, `volume_down`, `mute` | `{"type":"media","key":"mute"}` |
| `text` | `text` | `{"type":"text","text":"¡Gracias por el follow!"}` |
| `url` | `url` | `{"type":"url","url":"https://twitch.tv"}` |
| `command` | `command` | `{"type":"command","command":"gnome-calculator"}` |
| `app` | `app`, `name`, `en` (opcional: otra solo para un sistema) | `{"type":"app","app":"/usr/share/applications/org.gnome.Characters.desktop","name":"Caracteres","en":{"mac":{"app":"/System/Applications/Font Book.app","name":"Catálogo Tipográfico"}}}` |
| `page` | `to` (1 = primera página) | `{"type":"page","to":2}` |
| `multi` | `actions`, `delay_ms` | `{"type":"multi","actions":[…],"delay_ms":100}` |
| `sound` | `file` | `{"type":"sound","file":"/ruta/aplausos.mp3"}` |
| `counter` | `step` | `{"type":"counter","step":1}` (muestra el número en la tecla) |
| `clock` | — | `{"type":"clock"}` (muestra la hora) |
| `folder` | `page` (página con `"folder": true`) | `{"type":"folder","page":3}` (se abre encima, como en iOS) |

Opciones extra: `"hold": true` en `hotkey` (mantiene las teclas mientras pulsas), `"ptt": true` en
`ToggleInputMute` (pulsar para hablar), `"to": "back"` en `page` (volver atrás), `"image"` en una tecla
(imagen propia), `"brightness"` (0,05–1) en la raíz (brillo del móvil). Dentro de `multi`, un paso
`{"type":"wait","ms":500}` hace una pausa.

Las teclas de OBS se iluminan solas con un aro blanco cuando su estado está activo: directo y
grabación (con el tiempo), escena actual, micro silenciado, cámara virtual, búfer de repetición y
fuentes visibles.

Peticiones de OBS útiles: `ToggleStream`, `ToggleRecord`, `ToggleRecordPause`,
`SaveReplayBuffer`, `ToggleInputMute` (`inputName`), `SetCurrentProgramScene` (`sceneName`),
`ToggleSourceVisibility` (`sourceName`, propia de SDM), `TriggerStudioModeTransition`. Lista completa: protocolo de obs-websocket 5.

Notas: en Ubuntu con Wayland los atajos de teclado (`hotkey`, `text`, `media`) solo llegan a
algunas ventanas; OBS, webs y comandos funcionan siempre. En Mac, `hotkey` pide el permiso de
Accesibilidad para la terminal. Ambas limitaciones desaparecen cuando el móvil haga de teclado USB (fase 3).

## Teclado USB (LineageOS)

Con LineageOS y «Depuración con root» activada, SDM Hub convierte el móvil en un **teclado USB** al
conectarlo: los atajos (`hotkey`), el texto (`text`) y la multimedia (`media`) salen del móvil como
pulsaciones reales. Funciona igual en Mac, Windows y Linux, sin permisos y con la barra de volumen
del sistema. El texto se escribe con la distribución **español (España)**. Si el teclado USB no está
disponible, el hub usa el método antiguo. Para desactivarlo: `--sin-teclado-usb`.

### Si el volumen de Windows se va solo al 100 %

No es el móvil: es **SteelSeries Sonar** (SteelSeries GG). Sonar fija el volumen de Windows al 100 % y lo
vuelve a fijar cada vez que se conecta un dispositivo USB, así que las teclas de volumen del móvil parecen
no funcionar. Cierra SteelSeries GG o desactiva Sonar. Otros programas de audio (Logitech G HUB, consolas
de audio de los fabricantes) pueden hacer algo parecido.
