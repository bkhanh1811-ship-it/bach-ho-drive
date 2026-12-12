package vn.bachho.drive

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Bạch Hổ Drive — màn hình chia đôi cho Samsung DeX.
 * Trái: lái xe (GPS, bong bóng tốc độ, cảnh báo quá tốc độ/camera, bản đồ OSM).
 * Phải: YouTube nhúng trong khung cho ghế phụ.
 * Chỉ dùng dịch vụ miễn phí: OpenStreetMap/Leaflet, Overpass, Open-Meteo.
 */
class MainActivity : Activity(), LocationListener, TextToSpeech.OnInitListener {

    private lateinit var prefs: SharedPreferences
    private lateinit var speedText: TextView
    private lateinit var limitText: TextView
    private lateinit var statusText: TextView
    private lateinit var clockText: TextView
    private lateinit var weatherText: TextView
    private lateinit var bubble: TextView
    private lateinit var mapWebView: WebView
    private lateinit var mapStatusText: TextView
    private lateinit var entertainmentWebView: WebView
    private lateinit var entertainmentStatus: TextView
    private lateinit var entertainmentBackButton: Button
    private lateinit var fullscreenContainer: FrameLayout
    private var fullscreenView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    private lateinit var leftPanel: LinearLayout

    private var locationManager: LocationManager? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var tone: ToneGenerator? = null

    private var speedKmh = 0
    private var smoothedSpeedKmh = 0.0
    private var isStationary = true
    private var gpsWeak = false
    private var movingSamples = 0
    private var roadLimit: Int? = null
    private var roadLimitSource: String? = null
    private var cameraDistanceM: Int? = null
    private var lastLocation: Location? = null
    private var lastRoadFetchLocation: Location? = null
    private var stationaryAnchor: Location? = null
    private var lastRoadFetchAt = 0L
    private var lastWeatherFetchAt = 0L
    private var lastBeepAt = 0L
    private var lastVoiceAt = 0L
    private var lastCameraVoiceAt = 0L
    private var blinkOn = false

    private val handler = Handler(Looper.getMainLooper())
    private val clockRunnable = object : Runnable {
        override fun run() {
            val fmt = SimpleDateFormat("HH:mm  •  dd/MM/yyyy", Locale("vi", "VN"))
            clockText.text = fmt.format(Date())
            handler.postDelayed(this, 1000)
        }
    }
    private val blinkRunnable = object : Runnable {
        override fun run() {
            if (isOverspeed()) {
                blinkOn = !blinkOn
                leftPanel.setBackgroundColor(if (blinkOn) COLOR_ALERT else COLOR_BG)
                bubble.background = circleDrawable(if (blinkOn) COLOR_ALERT else Color.WHITE)
                bubble.setTextColor(if (blinkOn) Color.WHITE else COLOR_ALERT)
            } else {
                leftPanel.setBackgroundColor(COLOR_BG)
                bubble.background = circleDrawable(Color.WHITE)
                bubble.setTextColor(COLOR_TEXT)
            }
            handler.postDelayed(this, 450)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("bach_ho_drive", MODE_PRIVATE)
        tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80)
        tts = TextToSpeech(this, this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(COLOR_BG)
        }
        root.addView(buildDriverPanel(), LinearLayout.LayoutParams(0, -1, 0.42f))
        root.addView(buildDivider())
        root.addView(buildEntertainmentPanel(), LinearLayout.LayoutParams(0, -1, 0.58f))
        setContentView(root)

        handler.post(clockRunnable)
        handler.post(blinkRunnable)
        ensureLocationPermission()
    }

    // ---------- Giao diện ----------

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    private fun label(text: String, sizeSp: Float, color: Int = Color.WHITE, bold: Boolean = false): TextView =
        TextView(this).apply {
            this.text = text
            textSize = sizeSp
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    private fun circleDrawable(color: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
        setStroke(dp(4), COLOR_RED)
    }

    private fun buildDivider(): View = View(this).apply {
        setBackgroundColor(COLOR_RED)
        layoutParams = LinearLayout.LayoutParams(dp(3), -1)
    }

    private fun buildDriverPanel(): LinearLayout {
        leftPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(COLOR_BG)
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }

        // Header gọn đúng 1 dòng để nhường chiều cao cho bản đồ.
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(label("BẠCH HỔ DRIVE • LÁI XE", 16f, Color.WHITE, true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, dp(24), 1f))
        clockText = label("", 13f, COLOR_MUTED).apply { maxLines = 1 }
        header.addView(clockText, LinearLayout.LayoutParams(-2, dp(24)))
        leftPanel.addView(header, LinearLayout.LayoutParams(-1, dp(24)))

        weatherText = label("Thời tiết: đang chờ vị trí…", 12f, COLOR_MUTED).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        leftPanel.addView(weatherText, LinearLayout.LayoutParams(-1, dp(18)))

        val speedRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        speedText = label("0", 52f, Color.WHITE, true).apply {
            maxLines = 1
            includeFontPadding = false
        }
        speedRow.addView(speedText, LinearLayout.LayoutParams(-2, dp(60)))
        val unitCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        unitCol.addView(label("km/h", 16f, COLOR_MUTED, true).apply { maxLines = 1 },
            LinearLayout.LayoutParams(-1, dp(20)))
        limitText = label("Chưa có dữ liệu biển báo đoạn này", 13f, COLOR_AMBER, true).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        unitCol.addView(limitText, LinearLayout.LayoutParams(-1, dp(36)))
        speedRow.addView(unitCol, LinearLayout.LayoutParams(0, dp(60), 1f))
        leftPanel.addView(speedRow, LinearLayout.LayoutParams(-1, dp(60)))

        // Bản đồ + bong bóng tốc độ kéo thả. Chiều cao tối thiểu 130dp và
        // nhận toàn bộ phần còn lại, không bị các hàng cố định ép mất.
        val mapFrame = FrameLayout(this).apply {
            minimumHeight = dp(130)
            setBackgroundColor(Color.parseColor("#1B1B1F"))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1B1B1F"))
                setStroke(dp(1), Color.parseColor("#3A3A42"))
                cornerRadius = dp(8).toFloat()
            }
            clipToOutline = true
        }
        mapStatusText = label("Đang tải bản đồ OpenStreetMap…", 13f, COLOR_MUTED).apply {
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        mapWebView = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#1B1B1F"))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    mapStatusText.visibility = View.GONE
                    view.evaluateJavascript(
                        "if(window.mapReady) mapReady();", null
                    )
                    lastLocation?.let { loc ->
                        view.evaluateJavascript(
                            "if(window.setPos) setPos(${loc.latitude}, ${loc.longitude});", null
                        )
                    }
                }

