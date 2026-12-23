package org.sdm.panel

import android.app.Activity
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.provider.Settings

/** Necesario para ser «propietario del dispositivo» (se activa una vez por adb, ver docs/KIOSCO.md). */
class AdminReceiver : DeviceAdminReceiver()

/**
 * Modo kiosco: SDM es la pantalla de inicio, arranca sola al encender, sin barra de estado,
 * sin bloqueo de pantalla y sin forma de salir por accidente. Solo funciona si la app es
 * propietaria del dispositivo; si no, la app se comporta como siempre.
 */
object Kiosk {
    /** Para salir un rato a Ajustes; se reactiva al reiniciar la app o desde el mismo menú. */
    @Volatile var paused = false

    private fun dpm(ctx: Context) = ctx.getSystemService(DevicePolicyManager::class.java)
    private fun admin(ctx: Context) = ComponentName(ctx, AdminReceiver::class.java)

    fun isOwner(ctx: Context) = dpm(ctx).isDeviceOwnerApp(ctx.packageName)

    /** Llamar en onCreate: configura el dispositivo (idempotente). */
    fun setup(a: Activity) {
        if (!isOwner(a)) return
        val dpm = dpm(a)
        val admin = admin(a)
        // Cada cosa por separado: si algo no se puede aplicar en esta versión de Android, el resto sigue funcionando.
        fun set(what: String, f: () -> Unit) { try { f() } catch (e: Exception) { Diag.log("Kiosco, $what: ${e.message}") } }
        // Paquetes que pueden mostrarse dentro del kiosco: SDM y el selector de archivos del editor.
        set("apps permitidas") { dpm.setLockTaskPackages(admin, arrayOf(a.packageName, "com.android.documentsui")) }
        if (Build.VERSION.SDK_INT >= 28) set("botones") { dpm.setLockTaskFeatures(admin, DevicePolicyManager.LOCK_TASK_FEATURE_NONE) }
        // SDM como pantalla de inicio: al encender o al pulsar «inicio» siempre vuelve aquí.
        set("pantalla de inicio") {
            val home = IntentFilter(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                addCategory(Intent.CATEGORY_DEFAULT)
            }
            dpm.addPersistentPreferredActivity(admin, home, ComponentName(a, MainActivity::class.java))
        }
        set("bloqueo") { dpm.setKeyguardDisabled(admin, true) }
        // Cámara concedida sin preguntar (para leer el QR de OBS): en el kiosco no se ve el diálogo de permisos.
        set("cámara") {
            dpm.setPermissionGrantState(admin, a.packageName, android.Manifest.permission.CAMERA,
                DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED)
        }
        set("barra de estado") { dpm.setStatusBarDisabled(admin, true) }
        // Pantalla encendida mientras esté enchufado (cable del ordenador o cargador).
        set("pantalla encendida") {
            val plugged = BatteryManager.BATTERY_PLUGGED_AC or BatteryManager.BATTERY_PLUGGED_USB or
                BatteryManager.BATTERY_PLUGGED_WIRELESS
            dpm.setGlobalSetting(admin, Settings.Global.STAY_ON_WHILE_PLUGGED_IN, plugged.toString())
        }
    }

    /** Llamar en onResume: entra en modo kiosco si toca. */
    fun enter(a: Activity) {
        if (paused || !isOwner(a)) return
        try { a.startLockTask() } catch (e: Exception) {}
    }

    /** Sale del kiosco para usar Android un momento (Ajustes, wifi…). */
    fun pauseAndOpenSettings(a: Activity) {
        paused = true
        try { a.stopLockTask() } catch (e: Exception) {}
        dpm(a).takeIf { isOwner(a) }?.setStatusBarDisabled(admin(a), false)
        a.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun resume(a: Activity) {
        paused = false
        dpm(a).takeIf { isOwner(a) }?.setStatusBarDisabled(admin(a), true)
        enter(a)
    }

    /**
     * Vuelve a hacer a SDM propietaria del dispositivo con root (sin ordenador). Devuelve un error o null.
     * Android solo lo permite si no hay cuentas añadidas en el móvil.
     */
    fun activate(ctx: Context): String? = try {
        val p = ProcessBuilder("su", "-c", "dpm set-device-owner ${ctx.packageName}/.AdminReceiver").redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor()
        Diag.log("Activar kiosco: ${out.trim()}")
        if (isOwner(ctx)) null else "No se pudo activar: " + out.trim().lines().lastOrNull { it.isNotBlank() }.orEmpty()
    } catch (e: Exception) { "No se pudo activar: ${e.message}" }

    /** Quita el modo kiosco del todo (se puede volver a activar manteniendo «Editar» 10 s). */
    fun remove(a: Activity) {
        if (!isOwner(a)) return
        val dpm = dpm(a)
        val admin = admin(a)
        try { a.stopLockTask() } catch (e: Exception) {}
        try {
            dpm.clearPackagePersistentPreferredActivities(admin, a.packageName)
            dpm.setKeyguardDisabled(admin, false)
            dpm.setStatusBarDisabled(admin, false)
            dpm.setGlobalSetting(admin, Settings.Global.STAY_ON_WHILE_PLUGGED_IN, "0")
            dpm.setLockTaskPackages(admin, arrayOf())
        } catch (e: Exception) {}
        @Suppress("DEPRECATION") dpm.clearDeviceOwnerApp(a.packageName)
    }
}
