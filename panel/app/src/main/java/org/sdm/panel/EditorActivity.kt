package org.sdm.panel

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient

/**
 * Editor de teclas dentro del móvil. Es el mismo editor que en el navegador del ordenador:
 * lo sirve la propia app (EditorServer, puerto 7880): no hace falta ordenador.
 */
class EditorActivity : Activity() {

    companion object {
        private const val URL = "http://127.0.0.1:7880/?movil=1"
        private const val PICK = 42
        /** Última página (y carpeta) que se veía en el editor: al volver, el panel se queda en ella. */
        @Volatile var lastPage = -1
        @Volatile var lastFolder = -1
        private val OFFLINE = """
            <html><body style="background:#0b0d11;color:#eef1f8;font-family:sans-serif;display:flex;flex-direction:column;
            align-items:center;justify-content:center;height:100vh;margin:0;text-align:center;gap:10px">
            <div style="font-size:20px;font-weight:600">El editor no ha cargado</div>
            <div style="color:#9ba5ba;max-width:420px">Toca «Reintentar». Si sigue sin cargar, reinicia el móvil.</div>
            <div style="display:flex;gap:10px;margin-top:12px">
              <button onclick="location.href='$URL'" style="padding:12px 22px;border-radius:12px;border:0;background:#2f6feb;color:#fff;font-size:16px">Reintentar</button>
              <button onclick="SDM.close()" style="padding:12px 22px;border-radius:12px;border:0;background:#232a3a;color:#eef1f8;font-size:16px">Volver</button>
            </div></body></html>
        """.trimIndent()
    }

    private lateinit var web: WebView
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var camRequest: android.webkit.PermissionRequest? = null

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        val r = camRequest ?: return
        camRequest = null
        if (results.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED)
            r.grant(arrayOf(android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE)) else r.deny()
    }

    inner class Bridge {
        @JavascriptInterface fun close() { runOnUiThread { finish() } }
        /** El editor avisa de la página que se ve (parent ≥ 0 si es una carpeta abierta desde esa página). */
        @JavascriptInterface fun page(p: Int, parent: Int) {
            if (parent >= 0) { lastPage = parent; lastFolder = p } else { lastPage = p; lastFolder = -1 }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this)
        web.setBackgroundColor(0xFF0B0D11.toInt()) // el del panel: al abrirse no hay ningún destello
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        // Sin zoom: ni pellizcando ni con doble toque (el editor ya se adapta a la pantalla).
        web.settings.setSupportZoom(false)
        web.settings.builtInZoomControls = false
        web.settings.displayZoomControls = false
        web.settings.textZoom = 100
        web.settings.userAgentString = web.settings.userAgentString + " SDMPanel"
        web.addJavascriptInterface(Bridge(), "SDM")
        // Solo la página del editor: ni archivos del móvil ni otras webs.
        web.settings.allowFileAccess = false
        web.settings.allowContentAccess = false
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest) =
                !(req.url.scheme == "http" && req.url.host == "127.0.0.1" && req.url.port == EditorServer.PORT)

            override fun onReceivedError(view: WebView, req: WebResourceRequest, err: WebResourceError) {
                if (req.isForMainFrame) view.loadDataWithBaseURL(null, OFFLINE, "text/html", "utf-8", null)
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            // Elegir imagen o sonido desde el móvil.
            // Cámara para leer el QR de conexión de OBS (solo la pide el propio editor).
            override fun onPermissionRequest(req: android.webkit.PermissionRequest) {
                runOnUiThread {
                    if (!req.resources.contains(android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE)) { req.deny(); return@runOnUiThread }
                    if (checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        req.grant(arrayOf(android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE))
                    } else {
                        camRequest = req
                        requestPermissions(arrayOf(android.Manifest.permission.CAMERA), 7)
                    }
                }
            }

            override fun onShowFileChooser(v: WebView, cb: ValueCallback<Array<Uri>>, p: FileChooserParams): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = cb
                return try {
                    startActivityForResult(p.createIntent(), PICK); true
                } catch (_: Exception) {
                    fileCallback = null; false
                }
            }
        }
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(web)
        hideSystemBars()
        var url = URL + "&esquina=" + intent.getIntExtra("esquina", 32) + "&pagina=" + intent.getIntExtra("pagina", 0)
        intent.getIntExtra("carpeta", -1).let { if (it >= 0) url += "&carpeta=$it" }
        if (intent.getBooleanExtra("ajustes", false)) url += "&ajustes=1"
        web.loadUrl(url)
    }

    @Deprecated("API antigua, suficiente aquí")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == PICK) {
            fileCallback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data))
            fileCallback = null
        }
    }

    /** «Atrás» del móvil: primero cierra la hoja o la carpeta abierta en el editor; si no hay nada, sale. */
    @Deprecated("API antigua, suficiente aquí")
    override fun onBackPressed() {
        web.evaluateJavascript("window.sdmBack ? sdmBack() : false") { r -> if (r != "true") finish() }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    @Suppress("DEPRECATION")
    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION)
        }
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }
}
