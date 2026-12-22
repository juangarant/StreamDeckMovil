# StreamDeckMovil: plan del proyecto

Convertir un **Redmi Note 8T** en un Stream Deck dedicado. Se conecta por cable USB‑C a un **Mac con M4 Pro (2024)** y también a **Windows 11**, arranca directamente en una única app muy fluida y se configura desde el ordenador sin conocimientos técnicos.

> **Este es el plan inicial** (23‑11‑2026) y se guarda como referencia. Varias cosas se hicieron de otra manera: SDM Hub ya no se usa y el
> editor vive en el propio móvil. Cómo funciona ahora: [README](../README.md) y los demás documentos de esta carpeta.

---

## 1. Veredicto: ¿es viable?

**Sí.** El hardware sobra para esta tarea y el móvil tiene soporte oficial de LineageOS, así que la base es sólida. Hay que tener claros estos matices desde el principio:

| Requisito | Veredicto | Matiz |
|---|---|---|
| Borrar todo y poner un SO ultraligero | ✅ | Android mínimo: LineageOS sin Google, sin radios y en modo kiosko. Un Linux "puro" hoy **no** es viable en este móvil, porque el soporte del kernel oficial solo cubre lo básico (§4.4). |
| App ultrafluida | ✅ | La fluidez viene de tener una sola app nativa y de que las páginas se resuelvan en el propio móvil. La pantalla es de 60 Hz, que es su límite físico. |
| Solo funciona por cable | ✅ | Wi‑Fi, Bluetooth, NFC y radio desactivados; el único canal es el USB. Desenchufado, muestra "Conecta al ordenador" y entra en reposo. |
| Plug and play | ✅ | Para el ordenador, el móvil es un teclado USB más: atajos, multimedia, volumen y texto funcionan nada más enchufarlo, sin instalar nada. Lo avanzado (estado en vivo de OBS, perfiles por app, integraciones) necesita SDM Hub, que se instala una vez; después también es enchufar y usar. |
| macOS + Windows 11 | ✅ | Una app de escritorio multiplataforma: primero macOS, y Windows 11 más adelante como opción. La configuración pasa de uno a otro dentro del propio móvil, y en la versión final no hay que instalar drivers en ninguno. |
| "Todas las funciones del Stream Deck" | ⚠️ Casi | Las funciones del programa (perfiles, carpetas, multiacciones, atajos, OBS, multimedia…) sí. Del catálogo de plugins de Elgato, solo una parte, mediante una capa compatible con su SDK en una fase avanzada. |
| Configuración "para cualquiera" | ✅ | Es el centro del proyecto: editor de arrastrar y soltar con vista en vivo, plantillas y sin jerga. |

Riesgos principales (detalle en §11): el plazo de espera para desbloquear el bootloader de Xiaomi, la batería siempre enchufada (hay que limitar la carga), que el kernel deje al móvil hacer de teclado USB (si no, hay que compilarlo) y el tamaño del alcance.

## 2. Punto de partida

| | Redmi Note 8T |
|---|---|
| Modelo | **M1908C3XG** (versión global, confirmado) |
| Nombre en código | `willow`, variante del `ginkgo` (Redmi Note 8). LineageOS cubre ambos en la misma página |
| Procesador | Snapdragon 665 (8 núcleos), GPU Adreno 610 |
| RAM / almacenamiento | 3–4 GB / 32–128 GB |
| Pantalla | 6,3" IPS LCD 2340×1080 a 60 Hz. Al ser LCD, **los iconos fijos no la queman** |
| Puerto | USB‑C (datos USB 2.0, de sobra para esto) |
| Extras aprovechables | Vibrador (respuesta háptica), emisor de infrarrojos, altavoz |
| Batería | 4000 mAh. Riesgo de hinchado si se mantiene siempre al 100 % |

En horizontal, una rejilla de **6×3** da 18 teclas de unos 2 cm y aprovecha la pantalla panorámica mejor que la 5×3 del Stream Deck clásico. Una de **8×4** da teclas de 1,5 cm, como un Stream Deck XL. La rejilla se podrá cambiar en un clic (§8.2).

**Material necesario:**
- Cable USB‑C a USB‑C **con datos** (mejor acodado).
- Cable USB‑A a USB‑C para PCs sin USB‑C.
- Un soporte o peana, que se puede imprimir en 3D.
- Para desbloquear y flashear el móvil: tu PC con Windows 11.

La lista completa de hardware y software está en §17.

## 3. Arquitectura

Tres piezas y un protocolo:

```
MÓVIL · Redmi Note 8T
  SDM OS: LineageOS mínimo · sin Google · sin Wi‑Fi/BT/radio · modo kiosko
  └─ SDM Panel (la única app)
       · dibuja las teclas con la GPU
       · toque → resaltado + vibración al instante
       · páginas y carpetas se resuelven en el propio móvil
            ▲
            │  un solo cable USB‑C con dos canales:
            │   1. teclado USB estándar → funciona sin instalar nada
            │   2. protocolo SDM → todo lo demás, si está SDM Hub
            ▼
ORDENADOR · macOS / Windows 11
  SDM Hub (opcional para lo básico; barra de menús / bandeja)
  ├─ Motor de acciones + plugins
  ├─ Configurador: arrastrar y soltar, con vista en vivo
  └─ Integraciones: OBS, música, reuniones, domótica…
```

Principios:
1. **El móvil dibuja, escucha y teclea.** Dibuja, detecta toques y vibra. Además se presenta al ordenador como un teclado USB estándar, así que los atajos, la multimedia y el texto los envía él mismo. Todo lo demás lo ejecuta SDM Hub.
2. **La configuración viaja en el móvil.** Se edita en el ordenador y se copia al móvil al momento, así que si lo enchufas a otro ordenador con SDM Hub (por ejemplo, el PC con Windows) aparece tal cual. Los iconos se guardan en caché por hash, así que solo se transfiere lo nuevo.
3. **Respuesta local inmediata.** El resaltado, la vibración y el cambio de página ocurren en el móvil en el mismo fotograma, sin esperar al ordenador.
4. **Sin nube, sin cuentas y sin red.** Todo funciona sin conexión a internet.
5. **Plug and play en dos niveles.** Sin instalar nada, el móvil funciona como teclado y mando multimedia en cualquier Mac o PC. Con SDM Hub instalado (una vez por ordenador) se activa todo lo demás, y al enchufarlo no hay que emparejar ni configurar nada.

