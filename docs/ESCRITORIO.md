# SDM Escritorio (app opcional del ordenador)

El móvil funciona solo, sin instalar nada. **SDM Escritorio** añade lo que el móvil no puede hacer por sí mismo:

- **Aplicación**: abrir cualquier programa al instante, sin que se vea nada (lista con buscador en el editor).
- **Web** y **carpetas**: se abren en el ordenador al momento.
- **Sonidos por tus auriculares** (la salida de audio por defecto), como la Soundboard de Elgato. Sin la app, suenan por OBS.
- **Perfiles automáticos**: una página se muestra sola cuando tienes delante una app (un juego, Photoshop…).
- **Micrófono del ordenador**: silenciar/activar con una tecla.
- **Volumen de cada programa**: bajar el juego sin tocar la música, arrastrando el dedo por su tecla. También hay una página que se
  llena sola con los programas con sonido que estén abiertos, suenen o no: salen al abrirlos y se van al cerrarlos.
  Uno poco conocido sale cuando suena por primera vez, y desde entonces siempre que esté abierto. El volumen que se ve es el que tiene guardado el sistema: con el que volverá a sonar. (En Mac, desde macOS 14.2: mira «Mac: el volumen de cada programa».)
- **Ambientes de sonido**: una tecla guarda cómo están los volúmenes de todos los programas («Jugar», «Charlar», «Solo música») y, al
  tocarla, los deja así otra vez. Manteniéndola se guardan los de ahora. También cuenta con los que están cerrados: se les pone al
  abrirlos. Las rutinas «Empezar directo» y «Terminar directo» usan lo mismo para poner los volúmenes y para bajar la música poco a poco.
- **Ver qué programa suena**: su barra se mueve, y las de los que callan se apagan un poco. Se mide solo mientras hay alguna barra en
  la pantalla del móvil. En Windows lo dice el sistema. En Mac lo mide SDM con el mismo permiso que usa para el volumen, y mientras
  tanto macOS enseña un punto morado junto al Centro de control; se quita en las opciones de la página de volúmenes. En Ubuntu habría
  que grabar lo que suena y saldría el icono del micrófono todo el rato: allí las barras no se mueven, y solo se apagan las de los
  programas en pausa.
- **El icono de cada programa**, el mismo que tiene en el ordenador, en sus teclas y en las listas del editor.
- **OBS aunque el firewall no deje**: si el móvil no llega a OBS, la app le lleva la conexión por dentro del ordenador.

Consume muy poco: unos pocos MB, tanto en disco como en memoria, y 0 % de CPU en reposo (sin ventana ni motor web; Windows y macOS avisan
de los cambios de ventana, así que no se vigila nada, y la salida de audio solo está abierta mientras suena algo).

## Instalar (una vez)

