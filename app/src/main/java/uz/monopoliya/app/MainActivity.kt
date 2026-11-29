package uz.monopoliya.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private lateinit var webView: WebView
    private var tts: TextToSpeech? = null
    private var ttsReady: Boolean = false
    private var currentEnginePkg: String = ""
    private var currentSpeechRate: Float = 1.0f
    private var pendingWebPermissionRequest: PermissionRequest? = null

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        pendingWebPermissionRequest?.let { req ->
            if (granted) {
                req.grant(req.resources)
            } else {
                req.deny()
            }
            pendingWebPermissionRequest = null
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Telefonning standart sintezatorini ishga tushirish
        tts = TextToSpeech(this, this)

        webView = WebView(this)
        setContentView(webView)

        val settings: WebSettings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.allowFileAccess = true
        settings.allowContentAccess = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.builtInZoomControls = false
        settings.displayZoomControls = false

        webView.addJavascriptInterface(AndroidBridge(), "AndroidTTS")
        webView.webViewClient = WebViewClient()

        webView.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest?) {
                if (request == null) return
                val needsAudio = request.resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
                if (needsAudio) {
                    val hasMic = ContextCompat.checkSelfPermission(
                        this@MainActivity,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED

                    if (hasMic) {
                        request.grant(request.resources)
                    } else {
                        pendingWebPermissionRequest = request
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                } else {
                    request.grant(request.resources)
                }
            }
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }

        webView.loadUrl("file:///android_asset/index.html")

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    finish()
                }
            }
        })
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            applyLanguageAndRate()
            ttsReady = true
            if (currentEnginePkg.isEmpty()) {
                currentEnginePkg = tts?.defaultEngine ?: ""
            }
            // WebView'ga telefon sintezatorlari tayyor bo'lganini bildirish
            runOnUiThread {
                webView.evaluateJavascript("if(window.onAndroidTtsReady) window.onAndroidTtsReady();", null)
            }
        }
    }

    private fun applyLanguageAndRate() {
        val uzLocale = Locale("uz", "UZ")
        val res = tts?.setLanguage(uzLocale)
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            // Agar tanlangan sintezatorda uz-UZ bo'lmasa, qurilma tili yoki rus tiliga o'tadi
            val defaultRes = tts?.setLanguage(Locale.getDefault())
            if (defaultRes == TextToSpeech.LANG_MISSING_DATA || defaultRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts?.setLanguage(Locale("ru", "RU"))
            }
        }
        tts?.setSpeechRate(currentSpeechRate)
    }

    private fun switchEngine(enginePackage: String) {
        ttsReady = false
        tts?.stop()
        tts?.shutdown()
        currentEnginePkg = enginePackage
        tts = if (enginePackage.isBlank()) {
            TextToSpeech(this, this)
        } else {
            TextToSpeech(this, this, enginePackage)
        }
    }

    inner class AndroidBridge {
        @JavascriptInterface
        fun isAvailable(): Boolean = true

        @JavascriptInterface
        fun getEnginesJson(): String {
            val arr = JSONArray()
            val engines = tts?.engines ?: emptyList()
            val defaultEng = tts?.defaultEngine ?: ""
            for (eng in engines) {
                val obj = JSONObject()
                obj.put("name", eng.name)
                obj.put("label", eng.label)
                obj.put("isDefault", eng.name == defaultEng)
                arr.put(obj)
            }
            return arr.toString()
        }

        @JavascriptInterface
        fun getCurrentEngine(): String {
            return if (currentEnginePkg.isNotEmpty()) currentEnginePkg else (tts?.defaultEngine ?: "")
        }

        @JavascriptInterface
        fun setEngine(enginePackage: String) {
            runOnUiThread {
                switchEngine(enginePackage)
            }
        }

        @JavascriptInterface
        fun setRate(rate: Float) {
            currentSpeechRate = rate.coerceIn(0.4f, 3.0f)
            runOnUiThread {
                tts?.setSpeechRate(currentSpeechRate)
            }
        }

        @JavascriptInterface
        fun getRate(): Float = currentSpeechRate

        @JavascriptInterface
        fun speak(text: String) {
            if (ttsReady && text.isNotBlank()) {
                tts?.setSpeechRate(currentSpeechRate)
                tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "monopoliya_utterance")
            }
        }

        @JavascriptInterface
        fun stop() {
            tts?.stop()
        }
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        webView.destroy()
        super.onDestroy()
    }
}
