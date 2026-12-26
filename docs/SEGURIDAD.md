# Seguridad

Qué protege cada pieza y qué queda fuera. Las comprobaciones marcadas con ▶ se ejecutan solas en cada cambio.

## SDM Escritorio (la app del ordenador)

- **Solo obedece a tu móvil.** Antes de conectar comprueba que sale por la tarjeta de red que crea el móvil al
  enchufarlo (dirección física `02:5d:4d:00:00:02`). Otra red que use la misma dirección no consigue nada: ni le habla. ▶
- **Solo hace unas pocas cosas**: abrir programas de la lista de instalados, webs `http(s)`, carpetas de este mismo
  ordenador (nunca de red: en Windows eso revelaría tu sesión), sonidos y silenciar el micrófono. ▶
- **No abre puertos hacia fuera.** Solo escucha en este ordenador (`localhost`). ▶
- **Actualizaciones**: por HTTPS, y solo se instalan si coinciden con la suma SHA-256 publicada. Si la nueva no
  funciona, vuelve a la anterior. En Mac, la app de Aplicaciones no se modifica nunca: abre la versión nueva desde la
  carpeta de datos del usuario. ▶
- **Windows**: solo carga bibliotecas y programas de la carpeta del sistema (nadie puede colarle uno en Descargas) y
  nunca pide permisos de administrador. **Mac**: firmada con «hardened runtime» (otro programa no puede meterle código).
- Se revisan los fallos conocidos de las bibliotecas que usa antes de publicar. ▶

## El móvil

- **El editor solo se atiende por el cable**, nunca por el wifi (lo comprueban la app y el cortafuegos del móvil).
- **El wifi del móvil está apagado** salvo mientras busca actualizaciones, se ve el chat de Twitch o se usa la cuenta de Twitch (al iniciar sesión, con sus teclas y durante un directo). ▶
- **Otra web no puede leer ni cambiar tus teclas**, ni meter el editor en un marco; y si alguien colase código en una
  configuración, el navegador no lo ejecutaría. ▶
- Lo que escriben las teclas de texto **no se guarda en el registro** (podría ser una contraseña). ▶
- La versión que se publica no se puede depurar desde fuera. ▶
- Lo que se ejecuta con root está en una carpeta en la que solo puede escribir root, y solo root puede escribir en el
  teclado USB: otra app del móvil no puede teclear en tu ordenador.

## Lo que conviene saber

- **Quien tenga el móvil en la mano y lo enchufe a su ordenador puede ver y cambiar tus teclas**, incluida la
  contraseña de OBS. Es como un teclado: no pide clave.
- **Quien controle tu cuenta de GitHub controla las actualizaciones.** Activa la verificación en dos pasos.
- **La clave con la que se firma la app del móvil es pública** (está en el repositorio). Para que nadie más pueda
  firmar una versión instalable encima de la tuya hace falta una clave privada guardada en los secretos de GitHub.
- En **Magisk → Superusuario**, «Shell» solo hace falta para diagnosticar: mejor apagado.