### Memoria: dónde se guarda la configuración
El móvil tiene memoria propia. Toda la configuración (perfiles, páginas, teclas, iconos, rejilla, brillo y distribución del teclado) se guarda en su almacenamiento interno, que no se borra al quitar la corriente.
- **Sobrevive a todo:** desenchufarlo, reiniciarlo o que se agote la batería. Al volver a enchufarlo está exactamente igual.
- **A prueba de cortes:** cada cambio se escribe primero en un archivo aparte y solo después sustituye al anterior, así que un apagón a mitad de guardado no la estropea. El móvil conserva además varias versiones anteriores.
- **Funciona sin SDM Hub:** como la configuración está en el móvil, en un ordenador sin nada instalado las teclas de tipo teclado siguen funcionando.
- **Copia en cada ordenador:** SDM Hub guarda una copia con historial para deshacer o volver a una versión anterior, y se puede exportar todo a un archivo.
- **Al cambiar de ordenador:** gana la versión más reciente y se guarda una copia de la otra.

## 4. SDM OS (sistema del móvil)

### 4.1 Base: LineageOS oficial, sin Google
- Tiene soporte oficial para `ginkgo`/`willow`, con ramas recientes (la wiki llega a la 23.0, Android 16) y buenos controladores de pantalla, táctil, GPU y USB.
- Sin GApps: menos procesos, menos RAM y nada en segundo plano.
- Al principio no compilamos la ROM. Compilar LineageOS exige un Linux x86‑64 con unos 300 GB libres y bastante RAM. Se podría hacer en tu PC con WSL2; queda como opción para la fase 6.
- En la fase 1 compararemos la rama más reciente con la 18.1 (Android 11, más ligera) midiendo latencia, RAM y tiempo de arranque, y nos quedaremos con la mejor. Como el móvil nunca se conecta a internet, usar una versión antigua apenas tiene riesgo.

### 4.2 Capa SDM OS (lo que añadimos encima)

| Ajuste | Cómo | ¿Root? |
|---|---|---|
| Modo kiosko: SDM Panel como única app y pantalla de inicio | Propietario del dispositivo (`dpm set-device-owner`) + Lock Task | No |
| Quitar todo lo demás (navegador, cámara, galería, música, teléfono, SMS…). Ajustes se queda, oculto | `pm uninstall --user 0` | No |
| Radios apagadas: modo avión permanente, sin Wi‑Fi/BT/NFC/GPS, sin SIM | Ajustes globales | No |
| Animaciones a 0, sin pantalla de bloqueo, sin barra de estado ni notificaciones | Ajustes + políticas del propietario del dispositivo | No |
| Limitar la carga al 40–60 %, o modo *bypass* si el kernel lo permite (el móvil se alimenta del USB sin cargar la batería) | "Control de carga" de LineageOS si este modelo lo tiene; si no, Magisk + un limitador tipo ACC o un script propio | Normalmente sí |
| Encenderse solo al enchufarlo | Probar `fastboot oem off-mode-charge 0`; si no funciona, parchear el modo "cargando apagado" | Depende |
| Teclado USB (HID) para el plug and play | Función HID del kernel. Si el kernel de LineageOS no la trae activada, se compila con ella. Es solo el kernel, no la ROM: lo compilo yo en la nube y tú solo lo flasheas | Sí |
| Canal de datos propio para SDM Hub, sin ADB (fase 5) | Función USB del kernel (FunctionFS) configurada al arrancar | Sí |
| Modo mantenimiento oculto (gesto + PIN para abrir Ajustes y ADB) | Dentro de SDM Panel | No |
| Animación de arranque propia (opcional) | Módulo Magisk | Sí |

Todo lo que no requiere root lo aplicará un único script de provisión (`os/provision`, en PowerShell para Windows y en bash para Mac/Linux), lanzado por ADB desde tu PC. Así un móvil recién flasheado se convierte en SDM OS con un solo comando y el proceso se puede repetir siempre igual.

### 4.3 Comportamiento de electrodoméstico
- **Enchufado a un ordenador con SDM Hub:** se enciende la pantalla y conecta en menos de 1 s si estaba en reposo.
- **Enchufado a un ordenador sin SDM Hub:** funciona como teclado y mando multimedia. Las teclas que necesitan SDM Hub se ven atenuadas, con un aviso discreto de cómo instalarlo.
- **Enchufado a un cargador:** muestra "Conecta al ordenador" durante 10 s y apaga la pantalla.
- **Desenchufado:** reposo profundo; sin radios, el consumo es mínimo. Con menos del 10 % de batería se apaga, y al volver a enchufarlo arranca solo.
- **Inactivo:** la pantalla se atenúa. El primer toque solo la despierta y no dispara ninguna acción.

### 4.4 Pista de I+D (opcional): Linux mínimo
En 2025 el kernel oficial (mainline) incorporó el árbol de dispositivo del Redmi Note 8, pero solo con lo básico: framebuffer del bootloader, USB, almacenamiento y botones. postmarketOS lo ha probado, pero no lo publica como paquete, y el táctil y la GPU no están confirmados. Un sistema así arrancaría en segundos y usaría una fracción de la RAM, pero no hace falta para conseguir la fluidez. Lo revisaremos después de la v1.

## 5. SDM Panel (app del móvil)

- **Kotlin nativo**, sin WebView ni frameworks pesados. Motor de dibujo propio sobre Canvas acelerado por GPU.
- **Latencia mínima:**
  - `requestUnbufferedDispatch`, para que los toques lleguen sin esperar al refresco de pantalla.
  - Envío por USB en un hilo dedicado.
  - La acción se dispara **al tocar**, no al soltar, salvo en las acciones de "mantener pulsado".