Descarga desde [la página de versiones](https://github.com/juangarant/StreamDeckMovil/releases/tag/desktop-dev)
(también desde el editor del móvil abierto en el ordenador: `http://192.168.77.1` → Ajustes → Ordenador).

- **Windows**: `sdm-escritorio-windows.exe` → ábrelo. Si sale «Windows protegió su PC», pulsa *Más información →
  Ejecutar de todas formas* (la app no está firmada por una empresa).
- **Mac**: `SDM-mac.zip` → descomprime y **mueve SDM a Aplicaciones** → ábrelo. La primera vez macOS no deja:
  ve a *Ajustes del Sistema → Privacidad y seguridad → Abrir igualmente*. Cuando pregunte por la **red local**, pulsa *Permitir*
  (es para hablar con el móvil por el cable).
- **Linux**: `sdm-escritorio-linux` → `chmod +x sdm-escritorio-linux && ./sdm-escritorio-linux`.

Al abrirla se instala sola, se abre al encender el ordenador y se conecta al móvil cuando lo enchufas.
No hay que configurar nada.

Queda como un icono junto al reloj: en color cuando el móvil está conectado y en gris cuando no. Al tocarlo salen *Abrir el
editor*, *Buscar actualizaciones*, *Ver el registro* y *Salir de SDM*. En Windows, si no se ve, está en la flecha «^»: arrástralo
de ahí a la barra para tenerlo siempre a la vista. Al abrir SDM otra vez a mano (menú Inicio, Aplicaciones…) con el móvil puesto,
se abre el editor.

Se actualiza sola cuando el móvil está desenchufado (o cuando quieras, desde el menú del icono → «Actualizar ahora»).
Si una versión nueva no funcionase, vuelve sola a la anterior. En Mac, la app de Aplicaciones no cambia nunca: guarda la
versión nueva en `~/Library/Application Support/SDM/versiones` y la abre con sus mismos permisos, así macOS no vuelve a
preguntar nada.

## Varios ordenadores

Las teclas y las páginas automáticas valen para todos. Una tecla de Firefox creada en Ubuntu abre Firefox en Windows y en
Mac, si está instalado; con las del sistema, la equivalente (Archivos → Explorador de archivos → Finder). El editor
enseña qué abre en el ordenador conectado. Si allí no está, o prefieres otra, elígela en la lista: puedes cambiarla solo en
ese ordenador o en todos.

## Quitarla

- **Windows** (Win+R): `"%LOCALAPPDATA%\SDM\sdm-escritorio.exe" --desinstalar`
- **Mac** (Terminal): `/Applications/SDM.app/Contents/MacOS/sdm-escritorio --desinstalar` y después arrastra SDM de
  Aplicaciones a la Papelera.
- **Linux** (Terminal): `~/.local/bin/sdm-escritorio --desinstalar`

Cierra la que esté abierta y quita el arranque automático, los sonidos copiados del móvil y el registro. La configuración
no se toca: está en el móvil.

## Si algo falla

Registro: Windows `%LOCALAPPDATA%\SDM\sdm.log` · Mac `~/Library/Application Support/SDM/sdm.log` · Linux `~/.local/share/sdm/sdm.log`.
En Ubuntu (Wayland), los perfiles automáticos y que salga delante lo que abres desde el móvil los hace una pequeña
extensión de GNOME que la app instala sola. Cuando avise, hay que cerrar sesión y volver a entrar.

## Mac: la primera vez

1. **Accesorio nuevo**: si el Mac pregunta si permites conectar el accesorio, pulsa *Permitir*.
2. **Asistente de teclado**: si se abre una ventana para «identificar el teclado», pulsa *Continuar* y, cuando pida cada
   tecla, toca su botón en el editor (*Ajustes → Ordenador → Asistente de teclado del Mac*). Al final elige **ISO**. Así salen
   bien `< > º ª \`.
3. **Red local**: al abrir SDM, pulsa *Permitir*. Si pulsaste «No permitir», el icono sale como «⚠️ SDM»: en su menú,
   «Dar permiso» abre los Ajustes; baja hasta *Red local* y activa *SDM*.

El teclado del Mac tiene que estar en **Español - ISO** (*Ajustes del Sistema → Teclado → Fuentes de entrada*) para que
las teclas de texto escriban bien los símbolos.

## Mac: el volumen de cada programa

macOS no tiene un mando para cada programa, así que SDM recoge lo que suena en el que bajas, lo pone a ese volumen y lo manda
a la misma salida. Los que no tocas suenan por su camino de siempre, y si cierras SDM vuelven todos a él.

- Hace falta **macOS 14.2 o posterior**. La primera vez, el Mac pregunta si SDM puede **grabar el audio del sistema**: pulsa
  *Permitir*. No se graba ni se guarda nada; macOS llama así a recoger el sonido de otro programa.
- Si pulsaste «No permitir»: *Ajustes del Sistema → Privacidad y seguridad → Grabación de pantalla y del audio del
  sistema*, y activa *SDM*.
- Si instalaste SDM antes de que existiera esto (versión 46 o anterior), hay que **descargarlo otra vez** y ponerlo en
  Aplicaciones en lugar del que tienes. La app antigua no puede pedir ese permiso, y no se cambia sola. Solo hace falta una vez.
- Por sí solo cambia lo que **oyes tú**. Para que cambie también en el directo, mira el apartado siguiente.
- Si el Mac se atasca un instante (un juego pesado, por ejemplo), macOS a veces deja de darle a SDM el sonido de un programa
  bajado, o se lo da a trozos. SDM se da cuenta y lo recupera solo: se nota un corte, normalmente de dos o tres décimas.

## Mac: cada programa en el directo

OBS recoge el sonido de los programas antes de que SDM los baje. Por eso, si OBS captura el Mac entero, un programa bajado
sale en el directo a su volumen de siempre (y, muy por debajo, la copia bajada). Se arregla dándole a cada programa su fuente:

1. En el editor: *Ajustes → OBS → Programas en el directo*. Pon a sonar los que uses y actívalos.
2. SDM crea en OBS una fuente de audio para cada uno, dentro de la escena «🔊 Programas del ordenador (SDM Panel)», y mete esa
   escena, bloqueada, en las demás. Si tenías una fuente con todo el sonido del Mac, la **silencia** (no la borra).

- Desde ahí, su tecla de volumen cambia las dos cosas a la vez. En cada tecla (o página) se puede elegir: *En los dos*, *Lo que
  oyes tú* o *El directo*.
- Los sonidos de las teclas los toca OBS mientras esto está puesto: se oyen en los auriculares y en el directo.
- Los que no elijas no salen en el directo. Si suena uno nuevo, el panel lo avisa arriba: con un toque se añade, o se deja fuera.
- Si cierras un programa y lo vuelves a abrir, OBS se queda sin su sonido: SDM rehace la fuente sola, con su volumen, sus filtros
  y sus pistas.
- *Dejar OBS como estaba* quita todo lo que ha puesto SDM y vuelve a encender lo que silenció.
- Hace falta OBS 30 o posterior. OBS solo puede recoger programas que tengan una ventana abierta.

En Windows y Linux no hace falta: OBS ya recoge el audio del escritorio con el volumen que tiene cada programa.

## Pruebas

Cada versión se prueba sola, antes de publicarse, en un Mac con Apple Silicon, un Windows 11 y un Ubuntu 26.04 de verdad
(`desktop/pruebas/`): instalar, conectar, abrir apps, sus iconos, sonido, micrófono, editor en Safari, ataques, consumo,
actualizarse sola (también con una versión estropeada o una descarga manipulada) y desinstalar. También con OBS de verdad en los tres: las
teclas de OBS, y que el volumen de cada programa llegue a lo que se emite y se graba. Y un directo entero con sus rutinas, emitido a ese mismo
ordenador, para mirar imagen por imagen lo que vería la gente. Si algo falla en uno de los tres, no se publica.

## Editor en localhost

Con SDM Escritorio, «Abrir el editor» usa `http://localhost:7880`: la app pasa los datos al móvil por el
cable y el navegador no muestra «No es seguro». Solo escucha en el propio ordenador. Desde el editor del móvil también se puede
abrir allí («Abrirlo en el ordenador»). Sin la app, el editor sigue estando en `http://192.168.77.1`. El móvil solo atiende conexiones que vengan de la red del cable.