                override fun onReceivedError(
                    view: WebView, request: WebResourceRequest, error: WebResourceError
                ) {
                    if (request.isForMainFrame) {
                        mapStatusText.text =
                            "Chưa tải được bản đồ. Kiểm tra mạng rồi mở lại app."
                        mapStatusText.visibility = View.VISIBLE
                    }
                }
            }
            loadDataWithBaseURL("https://www.openstreetmap.org/", MAP_HTML, "text/html", "UTF-8", null)
        }
        mapFrame.addView(mapWebView, FrameLayout.LayoutParams(-1, -1))
        mapFrame.addView(mapStatusText, FrameLayout.LayoutParams(-1, -2).apply {
            gravity = Gravity.BOTTOM
        })

        bubble = label("0", 26f, COLOR_TEXT, true).apply {
            gravity = Gravity.CENTER
            background = circleDrawable(Color.WHITE)
            visibility = if (prefs.getBoolean(KEY_BUBBLE, true)) View.VISIBLE else View.GONE
        }
        val bubbleSize = dp(76)
        val bubbleParams = FrameLayout.LayoutParams(bubbleSize, bubbleSize).apply {
            gravity = Gravity.TOP or Gravity.START
            leftMargin = prefs.getInt(KEY_BUBBLE_X, dp(12))
                .coerceAtLeast(0)
            topMargin = prefs.getInt(KEY_BUBBLE_Y, dp(12))
                .coerceAtLeast(0)
        }
        mapFrame.addView(bubble, bubbleParams)
        makeDraggable(bubble, mapFrame)
        leftPanel.addView(mapFrame, LinearLayout.LayoutParams(-1, 0, 1f).apply {
            topMargin = dp(4)
            bottomMargin = dp(4)
        })

        statusText = label("Đang chờ tín hiệu GPS…", 13f, COLOR_MUTED).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        leftPanel.addView(statusText, LinearLayout.LayoutParams(-1, dp(20)))

        // Ngưỡng cảnh báo dự phòng gọn 1 hàng thấp.
        val thresholdRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        thresholdRow.addView(label("Dự phòng: ", 12f, COLOR_MUTED).apply { maxLines = 1 },
            LinearLayout.LayoutParams(-2, dp(34)))
        for (value in intArrayOf(40, 50, 60, 80, 90)) {
            val btn = Button(this).apply {
                text = value.toString()
                textSize = 13f
                minWidth = 0
                minimumWidth = 0
                minHeight = 0
                minimumHeight = 0
                setPadding(dp(2), 0, dp(2), 0)
                setOnClickListener {
                    prefs.edit().putInt(KEY_THRESHOLD, value).apply()
                    refreshLimitLabel()
                    toast("Ngưỡng cảnh báo dự phòng: $value km/h")
                }
            }
            thresholdRow.addView(btn, LinearLayout.LayoutParams(0, dp(34), 1f))
        }
        leftPanel.addView(thresholdRow, LinearLayout.LayoutParams(-1, dp(34)))

        // Công tắc tính năng gọn 1 hàng thấp.
        val switchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        switchRow.addView(makeSwitch("Bong", KEY_BUBBLE, true) {
            bubble.visibility = if (it) View.VISIBLE else View.GONE
        }, LinearLayout.LayoutParams(0, dp(36), 1f))
        switchRow.addView(makeSwitch("Bíp", KEY_BEEP, true) { },
            LinearLayout.LayoutParams(0, dp(36), 1f))
        switchRow.addView(makeSwitch("Giọng", KEY_VOICE, false) { },
            LinearLayout.LayoutParams(0, dp(36), 1f))
        switchRow.addView(makeSwitch("Camera", KEY_CAMERA, true) { },
            LinearLayout.LayoutParams(0, dp(36), 1f))
        leftPanel.addView(switchRow, LinearLayout.LayoutParams(-1, dp(36)))

        return leftPanel
    }

    private fun makeSwitch(text: String, key: String, default: Boolean, onChange: (Boolean) -> Unit): Switch =
        Switch(this).apply {
            this.text = text
            textSize = 12f
            maxLines = 1
            minWidth = 0
            minimumWidth = 0
            setPadding(0, 0, 0, 0)
            setTextColor(Color.WHITE)
            isChecked = prefs.getBoolean(key, default)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean(key, checked).apply()
                onChange(checked)
            }
        }

    private fun makeDraggable(view: View, parent: FrameLayout) {
        var downX = 0f
        var downY = 0f
        var startLeft = 0
        var startTop = 0
        view.setOnTouchListener { v, event ->
            val params = v.layoutParams as FrameLayout.LayoutParams
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startLeft = params.leftMargin
                    startTop = params.topMargin
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val maxLeft = (parent.width - v.width).coerceAtLeast(0)
                    val maxTop = (parent.height - v.height).coerceAtLeast(0)
                    params.leftMargin = (startLeft + (event.rawX - downX).roundToInt())
                        .coerceIn(0, maxLeft)
                    params.topMargin = (startTop + (event.rawY - downY).roundToInt())
                        .coerceIn(0, maxTop)
                    v.layoutParams = params
                    true
                }
                MotionEvent.ACTION_UP -> {
                    prefs.edit()
                        .putInt(KEY_BUBBLE_X, params.leftMargin)
                        .putInt(KEY_BUBBLE_Y, params.topMargin)
                        .apply()
                    true
                }
                else -> false
            }
        }
    }

    private fun buildEntertainmentPanel(): LinearLayout {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(COLOR_PANEL)
            setPadding(dp(12), dp(8), dp(12), dp(10))
        }
        panel.addView(label("YOUTUBE • GHẾ PHỤ CỦA JIN", 21f, Color.WHITE, true))
        panel.addView(
            label("YouTube bản mobile xem ngay trong khung này, không cần đăng nhập. Tài xế không thao tác khi xe chạy.",
                13f, COLOR_MUTED)
        )

        // Thanh điều hướng của YouTube nhúng.
        val navRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        entertainmentBackButton = navButton("← Quay lại") {
            if (::entertainmentWebView.isInitialized && entertainmentWebView.canGoBack()) {
                entertainmentWebView.goBack()
            }
        }
        navRow.addView(entertainmentBackButton, LinearLayout.LayoutParams(0, dp(44), 1f))
        navRow.addView(navButton("Trang chủ YouTube") { openYouTubeHome() },
            LinearLayout.LayoutParams(0, dp(44), 1.35f))
        navRow.addView(navButton("Tải lại") {
            if (::entertainmentWebView.isInitialized) entertainmentWebView.reload()
        }, LinearLayout.LayoutParams(0, dp(44), 1f))
        navRow.addView(navButton("Mở YouTube app") { openYouTubeApp() },
            LinearLayout.LayoutParams(0, dp(44), 1.25f))
        panel.addView(navRow)

        entertainmentStatus = label("Đang mở YouTube…", 13f, COLOR_MUTED)
        entertainmentStatus.maxLines = 1
        panel.addView(entertainmentStatus)

        // Khung trình duyệt nhúng + lớp video toàn khung phải.
        val webFrame = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        entertainmentWebView = buildEntertainmentWebView()
        webFrame.addView(entertainmentWebView, FrameLayout.LayoutParams(-1, -1))
        fullscreenContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
        }
        webFrame.addView(fullscreenContainer, FrameLayout.LayoutParams(-1, -1))
        panel.addView(webFrame, LinearLayout.LayoutParams(-1, 0, 1f))

        openYouTubeHome()
        return panel
    }

    private fun navButton(text: String, onClick: () -> Unit): Button = Button(this).apply {
        this.text = text
        textSize = 15f
        setTextColor(Color.WHITE)
        background = GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setColor(Color.parseColor("#2A2A30"))
            setStroke(dp(1), COLOR_RED)
        }
        setOnClickListener { onClick() }
    }

    /**
     * Phương án dự phòng khi cần đăng nhập/tài khoản: thử mở YouTube app ở
     * cửa sổ kề bên (multi-window) để Bạch Hổ Drive vẫn hiện; máy không hỗ trợ
     * thì Android tự mở app như thường. Mặc định vẫn xem trong khung phải.
     */
    private fun openYouTubeApp() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com")).apply {
            setPackage("com.google.android.youtube")
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_MULTIPLE_TASK or
                    Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT
            )
        }
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com")))
            } catch (e2: ActivityNotFoundException) {
                toast("Máy chưa có YouTube app, vẫn xem trong khung này được.")
            }
        }
    }

    private fun openYouTubeHome() {
        exitFullscreenVideo()
        entertainmentStatus.text = "Đang mở YouTube trong khung ghế phụ…"
        entertainmentWebView.loadUrl(YOUTUBE_URL)
        updateEntertainmentNav()
    }

    private fun updateEntertainmentNav() {
        if (::entertainmentBackButton.isInitialized && ::entertainmentWebView.isInitialized) {
            entertainmentBackButton.isEnabled = entertainmentWebView.canGoBack()
            entertainmentBackButton.alpha = if (entertainmentBackButton.isEnabled) 1f else 0.45f
        }
    }

    private fun buildEntertainmentWebView(): WebView {
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)

        val webView = WebView(this)
        cookieManager.setAcceptThirdPartyCookies(webView, true)
        webView.setBackgroundColor(Color.BLACK)
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
            setSupportZoom(true)
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            // Giữ UA di động mặc định của WebView và mở bản mobile:
            // xem được ngay không cần đăng nhập, tránh bị đẩy sang
            // trang đăng nhập Google như UA máy tính trước đây.
        }
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView, request: WebResourceRequest
            ): Boolean = handleEntertainmentUrl(view, request.url.toString())

            @Deprecated("Giữ cho Android cũ")
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean =
                handleEntertainmentUrl(view, url)

            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                entertainmentStatus.text = "Đang tải: $url"
                updateEntertainmentNav()
            }

            override fun onPageFinished(view: WebView, url: String) {
                val title = view.title?.takeIf { it.isNotBlank() }
                entertainmentStatus.text = title ?: url
                CookieManager.getInstance().flush()
                updateEntertainmentNav()
            }
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                // Video HTML5 toàn màn hình nhưng chỉ trong khung phải.
                if (fullscreenView != null) {
                    callback.onCustomViewHidden()
                    return
                }
                fullscreenView = view
                fullscreenCallback = callback
                fullscreenContainer.addView(view, FrameLayout.LayoutParams(-1, -1))
                fullscreenContainer.visibility = View.VISIBLE
                entertainmentWebView.visibility = View.INVISIBLE
            }

            override fun onHideCustomView() {
                exitFullscreenVideo()
            }

            override fun onPermissionRequest(request: PermissionRequest) {
                // Chỉ cấp quyền phát nội dung bảo vệ (DRM) cho YouTube;
                // không cấp camera/micro.
                val allowed = request.resources.filter {
                    it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID
                }.toTypedArray()
                if (allowed.isNotEmpty()) request.grant(allowed) else request.deny()
            }
        }
        return webView
    }

    /**
     * Mọi liên kết đều ở lại trong khung phải. Liên kết http/https tải tại chỗ;
     * liên kết intent/market/app-scheme bị chặn (chỉ lấy trang web dự phòng nếu có),
     * tuyệt đối không mở app ngoài.
     */
    private fun handleEntertainmentUrl(view: WebView, url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        if (lower.contains("accounts.google.com") ||
            lower.contains("youtube.com/signin") ||
            lower.contains("youtube.com/accounts")
        ) {
            // Không đưa vào trang đăng nhập trong WebView (Google chặn vì
            // bảo mật). Xem không đăng nhập trong khung; cần tài khoản thì
            // bấm nút "Mở YouTube app".
            entertainmentStatus.text =
                "Xem YouTube không cần đăng nhập. Cần tài khoản thì bấm Mở YouTube app."
            if (!lower.contains("m.youtube.com")) view.loadUrl(YOUTUBE_URL)
            return true
        }
        return when {
            lower.startsWith("http://") || lower.startsWith("https://") -> {
                view.loadUrl(url)
                true
            }
            lower.startsWith("intent://") -> {
                val fallback = Regex("""S\\.browser_fallback_url=([^;]+)""")
                    .find(url)?.groupValues?.get(1)
                    ?.let { java.net.URLDecoder.decode(it, "UTF-8") }
                if (fallback != null &&
                    (fallback.startsWith("http://") || fallback.startsWith("https://"))
                ) {
                    view.loadUrl(fallback)
                } else {
                    toast("Giữ xem YouTube trong khung này. Cần đăng nhập thì bấm Mở YouTube app.")
                }
                true
            }
            lower.startsWith("about:") || lower.startsWith("data:") -> false
            else -> {
                toast("Vẫn xem YouTube trong khung này. Cần đăng nhập thì bấm Mở YouTube app.")
                true
            }
        }
    }

    private fun exitFullscreenVideo() {
        val view = fullscreenView ?: return
        fullscreenContainer.removeView(view)
        fullscreenContainer.visibility = View.GONE
        if (::entertainmentWebView.isInitialized) entertainmentWebView.visibility = View.VISIBLE
        fullscreenView = null
        val callback = fullscreenCallback
        fullscreenCallback = null
        callback?.onCustomViewHidden()
    }

    @Deprecated("Dùng nút Back hệ thống cho lịch sử WebView YouTube")
    override fun onBackPressed() {
        when {
            fullscreenView != null -> exitFullscreenVideo()
            ::entertainmentWebView.isInitialized && entertainmentWebView.canGoBack() ->
                entertainmentWebView.goBack()
            else -> super.onBackPressed()
        }
    }

    // ---------- GPS & cảnh báo ----------

    private fun threshold(): Int = prefs.getInt(KEY_THRESHOLD, 60)
    private fun effectiveLimit(): Int = roadLimit ?: threshold()
    private fun isOverspeed(): Boolean =
        !isStationary && !gpsWeak && speedKmh > effectiveLimit() + 2

    private fun refreshLimitLabel() {
        val road = roadLimit
        limitText.text = if (road != null) {
            val source = roadLimitSource?.takeIf { it.isNotBlank() }
            "Giới hạn biển báo đoạn này: $road km/h" +
                if (source != null) " (OSM: $source)" else " (OSM)"
        } else {
            "Chưa có dữ liệu biển báo đoạn này\nNgưỡng dự phòng: ${threshold()} km/h"
        }
    }

    private fun ensureLocationPermission() {
        val fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
        if (fine == PackageManager.PERMISSION_GRANTED) {
            startLocationUpdates()
        } else {
            requestPermissions(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ), REQ_LOCATION
            )
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_LOCATION &&
            grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
        ) {
            startLocationUpdates()
        } else {
            statusText.text = "Chưa cấp quyền vị trí. Vào Cài đặt > Ứng dụng > Bạch Hổ Drive > Quyền để bật Vị trí."
        }
    }

    private fun startLocationUpdates() {
        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager
        try {
            locationManager?.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 2f, this)
        } catch (e: SecurityException) {
            statusText.text = "Không có quyền GPS."
        } catch (e: IllegalArgumentException) {
            // Thiết bị không có GPS provider, dùng network bên dưới.
        }
        try {
            locationManager?.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 2000L, 5f, this)
        } catch (e: Exception) {
            // Bỏ qua nếu không có network provider.
        }
        statusText.text = "Đang chờ tín hiệu GPS…"
    }

    override fun onLocationChanged(location: Location) {
        // Bỏ mẫu cũ/mẫu lỗi thời gian.
        val ageMs = (SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1_000_000
        if (ageMs > 5_000) return

        val accuracy = if (location.hasAccuracy()) location.accuracy else 999f
        gpsWeak = accuracy > 35f
        val prev = lastLocation
        val dtSec = if (prev != null) (location.time - prev.time) / 1000.0 else 0.0
        if (prev != null && dtSec in 0.0..0.35) return // mẫu trùng/quá dày

        val displacement = if (prev != null) prev.distanceTo(location).toDouble() else 0.0
        val prevAccuracy = if (prev?.hasAccuracy() == true) prev.accuracy else accuracy
        // Vùng nhiễu: dịch chuyển nhỏ hơn sai số GPS thì coi như chưa di chuyển thật.
        val noiseRadius = max(7.0, 0.75 * (accuracy + prevAccuracy))
        val impliedKmh = if (prev != null && dtSec > 0.35) displacement / dtSec * 3.6 else 0.0
        val reportedKmh = if (location.hasSpeed()) location.speed * 3.6 else impliedKmh

        // Mốc đứng yên: GPS trôi quanh một điểm thì khoảng cách tới mốc
        // luôn nhỏ; xe lăn bánh chậm thật thì khoảng cách này lớn dần.
        if (isStationary && stationaryAnchor == null) stationaryAnchor = prev ?: location
        val anchor = stationaryAnchor
        val cumulative = anchor?.distanceTo(location)?.toDouble() ?: 0.0
        val anchorAccuracy = if (anchor?.hasAccuracy() == true) anchor.accuracy else accuracy
        val sustainedMove = cumulative > max(12.0, 0.8 * (accuracy + anchorAccuracy))
        // Dịch chuyển nhỏ hơn vùng nhiễu và chưa đi xa khỏi mốc đứng yên
        // thì là trôi/nhiễu, dù GPS báo tốc độ cao cũng không cho nhảy số.
        val stationaryCandidate = accuracy > 50f ||
            reportedKmh < 4.0 ||
            (isStationary && prev != null && displacement <= noiseRadius && !sustainedMove &&
                (reportedKmh < 15.0 || impliedKmh < 15.0)) ||
            (prev == null && reportedKmh < 12.0)

        if (stationaryCandidate) {
            movingSamples = 0
            smoothedSpeedKmh *= 0.35
            if (smoothedSpeedKmh < 5.0) {
                smoothedSpeedKmh = 0.0
                isStationary = true
            }
        } else {
            // Tốc độ thô: ưu tiên tốc độ GPS khi độ chính xác tốt,
            // đối chiếu với dịch chuyển thật để loại mẫu nhảy vọt.
            var rawKmh = if (accuracy <= 30f && location.hasSpeed()) reportedKmh else impliedKmh
            if (prev != null && dtSec in 0.35..3.0 && displacement > noiseRadius) {
                // Nếu tốc độ báo cao hơn hẳn dịch chuyển thật thì tin dịch chuyển.
                rawKmh = min(rawKmh, max(impliedKmh, reportedKmh * 0.6))
            }
            // Chặn nhảy tốc độ phi thực tế do một mẫu nhiễu.
            val maxDelta = 18.0 * max(dtSec, 1.0)
            rawKmh = rawKmh.coerceIn(
                max(0.0, smoothedSpeedKmh - maxDelta),
                smoothedSpeedKmh + maxDelta
            )
            movingSamples++
            // Đang đứng yên mà tốc độ còn thấp: cần 2 mẫu liên tiếp mới hiện,
            // tránh GPS trôi trong nhà báo vài km/h. Xe chạy nhanh hiện ngay.
            if (!isStationary || movingSamples >= 2 || rawKmh >= 15.0) {
                val alpha = if (dtSec > 3.0 || smoothedSpeedKmh == 0.0) 0.75 else 0.45
                smoothedSpeedKmh += (rawKmh - smoothedSpeedKmh) * alpha
                if (smoothedSpeedKmh >= 5.0) {
                    isStationary = false
                    stationaryAnchor = null
                }
            }
        }

        speedKmh = if (isStationary || smoothedSpeedKmh < 5.0) 0
            else smoothedSpeedKmh.roundToInt()
        if (speedKmh == 0) isStationary = true
        lastLocation = location

        speedText.text = speedKmh.toString()
        bubble.text = speedKmh.toString()
        mapWebView.evaluateJavascript(
            "if(window.setPos) setPos(${location.latitude}, ${location.longitude});", null
        )

        val now = System.currentTimeMillis()
        val movedSinceFetch = lastRoadFetchLocation?.distanceTo(location) ?: Float.MAX_VALUE
        if (now - lastRoadFetchAt > 12_000 || movedSinceFetch > 150f) {
            lastRoadFetchAt = now
            lastRoadFetchLocation = location
            val bearing = if (location.hasBearing() && speedKmh >= 8) location.bearing else null
            fetchRoadInfo(location.latitude, location.longitude, bearing)
        }
        if (now - lastWeatherFetchAt > 15 * 60_000) {
            lastWeatherFetchAt = now
            fetchWeather(location.latitude, location.longitude)
        }
        updateWarnings(now)
    }

    private fun updateWarnings(now: Long) {
        val cameraDist = cameraDistanceM
        val cameraWarn = prefs.getBoolean(KEY_CAMERA, true) &&
            cameraDist != null && cameraDist <= 800

        statusText.text = when {
            isOverspeed() && roadLimit != null ->
                "⚠ QUÁ TỐC ĐỘ! Giới hạn biển báo ${roadLimit} km/h"
            isOverspeed() ->
                "⚠ Vượt ngưỡng dự phòng ${threshold()} km/h (chưa có dữ liệu biển báo đoạn này)"
            gpsWeak -> "GPS yếu • tốc độ có thể chưa chính xác"
            isStationary -> "Đang đứng yên • GPS đã lọc trôi"
            cameraWarn -> "📷 Camera tốc độ phía trước khoảng $cameraDist m"
            cameraDist != null -> "Camera gần nhất khoảng $cameraDist m (dữ liệu OSM)"
            else -> "GPS tốt • Chưa có dữ liệu camera đoạn này"
        }
        statusText.setTextColor(if (isOverspeed() || cameraWarn) COLOR_AMBER else COLOR_MUTED)

        if (isOverspeed()) {
            if (prefs.getBoolean(KEY_BEEP, true) && now - lastBeepAt > 3_000) {
                lastBeepAt = now
                tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 250)
            }
            if (prefs.getBoolean(KEY_VOICE, false) && now - lastVoiceAt > 15_000) {
                lastVoiceAt = now
                speak(
                    if (roadLimit != null)
                        "Quá tốc độ. Giới hạn biển báo ${roadLimit} ki lô mét giờ."
                    else
                        "Vượt ngưỡng dự phòng ${threshold()} ki lô mét giờ."
                )
            }
        }
        if (cameraWarn && prefs.getBoolean(KEY_VOICE, false) && now - lastCameraVoiceAt > 60_000) {
            lastCameraVoiceAt = now
            speak("Phía trước có camera tốc độ, khoảng $cameraDist mét.")
        }
    }

    // ---------- Dữ liệu miễn phí: Overpass (OSM) & Open-Meteo ----------

    private data class RoadCandidate(
        val score: Double,
        val distanceM: Double,
        val limit: Int?,
        val source: String?
    )

    private fun fetchRoadInfo(lat: Double, lon: Double, bearing: Float?) {
        Thread {
            try {
                // Lấy các đoạn đường có thể lái xe quanh xe kèm hình học để chọn
                // đúng đoạn gần nhất/đúng hướng, không lấy bừa giới hạn của
                // đường song song gần đó. Chỉ dữ liệu miễn phí OpenStreetMap.
                val query = """
                    [out:json][timeout:15];
                    (
                      way(around:80,$lat,$lon)["highway"~"^(motorway|trunk|primary|secondary|tertiary|unclassified|residential|living_street|service|motorway_link|trunk_link|primary_link|secondary_link|tertiary_link)$"];
                    );
                    out geom tags 40;
                    node(around:2000,$lat,$lon)["highway"="speed_camera"];
                    out body 20;
                    node(around:2000,$lat,$lon)["enforcement"="maxspeed"];
                    out body 20;
                """.trimIndent()
                val body = httpPost(
                    "https://overpass-api.de/api/interpreter",
                    "data=" + URLEncoder.encode(query, "UTF-8")
                )
                val candidate = pickNearestRoad(body, lat, lon, bearing)
                val nearest = nearestCameraDistance(body, lat, lon)
                runOnUiThread {
                    // Chỉ nhận giới hạn của đoạn gần nhất khi đủ gần; đoạn gần
                    // nhất không có dữ liệu thì báo chưa có, không mượn số của
                    // đường khác và không bịa giới hạn.
                    if (candidate != null && candidate.distanceM <= 40.0) {
                        roadLimit = candidate.limit
                        roadLimitSource = candidate.source
                    } else {
                        roadLimit = null
                        roadLimitSource = null
                    }
                    cameraDistanceM = nearest
                    refreshLimitLabel()
                    updateWarnings(System.currentTimeMillis())
                }
            } catch (e: Exception) {
                // Mất mạng/quá tải: giữ nguyên dữ liệu cũ, không bịa số.
            }
        }.start()
    }

    private fun pickNearestRoad(
        body: String, lat: Double, lon: Double, bearing: Float?
    ): RoadCandidate? {
        var best: RoadCandidate? = null
        // Tách từng phần tử way trong JSON Overpass.
        val chunks = body.split("\"type\":\"way\"").drop(1)
        for (chunk in chunks) {
            val geometry = Regex(
                "\"lat\"\\s*:\\s*(-?[0-9.]+)\\s*,\\s*\"lon\"\\s*:\\s*(-?[0-9.]+)"
            ).findAll(chunk.substringBefore("\"tags\""))
                .mapNotNull {
                    val la = it.groupValues[1].toDoubleOrNull()
                    val lo = it.groupValues[2].toDoubleOrNull()
                    if (la != null && lo != null) la to lo else null
                }.toList()
            if (geometry.size < 2) continue

            var bestDist = Double.MAX_VALUE
            var segmentBearing: Double? = null
            for (i in 0 until geometry.size - 1) {
                val (d, b) = pointToSegment(lat, lon, geometry[i], geometry[i + 1])
                if (d < bestDist) {
                    bestDist = d
                    segmentBearing = b
                }
            }
            if (bestDist > 80.0) continue

            // Phạt điểm nếu hướng đoạn đường lệch hướng xe chạy (đường song song).
            var score = bestDist
            if (bearing != null && segmentBearing != null) {
                val diff = angleDiff180(bearing.toDouble(), segmentBearing)
                score += diff * 0.35
            }

            val tags = chunk.substringAfter("\"tags\"", "")
            fun tag(name: String): String? =
                Regex("\"" + Regex.escape(name) + "\"\\s*:\\s*\"([^\"]*)\"")
                    .find(tags)?.groupValues?.get(1)

            // Hướng đi so với chiều vẽ đoạn đường để chọn forward/backward.
            val aligned = if (bearing != null && segmentBearing != null) {
                angleDiff(bearing.toDouble(), segmentBearing) <= 90.0
            } else true
            val directional = if (aligned) tag("maxspeed:forward") else tag("maxspeed:backward")
            val conditional = conditionalLimit(
                if (aligned) tag("maxspeed:forward:conditional") else tag("maxspeed:backward:conditional")
            ) ?: conditionalLimit(tag("maxspeed:conditional"))
            val limit = conditional ?: parseMaxspeed(directional) ?: parseMaxspeed(tag("maxspeed"))
            val source = listOfNotNull(
                tag("source:maxspeed"), tag("traffic_sign"), tag("maxspeed:type")
            ).firstOrNull { it.isNotBlank() }

            val candidate = RoadCandidate(score, bestDist, limit, source)
            if (best == null || candidate.score < best.score) best = candidate
        }
        return best
    }

    /** Đọc maxspeed dạng "50", "50 km/h", "30 mph". Mã vùng như "VN:urban" trả null, không tự suy số. */
    private fun parseMaxspeed(value: String?): Int? {
        val v = value?.trim()?.lowercase(Locale.US) ?: return null
        val number = Regex("^(\\d+(?:\\.\\d+)?)").find(v)?.groupValues?.get(1)?.toDoubleOrNull()
            ?: return null
        val kmh = if (v.contains("mph")) number * 1.60934 else number
        return kmh.roundToInt().takeIf { it in 5..200 }
    }

    /**
     * Giới hạn có điều kiện đơn giản dạng "50 @ (Mo-Fr 07:00-09:00)".
     * Chỉ áp dụng khi đọc chắc chắn ngày/giờ; không chắc thì bỏ qua.
     */
    private fun conditionalLimit(value: String?): Int? {
        val v = value?.trim() ?: return null
        val match = Regex(
            "^(\\d+(?:\\.\\d+)?(?:\\s*mph)?)\\s*@\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE
        ).find(v) ?: return null
        val condition = match.groupValues[2]
        val time = Regex("(\\d{1,2}):(\\d{2})\\s*-\\s*(\\d{1,2}):(\\d{2})").find(condition)
            ?: return null
        val cal = Calendar.getInstance()
        val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val startMin = time.groupValues[1].toInt() * 60 + time.groupValues[2].toInt()
        val endMin = time.groupValues[3].toInt() * 60 + time.groupValues[4].toInt()
        val inTime = if (startMin <= endMin) nowMin in startMin until endMin
            else nowMin >= startMin || nowMin < endMin
        if (!inTime) return null

        val days = mapOf(
            "mo" to Calendar.MONDAY, "tu" to Calendar.TUESDAY, "we" to Calendar.WEDNESDAY,
            "th" to Calendar.THURSDAY, "fr" to Calendar.FRIDAY, "sa" to Calendar.SATURDAY,
            "su" to Calendar.SUNDAY
        )
        val dayTokens = Regex("(Mo|Tu|We|Th|Fr|Sa|Su)(?:\\s*-\\s*(Mo|Tu|We|Th|Fr|Sa|Su))?",
            RegexOption.IGNORE_CASE).findAll(condition).toList()
        if (dayTokens.isNotEmpty()) {
            val today = cal.get(Calendar.DAY_OF_WEEK)
            val order = listOf(
                Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY,
                Calendar.FRIDAY, Calendar.SATURDAY, Calendar.SUNDAY
            )
            val applies = dayTokens.any { token ->
                val from = days[token.groupValues[1].lowercase(Locale.US)]
                val to = days[token.groupValues[2].lowercase(Locale.US)]
                when {
                    from == null -> false
                    to == null -> today == from
                    else -> {
                        val fi = order.indexOf(from)
                        val ti = order.indexOf(to)
                        val di = order.indexOf(today)
                        if (fi <= ti) di in fi..ti else di >= fi || di <= ti
                    }
                }
            }
            if (!applies) return null
        }
        return parseMaxspeed(match.groupValues[1])
    }

    private fun nearestCameraDistance(body: String, lat: Double, lon: Double): Int? {
        var nearest: Int? = null
        val chunks = body.split("\"type\":\"node\"").drop(1)
        for (chunk in chunks) {
            val tags = chunk.substringAfter("\"tags\"", "")
            if (!tags.contains("speed_camera") && !tags.contains("\"enforcement\"")) continue
            val match = Regex(
                "\"lat\"\\s*:\\s*(-?[0-9.]+)\\s*,\\s*\"lon\"\\s*:\\s*(-?[0-9.]+)"
            ).find(chunk.substringBefore("\"tags\"")) ?: continue
            val camLat = match.groupValues[1].toDoubleOrNull() ?: continue
            val camLon = match.groupValues[2].toDoubleOrNull() ?: continue
            val result = FloatArray(1)
            Location.distanceBetween(lat, lon, camLat, camLon, result)
            val dist = result[0].roundToInt()
            if (nearest == null || dist < nearest) nearest = dist
        }
        return nearest
    }

    /** Khoảng cách từ điểm tới đoạn thẳng (mét) và hướng của đoạn (độ). */
    private fun pointToSegment(
        lat: Double, lon: Double, a: Pair<Double, Double>, b: Pair<Double, Double>
    ): Pair<Double, Double> {
        val metersPerDegLat = 111_320.0
        val metersPerDegLon = 111_320.0 * cos(Math.toRadians(lat))
        val ax = (a.second - lon) * metersPerDegLon
        val ay = (a.first - lat) * metersPerDegLat
        val bx = (b.second - lon) * metersPerDegLon
        val by = (b.first - lat) * metersPerDegLat
        val dx = bx - ax
        val dy = by - ay
        val lengthSq = dx * dx + dy * dy
        val t = if (lengthSq == 0.0) 0.0 else
            (((0 - ax) * dx + (0 - ay) * dy) / lengthSq).coerceIn(0.0, 1.0)
        val px = ax + t * dx
        val py = ay + t * dy
        val dist = sqrt(px * px + py * py)
        var bearingDeg = Math.toDegrees(atan2(dx, dy))
        if (bearingDeg < 0) bearingDeg += 360.0
        return dist to bearingDeg
    }

    private fun angleDiff(a: Double, b: Double): Double {
        var d = abs(a - b) % 360.0
        if (d > 180.0) d = 360.0 - d
        return d
    }

    private fun angleDiff180(a: Double, b: Double): Double {
        val d = angleDiff(a, b)
        return min(d, 180.0 - d)
    }

    private fun fetchWeather(lat: Double, lon: Double) {
        Thread {
            try {
                val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                    "&current=temperature_2m,relative_humidity_2m,weather_code&timezone=auto"
                val body = httpGet(url)
                val temp = Regex(""""temperature_2m"\\s*:\\s*([0-9.]+)""")
                    .find(body)?.groupValues?.get(1)?.toDoubleOrNull()
                val humidity = Regex(""""relative_humidity_2m"\\s*:\\s*(\\d+)""")
                    .find(body)?.groupValues?.get(1)
                if (temp != null) {
                    runOnUiThread {
                        weatherText.text =
                            "Thời tiết: ${temp.roundToInt()}°C" +
                                (if (humidity != null) " • Ẩm $humidity%" else "") +
                                " (Open-Meteo)"
                    }
                }
            } catch (e: Exception) {
                // Bỏ qua, thời tiết là phần phụ.
            }
        }.start()
    }

    private fun httpGet(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        conn.setRequestProperty("User-Agent", "BachHoDrive/1.2 (Android)")
        return conn.inputStream.bufferedReader().use { it.readText() }
    }

    private fun httpPost(url: String, body: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.connectTimeout = 10_000
        conn.readTimeout = 20_000
        conn.setRequestProperty("User-Agent", "BachHoDrive/1.2 (Android)")
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        return conn.inputStream.bufferedReader().use { it.readText() }
    }

    // ---------- Giọng nói & vòng đời ----------

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = tts?.setLanguage(Locale("vi", "VN"))
            ttsReady = result != TextToSpeech.LANG_MISSING_DATA &&
                result != TextToSpeech.LANG_NOT_SUPPORTED
        }
    }

    private fun speak(text: String) {
        if (ttsReady) {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "bach-ho-drive")
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    override fun onPause() {
        if (::entertainmentWebView.isInitialized) entertainmentWebView.onPause()
        CookieManager.getInstance().flush()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (::entertainmentWebView.isInitialized) entertainmentWebView.onResume()
    }

    override fun onDestroy() {
        handler.removeCallbacks(clockRunnable)
        handler.removeCallbacks(blinkRunnable)
        try {
            locationManager?.removeUpdates(this)
        } catch (e: Exception) {
            // Bỏ qua khi đóng app.
        }
        tts?.shutdown()
        tone?.release()
        mapWebView.destroy()
        if (::entertainmentWebView.isInitialized) {
            exitFullscreenVideo()
            (entertainmentWebView.parent as? ViewGroup)?.removeView(entertainmentWebView)
            entertainmentWebView.destroy()
        }
        super.onDestroy()
    }

    companion object {
        private const val REQ_LOCATION = 1001
        private const val KEY_THRESHOLD = "threshold"
        private const val KEY_BUBBLE = "bubble"
        private const val KEY_BEEP = "beep"
        private const val KEY_VOICE = "voice"
        private const val KEY_CAMERA = "camera"
        private const val KEY_BUBBLE_X = "bubble_x"
        private const val KEY_BUBBLE_Y = "bubble_y"

        private val COLOR_BG = Color.parseColor("#0B0B0D")
        private val COLOR_PANEL = Color.parseColor("#16161A")
        private val COLOR_RED = Color.parseColor("#D71920")
        private val COLOR_ALERT = Color.parseColor("#B00020")
        private val COLOR_AMBER = Color.parseColor("#FFB300")
        private val COLOR_MUTED = Color.parseColor("#B9B9C0")
        private val COLOR_TEXT = Color.parseColor("#111111")

        private const val YOUTUBE_URL = "https://m.youtube.com/"

        private const val MAP_HTML = """
<!DOCTYPE html>
<html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<link rel="stylesheet" href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css">
<style>
html,body,#map{height:100%;width:100%;margin:0;background:#1b1b1f}
#msg{position:absolute;left:8px;right:8px;bottom:8px;z-index:1000;
 color:#ddd;background:rgba(0,0,0,.65);padding:6px 8px;border-radius:6px;
 font:13px sans-serif;text-align:center}
.leaflet-container{background:#1b1b1f}
</style>
</head><body><div id="map"></div><div id="msg">Đang tải bản đồ OpenStreetMap…</div>
<script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script>
<script>
var map = null, marker = null, pendingPos = null, tileErrors = 0;
function showMsg(t){ var m=document.getElementById('msg'); m.textContent=t; m.style.display='block'; }
function hideMsg(){ document.getElementById('msg').style.display='none'; }
function initMap(){
  if (typeof L === 'undefined') {
    showMsg('Chưa tải được thư viện bản đồ. Kiểm tra mạng rồi mở lại app.');
    return;
  }
  map = L.map('map', {zoomControl:false, attributionControl:true})
    .setView([16.4637, 107.5909], 15);
  var tiles = L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
    maxZoom: 19,
    attribution: '&copy; OpenStreetMap contributors'
  });
  tiles.on('tileerror', function(){
    tileErrors++;
    if (tileErrors >= 4) showMsg('Bản đồ tải chậm/lỗi mạng. Vị trí GPS vẫn được cập nhật.');
  });
  tiles.on('load', function(){ tileErrors = 0; hideMsg(); });
  tiles.addTo(map);
  setTimeout(function(){ if(map) map.invalidateSize(); }, 100);
  setTimeout(function(){ if(map) map.invalidateSize(); }, 600);
  if (pendingPos) setPos(pendingPos[0], pendingPos[1]);
}
function setPos(lat, lon) {
  pendingPos = [lat, lon];
  if (!map) return;
  if (!marker) { marker = L.marker([lat, lon]).addTo(map); }
  marker.setLatLng([lat, lon]);
  map.panTo([lat, lon], {animate:false});
}
function mapReady(){ if(map) map.invalidateSize(); }
window.setPos = setPos;
window.mapReady = mapReady;
window.addEventListener('resize', function(){ if(map) map.invalidateSize(); });
initMap();
</script></body></html>
"""
    }
}
