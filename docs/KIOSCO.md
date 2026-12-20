# Modo kiosco

Con el modo kiosco, el móvil es un aparato dedicado: al encender arranca directamente en SDM,
sin barra de estado, sin bloqueo de pantalla y sin forma de salir por accidente. La pantalla
se queda encendida mientras esté enchufado y las actualizaciones de la app se instalan sin preguntar.

## Activarlo (una vez)

Requisitos: SDM instalado y **ninguna cuenta** añadida en el móvil (Ajustes → Cuentas).

```bash
adb shell dpm set-device-owner org.sdm.panel/.AdminReceiver
adb shell am start -n org.sdm.panel/.MainActivity
```

## Salir un momento o quitarlo

Mantén pulsado **⚙︎ Editar** 10 segundos:

- **Abrir Ajustes de Android**: sale del kiosco para usar Android (wifi, ajustes…).
- **Volver al modo kiosco**: vuelve a bloquear.
- **Quitar el modo kiosco del todo**: deja el móvil normal.

Si el kiosco está quitado, los mismos 10 segundos ofrecen **Activar** (con root/Magisk, sin ordenador).
Android solo lo permite si no hay ninguna cuenta añadida en el móvil.
