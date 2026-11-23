# StreamDeckMovil: plan del proyecto

Convertir un **Redmi Note 8T** en un Stream Deck dedicado. Se conecta por cable USB‑C a un **Mac con M4 Pro (2024)** y también a **Windows 11**, arranca directamente en una única app muy fluida y se configura desde el ordenador sin conocimientos técnicos.

> Estado: **planificación** · Última actualización: 23‑11‑2026

---

## 1. Veredicto: ¿es viable?

**Sí.** El hardware sobra para esta tarea y el móvil tiene soporte oficial de LineageOS, así que la base es sólida. Hay que tener claros estos matices desde el principio:

| Requisito | Veredicto | Matiz |
|---|---|---|
| Borrar todo y poner un SO ultraligero | ✅ | Android mínimo: LineageOS sin Google, sin radios y en modo kiosko. Un Linux "puro" hoy **no** es viable en este móvil, porque el soporte del kernel oficial solo cubre lo básico (§4.4). |
| App ultrafluida | ✅ | La fluidez viene de tener una sola app nativa y de que las páginas se resuelvan en el propio móvil. La pantalla es de 60 Hz, que es su límite físico. |
| Solo funciona por cable | ✅ | Wi‑Fi, Bluetooth, NFC y radio desactivados; el único canal es el USB. Desenchufado, muestra "Conecta al ordenador" y entra en reposo. |
| macOS + Windows 11 | ✅ | Una app de escritorio multiplataforma. En la versión final no hay que instalar drivers en ninguno de los dos. |
| "Todas las funciones del Stream Deck" | ⚠️ Casi | Las funciones del programa (perfiles, carpetas, multiacciones, atajos, OBS, multimedia…) sí. Del catálogo de plugins de Elgato, solo una parte, mediante una capa compatible con su SDK en una fase avanzada. |
| Configuración "para cualquiera" | ✅ | Es el centro del proyecto: editor de arrastrar y soltar con vista en vivo, plantillas y sin jerga. |

Riesgos principales (detalle en §11): el plazo de espera para desbloquear el bootloader de Xiaomi, la batería siempre enchufada (hay que limitar la carga), un permiso de macOS que se concede una vez y el tamaño del alcance.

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

En horizontal, una rejilla de **5×3** da teclas de unos 2 cm y una de **8×4**, de unos 1,5 cm (como un Stream Deck XL).

**Material necesario:**
- Cable USB‑C a USB‑C **con datos** (mejor acodado).
- Cable USB‑A a USB‑C para PCs sin USB‑C.
- Un soporte o peana, que se puede imprimir en 3D.
- Acceso a un PC con Windows para el desbloqueo: la herramienta oficial de Xiaomi solo existe para Windows.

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
            │  USB‑C · protocolo SDM (solo por cable)
            ▼
ORDENADOR · macOS / Windows 11
  SDM Hub (barra de menús / bandeja del sistema)
  ├─ Motor de acciones + plugins
  ├─ Configurador: arrastrar y soltar, con vista en vivo
  └─ Integraciones: OBS, música, reuniones, domótica…