- **Multitáctil**, para pulsar varias teclas a la vez. Gestos: deslizar para cambiar de página y mantener para la acción secundaria.
- **Respuesta inmediata:** resaltado y vibración corta en el mismo fotograma.
- **Teclado USB integrado:** los atajos, las teclas multimedia, el volumen y el texto salen directamente del móvil, como de un teclado más, sin pasar por ningún programa. Funcionan en cualquier ordenador, también en apps abiertas como administrador y en juegos. Para escribir texto sin SDM Hub, el móvil necesita saber la distribución de teclado del ordenador (español por defecto); con SDM Hub, el texto se pega a través del portapapeles y la distribución da igual.
- **Rejillas configurables** de 3×2 a 8×4 (o a medida), respetando la muesca de la cámara.
- **Caché de iconos** por hash. Las teclas "vivas" (carátula del disco, temporizador, estado de OBS) se actualizan con cambios pequeños.
- **Actualizaciones silenciosas:** SDM Hub instala las versiones nuevas de la app, algo que Android permite al propietario del dispositivo.

## 6. Protocolo SDM (USB)

### 6.1 Transporte
El móvil se presenta como un dispositivo USB compuesto, sin drivers en macOS ni en Windows:
- **Teclado y mando multimedia (HID estándar), desde la fase 2.** Es lo que da el plug and play: el ordenador lo reconoce como un teclado más.
- **Canal de datos para SDM Hub:**
  - MVP (fases 2–4): **ADB** con `adb forward`, con `adb` incluido dentro de SDM Hub. Es lo más rápido de construir. Inconvenientes: es un canal de depuración y en Windows puede pedir un driver.
  - Versión final (fase 5): **interfaz USB propia** (FunctionFS) con descriptores *Microsoft OS 2.0*. Windows carga WinUSB por sí solo y macOS accede sin drivers. Sin ADB, sin red y sin permisos. Plan B: *Android Open Accessory*, que no requiere root pero en Windows obliga a instalar un driver una vez.
- **Unidad USB con el instalador de SDM Hub (opcional, fase 5)**, si el kernel lo permite: al enchufar el móvil en un ordenador nuevo aparece una unidad con el instalador para Mac y Windows, sin necesidad de internet.

### 6.2 Mensajes
Mensajes Protobuf con prefijo de longitud y número de versión.

| Sentido | Mensaje | Para qué |
|---|---|---|
| ↔ | `Hello` | Versión, modelo, resolución, batería, identificador |
| Hub → Panel | `LayoutSync` | Perfil completo (páginas, carpetas, teclas) + hashes de los recursos |
| Hub → Panel | `AssetPut` | Icono o imagen (PNG/WebP/GIF) por hash |
| Hub → Panel | `KeyPatch` | Cambio puntual de una tecla viva (título, icono, estado, progreso) |
| Hub → Panel | `Display` | Brillo, atenuar, dormir, despertar |
| Panel → Hub | `Input` | Tocar, soltar, mantener, deslizar o girar un dial, con la tecla y la marca de tiempo |
| Panel → Hub | `PageChanged` | Página visible, para activar sus teclas vivas |
| Panel → Hub | `Status` | Batería, temperatura, estado de carga |
| Panel → Hub | `LayoutOffer` | Al enchufarlo a otro ordenador, el móvil le ofrece la configuración que lleva |
| ↔ | `Ping` | Latido y medición de latencia |

### 6.3 Presupuesto de latencia

| Tramo | Objetivo |
|---|---|
| Toque → app del móvil | ≤ 15 ms |
| Móvil → USB → ordenador | ≤ 2 ms |
| Ordenador → acción ejecutada | ≤ 5 ms |
| **Total, del toque a la acción (p95)** | **≤ 30 ms** |
| Resaltado y vibración en el móvil | ≤ 1 fotograma (16,7 ms) |
| Cambio de página o carpeta | ≤ 1 fotograma (se resuelve en el móvil) |

## 7. SDM Hub (app del ordenador)

- **Tauri 2**: núcleo en Rust e interfaz web en React/TypeScript. El instalador es pequeño y la app consume mucho menos que una de Electron. Es nativa en Apple Silicon y en Windows x64/ARM64.
- Vive en la barra de menús (Mac) o en la bandeja del sistema (Windows) y arranca con el sistema.
- Módulos: detección del móvil al enchufarlo, motor de acciones asíncrono, perfiles (JSON versionado con copias automáticas), integraciones, plugins y configurador.

| Capacidad | macOS | Windows 11 |
|---|---|---|
| Atajos y teclas multimedia | Los envía el móvil como teclado USB (respaldo: CGEvent, con permiso de Accesibilidad) | Los envía el móvil (respaldo: SendInput) |
| Escribir texto | Portapapeles + ⌘V enviado por el móvil | Portapapeles + Ctrl+V enviado por el móvil |
| Abrir apps, archivos y webs | NSWorkspace | ShellExecute |
| Detectar la app activa (perfiles automáticos) | NSWorkspace | SetWinEventHook |
| Volumen y micrófono | CoreAudio | Core Audio |
| Multimedia | Teclas multimedia del sistema, AppleScript | Teclas multimedia, controles multimedia del sistema (SMTC) |
| Scripts | Atajos (`shortcuts run`), AppleScript | PowerShell |
| Arrancar con el sistema | SMAppService | Clave Run del registro |
| USB (versión final) | IOKit/libusb, sin driver | WinUSB automático (MS OS 2.0) |

**macOS:**
- **No necesita permisos para lo básico**, porque las teclas las envía el móvil como teclado USB. Solo si el kernel no permitiera el modo teclado haría falta el permiso de Accesibilidad como respaldo, y un asistente lo explicaría con un botón que abre el panel exacto. Algunas integraciones (controlar Música, por ejemplo) hacen que macOS pida permiso de Automatización la primera vez; lo pregunta él solo.
- La primera vez que lo enchufas, macOS puede abrir el asistente de configuración del teclado: basta con cerrarlo.
- En los portátiles con Apple Silicon, la primera vez macOS pregunta si permites que se conecte el accesorio.
- La versión de Mac la compila GitHub Actions, porque desde Windows no se puede. Se firma siempre con el mismo certificado autofirmado (gratuito y guardado como secreto del repositorio) para que macOS recuerde los permisos entre versiones. Como no está notarizada, porque eso exige el programa de pago de Apple, la primera vez hay que autorizarla en Ajustes del Sistema → Privacidad y seguridad → "Abrir igualmente".

