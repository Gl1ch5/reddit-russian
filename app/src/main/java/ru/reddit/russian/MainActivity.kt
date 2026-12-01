package ru.reddit.russian

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import org.json.JSONObject
import java.io.ByteArrayInputStream

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs
    private lateinit var db: CacheDb
    private lateinit var translator: TranslatorEngine
    private lateinit var bridge: RedditBridge

    private lateinit var webView: WebView
    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var progressBar: ProgressBar
    private lateinit var offlineBanner: LinearLayout
    private lateinit var txtBanner: TextView
    private lateinit var btnSubreddit: TextView
    private lateinit var btnTranslateToggle: TextView
    private lateinit var btnOffline: TextView

    private var jsScript: String = ""

    private val blockedHosts = setOf(
        "alb.reddit.com",
        "events.redditmedia.com",
        "pixel.redditmedia.com",
        "ads.reddit.com",
        "doubleclick.net",
        "googlesyndication.com",
        "googletagmanager.com",
        "google-analytics.com",
        "branch.io",
        "sentry.io",
        "datadoghq.com",
        "amazon-adsystem.com",
        "scorecardresearch.com",
        "criteo.com"
    )

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = Prefs(this)
        db = CacheDb(this)
        translator = TranslatorEngine(prefs, db)

        jsScript = assets.open("translator.js").bufferedReader().use { it.readText() }

        webView = findViewById(R.id.webView)
        swipeRefresh = findViewById(R.id.swipeRefresh)
        progressBar = findViewById(R.id.progressBar)
        offlineBanner = findViewById(R.id.offlineBanner)
        txtBanner = findViewById(R.id.txtBanner)
        btnSubreddit = findViewById(R.id.btnSubreddit)
        btnTranslateToggle = findViewById(R.id.btnTranslateToggle)
        btnOffline = findViewById(R.id.btnOffline)

        bridge = RedditBridge(
            webView = webView,
            prefs = prefs,
            db = db,
            translator = translator,
            onStatusChange = { /* optional subtle status */ },
            onCacheUpdated = { updateOfflineBadge() }
        )

        setupWebView()
        setupTopBar()
        updateTranslateButtonUi()
        updateOfflineBadge()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        val targetUrl = intent?.dataString?.takeIf { it.startsWith("http") }
            ?: prefs.lastUrl.takeIf { it.startsWith("http") }
            ?: prefs.getHomeUrl()

        loadUrlWithCacheMode(targetUrl)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val url = intent.dataString
        if (!url.isNullOrBlank() && url.startsWith("http")) {
            loadUrlWithCacheMode(url)
        }
    }

    override fun onResume() {
        super.onResume()
        updateTranslateButtonUi()
        updateOfflineBadge()
        pushConfigToJs()
    }

    override fun onDestroy() {
        bridge.shutdown()
        webView.destroy()
        super.onDestroy()
    }

    private fun setupTopBar() {
        findViewById<TextView>(R.id.btnHome).setOnClickListener {
            loadUrlWithCacheMode(prefs.getHomeUrl())
        }

        btnSubreddit.setOnClickListener { showSubredditDialog() }

        btnTranslateToggle.setOnClickListener {
            if (prefs.translateMode == "manual" && prefs.translateEnabled) {
                webView.evaluateJavascript("window.__rrTranslateNow && window.__rrTranslateNow();", null)
                return@setOnClickListener
            }
            prefs.translateEnabled = !prefs.translateEnabled
            updateTranslateButtonUi()
            val en = prefs.translateEnabled
            webView.evaluateJavascript("window.__rrSetTranslated && window.__rrSetTranslated($en);", null)
        }

        btnOffline.setOnClickListener {
            startActivity(Intent(this, OfflineActivity::class.java))
        }

        findViewById<TextView>(R.id.btnOpenOfflineFromBanner).setOnClickListener {
            startActivity(Intent(this, OfflineActivity::class.java))
        }

        findViewById<TextView>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        swipeRefresh.setColorSchemeResources(R.color.reddit_orange)
        swipeRefresh.setOnRefreshListener {
            if (isOnline()) {
                webView.settings.cacheMode = WebSettings.LOAD_DEFAULT
                offlineBanner.visibility = View.GONE
            }
            webView.reload()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        val s = webView.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.databaseEnabled = true
        s.loadsImagesAutomatically = true
        s.useWideViewPort = true
        s.loadWithOverviewMode = true
        s.builtInZoomControls = true
        s.displayZoomControls = false
        s.mediaPlaybackRequiresUserGesture = true

        webView.addJavascriptInterface(bridge, "RedditBridge")

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (newProgress in 1..99) {
                    progressBar.visibility = View.VISIBLE
                    progressBar.progress = newProgress
                } else {
                    progressBar.visibility = View.GONE
                }
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return false
                val host = uri.host?.lowercase() ?: return false
                if (host.endsWith("reddit.com") || host.endsWith("redd.it") || host.endsWith("redditmedia.com")) {
                    return false
                }
                // External links open in system browser
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, uri))
                } catch (_: Exception) {}
                return true
            }

            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                val url = request?.url ?: return null
                val host = url.host?.lowercase() ?: return null

                if (prefs.blockTrackers) {
                    if (blockedHosts.any { host == it || host.endsWith(".$it") }) {
                        return emptyResponse()
                    }
                }
                if (prefs.dataSaver) {
                    val path = url.path?.lowercase() ?: ""
                    if (host.contains("v.redd.it") && (path.endsWith(".mp4") || path.endsWith(".m3u8") || path.endsWith(".ts"))) {
                        return emptyResponse()
                    }
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                updateSubredditLabel(url)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                swipeRefresh.isRefreshing = false
                if (!url.isNullOrBlank() && url.startsWith("http")) {
                    prefs.lastUrl = url
                }
                updateSubredditLabel(url)
                injectTranslator()
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true) {
                    swipeRefresh.isRefreshing = false
                    offlineBanner.visibility = View.VISIBLE
                    txtBanner.text = "Нет подключения — показан кэш (если доступен)"
                }
            }
        }
    }

    private fun emptyResponse(): WebResourceResponse {
        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
    }

    private fun injectTranslator() {
        webView.evaluateJavascript(jsScript) {
            pushConfigToJs()
        }
    }

    private fun pushConfigToJs() {
        val cfg = JSONObject().apply {
            put("enabled", prefs.translateEnabled)
            put("mode", prefs.translateMode)
            put("autoCache", prefs.autoCachePosts)
            put("skipSubreddits", prefs.skipSubreddits)
            put("skipUsernames", prefs.skipUsernames)
        }
        val quoted = JSONObject.quote(cfg.toString())
        webView.evaluateJavascript("window.__rrUpdateConfig && window.__rrUpdateConfig($quoted);", null)
    }

    private fun loadUrlWithCacheMode(url: String) {
        if (isOnline()) {
            webView.settings.cacheMode = WebSettings.LOAD_DEFAULT
            offlineBanner.visibility = View.GONE
        } else {
            webView.settings.cacheMode = WebSettings.LOAD_CACHE_ELSE_NETWORK
            offlineBanner.visibility = View.VISIBLE
            txtBanner.text = "Оффлайн-режим — загрузка из кэша"
        }
        webView.loadUrl(url)
    }

    private fun isOnline(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun updateSubredditLabel(url: String?) {
        if (url.isNullOrBlank()) return
        val uri = Uri.parse(url)
        val segs = uri.pathSegments
        val label = if (segs.size >= 2 && segs[0] == "r") "r/${segs[1]}" else "r/popular"
        btnSubreddit.text = label
    }

    private fun updateTranslateButtonUi() {
        if (prefs.translateEnabled) {
            btnTranslateToggle.setBackgroundResource(R.drawable.bg_pill_active)
            btnTranslateToggle.setTextColor(0xFFFFFFFF.toInt())
            btnTranslateToggle.text = if (prefs.translateMode == "manual") "Перевести" else prefs.targetLang.uppercase()
        } else {
            btnTranslateToggle.setBackgroundResource(R.drawable.bg_pill_inactive)
            btnTranslateToggle.setTextColor(getColor(R.color.text_primary))
            btnTranslateToggle.text = "ORIG"
        }
    }

    private fun updateOfflineBadge() {
        val count = db.getPostCount()
        btnOffline.text = "Кэш ($count)"
    }

    private fun showSubredditDialog() {
        val presets = arrayOf(
            "r/popular",
            "r/all",
            "r/AskReddit",
            "r/Pikabu",
            "r/technology",
            "r/gaming",
            "r/programming",
            "r/worldnews",
            "Ввести другой сабреддит..."
        )
        AlertDialog.Builder(this)
            .setTitle("Перейти в сабреддит")
            .setItems(presets) { _, which ->
                if (which == presets.lastIndex) {
                    val input = EditText(this).apply {
                        hint = "Например: linux или r/steam"
                        setPadding(40, 28, 40, 28)
                    }
                    AlertDialog.Builder(this)
                        .setTitle("Название сабреддита")
                        .setView(input)
                        .setPositiveButton("Открыть") { _, _ ->
                            val raw = input.text.toString().trim().removePrefix("/").removePrefix("r/")
                            if (raw.isNotEmpty()) {
                                val base = if (prefs.redditSiteMode == "old") "https://old.reddit.com" else "https://www.reddit.com"
                                loadUrlWithCacheMode("$base/r/$raw/")
                            }
                        }
                        .setNegativeButton("Отмена", null)
                        .show()
                } else {
                    val sub = presets[which]
                    val base = if (prefs.redditSiteMode == "old") "https://old.reddit.com" else "https://www.reddit.com"
                    loadUrlWithCacheMode("$base/$sub/")
                }
            }
            .show()
    }
}
