# OBS por el cable (sin instalar nada en el ordenador)

Al enchufar el móvil, además de teclado aparece una **tarjeta de red USB** (NCM: Windows 10/11, macOS y
Linux la reconocen sin drivers). El móvil es `192.168.77.1` y le da al ordenador `192.168.77.2` con su
propio DHCP (solo a esa tarjeta; no da internet ni DNS, el ordenador sigue usando su red de siempre).

Por esa red el móvil habla directamente con el **servidor WebSocket de OBS**: las teclas se iluminan con
lo que pasa en OBS (grabando, en directo, micro silenciado, escena activa…) y en el editor se eligen las
escenas y fuentes de una lista. Si OBS no contesta, cada tecla usa su atajo de teclado como reserva.

## Una sola vez

1. En OBS: **Herramientas → Ajustes del servidor WebSocket → Activar el servidor WebSocket**.
2. Copia la contraseña («Mostrar información de conexión») en **Editar → Ajustes → OBS → Contraseña de OBS**,
   o desactiva «Activar autenticación». Deja «Equipo» en `localhost`.
3. **Con SDM Escritorio no hay que tocar el firewall**: si el móvil no llega a OBS, la app le lleva la conexión.
   Sin ella, en **Windows** la red del móvil sale como red pública. Si OBS no responde, permite OBS en el firewall
   también en redes públicas, o marca la red como privada (PowerShell como administrador):

   ```powershell
   Get-NetConnectionProfile | Where-Object { $_.InterfaceAlias -notmatch 'Wi-Fi|Ethernet$' } | Set-NetConnectionProfile -NetworkCategory Private
   ```

4. **Mac**: la primera vez puede preguntar si OBS acepta conexiones entrantes: pulsa «Permitir».

## Comprobar

- En el editor: **Ajustes → OBS → Comprobar la conexión**.
- Registro del móvil: `adb shell su -c 'cat /data/data/org.sdm.panel/files/sdm.log'` (busca «Red USB» y «OBS conectado»).

## Sonidos

Las teclas de sonido suenan en el ordenador a través de OBS (se oyen en tus auriculares y en el directo).
La primera vez, el móvil crea en OBS la fuente **«🔊 Sonidos del móvil (SDM Panel)»**: solo audio (no se ve),
en todas las escenas, bloqueada y con «Monitorizar y emitir». Lee cada sonido del móvil por el cable.
Si la borras, se vuelve a crear sola al pulsar un sonido. Los sonidos se suben desde el editor
(mejor desde el ordenador: `http://192.168.77.1`).