**Windows:**
- Como las teclas salen de un teclado USB real, llegan también a las apps abiertas como administrador y a los juegos con antitrampas, que suelen ignorar las pulsaciones simuladas por software.
- Sin firma de código, SmartScreen avisa al instalar. Para uso propio es aceptable.
- Es donde vas a desarrollar, así que la versión de Windows existe desde el MVP y se prueba a diario en tu PC.

## 8. Configuración para cualquier usuario

### 8.1 La primera vez (objetivo: menos de 2 minutos, sin leer nada)
1. Enchufar el móvil. Ya funciona como teclado y mando multimedia, con un perfil básico (reproducir/pausa, volumen, copiar/pegar…).
2. Para todo lo demás, instalar SDM Hub una sola vez: arrastrar a Aplicaciones en Mac, o instalador de un clic en Windows. En la fase 5, el instalador también aparece en la unidad USB del propio móvil.
3. SDM Hub detecta el móvil solo, carga la configuración que lleva y lo muestra en pantalla. No hay que emparejar nada.
4. "¿Para qué lo vas a usar?": Streaming, Productividad, Reuniones, Edición de vídeo, Música o Empezar de cero. El móvil se rellena al instante y, si tienes OBS, se conecta a él solo.
5. Listo. A partir de ahí, en ese ordenador siempre es enchufar y usar.

### 8.2 El editor
- **Réplica en vivo del móvil:** cada cambio aparece en el móvil al momento. No hay botón "Guardar": se guarda solo y se puede deshacer.
- **Rejilla en un clic:** un control visual (teclas más grandes ↔ más teclas) con vista previa en vivo, de 3×2 a 8×4, y distinta en cada perfil si quieres. Al cambiarla, las teclas se recolocan solas y las que no caben pasan a la página siguiente, sin perder nada. También se pueden crear teclas grandes que ocupen varias celdas, como un botón de "En directo".
- **OBS sin configurar nada:** SDM Hub intentará leer la configuración local de OBS para conectarse solo, sin copiar contraseñas. Si no puede, un asistente lo guía en dos pasos.
- **Biblioteca de acciones agrupadas por lo que quieres hacer**, con buscador: "Abrir una app", "Pulsar teclas", "Escribir un texto", "Música", "Volumen", "Abrir una web", "Carpeta", "OBS"…
- **Arrastras, sueltas y el botón ya funciona.** El icono y el nombre se rellenan solos: el icono real de la app, el de la web o las teclas dibujadas.
- **Arrastra cualquier app, archivo o enlace** desde el Finder, el Dock o el navegador al editor y se crea el botón.
- **Grabador de atajos:** pulsas las teclas en lugar de escribirlas.
- **Botón "Probar"** en cada acción, sin tocar el móvil.
- **Iconos:** buscador con miles de iconos libres y emojis, además de tus propias imágenes y GIF.
- **Perfiles automáticos:** "Cuando use [app], muestra [perfil]", eligiendo la app en una lista con iconos.
- **Protección ante toques accidentales:** las acciones delicadas (finalizar el directo, apagar, cerrar sesión) piden mantener pulsado.
- Español e inglés, con un vocabulario sin jerga: "Pulsar teclas" en lugar de "Hotkey".
- Exportar e importar perfiles como un archivo, con copias de seguridad automáticas.

### 8.3 Cómo comprobaremos que es fácil
Prueba con 3–5 personas no técnicas, sin ayuda:
- "Crea un botón que abra Spotify" en menos de 60 s.
- "Crea una carpeta con tres botones" en menos de 3 min.

## 9. Funciones y fase en la que llegan

| Función | Fase | Sin SDM Hub ³ |
|---|---|---|
| Teclas con icono, título y color; páginas que se cambian deslizando | 2 | ✅ |
| Rejilla configurable en un clic, de 3×2 a 8×4 | 2 | ✅ |
| Pulsar teclas y atajos, con grabador | 2 | ✅ |
| Escribir texto | 2 | ✅ |
| Multimedia y volumen del sistema | 2 | ✅ |
| Silenciar el micro del sistema | 2 | — |
| Abrir app, archivo, carpeta o web | 2 | — |
| OBS Studio básico: escenas, emitir, grabar y silenciar fuentes, con estado en vivo | 2 | Parcial |
| Brillo y reposo del panel | 2 | ✅ |
| Memoria: la configuración se guarda en el propio móvil (§3) | 2 | ✅ |
| Carpetas | 3 | ✅ |
| Perfiles con cambio automático según la app activa | 3 | — |
| Multiacciones (secuencias con pausas) | 3 | Parcial |
| Conmutadores (teclas de dos estados) | 3 | ✅ |
| Temporizador, cronómetro, reloj y contador | 3 | ✅ |
| Biblioteca de iconos, imágenes propias y GIF | 3 | ✅ |
| Acción distinta al mantener pulsado | 3 | ✅ |
| Teclas grandes que ocupan varias celdas | 3 | ✅ |
| Plantillas, copias de seguridad, exportar/importar | 3 | — |
| Atajos de Apple, AppleScript, PowerShell y comandos | 4 | — |
| OBS Studio avanzado: filtros, transiciones, repetición instantánea, modo estudio y estadísticas | 4 | — |
| Twitch: marcadores, clips, anuncios y mensajes al chat | 4 | — |
| Spotify y Apple Music, con la carátula en la tecla ¹ | 4 | — |
| Discord, Zoom, Teams y Meet: micro y cámara, con los atajos de cada app | 4 | ✅ |
| Domótica: Home Assistant y Philips Hue | 4 | — |
| Peticiones web (webhooks) | 4 | — |
| Soundboard | 4 | — |
| Sincronizar la configuración entre varios ordenadores con SDM Hub | 5 | — |
| Diales y faders táctiles, como en el Stream Deck + (rueda de edición, volúmenes) | 6 | Parcial |
| Widgets grandes: reloj, "ahora suena", CPU/RAM | 6 | Parcial |
| Mezclador de volumen por app (nativo en Windows; en macOS exige un controlador de audio) | 6 | — |
| Plugins de terceros compatibles con el SDK de Stream Deck (API OpenAction) ² | 6 | — |
| Editar desde el propio móvil | 6 | ✅ |
| Mando de infrarrojos (TV, aire acondicionado) | 6 | ✅ |

