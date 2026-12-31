# Formato de la configuración

**No hace falta para usar SDM**: todo se hace desde el editor. Esto es para quien quiera leer o cambiar el archivo a mano.

La configuración es un JSON que vive en el móvil. Para verla o cambiarla, abre el editor en el ordenador
(`http://192.168.77.1`, o el icono de SDM Escritorio → «Abrir el editor») → *Ajustes → Copia de seguridad*:
«Descargar una copia» y «Restaurar una copia…». También por la red del cable:

```bash
curl http://192.168.77.1/api/config > sdm.json
```

```bash
curl -X PUT -H "X-SDM: 1" --data-binary @sdm.json http://192.168.77.1/api/config
```

El móvil cambia al momento. Guarda siempre también la versión anterior, por si la última no se pudiera leer.

## Estructura

```json
{
  "version": 1, "cols": 5, "rows": 3,
  "obs": { "host": "localhost", "port": 4455, "password": "" },
  "pages": [
    { "name": "Streaming", "keys": [
      { "pos": 0, "label": "Directo", "icon": "🔴", "color": "#C0392B",
        "action": { "type": "obs", "request": "ToggleStream" } }
    ] }
  ]
}
```

| En la raíz | Qué es | Si no está |
|---|---|---|
| `cols`, `rows` | Columnas (1–12) y filas (1–8) | 6 × 3 |
| `pages` | Páginas y carpetas | |
| `obs` | `host`, `port` y `password` del servidor WebSocket de OBS. `localhost` = el ordenador del cable | puerto 4455 |
| `ordenador` | `windows`, `mac` o `linux` | lo detecta solo |
| `brightness` | Brillo del móvil (0,05–1) | el del sistema |
| `reposo_cable` | `true`: el salvapantallas sale también con el cable puesto | nunca con cable |
| `salvapantallas` | Minutos sin tocar hasta oscurecerse (0 = nunca) | 10 |
| `reposo` | Qué se ve entonces: nada (la hora), `fondo`, `caratula` (lo que suena; necesita SDM Escritorio) o `foto` | la hora |
| `reposo_foto` | Con `foto`: su nombre en `fotos` | |
| `barra` | Barra de arriba con los datos de OBS | sí |
| `barra_sin` | Lo que no sale en ella: `directo`, `espectadores`, `grabacion`, `fps`, `bitrate`, `perdidos`, `cpu`, `hora`. Lo que va mal sale siempre | |
| `resumen` | Resumen al terminar el directo | sí |
| `avisos_twitch` | De qué no avisar: `{"seguidor": false, "suscripcion": false, "bits": false, "raid": false}` | de todo |
| `avisos` | Avisar en directo si algo va mal: fotogramas perdidos, conexión que no da, micro silenciado | sí |
| `gesto_paginas` | Cambiar de página deslizando con dos dedos | sí |
| `niveles` | Las barras de volumen se mueven con lo que suena, y las de los programas callados se apagan un poco ▲ | sí |
| `twitch` | `channel`: canal que se propone en las teclas de chat | |
| `mis_iconos` | Imágenes propias guardadas en el editor (`data:image/…`) | |
| `aspecto` | Cómo se ve el panel ([abajo](#aspecto)). Lo que se elige en «Personalizar» | el clásico |
| `fotos` | Las fotos de los fondos, por su nombre: `{"una": "data:image/jpeg;base64,…"}` | |

| En una página | Qué es |
|---|---|
| `name` | Nombre de la pestaña |
| `keys` | Sus teclas |
| `folder` | `true`: es una carpeta (se abre encima desde una tecla `folder` y no tiene pestaña) |
| `perfil` | Aplicaciones que la muestran sola al usarlas (necesita SDM Escritorio) |
| `fondo` | Su propio fondo, distinto del de las demás ([abajo](#aspecto)) |
| `volumenes` | `true`: se llena sola con el volumen de cada programa con sonido abierto ▲. No lleva `keys` |
| `donde` | En esa página, qué cambian sus teclas en Mac: nada (lo que se oye y el directo), `"yo"` o `"directo"` ▲ |
| `ocultos` | En una página de volúmenes, los programas que no salen: `{"discord": "Discord"}` |
| `id` | Lo pone el editor, y no cambia: así puede juntar lo que se edita a la vez en el móvil y en el ordenador. A mano no hace falta |

| En una tecla | Qué es |
|---|---|
| `pos` | Sitio, contando desde 0 de izquierda a derecha y de arriba abajo |
| `w`, `h` | Huecos que ocupa a lo ancho y a lo alto (1 si no están) |
| `label` | Texto (`\n` para dos líneas) |
| `icon` / `image` / `svg` | Emoji / imagen (`data:image/…`; un GIF se mueve, Android 9 en adelante) / nombre del icono de la biblioteca con el que se hizo la imagen (dibujos de [Phosphor](https://phosphoricons.com)) |
| `lleno` | `true`: la imagen llena toda la tecla, como una foto, en lugar de ir como un icono |
| `color`, `text_color` | Fondo y texto, `#RRGGBB` |
| `action` | Qué hace |
| `id` | Como el de las páginas: lo pone el editor |

## Aspecto

Dentro de `aspecto`, todo es opcional. No cambia el color que tiene puesto cada tecla: al quitarlo, vuelve a verse como estaba.

| Campo | Valores | Si no está |
|---|---|---|
| `fondo` | Un fondo, como se cuenta debajo | liso, casi negro |
| `estilo` | De las teclas: `plana`, `cristal`, `neon` o `sobria` | con relieve |
| `forma` | De sus esquinas: `recta`, `suave` o `redonda` | algo redondeadas |
| `separacion` | `junta` o `amplia` | normal |
| `colores` | `pastel`, `oscuros` o `uno` (todas del mismo, `color`: `#RRGGBB`), o `tema`: los de `paleta` (el primero para los grises; los demás, repartidos por tonos) | el de cada tecla |
| `letra` | `redonda`, `futurista`, `pixel`, `mano` o `elegante` | la de siempre |
| `nombres` | `pequenos`, `grandes` o `no` (se quedan los que cambian solos y los de las teclas sin icono) | normales |
| `adorno` | Las pegatinas de las esquinas de las teclas: una lista de dibujos como los de `dibujos`, o de imágenes (`data:image/png…`) | sin ellas |
| `huecos` | `false`: no se ven los huecos vacíos | se ven |

Con `"mueve": true`, cualquier fondo se mueve muy despacio.
Un fondo es una foto, `{"foto": "una", "velo": 0.25, "b": "#173047"}`, con su nombre en `fotos` y lo que se oscurece (0–0,9); una obra de las que vienen con la app (`shared/obras`), `{"obra": "ola", "velo": 0, "b": "#b5bab4"}`; o un dibujo:

| Campo | Qué es |
|---|---|
| `c`, `a` | De uno a varios colores, y el ángulo en el que pasa de uno a otro, en grados (180: de arriba abajo) |
| `luces` | Manchas de luz: `[x, y, ancho, alto, "#color", fuerza]`, todo de 0 a 1 |
| `trama` | Un dibujo encima: `["estrellas", "#ffffff", 0.8]`. También `lunares`, `cuadros` y `petalos` |
| `dibujos`, `pon` | Una escena: los dibujos por su nombre (cada uno, una lista de `[trazo, "#color"]`, de -50 a 50, solo con `M`, `L`, `C` y `Z`) y dónde va cada uno: `[nombre, x, y, tamaño, giro, opacidad, 1 si no se mueve]`, sobre un papel de 1170 × 540 |
| `b` | Su color a ojo. Con uno claro, lo que va encima se escribe en oscuro |

## Acciones

| `type` | Campos | Qué hace |
|---|---|---|
| `obs` | `request`, `data`, `hotkey` | Una petición de OBS (abajo). `hotkey`: atajo de reserva, si OBS no contesta |
| `hotkey` | `keys`, `mac`, `hold` | Atajo de teclado: `ctrl+shift+m`, `f13`, `ctrl++`. `mac`: otro distinto cuando está enchufado a un Mac. `hold`: se mantiene mientras pulsas |
| `media` | `key` | `play_pause`, `next`, `previous`, `volume_up`, `volume_down`, `mute` |
| `text` | `text` | Lo escribe (el ordenador tiene que tener el teclado en español de España) |
| `app` | `app`, `name`, `en` | Abre una aplicación ▲. Vale para cualquier ordenador: se busca la equivalente. `en`: otra elegida a mano para un sistema, `{"mac": {"app": "…", "name": "…"}}` |
| `url` | `url` | Abre una web `http(s)` ▲ |
| `system` | `op`, `path`, `outs` | `lock` bloquea el ordenador · `mic` silencia el micrófono ▲ · `folder` abre la carpeta `path` ▲ · `output` pasa a la siguiente salida de sonido de `outs` (`[{"id", "name"}]`; sin ella, de todas) ▲ · `song` enseña lo que suena y lo pausa ▲ · `cpu`, `mem` y `temp` enseñan cómo va el ordenador ▲ |
| `volume` | `app`, `name`, `donde` | El volumen de un solo programa ▲: se arrastra el dedo, y un toque silencia. Si no está sonando, lo dice. En Mac hace falta [un permiso](ESCRITORIO.md#mac-el-volumen-de-cada-programa), y `donde` dice qué cambia si el programa [sale en el directo](ESCRITORIO.md#mac-cada-programa-en-el-directo): nada (los dos volúmenes), `"yo"` o `"directo"` |
| `ambiente` | `vols`, `para` | Deja varios programas a su volumen de una vez ▲. `vols`: `[{"app", "name", "vol": 0.35, "muted": true}]` (`muted`, solo los silenciados). `directo`: `{"vol", "muted"}`, si en Mac tiene otro volumen en el directo. `"no": true`: a ese no se le toca. Mantener la tecla guarda los volúmenes de ahora. `para`: qué se eligió en el editor (`Jugar`, `Charlar` o `Solo música`) |
| `rutina` | `op`: `empezar`; `scene`, `mic`, `mic_name`, `vols` | Empieza el directo: micro, volúmenes (como en `ambiente`), escena y, cuando se ve entera, a emitir. `mic`: `off` (silenciados todos), `on` (se abre `mic_name` o, sin él, el primero) o `igual`. Si falla la escena o silenciar el micro, no se emite |
| `rutina` | `op`: `vuelvo`; `scene` | Pone la escena y silencia los micros abiertos. Otro toque lo deja como estaba |
| `rutina` | `op`: `terminar`; `scene`, `mic`, `wait`, `apps` | Pone la escena final, espera `wait` segundos (10), baja en los tres últimos la música (`apps`: `[{"app", "name"}]` ▲) y corta. Mientras espera, otro toque lo cancela. Después, el micro y la música vuelven a como estaban |
| `twitch` | `op`, `seconds` | `clip`, `marker` o `ad` (de `seconds`: 30, 60, 90, 120 o 180). La cuenta se conecta en Ajustes → Twitch y se guarda aparte, no aquí |
| `twitch` | `op`: `title` | Cambia `title` y la categoría (`game`, su número en Twitch, y `name`). Lo que falte no se toca |
| `twitch` | `op`: `poll` o `prediction` | Encuesta o predicción: `title`, `choices` (2–5 o 2–10) y `seconds`. Con una en marcha, la tecla la enseña para terminarla |
| `twitch` | `op`: `say`, `mode` o `clear` | Escribe `text` en el chat (`announce`: destacado); pone o quita `mode` (`emote_mode`, `follower_mode`, `subscriber_mode`, `slow_mode`); borra el chat (manteniendo) |
| `summary` | | Abre el resumen del directo |
| `sound` | `file`, `volume`, `stop` | Un sonido guardado en el móvil, por SDM Escritorio o, si no está, por OBS. `volume`: 0–1. `stop`: parar todos |
| `page` | `to` | Va a otra página (1 = la primera de `pages`, contando las carpetas) o a la anterior (`"back"`) |
| `folder` | `page` | Abre una carpeta (el número de su página) |
| `counter` | `step`, `id`, `obs_text`, `obs_antes` | Suma `step` y enseña el número |
| `timer` | `mode`, `seconds`, `id`, `obs_text`, `obs_antes`, `fin` | `countdown` (cuenta atrás) o `stopwatch`. Tocar: empezar o pausar. Mantener: a cero |
| `clock` | | Enseña la hora |
| `chat` | `channel` | Abre el chat de Twitch a pantalla completa |
| `alterna` | `actions`, `otras`, `id` | Un toque hace las acciones de `actions` y el siguiente, las de `otras`. Cómo se ve después del primer toque va en la tecla, en `otra`: `{"label", "icon", "color", "text_color", "image", "svg", "lleno"}` |
| `multi` | `actions`, `delay_ms` | Varias acciones seguidas. Una pausa: `{"type": "wait", "ms": 500}` |

▲ Necesita [SDM Escritorio](ESCRITORIO.md).

Además, dentro de `action`:

- `doble` y `mantener`: otra acción para el doble toque y para mantener pulsado (no en `multi`, `folder` ni en las que ya se mantienen). En un `ambiente`, `mantener` sustituye a guardar los volúmenes.
- `confirm`: hay que mantenerla un momento para que se ejecute. Empezar o parar el directo y parar la grabación lo piden siempre.
- `obs_text`: el nombre de un texto de OBS que enseña lo mismo que la tecla, con `obs_antes` delante («Muertes: »).
- `fin` (cuenta atrás): la acción que se hace al llegar a cero.
- `ptt` (en `ToggleInputMute`): pulsar para hablar.
- `id` (contadores y temporizadores): con él conservan su cuenta aunque la tecla cambie de sitio. Uno distinto en cada tecla.

## Peticiones de OBS

`ToggleStream`, `ToggleRecord`, `ToggleRecordPause`, `SaveReplayBuffer`, `ToggleVirtualCam`, `SplitRecordFile`,
`CreateRecordChapter`, `TriggerStudioModeTransition`, `SetCurrentProgramScene` (`sceneName`) y `ToggleInputMute`
(`inputName`) son de [obs-websocket 5](https://github.com/obsproject/obs-websocket/blob/master/docs/generated/protocol.md)
y se mandan tal cual, con sus campos en `data`; vale cualquier otra. Propias de SDM: `ToggleSourceVisibility`
(`sourceName`), `ToggleSourceFilter` (`sourceName`, `filterName`), `ToggleStudioMode`, `SaveScreenshot`, `StopSounds`, `VolumeSlider` (`inputName`: arrastrar cambia
el volumen y un toque silencia), `Panic` (`sceneName`, opcional: silencia los micrófonos, para los sonidos y pone esa escena; al
repetirla, lo deja como estaba) y `CreateText` (`inputName`, `text`: crea un texto en la escena que se ve).

Las teclas de OBS se iluminan solas cuando su estado está activo: directo y grabación (con el tiempo), escena actual,
micrófono silenciado, cámara virtual, búfer de repetición, filtros, fuentes visibles y modo estudio.

## Si el volumen de Windows se va solo al 100 %

No es el móvil: es **SteelSeries Sonar** (SteelSeries GG). Sonar fija el volumen de Windows al 100 % y lo
vuelve a fijar cada vez que se conecta un dispositivo USB, así que las teclas de volumen del móvil parecen
no funcionar. Cierra SteelSeries GG o desactiva Sonar. Otros programas de audio (Logitech G HUB, consolas
de audio de los fabricantes) pueden hacer algo parecido.
