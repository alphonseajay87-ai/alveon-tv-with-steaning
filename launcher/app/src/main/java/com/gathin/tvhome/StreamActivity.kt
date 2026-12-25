package com.gathin.tvhome

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.MimeTypeMap
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import org.json.JSONObject
import java.io.ByteArrayInputStream

/** A round mouse pointer that is moved with the remote while a streaming player is on screen. */
class CursorView(context: Context) : View(context) {
    var cx = 600f
    var cy = 340f
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        fill.color = Color.WHITE
        ring.color = Color.BLACK
        ring.style = Paint.Style.STROKE
        ring.strokeWidth = 4f
        visibility = GONE
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawCircle(cx, cy, 14f, fill)
        canvas.drawCircle(cx, cy, 14f, ring)
    }
}

class StreamActivity : Activity() {

    companion object {
        const val HOST = "appassets.androidplatform.net"
    }

    private lateinit var root: FrameLayout
    private lateinit var web: WebView
    private lateinit var cursor: CursorView
    private lateinit var jf: Jellyfin
    private var cursorMode = false
    private var customView: View? = null
    private var customCallback: WebChromeClient.CustomViewCallback? = null
    private val main = Handler(Looper.getMainLooper())

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        jf = Jellyfin(this)

        root = FrameLayout(this)
        web = WebView(this)
        cursor = CursorView(this)
        root.addView(web, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        root.addView(cursor, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        setContentView(root)

        val s = web.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.mediaPlaybackRequiresUserGesture = false
        s.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        s.setSupportMultipleWindows(true)
        s.javaScriptCanOpenWindowsAutomatically = false
        s.allowFileAccess = false
        web.setBackgroundColor(Color.BLACK)
        web.addJavascriptInterface(Bridge(), "AndroidTV")

        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val u = request.url
                if (u.host != HOST) return null
                var path = u.path ?: "/"
                if (path == "/" || path.isEmpty()) path = "/index.html"
                return try {
                    val stream = assets.open("www" + path)
                    val ext = MimeTypeMap.getFileExtensionFromUrl(path)
                    val mime = when (ext) {
                        "js" -> "application/javascript"
                        "css" -> "text/css"
                        "html" -> "text/html"
                        "webmanifest" -> "application/manifest+json"
                        else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
                    }
                    WebResourceResponse(mime, "utf-8", stream)
                } catch (e: Exception) {
                    WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap<String, String>(), ByteArrayInputStream(ByteArray(0)))
                }
            }