¹ Spotify se controla a través de su app de escritorio (AppleScript en Mac, controles multimedia en Windows), porque su API web exige Premium.
² Solo los plugins multiplataforma y de código abierto: muchos están hechos solo para Windows y otros son cerrados.
³ Funciona en un ordenador sin nada instalado, porque el móvil hace de teclado USB. "Parcial" significa que solo funciona la parte que se puede hacer con teclas: por ejemplo, OBS mediante sus atajos de teclado, pero sin ver en la tecla qué escena está activa. Para editar la configuración hace falta SDM Hub, o el propio móvil a partir de la fase 6.

## 10. Fases

Calendario rehecho con el reparto real: yo escribo el código y las guías, y tú ejecutas los pasos y las pruebas en tu PC con Windows 11. El detalle está al final de esta sección.

### Fase 0 · Preparación y prueba de latencia (días 1–7)
El desbloqueo de Xiaomi tiene un plazo de espera, pero no frena el desarrollo: el prototipo se hace sobre la MIUI actual con la depuración USB activada.
- [x] Modelo confirmado: M1908C3XG (Redmi Note 8T global, `willow`).
- [ ] Confirmar la RAM y la versión de MIUI en Ajustes → Sobre el teléfono, y actualizar a la última MIUI oficial. Las ROM suelen exigir el firmware más reciente; hay que comprobarlo en la guía de instalación.
- [ ] Copiar lo que quieras conservar: se borrará todo.
- [ ] Opciones de desarrollador → Estado de Mi Unlock → vincular la cuenta (puede pedir datos móviles con SIM). Después, esperar el plazo que indique la herramienta: suele ser de 7 días, a veces más.
- [ ] Instalar en tu PC las Android platform-tools y los drivers USB de adb/fastboot, con una guía paso a paso.
- [ ] Prototipo de latencia: app mínima en el móvil, `adb forward` y un receptor mínimo en tu PC. Medir el tiempo del toque al ordenador.
- [ ] Decidir si el repositorio es público (§16).
- [ ] Monorepo, licencia GPL‑3.0 y CI básica con GitHub Actions (APK, Mac y Windows).

**Hecho cuando:** el prototipo da una latencia p95 de 30 ms o menos y el desbloqueo está solicitado.

### Fase 1 · SDM OS base (días 8–10)
- [ ] Desbloquear el bootloader con la herramienta elegida (§16).
- [ ] Instalar el recovery y LineageOS sin GApps siguiendo la wiki oficial de `ginkgo`.
- [ ] `os/provision`: kiosko, limpieza de apps, radios, animaciones y pantalla de bloqueo.
- [ ] Magisk, limitador de carga y encendido al enchufarlo.
- [ ] Comprobar si el kernel trae la función de teclado USB (HID). Si no la trae, compilar el kernel de LineageOS con ella y flashearlo.
- [ ] Comparar la rama reciente con la 18.1 (latencia, RAM y arranque).

**Hecho cuando:** al enchufarlo arranca directamente en la app, no se puede salir de ella sin el modo mantenimiento, la batería se mantiene en su rango y el ordenador lo reconoce como teclado.

### Fase 2 · MVP (días 3–14)
Casi todo se puede construir y probar sobre MIUI mientras dura la espera del desbloqueo. Solo el modo teclado y el kiosko necesitan LineageOS.
- [ ] SDM Panel: rejilla, páginas, vibración, pantallas de estado y modo teclado USB (atajos, multimedia, volumen y texto sin SDM Hub).
- [ ] Protocolo SDM v1 sobre ADB.
- [ ] SDM Hub para Windows y Mac (la de Mac, compilada en GitHub Actions): detección del móvil, acciones básicas y OBS básico (fase 2 en §9), editor sencillo con vista en vivo y un perfil inicial de streaming.
- [ ] Memoria: la configuración se guarda en el móvil (§3).

**Hecho cuando:** alguien sin experiencia crea un botón en menos de 60 s, se cumple la latencia objetivo, puedes llevar un directo de prueba en OBS desde el móvil y, en un ordenador sin nada instalado, los atajos funcionan nada más enchufarlo.

### Fase 3 · Paridad con el Stream Deck (semana 3)
- [ ] Todo lo marcado como fase 3 en §9.
- [ ] Asistente de primera vez y de permisos.
- [ ] Primera prueba con usuarios no técnicos (§8.3).

**Hecho cuando:** la lista de la fase 3 está completa en Mac y en Windows y se supera la prueba con usuarios.

### Fase 4 · Integraciones, empezando por las de streaming (semanas 3–4)
- [ ] Integraciones de la fase 4 (§9): primero OBS avanzado, Twitch y el soundboard; después productividad, edición y el resto.
- [ ] Plantillas de Productividad y Edición, con perfiles automáticos para las apps de edición que uses.

**Hecho cuando:** un directo completo (escenas, micro, sonidos y marcadores de Twitch) se controla entero desde el móvil.

### Fase 5 · Modo electrodoméstico (semanas 4–6)
- [ ] Canal de datos USB propio, con ADB apagado durante el uso normal.
- [ ] (Opcional) Unidad USB con el instalador de SDM Hub dentro del propio móvil.
- [ ] Actualización silenciosa de la app del móvil desde SDM Hub.
- [ ] Instaladores de SDM Hub para Windows y Mac con actualizaciones automáticas.
- [ ] Sincronización entre ordenadores: las acciones se guardan de forma neutral ("Copiar", "Abrir OBS") y cada sistema las traduce (⌘C en Mac, Ctrl+C en Windows). Si cambias algo en los dos, gana lo más reciente y se guarda una copia de lo anterior.
- [ ] Pulido del rendimiento y del arranque, y animación de arranque propia.
- [ ] Peana y, opcionalmente, una rejilla física impresa en 3D que se coloca sobre la pantalla para notar con el dedo dónde está cada tecla.

**Hecho cuando:** el Mac y tu PC lo reconocen sin instalar nada aparte de SDM Hub, la configuración pasa de un ordenador a otro sin tocar nada y aguanta 7 días enchufado sin problemas de batería ni de temperatura.

