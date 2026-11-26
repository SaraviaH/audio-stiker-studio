package com.saraviah.audiostickerstudio

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.DownloadListener
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : AppCompatActivity() {

    private lateinit var runtime: StudioRuntime
    private lateinit var storage: StickerStorage
    private lateinit var audioRecorder: NativeAudioRecorder
    private lateinit var waBridge: EmbeddedWaBridge
    private lateinit var server: LocalStudioServer
    private lateinit var webView: WebView
    private lateinit var rootLayout: FrameLayout
    private lateinit var webViewContainer: FrameLayout
    private lateinit var splashOverlay: LinearLayout
    private lateinit var splashStatusText: TextView

    private val mainHandler = Handler(Looper.getMainLooper())
    private var splashStartMs: Long = 0L
    private var splashDismissed: Boolean = false
    private var studioStarted: Boolean = false
    private var gateView: View? = null

    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var pendingPermissionRequest: PermissionRequest? = null
    private var pendingNativeAudioPermCallback: ((Boolean) -> Unit)? = null

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val cb = filePathCallback
        filePathCallback = null
        if (cb == null) return@registerForActivityResult

        val data = result.data
        val uris = when {
            result.resultCode != RESULT_OK || data == null -> null
            data.clipData != null -> Array(data.clipData!!.itemCount) { i ->
                data.clipData!!.getItemAt(i).uri
            }
            data.data != null -> arrayOf(data.data!!)
            else -> null
        }
        cb.onReceiveValue(uris)
    }

    private val audioPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val nativeCb = pendingNativeAudioPermCallback
        pendingNativeAudioPermCallback = null
        nativeCb?.invoke(granted)

        val req = pendingPermissionRequest
        pendingPermissionRequest = null
        if (req != null) {
            if (granted) req.grant(req.resources) else req.deny()
        }
    }

    fun ensureRecordAudioPermission(): Boolean {
        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            return true
        }
        val latch = CountDownLatch(1)
        val granted = AtomicBoolean(false)
        mainHandler.post {
            pendingNativeAudioPermCallback?.invoke(false)
            pendingNativeAudioPermCallback = { ok ->
                granted.set(ok)
                latch.countDown()
            }
            audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
        return try {
            latch.await(60L, TimeUnit.SECONDS)
            granted.get()
        } catch (_: InterruptedException) {
            false
        }
    }

    private inner class AndroidUiBridge {
        @JavascriptInterface
        fun setTheme(theme: String) {
            runOnUiThread {
                applySystemBarsTheme(theme.equals("light", ignoreCase = true))
            }
        }
    }

    private fun applySystemBarsTheme(isLight: Boolean) {
        if (::rootLayout.isInitialized) {
            rootLayout.setBackgroundColor(Color.parseColor(if (isLight) "#F6F6F7" else "#0C0C0E"))
        }
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLight
            isAppearanceLightNavigationBars = isLight
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun dismissSplash() {
        if (splashDismissed || !::splashOverlay.isInitialized) return
        splashDismissed = true
        splashOverlay.animate()
            .alpha(0f)
            .setDuration(280L)
            .withEndAction { splashOverlay.visibility = View.GONE }
            .start()
    }

    private fun startStudioAndLoadUi() {
        if (studioStarted) return
        studioStarted = true
        runtime.ensureStarted()
        splashStatusText.text = "Cargando interfaz..."
        webView.loadUrl("http://127.0.0.1:${BuildConfig.LOCAL_HTTP_PORT}/")
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (BuildConfig.BLOCK_SCREENSHOTS) {
            window.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE,
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                setRecentsScreenshotEnabled(false)
            }
        }
        splashStartMs = SystemClock.elapsedRealtime()

        WindowCompat.setDecorFitsSystemWindows(window, false)
        applySystemBarsTheme(isLight = false)

        runtime = StudioRuntime.get(applicationContext)
        runtime.attachActivity(this)
        storage = runtime.storage
        audioRecorder = runtime.audioRecorder
        waBridge = runtime.waBridge
        server = runtime.server

        rootLayout = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(Color.parseColor("#0C0C0E"))
        }

        webViewContainer = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        webView = WebView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(Color.TRANSPARENT)
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
                allowFileAccess = true
                allowContentAccess = true
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            }
            addJavascriptInterface(AndroidUiBridge(), "AndroidUi")
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val uri = request?.url ?: return false
                    return uri.host != "127.0.0.1"
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    val elapsed = SystemClock.elapsedRealtime() - splashStartMs
                    val waitMs = maxOf(0L, 700L - elapsed)
                    mainHandler.postDelayed({ dismissSplash() }, waitMs)
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?,
                ): Boolean {
                    this@MainActivity.filePathCallback?.onReceiveValue(null)
                    this@MainActivity.filePathCallback = filePathCallback

                    val acceptTypes = fileChooserParams?.acceptTypes
                        ?.filter { it.isNotBlank() }
                        ?.toTypedArray()
                    val mimeTypes = acceptTypes
                        ?.filter { it.contains("/") }
                        ?.toTypedArray()

                    val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = when {
                            acceptTypes == null || acceptTypes.isEmpty() -> "*/*"
                            acceptTypes.any { it.contains("video") } && acceptTypes.any { it.contains("image") } -> "*/*"
                            acceptTypes.any { it.contains("video") } -> "video/*"
                            acceptTypes.any { it.contains("audio") } -> "audio/*"
                            acceptTypes.any { it.contains("image") || it.contains("webp") } -> "image/*"
                            else -> "*/*"
                        }
                        if (mimeTypes != null && mimeTypes.size > 1) {
                            putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes)
                        }
                    }
                    return try {
                        fileChooserLauncher.launch(Intent.createChooser(intent, "Seleccionar archivo"))
                        true
                    } catch (_: Exception) {
                        this@MainActivity.filePathCallback = null
                        false
                    }
                }

                override fun onPermissionRequest(request: PermissionRequest?) {
                    if (request == null) return
                    val wantsAudio = request.resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
                    if (!wantsAudio) {
                        request.deny()
                        return
                    }
                    val granted = ContextCompat.checkSelfPermission(
                        this@MainActivity,
                        Manifest.permission.RECORD_AUDIO,
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) {
                        request.grant(request.resources)
                    } else {
                        pendingPermissionRequest = request
                        audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }
            }

            setDownloadListener(DownloadListener { url, _, _, mimeType, _ ->
                handleLocalDownload(url, mimeType)
            })
        }

        splashStatusText = TextView(this).apply {
            text = "Iniciando estudio..."
            setTextColor(Color.parseColor("#A1A1AA"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(12)
            }
        }

        splashOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0C0C0E"))
            isClickable = true
            isFocusable = true
            setPadding(dp(24), dp(24), dp(24), dp(24))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )

            addView(ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_brand_logo)
                contentDescription = "Audio Sticker Studio"
                layoutParams = LinearLayout.LayoutParams(dp(92), dp(92))
            })

            addView(TextView(this@MainActivity).apply {
                text = "Audio Sticker Studio"
                setTextColor(Color.parseColor("#F4F4F5"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    topMargin = dp(18)
                }
            })

            addView(TextView(this@MainActivity).apply {
                text = "Stickers con audio para WhatsApp"
                setTextColor(Color.parseColor("#A1A1AA"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    topMargin = dp(6)
                }
            })

            addView(ProgressBar(this@MainActivity).apply {
                isIndeterminate = true
                indeterminateTintList = ColorStateList.valueOf(Color.parseColor("#F4F4F5"))
                layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply {
                    topMargin = dp(28)
                }
            })

            addView(splashStatusText)
        }

        webViewContainer.addView(webView)
        rootLayout.addView(webViewContainer)

        val unlocked = AccessGateManager.isUnlocked(this)
        if (!unlocked) {
            val gate = AccessGateManager.buildGateView(this) {
                startStudioAndLoadUi()
                gateView?.animate()
                    ?.alpha(0f)
                    ?.setDuration(280L)
                    ?.withEndAction {
                        gateView?.visibility = View.GONE
                        gateView = null
                    }
                    ?.start()
            }
            gateView = gate
            rootLayout.addView(gate)
        }

        rootLayout.addView(splashOverlay)

        ViewCompat.setOnApplyWindowInsetsListener(rootLayout) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            webViewContainer.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            val gateBars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars()
                    or WindowInsetsCompat.Type.displayCutout()
                    or WindowInsetsCompat.Type.ime()
            )
            gateView?.setPadding(gateBars.left, gateBars.top, gateBars.right, gateBars.bottom)
            insets
        }

        setContentView(rootLayout)
        ViewCompat.requestApplyInsets(rootLayout)

        if (unlocked) {
            startStudioAndLoadUi()
            mainHandler.postDelayed({ dismissSplash() }, 4000L)
        } else {
            splashStatusText.text = "Verificando acceso..."
            val elapsed = SystemClock.elapsedRealtime() - splashStartMs
            mainHandler.postDelayed({ dismissSplash() }, maxOf(0L, 700L - elapsed))
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (gateView?.visibility == View.VISIBLE) {
                    finish()
                } else if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    finish()
                }
            }
        })
    }

    private fun handleLocalDownload(url: String, mimeType: String?) {
        val uri = Uri.parse(url)
        val segments = uri.pathSegments
        if (segments.size < 3 || segments[0] != "files") return
        val area = segments[1]
        val fileName = File(segments.last()).name
        val baseDir = when (area) {
            "salida" -> storage.salidaDir
            "stickers_con_audio" -> storage.libraryDir
            "uploads" -> storage.uploadsDir
            else -> return
        }
        val source = File(baseDir, fileName)
        if (!source.exists()) return

        val mime = when {
            fileName.endsWith(".webp", ignoreCase = true) -> "image/webp"
            fileName.endsWith(".ogg", ignoreCase = true) -> "audio/ogg"
            else -> mimeType ?: "application/octet-stream"
        }
        val dest = storage.saveToDownloads(source, mime)
        val msg = if (dest.isNotEmpty()) {
            "Guardado en $dest"
        } else {
            "Guardado en ${source.absolutePath}"
        }
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    override fun onResume() {
        super.onResume()
        if (::runtime.isInitialized) {
            runtime.attachActivity(this)
            if (studioStarted) {
                runtime.ensureStarted()
                if (::webView.isInitialized) {
                    webView.post {
                        webView.evaluateJavascript("window.__onAppResume && window.__onAppResume();", null)
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        if (::audioRecorder.isInitialized) {
            audioRecorder.cancel()
        }
        if (::runtime.isInitialized) {
            runtime.detachActivity(this)
        }
        // Mantener vivo el servidor local y waBridge (respaldados por WaBridgeService)
        // para que al cambiar a WhatsApp o cerrar la pantalla no se cancele la vinculación ni la sesión.
        if (::webView.isInitialized) {
            webView.destroy()
        }
        super.onDestroy()
    }
}