            // Streaming pages are not allowed to take the whole app to another website (ad redirects).
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (request.url.host == HOST) return false
                return request.isForMainFrame
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            // Pop-up windows from the streaming pages are ignored.
            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                return false
            }

            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                if (customView != null) {
                    callback.onCustomViewHidden()
                    return
                }
                customView = view
                customCallback = callback
                root.addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                web.visibility = View.GONE
                cursor.bringToFront()
            }

            override fun onHideCustomView() {
                hideCustomView()
            }
        }

        val major = webViewMajor()
        if (major in 1..83) {
            web.loadDataWithBaseURL(null, oldWebViewPage(major), "text/html", "utf-8", null)
        } else {
            web.loadUrl("https://" + HOST + "/index.html")
        }
    }

    /** The web engine of the TV (Android System WebView) must be recent enough for the app. */
    private fun webViewMajor(): Int {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                val v = WebView.getCurrentWebViewPackage()?.versionName ?: return 0
                return v.substringBefore('.').toIntOrNull() ?: 0
            }
        } catch (e: Exception) {
            return 0
        }
        return 0
    }

    private fun oldWebViewPage(major: Int): String {
        return "<html><body style='background:#0d0b10;color:#f1ece4;font-family:sans-serif;padding:7%;font-size:28px'>" +
            "<h1>ALV&eacute;ON</h1>" +
            "<p>The web engine of this TV (Android System WebView version " + major + ") is too old. Version 84 or newer is needed.</p>" +
            "<p>Update it: Google Play Store &rarr; search <b>Android System WebView</b> &rarr; Update. Then open the app again.</p>" +
            "<p>Le moteur web de cette TV (Android System WebView version " + major + ") est trop ancien. Il faut la version 84 ou plus.</p>" +
            "<p>Mettez-le &agrave; jour : Google Play &rarr; cherchez <b>Android System WebView</b> &rarr; Mettre &agrave; jour. Puis rouvrez l'application.</p>" +
            "</body></html>"
    }

    private fun hideCustomView() {
        val v = customView ?: return
        root.removeView(v)
        customView = null
        web.visibility = View.VISIBLE
        customCallback?.onCustomViewHidden()
        customCallback = null
    }

    /** JavaScript calls these (window.AndroidTV.*). */
    inner class Bridge {
        @JavascriptInterface
        fun isApp(): Boolean = true

        @JavascriptInterface
        fun jfStatus(): String = jf.statusJson()

        @JavascriptInterface
        fun jfSave(server: String, user: String, pass: String) {
            jf.save(server, user, pass)
        }

        @JavascriptInterface
        fun jfCall(op: String, arg: String, cbId: String) {
            Thread {
                var ok = true
                var out: String
                try {
                    out = when (op) {
                        "items" -> jf.itemsJson()
                        "refresh" -> {
                            jf.refresh()
                            "{}"
                        }
                        "episodes" -> jf.episodesJson(arg)
                        else -> throw Exception("Unknown request")
                    }
                } catch (e: Exception) {
                    ok = false
                    out = e.message ?: "Jellyfin error"
                }
                val js = "window.__jfCb(" + JSONObject.quote(cbId) + "," + ok + "," + JSONObject.quote(out) + ")"
                main.post { web.evaluateJavascript(js, null) }
            }.start()
        }

        @JavascriptInterface
        fun jfPlay(itemId: String, title: String, resumeMs: Long) {
            Thread {
                try {
                    jf.ensureAuth()
                    val i = Intent(this@StreamActivity, PlayerActivity::class.java)
                    i.putExtra("server", jf.server())
                    i.putExtra("token", jf.token ?: "")
                    i.putExtra("id", itemId)
                    i.putExtra("title", title)
                    i.putExtra("resume", resumeMs)
                    main.post { startActivity(i) }
                } catch (e: Exception) {
                    val msg = e.message ?: "Jellyfin error"
                    main.post { Toast.makeText(this@StreamActivity, msg, Toast.LENGTH_LONG).show() }
                }
            }.start()
        }

        @JavascriptInterface
        fun cursor(on: Boolean) {
            main.post {
                cursorMode = on
                cursor.visibility = if (on) View.VISIBLE else View.GONE
                if (on) {
                    cursor.cx = root.width / 2f
                    cursor.cy = root.height / 2f
                    cursor.bringToFront()
                    cursor.invalidate()
                }
            }
        }

        @JavascriptInterface
        fun exitApp() {
            main.post { finish() }
        }
    }

    private fun tap() {
        val target: View = customView ?: web
        val t = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, cursor.cx, cursor.cy, 0)
        down.source = InputDevice.SOURCE_TOUCHSCREEN
        target.dispatchTouchEvent(down)
        down.recycle()
        val up = MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, cursor.cx, cursor.cy, 0)
        up.source = InputDevice.SOURCE_TOUCHSCREEN
        target.dispatchTouchEvent(up)
        up.recycle()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (cursorMode && event.action == KeyEvent.ACTION_DOWN) {
            val step = 18f + 14f * minOf(event.repeatCount, 10)
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> cursor.cx = maxOf(0f, cursor.cx - step)
                KeyEvent.KEYCODE_DPAD_RIGHT -> cursor.cx = minOf(root.width.toFloat(), cursor.cx + step)
                KeyEvent.KEYCODE_DPAD_UP -> cursor.cy = maxOf(0f, cursor.cy - step)
                KeyEvent.KEYCODE_DPAD_DOWN -> cursor.cy = minOf(root.height.toFloat(), cursor.cy + step)
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    if (event.repeatCount == 0) tap()
                    return true
                }
                else -> return super.dispatchKeyEvent(event)
            }
            cursor.invalidate()
            return true
        }
        if (cursorMode && (event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER ||
                event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT || event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ||
                event.keyCode == KeyEvent.KEYCODE_DPAD_UP || event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (customView != null) {
            hideCustomView()
            return
        }
        if (web.canGoBack()) web.goBack() else finish()
    }

    override fun onPause() {
        super.onPause()
        web.onPause()
    }

    override fun onResume() {
        super.onResume()
        web.onResume()
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }
}