### Fase 6 · Extras (sin fecha)
- [ ] Funciones de la fase 6 (§9), empezando por los plugins compatibles.
- [ ] (Opcional) ROM SDM OS compilada desde el código fuente.
- [ ] (I+D) Linux mínimo, si el soporte del kernel madura.

### Calendario y reparto del trabajo
Yo escribo todo el código, los scripts, la CI y las guías. Tú ejecutas en tu PC los comandos que te indique y haces lo físico y lo que exige tus cuentas: enchufar, pulsar botones, iniciar sesión en Xiaomi o Twitch, aceptar avisos y probar.

| Fase | Cuándo | Lo que hago yo | Lo que haces tú |
|---|---|---|---|
| 0 | Días 1–7 | Repo, CI y prototipo de latencia; empiezo el MVP | Vincular la cuenta de Xiaomi (10 min), instalar platform-tools y drivers (20 min), probar el prototipo (15 min) |
| 1 | Días 8–10 | Guía de flasheo, script de provisión y, si hace falta, el kernel con modo teclado | Desbloquear y flashear siguiendo la guía (≈ 1 h) y lanzar el script (5 min) |
| 2 · MVP | Hasta el día 14 | App del móvil, SDM Hub para Windows y Mac, OBS básico y memoria | 2–3 rondas de prueba de 15–30 min |
| 3 | Semana 3 | Paridad con el Stream Deck | Pruebas cortas; opcionalmente, que lo pruebe alguien no técnico |
| 4 | Semanas 3–4 | Integraciones de streaming y después el resto | Un directo de prueba, e iniciar sesión en Twitch cuando lo pida |
| 5 | Semanas 4–6 | Canal USB propio, actualizaciones y pulido | Dejarlo enchufado una semana y contarme cómo va |

**Total:** el MVP para tus directos en unas 2 semanas y la v1 completa en 5–6 semanas de calendario. El ritmo no lo marca la programación, sino tres cosas:
1. El plazo de Xiaomi: 7 días o más, y no se puede acortar.
2. Tus rondas de prueba con el móvil en la mano.
3. Los límites de uso de tu plan. Calculo unas 15–20 sesiones de trabajo como esta, repartidas en esas semanas.

**Cómo trabajaremos:** yo preparo el código, los scripts y guías paso a paso con cada comando listo para copiar. Tú los ejecutas en tu PC con Windows 11 y me pegas el resultado o una captura, y con eso preparo el paso siguiente. Cuanto antes me devuelvas cada resultado, más se acerca el calendario a lo previsto.

## 11. Riesgos

| Riesgo | Prob. | Impacto | Mitigación |
|---|---|---|---|
| Xiaomi retrasa o deniega el desbloqueo | Media | Alto | Solicitarlo ya y desarrollar mientras tanto sobre MIUI. Si fuera imposible, la misma app funciona en MIUI en modo kiosko: menos ligero, pero usable. |
| Brick al flashear | Baja | Alto | Seguir la wiki oficial al pie de la letra y no flashear firmware antiguo. La recuperación profunda de Xiaomi (EDL) exige una cuenta autorizada, así que no hay que improvisar. |
| Batería hinchada por estar siempre enchufada | Media | Alto | Limitador de carga (40–60 % o *bypass*) y revisar la tapa trasera cada pocos meses. Opción avanzada: sustituir la batería por un "eliminador de batería". |
| Fluidez insuficiente | Baja | Alto | Se mide en la fase 0, antes de invertir más. Motor de dibujo nativo y navegación local. |
| Avisos de macOS la primera vez (permitir el accesorio, asistente del teclado) | Alta | Bajo | Aparecen una sola vez, y SDM Hub avisa de qué esperar. |
| Drivers en Windows | Media | Medio | Descriptores MS OS 2.0 y pruebas en un Windows limpio. |
| El kernel no trae el modo teclado USB (HID) | Media | Medio | Compilar el kernel con esa opción. Si fallara, SDM Hub simularía las teclas (en Mac necesita el permiso de Accesibilidad) y se perdería el uso sin instalar nada. |
| Tildes o ñ mal escritas en un ordenador sin SDM Hub | Media | Bajo | Elegir en el móvil la distribución de teclado del ordenador (español por defecto). Con SDM Hub el texto se pega por el portapapeles y no pasa. |
| Alcance de "todas las funciones" | Alta | Medio | Lista priorizada (§9) y plugins compatibles en la fase 6. |
| Sin tacto físico, es fácil pulsar a ciegas la tecla equivocada | Media | Bajo | Vibración, resaltado, sonido de clic opcional y rejilla física (fase 5). |
| Desgaste del puerto USB‑C | Baja | Medio | Cable acodado de calidad y un soporte que no tense el cable. |
| Calor (pantalla encendida + carga) | Baja | Medio | Brillo moderado, atenuación automática y limitador de carga. |
| Los puertos USB‑A antiguos (500 mA) no alimentan bien | Media | Bajo | Usar un puerto USB‑C del ordenador o un hub alimentado. |
| Marca "Stream Deck" (de Elgato) | — | Ninguno | Es un proyecto personal. Si algún día se publicara como producto, bastaría con cambiar el nombre. |

## 12. Alternativas descartadas