```

Principios:
1. **El móvil solo dibuja y escucha.** Dibuja, detecta toques y vibra. No ejecuta ninguna acción.
2. **El ordenador guarda la configuración.** Los perfiles viven en el ordenador y se copian al móvil al conectarlo. Los iconos se guardan en caché por hash, así que solo se transfiere lo nuevo.
3. **Respuesta local inmediata.** El resaltado, la vibración y el cambio de página ocurren en el móvil en el mismo fotograma, sin esperar al ordenador.
4. **Sin nube, sin cuentas y sin red.** Todo funciona sin conexión a internet.

## 4. SDM OS (sistema del móvil)

### 4.1 Base: LineageOS oficial, sin Google
- Tiene soporte oficial para `ginkgo`/`willow`, con ramas recientes (la wiki llega a la 23.0, Android 16) y buenos controladores de pantalla, táctil, GPU y USB.
- Sin GApps: menos procesos, menos RAM y nada en segundo plano.
- Al principio no compilamos la ROM. Compilar LineageOS exige un Linux x86‑64, y el Mac con Apple Silicon no sirve para eso. Queda como opción para la fase 6.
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
| Transporte USB propio (fase 5) | Función USB del kernel (FunctionFS) configurada al arrancar | Sí |
| Modo mantenimiento oculto (gesto + PIN para abrir Ajustes y ADB) | Dentro de SDM Panel | No |
| Animación de arranque propia (opcional) | Módulo Magisk | Sí |

Todo lo que no requiere root lo aplicará un único script, `os/provision.sh`, lanzado desde el Mac por ADB. Así un móvil recién flasheado se convierte en SDM OS con un solo comando y el proceso se puede repetir siempre igual.

### 4.3 Comportamiento de electrodoméstico
- **Enchufado a un ordenador con SDM Hub:** se enciende la pantalla y conecta en menos de 1 s si estaba en reposo.
- **Enchufado a un ordenador sin SDM Hub:** muestra "Instala SDM Hub en tu ordenador" con una dirección corta.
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
- **Rejillas configurables** de 3×2 a 8×4 (o a medida), respetando la muesca de la cámara.
- **Caché de iconos** por hash. Las teclas "vivas" (carátula del disco, temporizador, estado de OBS) se actualizan con cambios pequeños.
- **Actualizaciones silenciosas:** SDM Hub instala las versiones nuevas de la app, algo que Android permite al propietario del dispositivo.

## 6. Protocolo SDM (USB)

### 6.1 Transporte
- **MVP (fases 2–4): ADB** con `adb forward`, con `adb` incluido dentro de SDM Hub. Es lo más rápido de construir y funciona en Mac y en Windows. Inconvenientes: es un canal de depuración y en Windows puede pedir un driver.
- **Versión final (fase 5): interfaz USB propia** (FunctionFS) con descriptores *Microsoft OS 2.0*. Windows carga WinUSB por sí solo y macOS accede sin drivers. No necesita ADB, red ni permisos. Plan B: *Android Open Accessory*, que no requiere root pero en Windows obliga a instalar un driver una vez.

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
| Simular teclas | CGEvent (requiere permiso de Accesibilidad) | SendInput |
| Abrir apps, archivos y webs | NSWorkspace | ShellExecute |
| Detectar la app activa (perfiles automáticos) | NSWorkspace | SetWinEventHook |
| Volumen y micrófono | CoreAudio | Core Audio |
| Multimedia | Teclas multimedia del sistema, AppleScript | Teclas multimedia, controles multimedia del sistema (SMTC) |
| Scripts | Atajos (`shortcuts run`), AppleScript | PowerShell |
| Arrancar con el sistema | SMAppService | Clave Run del registro |
| USB (versión final) | IOKit/libusb, sin driver | WinUSB automático (MS OS 2.0) |

**macOS:**
- Pide **un** permiso, el de Accesibilidad, para simular teclas. El software de Elgato pide el mismo. Un asistente lo explica con una animación y un botón que abre el panel exacto.
- En los portátiles con Apple Silicon, la primera vez macOS pregunta si permites que se conecte el accesorio.
- Durante el desarrollo hay que firmar siempre con el mismo certificado; si no, macOS olvida el permiso de Accesibilidad en cada compilación. Para distribuirlo a otras personas hace falta firma y notarización (Apple Developer, 99 €/año).

**Windows:**
- SendInput no llega a las apps abiertas como administrador, salvo que SDM Hub también lo esté. Algunos juegos con antitrampas ignoran las pulsaciones simuladas.
- Sin firma de código, SmartScreen avisa al instalar. Para uso propio es aceptable.
- Se puede probar desde el propio Mac con Windows 11 ARM en Parallels o UTM, pasando el USB del móvil a la máquina virtual, y después en un PC x64 real.

## 8. Configuración para cualquier usuario

### 8.1 La primera vez (objetivo: menos de 2 minutos, sin leer nada)
1. Instalar SDM Hub: arrastrar a Aplicaciones en Mac, o instalador de un clic en Windows.
2. Enchufar el móvil. SDM Hub lo detecta solo y lo muestra en pantalla.
3. Asistente de permisos: una pantalla y un botón.
4. "¿Para qué lo vas a usar?": Streaming, Productividad, Reuniones, Edición de vídeo, Música o Empezar de cero. El móvil se rellena al instante.
5. Listo: al pulsar una tecla, ya funciona.

### 8.2 El editor
- **Réplica en vivo del móvil:** cada cambio aparece en el móvil al momento. No hay botón "Guardar": se guarda solo y se puede deshacer.
- **Biblioteca de acciones agrupadas por lo que quieres hacer**, con buscador: "Abrir una app", "Pulsar teclas", "Escribir un texto", "Música", "Volumen", "Abrir una web", "Carpeta", "OBS"…
- **Arrastras, sueltas y el botón ya funciona.** El icono y el nombre se rellenan solos: el icono real de la app, el de la web o las teclas dibujadas.
- **Arrastra cualquier app, archivo o enlace** desde el Finder, el Dock o el navegador al editor y se crea el botón.
- **Grabador de atajos:** pulsas las teclas en lugar de escribirlas.
- **Botón "Probar"** en cada acción, sin tocar el móvil.
- **Iconos:** buscador con miles de iconos libres y emojis, además de tus propias imágenes y GIF.
- **Perfiles automáticos:** "Cuando use [app], muestra [perfil]", eligiendo la app en una lista con iconos.
- **Protección ante toques accidentales:** las acciones delicadas (apagar, cerrar sesión) piden mantener pulsado.
- Español e inglés, con un vocabulario sin jerga: "Pulsar teclas" en lugar de "Hotkey".
- Exportar e importar perfiles como un archivo, con copias de seguridad automáticas.

### 8.3 Cómo comprobaremos que es fácil
Prueba con 3–5 personas no técnicas, sin ayuda:
- "Crea un botón que abra Spotify" en menos de 60 s.
- "Crea una carpeta con tres botones" en menos de 3 min.

## 9. Funciones y fase en la que llegan

| Función | Fase |
|---|---|
| Teclas con icono, título y color; páginas que se cambian deslizando | 2 |
| Pulsar teclas y atajos, con grabador | 2 |
| Abrir app, archivo, carpeta o web | 2 |
| Escribir texto | 2 |
| Multimedia, volumen del sistema y silenciar el micro | 2 |
| Brillo y reposo del panel | 2 |
| Carpetas | 3 |
| Perfiles con cambio automático según la app activa | 3 |
| Multiacciones (secuencias con pausas) | 3 |
| Conmutadores (teclas de dos estados) | 3 |
| Temporizador, cronómetro, reloj y contador | 3 |
| Biblioteca de iconos, imágenes propias y GIF | 3 |
| Acción distinta al mantener pulsado | 3 |
| Plantillas, copias de seguridad, exportar/importar | 3 |
| Atajos de Apple, AppleScript, PowerShell y comandos | 4 |
| OBS Studio: escenas, grabar, emitir, fuentes y estado en vivo | 4 |
| Spotify y Apple Music, con la carátula en la tecla ¹ | 4 |
| Discord, Zoom, Teams y Meet: micro y cámara, con los atajos de cada app | 4 |
| Domótica: Home Assistant y Philips Hue | 4 |
| Peticiones web (webhooks) | 4 |
| Soundboard | 4 |
| Twitch: marcadores, anuncios y chat | 6 |
| Diales y faders táctiles, como en el Stream Deck + | 6 |
| Widgets grandes: reloj, "ahora suena", CPU/RAM | 6 |
| Mezclador de volumen por app (nativo en Windows; en macOS exige un controlador de audio) | 6 |
| Plugins de terceros compatibles con el SDK de Stream Deck (API OpenAction) ² | 6 |
| Editar desde el propio móvil | 6 |
| Mando de infrarrojos (TV, aire acondicionado) | 6 |

¹ Spotify se controla a través de su app de escritorio (AppleScript en Mac, controles multimedia en Windows), porque su API web exige Premium.
² Solo funcionarán los plugins multiplataforma: muchos están hechos solo para Windows.

## 10. Fases

Estimaciones orientativas para una persona a tiempo parcial que trabaja con Claude Code.

### Fase 0 · Preparación y prueba de latencia (semanas 1–2)
El desbloqueo de Xiaomi tiene un plazo de espera, pero no frena el desarrollo: el prototipo se hace sobre la MIUI actual con la depuración USB activada.
- [x] Modelo confirmado: M1908C3XG (Redmi Note 8T global, `willow`).
- [ ] Confirmar la RAM y la versión de MIUI en Ajustes → Sobre el teléfono, y actualizar a la última MIUI oficial. Las ROM suelen exigir el firmware más reciente; hay que comprobarlo en la guía de instalación.
- [ ] Copiar lo que quieras conservar: se borrará todo.
- [ ] Opciones de desarrollador → Estado de Mi Unlock → vincular la cuenta (puede pedir datos móviles con SIM). Después, esperar el plazo que indique la herramienta: suele ser de 7 días, a veces más.
- [ ] Instalar Android platform-tools en el Mac.
- [ ] Prototipo de latencia: app mínima en el móvil, `adb forward` y un receptor mínimo en el Mac. Medir el tiempo del toque al Mac.
- [ ] Monorepo, licencia y CI básica con GitHub Actions (APK, Mac y Windows).

**Hecho cuando:** el prototipo da una latencia p95 de 30 ms o menos y el desbloqueo está solicitado.

### Fase 1 · SDM OS base (≈ 1 semana)
- [ ] Desbloquear con Mi Unlock Tool en el PC con Windows.
- [ ] Instalar el recovery y LineageOS sin GApps siguiendo la wiki oficial de `ginkgo`.
- [ ] `os/provision.sh`: kiosko, limpieza de apps, radios, animaciones y pantalla de bloqueo.
- [ ] Magisk, limitador de carga y encendido al enchufarlo.
- [ ] Comparar la rama reciente con la 18.1 (latencia, RAM y arranque).

**Hecho cuando:** al enchufarlo arranca directamente en la app, no se puede salir de ella sin el modo mantenimiento y la batería se mantiene en su rango.

### Fase 2 · MVP (2–3 semanas)
- [ ] SDM Panel: rejilla, páginas, vibración y pantallas de estado.
- [ ] Protocolo SDM v1 sobre ADB.
- [ ] SDM Hub para Mac: detección del móvil, acciones básicas (fase 2 en §9), editor sencillo con vista en vivo y un perfil inicial.

**Hecho cuando:** alguien sin experiencia crea un botón en menos de 60 s, funciona y se cumple la latencia objetivo.

### Fase 3 · Paridad con el Stream Deck (3–4 semanas)
- [ ] Todo lo marcado como fase 3 en §9.
- [ ] Asistente de primera vez y de permisos.
- [ ] Primera prueba con usuarios no técnicos (§8.3).

**Hecho cuando:** la lista de la fase 3 está completa en Mac y se supera la prueba con usuarios.

### Fase 4 · Integraciones y Windows (3–4 semanas)
- [ ] Integraciones de la fase 4 (§9).
- [ ] SDM Hub para Windows 11 (x64 y ARM64), con instaladores y actualizaciones automáticas.

**Hecho cuando:** la experiencia es la misma en el Mac y en un Windows 11 recién instalado.

### Fase 5 · Modo electrodoméstico (2–3 semanas)
- [ ] Transporte USB propio, con ADB apagado durante el uso normal.
- [ ] Actualización silenciosa de la app del móvil desde SDM Hub.
- [ ] Pulido del rendimiento y del arranque, y animación de arranque propia.
- [ ] Peana y, opcionalmente, una rejilla física impresa en 3D que se coloca sobre la pantalla para notar con el dedo dónde está cada tecla.

**Hecho cuando:** el Mac y Windows lo reconocen sin instalar nada aparte de SDM Hub, y aguanta 7 días enchufado sin problemas de batería ni de temperatura.

### Fase 6 · Extras (sin fecha)
- [ ] Funciones de la fase 6 (§9), empezando por los plugins compatibles.
- [ ] (Opcional) ROM SDM OS compilada desde el código fuente.
- [ ] (I+D) Linux mínimo, si el soporte del kernel madura.

**Calendario orientativo:** un MVP usable en 4–6 semanas y la v1 completa (fases 0–5) en 3–4 meses, a tiempo parcial.

## 11. Riesgos

| Riesgo | Prob. | Impacto | Mitigación |
|---|---|---|---|
| Xiaomi retrasa o deniega el desbloqueo | Media | Alto | Solicitarlo ya y desarrollar mientras tanto sobre MIUI. Si fuera imposible, la misma app funciona en MIUI en modo kiosko: menos ligero, pero usable. |
| Brick al flashear | Baja | Alto | Seguir la wiki oficial al pie de la letra y no flashear firmware antiguo. La recuperación profunda de Xiaomi (EDL) exige una cuenta autorizada, así que no hay que improvisar. |
| Batería hinchada por estar siempre enchufada | Media | Alto | Limitador de carga (40–60 % o *bypass*) y revisar la tapa trasera cada pocos meses. Opción avanzada: sustituir la batería por un "eliminador de batería". |
| Fluidez insuficiente | Baja | Alto | Se mide en la fase 0, antes de invertir más. Motor de dibujo nativo y navegación local. |
| Los permisos de macOS confunden al usuario | Media | Medio | Asistente guiado y firma estable. |
| Drivers en Windows | Media | Medio | Descriptores MS OS 2.0 y pruebas en un Windows limpio. |
| Alcance de "todas las funciones" | Alta | Medio | Lista priorizada (§9) y plugins compatibles en la fase 6. |
| Sin tacto físico, es fácil pulsar a ciegas la tecla equivocada | Media | Bajo | Vibración, resaltado, sonido de clic opcional y rejilla física (fase 5). |
| Desgaste del puerto USB‑C | Baja | Medio | Cable acodado de calidad y un soporte que no tense el cable. |
| Calor (pantalla encendida + carga) | Baja | Medio | Brillo moderado, atenuación automática y limitador de carga. |
| Los puertos USB‑A antiguos (500 mA) no alimentan bien | Media | Bajo | Usar un puerto USB‑C del ordenador o un hub alimentado. |
| Marca "Stream Deck" (de Elgato) | — | Bajo | Sin problema para uso personal; si se distribuye, cambiar el nombre comercial. |

## 12. Alternativas descartadas

| Alternativa | Por qué no |
|---|---|
| App oficial Stream Deck Mobile en el móvil | En Android solo conecta por Wi‑Fi (el modo USB es solo para iPhone y iPad), necesita Google Play y la versión completa es de suscripción. Incumple "solo por cable" y "ultraligero". |
| Hacer que el móvil se presente por USB como un Stream Deck de Elgato | Supone suplantar la identidad USB de Elgato, puede chocar con su licencia y cualquier actualización lo rompería. |
| Usar OpenDeck tal cual como programa del ordenador | Es abierto, multiplataforma y compatible con muchos plugins del SDK, pero no soporta el móvil y su diseño no está pensado para guiar a alguien sin conocimientos. Lo usaremos como referencia. Plan B: escribirle un driver para el móvil. |
| Linux puro en el móvil (postmarketOS) | El soporte del kernel aún es básico (§4.4). Queda como pista de I+D. |
| Electron en el ordenador | Mucho más pesado que Tauri. |
| WebView o Flutter en el móvil | Añaden capas entre el toque y la pantalla. Con un Snapdragon 665, lo nativo es más predecible. |

## 13. Estructura del repositorio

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

## 14. Indicadores de éxito
- Del toque a la acción en el ordenador: p95 ≤ 30 ms.
- Cambio de página: 1 fotograma como máximo.
- De enchufar a listo: menos de 1 s desde el reposo y menos de 40 s desde apagado.
- Usuario nuevo: menos de 2 minutos desde el instalador hasta el primer botón funcionando.
- Ningún driver que instalar en macOS ni en Windows 11 (versión final).
- SDM Hub en reposo y con el editor cerrado: menos de 100 MB de RAM y CPU prácticamente a 0 %.

## 15. Decisiones pendientes (tuyas)
1. **Uso principal** (streaming, productividad, reuniones, edición o música): decide el orden de las integraciones.
2. **¿Solo para ti, o algún día para más gente?** Afecta al nombre (por la marca de Elgato), a la firma de las apps y a la licencia del código.
3. **¿Tienes a mano un PC con Windows** para el desbloqueo? Si no, existen herramientas no oficiales para Mac, con más riesgo.
4. **Rejilla por defecto:** 5×3 (teclas grandes) u 8×4 (más teclas).

## 16. Próximos pasos
1. **Hoy:** solicitar el desbloqueo del bootloader, para que empiece a contar el plazo de espera.
2. **Mientras esperas:** fase 0, con el prototipo de latencia y la estructura del repo.
3. Responder a las decisiones del §15.

## Referencias
- LineageOS, `ginkgo` (Redmi Note 8 / 8T, dos variantes): https://wiki.lineageos.org/devices/ginkgo/variant1 · https://wiki.lineageos.org/devices/ginkgo/variant2
- postmarketOS, Redmi Note 8 (`xiaomi-ginkgo`): https://wiki.postmarketos.org/wiki/Xiaomi_Redmi_Note_8_(xiaomi-ginkgo)
- Árbol de dispositivo mainline del Redmi Note 8 (2025): https://patchew.org/linux/20250308013019.10321-1-semfault@disroot.org
- Xiaomi, preguntas frecuentes sobre el bloqueo del bootloader: https://www.mi.com/global/support/faq/details/KA-07238/
- Stream Deck Mobile por USB (solo iPhone/iPad): https://www.scoringnotes.com/news/stream-deck-mobile-now-connects-via-usb/
- Emparejar Stream Deck Mobile (Android, por red): https://help.elgato.com/hc/en-us/articles/360040314512-Elgato-Stream-Deck-Mobile-Pairing-Stream-Deck-Mobile
- OpenDeck: https://github.com/nekename/OpenDeck
- Elgato, estrategia "Stream Deck Everywhere" (2025): https://www.corsair.com/newsroom/press-release/elgato-unveils-stream-deck-everywhere-strategy-at-computex
