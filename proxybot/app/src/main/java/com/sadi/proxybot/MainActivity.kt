package com.sadi.proxybot

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.webkit.ProxyConfig as WebProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import com.google.firebase.database.*
import java.io.File
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private val dbUrl = "https://proxybot-662af-default-rtdb.asia-southeast1.firebasedatabase.app/"
    private lateinit var webView: WebView
    private lateinit var linksContainer: LinearLayout
    private val proxyBridge = LocalProxyBridge(8899)
    private var isProxyConnected = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        webView = findViewById(R.id.webView)
        linksContainer = findViewById(R.id.linksContainer)
        val spinnerProtocol: Spinner = findViewById(R.id.spinnerProtocol)
        val etProxy: EditText = findViewById(R.id.etProxy)
        val btnProxyToggle: Button = findViewById(R.id.btnProxyToggle)
        val btnCopyUid: Button = findViewById(R.id.btnCopyUid)
        val btnCopyCookie: Button = findViewById(R.id.btnCopyCookie)
        val btnClearData: Button = findViewById(R.id.btnClearData)

        val protocols = arrayOf("HTTP", "SOCKS5")
        spinnerProtocol.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, protocols)

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
        }
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                return false
            }
        }
        webView.loadUrl("https://m.facebook.com")

        btnProxyToggle.setOnClickListener {
            if (!isProxyConnected) {
                val parsed = parseProxy(etProxy.text.toString(), spinnerProtocol.selectedItem.toString())
                if (parsed == null) {
                    toast("Invalid format! Use ip:port:user:pass or ip:port")
                    return@setOnClickListener
                }
                proxyBridge.start(parsed)
                applyWebViewProxy(true)
                isProxyConnected = true
                btnProxyToggle.text = "Disconnect"
                btnProxyToggle.setBackgroundColor(Color.parseColor("#FF4757"))
                toast("Proxy Connected (${parsed.protocol})")
                webView.loadUrl("https://api.ipify.org")
            } else {
                proxyBridge.stop()
                applyWebViewProxy(false)
                isProxyConnected = false
                btnProxyToggle.text = "Connect"
                btnProxyToggle.setBackgroundColor(Color.parseColor("#00F0FF"))
                toast("Proxy Disconnected")
            }
        }

        btnCopyUid.setOnClickListener {
            val cookies = getFacebookCookies()
            val uid = extractUid(cookies)
            if (uid != null) {
                copyToClipboard("FB_UID", uid)
                toast("UID Copied: $uid")
            } else {
                toast("UID not found! Please log in to Facebook first.")
            }
        }

        btnCopyCookie.setOnClickListener {
            val cookies = getFacebookCookies()
            if (!cookies.isNullOrEmpty() && cookies.contains("c_user=")) {
                copyToClipboard("FB_COOKIE", cookies)
                toast("Full Cookie Copied!")
            } else {
                toast("No active FB session cookie found!")
            }
        }

        btnClearData.setOnClickListener {
            wipeAllAppDataAndRestart()
        }

        listenToFirebaseLinks()
    }

    private fun listenToFirebaseLinks() {
        val dbRef = FirebaseDatabase.getInstance(dbUrl).getReference("quick_links")
        dbRef.addValueEventListener(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                linksContainer.removeAllViews()
                for (child in snapshot.children) {
                    val name = child.child("name").getValue(String::class.java) ?: continue
                    val url = child.child("url").getValue(String::class.java) ?: continue

                    val chipBtn = Button(this@MainActivity).apply {
                        text = name
                        setTextColor(Color.WHITE)
                        setBackgroundColor(Color.parseColor("#1E293B"))
                        textSize = 13f
                        val params = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        )
                        params.setMargins(0, 0, 12, 0)
                        layoutParams = params
                        setOnClickListener { webView.loadUrl(url) }
                    }
                    linksContainer.addView(chipBtn)
                }
            }

            override fun onCancelled(error: DatabaseError) {
                toast("Firebase Error: ${error.message}")
            }
        })
    }

    private fun applyWebViewProxy(enable: Boolean) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            toast("Proxy override not supported on this WebView")
            return
        }
        val executor = Executors.newSingleThreadExecutor()
        if (enable) {
            val proxyConfig = WebProxyConfig.Builder()
                .addProxyRule("127.0.0.1:8899")
                .build()
            ProxyController.getInstance().setProxyOverride(proxyConfig, executor) {}
        } else {
            ProxyController.getInstance().clearProxyOverride(executor) {}
        }
    }

    private fun wipeAllAppDataAndRestart() {
        proxyBridge.stop()
        applyWebViewProxy(false)

        val cm = CookieManager.getInstance()
        cm.removeAllCookies(null)
        cm.flush()
        webView.clearCache(true)
        webView.clearHistory()
        webView.clearFormData()
        WebStorage.getInstance().deleteAllData()

        val appDir = File(applicationInfo.dataDir)
        appDir.listFiles()?.forEach { child ->
            if (child.name != "lib") {
                child.deleteRecursively()
            }
        }

        val intent = packageManager.getLaunchIntentForPackage(packageName)
        intent?.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
        finishAffinity()
    }

    private fun getFacebookCookies(): String? {
        val cm = CookieManager.getInstance()
        val mCookies = cm.getCookie("https://m.facebook.com") ?: ""
        val wwwCookies = cm.getCookie("https://www.facebook.com") ?: ""
        return if (mCookies.contains("c_user=")) mCookies else wwwCookies
    }

    private fun extractUid(cookieString: String?): String? {
        if (cookieString.isNullOrEmpty()) return null
        return Regex("""c_user=(\d+)""").find(cookieString)?.groupValues?.get(1)
    }

    private fun parseProxy(raw: String, defaultProtocol: String): ProxyConfig? {
        var input = raw.trim()
        if (input.isEmpty()) return null
        var proto = defaultProtocol
        if (input.contains("://")) {
            val split = input.split("://", limit = 2)
            proto = split[0].uppercase()
            input = split[1]
        }
        val parts = input.split(":")
        return when (parts.size) {
            2 -> ProxyConfig(proto, parts[0], parts[1].toIntOrNull() ?: return null)
            4 -> ProxyConfig(proto, parts[0], parts[1].toIntOrNull() ?: return null, parts[2], parts[3])
            else -> null
        }
    }

    private fun copyToClipboard(label: String, text: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        proxyBridge.stop()
        super.onDestroy()
    }
}