| Alternativa | Por qué no |
|---|---|
| App oficial Stream Deck Mobile en el móvil | En Android solo conecta por Wi‑Fi (el modo USB es solo para iPhone y iPad), necesita Google Play y la versión completa es de suscripción. Incumple "solo por cable" y "ultraligero". |
| Hacer que el móvil se presente por USB como un Stream Deck de Elgato | Supone suplantar la identidad USB de Elgato, puede chocar con su licencia y cualquier actualización lo rompería. |
| Usar OpenDeck tal cual como programa del ordenador | Es libre (GPL‑3.0), multiplataforma y compatible con muchos plugins del SDK, pero no soporta el móvil, cambia las páginas desde el ordenador (no en el móvil) y su diseño no está pensado para guiar a alguien sin conocimientos. Reutilizaremos su código de plugins en la fase 6. Plan B: escribirle un driver para el móvil. |
| Touch Portal | El USB solo funciona con Windows + Android; en Mac conecta únicamente por Wi‑Fi. Es cerrado, la versión gratuita se limita a 2 páginas, los plugins exigen Pro y solo admite móviles con el sistema original y servicios de Google (no ROMs personalizadas ni root). |
| Macro Deck 2 | Libre (Apache 2.0), pero el programa del ordenador solo existe para Windows; la versión para Mac (Macro Deck 3) sigue "en desarrollo" sin fecha. El USB necesita la depuración USB activada, y la app nativa para Android es de pago tras 7 días de prueba. Sirve como solución provisional en Windows mientras construimos la nuestra. |
| Linux puro en el móvil (postmarketOS) | El soporte del kernel aún es básico (§4.4). Queda como pista de I+D. |
| Electron en el ordenador | Mucho más pesado que Tauri. |
| WebView o Flutter en el móvil | Añaden capas entre el toque y la pantalla. Con un Snapdragon 665, lo nativo es más predecible. |

## 13. Todo de código abierto

Todo lo que escribimos y todo lo que instalamos encima es software libre. La licencia propuesta para el proyecto es **GPL‑3.0**: mantiene el código libre y permite reutilizar el de OpenDeck (GPL‑3.0 o posterior) para los plugins en lugar de reescribirlo.

| Pieza | Proyecto | Licencia |
|---|---|---|
| Sistema del móvil | LineageOS | Apache 2.0 + GPL (kernel) |
| Root y módulos | Magisk | GPL‑3.0 |
| Limitador de carga | ACC o script propio | GPL‑3.0 |
| adb y fastboot | AOSP | Apache 2.0 |
| App del móvil | Kotlin + AndroidX | Apache 2.0 |
| App del ordenador | Tauri 2, Rust, React | MIT / Apache 2.0 |
| USB | nusb, libusb | MIT o Apache 2.0, LGPL‑2.1 |
| Protocolo | Protocol Buffers | BSD‑3 |
| Iconos y emojis | Lucide, Tabler Icons, Material Symbols, Noto Emoji | ISC, MIT, Apache 2.0, OFL |
| Tipografías | Inter, Noto Sans | OFL |
| Integraciones prioritarias | OBS Studio, Home Assistant | GPL‑2.0, Apache 2.0 |
| Plugins compatibles | API OpenAction (código de OpenDeck) | GPL‑3.0 |
| Compilar en tu PC, si hiciera falta | WSL2 + Ubuntu | MIT (WSL) + GPL |
| Peana y rejilla física | OpenSCAD o FreeCAD | GPL‑2.0, LGPL |

Lo que **no** puede ser libre, y por qué:
- **El firmware y los controladores de bajo nivel del móvil** (GPU, módem, Wi‑Fi, cámara…). Son binarios de Qualcomm y Xiaomi que necesita cualquier ROM. Es un límite del hardware: solo un Linux mainline (§4.4) reduciría esa parte.
- **El desbloqueo del bootloader.** Lo autoriza un servidor de Xiaomi y es un paso único. El cliente puede ser el oficial (cerrado, para Windows) o uno libre no oficial, como `miunlocktool` (Python, que también funciona en Windows). Este último maneja tu cuenta de Xiaomi, así que hay que revisar su código antes de usarlo. Ninguno se salta el plazo de espera.
- **macOS, Windows y sus componentes:** la WebView del sistema que usa Tauri y las Xcode Command Line Tools, necesarias para compilar en Mac.
- **El Android SDK:** su código viene de AOSP, pero los binarios que distribuye Google tienen licencia propia.
- **Los drivers USB de adb y fastboot en Windows** (de Google o de Xiaomi). Solo hacen falta para desarrollar: el producto final no necesita ninguno.
- **GitHub y su CI**, que son un servicio y no un programa que instales. Es la única forma gratuita de compilar la versión de Mac sin hacerlo en el propio Mac, y con el repositorio público no cuesta nada.
- **Las apps cerradas que quieras controlar** (Spotify, Discord, Zoom…). La integración es código nuestro y libre, pero la app de destino no lo es. Por eso las integraciones con software libre van primero.
- **Los plugins de terceros:** solo instalaremos los de código abierto.

## 14. Estructura del repositorio

```
StreamDeckMovil/
├── docs/       Plan, arquitectura, especificación del protocolo, decisiones
├── os/         SDM OS: script de provisión, módulo Magisk, recursos de arranque
├── panel/      SDM Panel: app Android (Kotlin)
├── hub/        SDM Hub: app de escritorio (Tauri 2: Rust + React/TypeScript)
├── protocol/   Esquemas Protobuf del protocolo SDM y vectores de prueba
├── plugins/    Integraciones oficiales (OBS, música, domótica…)
└── tools/      Medición de latencia y utilidades de depuración
```

## 15. Indicadores de éxito
- Del toque a la acción en el ordenador: p95 ≤ 30 ms.
- Cambio de página: 1 fotograma como máximo.
- De enchufar a listo: menos de 1 s desde el reposo y menos de 40 s desde apagado.
- Usuario nuevo: menos de 2 minutos desde el instalador hasta el primer botón funcionando.
- Ningún driver que instalar en macOS ni en Windows 11 (versión final).
- Plug and play: en un ordenador sin nada instalado, los atajos y la multimedia funcionan a los pocos segundos de enchufarlo; con SDM Hub instalado, todo funciona sin tocar nada.
- SDM Hub en reposo y con el editor cerrado: menos de 100 MB de RAM y CPU prácticamente a 0 %.

## 16. Decisiones

Tomadas (23‑11‑2026):
- ✅ **Proyecto personal y 100 % de código abierto.** Licencia propuesta: GPL‑3.0 (§13).
- ✅ **Uso: sobre todo streaming**, y también productividad y edición. OBS entra en el MVP. Twitch, el soundboard y las plantillas de Productividad y Edición llegan en la fase 4.
- ✅ **Ordenadores:** desarrollas desde Windows 11 y lo usarás sobre todo en el Mac con M4 Pro, nunca en los dos a la vez. SDM Hub existe para los dos desde el MVP (la versión de Mac la compila GitHub Actions) y la configuración viaja en el móvil.
- ✅ **Memoria:** la configuración se guarda en el propio móvil y sobrevive a apagados y desenchufes (§3).
- ✅ **Reparto:** yo escribo el código y las guías; tú ejecutas los pasos en tu PC con Windows 11 y me cuentas el resultado (§10).
- ✅ **Rejilla configurable en un clic desde el editor** (§8.2). Por defecto, 6×3.
- ✅ **Plug and play:** el móvil se presenta como un teclado USB estándar, así que lo básico funciona sin instalar nada. SDM Hub, instalado una vez por ordenador, añade el resto, y al enchufarlo no hay que hacer nada (§3).

Pendiente (tuya):
1. **Herramienta de desbloqueo.** Como trabajas en Windows, ahora propongo la oficial de Xiaomi: es la más segura y se usa una sola vez. Si prefieres que todo sea libre, el cliente libre también funciona en Windows; antes de usarlo revisaríamos su código, porque maneja tu cuenta de Xiaomi. Hay que decidirlo antes de la fase 1.
2. **¿Repositorio público?** Encaja con el código abierto y hace gratis la CI, incluida la compilación para Mac. Si es privado, los minutos gratuitos de macOS se acaban pronto, porque cuentan diez veces.

## 17. Componentes necesarios

### Hardware
| Componente | Para qué | Coste aprox. |
|---|---|---|
| Redmi Note 8T (M1908C3XG) ✅ | El panel | — |
| Mac con M4 Pro (2024) ✅ | Donde lo usarás | — |
| PC con Windows 11 ✅ | Desarrollar, desbloquear y flashear | — |
| Cable USB‑C a USB‑C **con datos**, mejor acodado (~1 m) | Conectarlo al Mac | 10–15 € |
| Cable USB‑A a USB‑C **con datos** | Conectarlo al PC si no tiene USB‑C | 5–10 € |
| Soporte o peana | Tenerlo inclinado en la mesa | 0–15 € (impreso en 3D o comprado) |
| Tarjeta SIM con datos (temporal) | Puede hacer falta para vincular la cuenta de Xiaomi | — |
| Protector de pantalla mate (opcional) | Menos reflejos y huellas | 5–10 € |
| Rejilla física impresa en 3D (opcional, fase 5) | Notar las teclas con el dedo | 0–5 € |

En total, unos 15–40 € extra. Ojo con los cables: muchos baratos son "solo carga" y no sirven.

### Software en el móvil
| Componente | De dónde sale |
|---|---|
| LineageOS sin GApps (build oficial para `ginkgo`) | Descarga oficial |
| Recovery de LineageOS | Descarga oficial |
| Magisk | Repositorio oficial del proyecto |
| Kernel con modo teclado USB (solo si hace falta) | Lo compilo yo |
| SDM Panel | Lo programo yo |

### Software en tu PC con Windows 11
| Componente | Para qué | Cuándo |
|---|---|---|
| Android platform-tools (adb y fastboot) | Hablar con el móvil y flashearlo | Fase 0 |
| Drivers USB de adb y fastboot | Que Windows reconozca el móvil durante el desarrollo | Fase 0 |
| PowerShell (viene con Windows) | Ejecutar los comandos y scripts que te pase | Fase 0 |
| Mi Unlock Tool (o el cliente libre) | Desbloquear el bootloader, una sola vez | Fase 1 |
| OBS Studio | Probar las funciones de streaming | Fase 2 |
| SDM Hub para Windows | El programa del proyecto | Fase 2 |
| Git, Rust, Node.js, JDK y Android SDK | Compilar tú mismo. No hacen falta: compilo yo y GitHub Actions | — |

### Software en el Mac
| Componente | Para qué |
|---|---|
| SDM Hub para Mac (compilado en GitHub Actions) | El programa del proyecto |
| OBS Studio | Tus directos |

### Lo que construyo yo (todo GPL‑3.0)
| Pieza | Tecnología |
|---|---|
| SDM Panel (app del móvil) | Kotlin, motor de dibujo propio y modo teclado USB |
| SDM Hub (app del ordenador) | Tauri 2: Rust + React/TypeScript |
| Protocolo SDM | Protocol Buffers |
| SDM OS | Scripts de provisión, módulo Magisk y kernel con HID si hace falta |
| CI | GitHub Actions: APK, Windows y Mac |

### Cuentas
- Xiaomi, para el desbloqueo.
- GitHub, que ya tienes, para el repositorio y la CI.
- Twitch, solo para la integración de la fase 4.

## 18. Próximos pasos
1. **Hoy:** solicitar el desbloqueo del bootloader, para que empiece a contar el plazo de espera.
2. **Mientras esperas:** fase 0, con el prototipo de latencia y la estructura del repo.
3. Responder a las decisiones pendientes del §16.
4. Conseguir los cables con datos (§17).

## Referencias
- LineageOS, `ginkgo` (Redmi Note 8 / 8T, dos variantes): https://wiki.lineageos.org/devices/ginkgo/variant1 · https://wiki.lineageos.org/devices/ginkgo/variant2
- postmarketOS, Redmi Note 8 (`xiaomi-ginkgo`): https://wiki.postmarketos.org/wiki/Xiaomi_Redmi_Note_8_(xiaomi-ginkgo)
- Árbol de dispositivo mainline del Redmi Note 8 (2025): https://patchew.org/linux/20250308013019.10321-1-semfault@disroot.org
- Xiaomi, preguntas frecuentes sobre el bloqueo del bootloader: https://www.mi.com/global/support/faq/details/KA-07238/
- Cliente libre no oficial de desbloqueo para Mac y Linux: https://github.com/offici5l/miunlocktool
- Stream Deck Mobile por USB (solo iPhone/iPad): https://www.scoringnotes.com/news/stream-deck-mobile-now-connects-via-usb/
- Emparejar Stream Deck Mobile (Android, por red): https://help.elgato.com/hc/en-us/articles/360040314512-Elgato-Stream-Deck-Mobile-Pairing-Stream-Deck-Mobile
- OpenDeck: https://github.com/nekename/OpenDeck
- Elgato, estrategia "Stream Deck Everywhere" (2025): https://www.corsair.com/newsroom/press-release/elgato-unveils-stream-deck-everywhere-strategy-at-computex
