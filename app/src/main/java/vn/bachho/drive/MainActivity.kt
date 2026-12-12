package vn.bachho.drive

import android.Manifest
import android.app.Activity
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
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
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
import kotlin.math.roundToInt

/**
 * Bạch Hổ Drive — màn hình chia đôi cho Samsung DeX.
 * Trái: lái xe (GPS, bong bóng tốc độ, cảnh báo quá tốc độ/camera, bản đồ OSM).
 * Phải: giải trí cho ghế phụ.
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
    private lateinit var leftPanel: LinearLayout

    private var locationManager: LocationManager? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var tone: ToneGenerator? = null

    private var speedKmh = 0
    private var roadLimit: Int? = null
    private var cameraDistanceM: Int? = null
    private var lastLocation: Location? = null
    private var lastRoadFetchAt = 0L
    private var lastWeatherFetchAt = 0L
    private var lastBeepAt = 0L
    private var lastVoiceAt = 0L
    private var lastCameraVoiceAt = 0L
    private var blinkOn = false

    private val handler = Handler(Looper.getMainLooper())
    private val clockRunnable = object : Runnable {
        override fun run() {
            val fmt = SimpleDateFormat("HH:mm:ss  •  dd/MM/yyyy", Locale("vi", "VN"))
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
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }

        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        header.addView(label("BẠCH HỔ DRIVE • LÁI XE", 20f, Color.WHITE, true),
            LinearLayout.LayoutParams(0, -2, 1f))
        clockText = label("", 15f, COLOR_MUTED)
        header.addView(clockText)
        leftPanel.addView(header)

        weatherText = label("Thời tiết: đang chờ vị trí…", 14f, COLOR_MUTED)
        leftPanel.addView(weatherText)

        val speedRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        speedText = label("0", 76f, Color.WHITE, true)
        speedRow.addView(speedText)
        val unitCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        unitCol.addView(label("km/h", 20f, COLOR_MUTED, true))
        limitText = label("Giới hạn: ${threshold()} (tự chọn)", 16f, COLOR_AMBER, true)
        unitCol.addView(limitText)
        speedRow.addView(unitCol)
        leftPanel.addView(speedRow)

        // Bản đồ + bong bóng tốc độ kéo thả
        val mapFrame = FrameLayout(this)
        mapWebView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = WebViewClient()
            loadDataWithBaseURL("https://www.openstreetmap.org/", MAP_HTML, "text/html", "UTF-8", null)
        }
        mapFrame.addView(mapWebView, FrameLayout.LayoutParams(-1, -1))

        bubble = label("0", 30f, COLOR_TEXT, true).apply {
            gravity = Gravity.CENTER
            background = circleDrawable(Color.WHITE)
            visibility = if (prefs.getBoolean(KEY_BUBBLE, true)) View.VISIBLE else View.GONE
        }
        val bubbleSize = dp(92)
        val bubbleParams = FrameLayout.LayoutParams(bubbleSize, bubbleSize).apply {
            gravity = Gravity.TOP or Gravity.START
            leftMargin = prefs.getInt(KEY_BUBBLE_X, dp(16))
            topMargin = prefs.getInt(KEY_BUBBLE_Y, dp(16))
        }
        mapFrame.addView(bubble, bubbleParams)
        makeDraggable(bubble, mapFrame)
        leftPanel.addView(mapFrame, LinearLayout.LayoutParams(-1, 0, 1f))

        statusText = label("Đang chờ tín hiệu GPS…", 15f, COLOR_MUTED)
        leftPanel.addView(statusText)

        // Ngưỡng cảnh báo thủ công
        val thresholdRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        thresholdRow.addView(label("Ngưỡng: ", 15f, COLOR_MUTED))
        for (value in intArrayOf(40, 50, 60, 80, 90)) {
            val btn = Button(this).apply {
                text = value.toString()
                textSize = 15f
                setOnClickListener {
                    prefs.edit().putInt(KEY_THRESHOLD, value).apply()
                    refreshLimitLabel()
                    toast("Ngưỡng cảnh báo: $value km/h")
                }
            }
            thresholdRow.addView(btn, LinearLayout.LayoutParams(0, -2, 1f))
        }
        leftPanel.addView(thresholdRow)

        // Công tắc tính năng
        val switchRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        switchRow.addView(makeSwitch("Bong bóng", KEY_BUBBLE, true) {
            bubble.visibility = if (it) View.VISIBLE else View.GONE
        }, LinearLayout.LayoutParams(0, -2, 1f))
        switchRow.addView(makeSwitch("Tiếng bíp", KEY_BEEP, true) { },
            LinearLayout.LayoutParams(0, -2, 1f))
        switchRow.addView(makeSwitch("Giọng nói", KEY_VOICE, false) { },
            LinearLayout.LayoutParams(0, -2, 1f))
        switchRow.addView(makeSwitch("Camera", KEY_CAMERA, true) { },
            LinearLayout.LayoutParams(0, -2, 1f))
        leftPanel.addView(switchRow)

        return leftPanel
    }

    private fun makeSwitch(text: String, key: String, default: Boolean, onChange: (Boolean) -> Unit): Switch =
        Switch(this).apply {
            this.text = text
            textSize = 14f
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
            setPadding(dp(16), dp(10), dp(16), dp(12))
        }
        panel.addView(label("GIẢI TRÍ • GHẾ PHỤ CỦA JIN", 22f, Color.WHITE, true))
        panel.addView(label("Bấm để mở ứng dụng đã cài trên máy. Tài xế không thao tác khi xe chạy.",
            14f, COLOR_MUTED))

        val apps = listOf(
            AppButton("YouTube", listOf("com.google.android.youtube"), "https://www.youtube.com"),
            AppButton("YouTube Kids", listOf("com.google.android.apps.youtube.kids"),
                "https://www.youtubekids.com"),
            AppButton("YouTube Music", listOf("com.google.android.apps.youtube.music"),
                "https://music.youtube.com"),
            AppButton("Spotify", listOf("com.spotify.music"), "https://open.spotify.com"),
            AppButton("Netflix", listOf("com.netflix.mediaclient"), "https://www.netflix.com"),
            AppButton("TikTok", listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"),
                "https://www.tiktok.com")
        )
        var row: LinearLayout? = null
        apps.forEachIndexed { index, app ->
            if (index % 2 == 0) {
                row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                panel.addView(row, LinearLayout.LayoutParams(-1, 0, 1f))
            }
            val btn = Button(this).apply {
                text = app.name
                textSize = 24f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.WHITE)
                background = GradientDrawable().apply {
                    cornerRadius = dp(18).toFloat()
                    setColor(COLOR_RED)
                }
                setOnClickListener { openApp(app) }
            }
            val params = LinearLayout.LayoutParams(0, -1, 1f).apply {
                setMargins(dp(6), dp(6), dp(6), dp(6))
            }
            row?.addView(btn, params)
        }
        return panel
    }

    private data class AppButton(val name: String, val packages: List<String>, val webUrl: String)

    private fun openApp(app: AppButton) {
        for (pkg in app.packages) {
            val intent = packageManager.getLaunchIntentForPackage(pkg)
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(intent)
                return
            }
        }
        // Chưa cài app: mở bản web chính thức.
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(app.webUrl)))
        } catch (e: Exception) {
            toast("Không mở được ${app.name}")
        }
    }

    // ---------- GPS & cảnh báo ----------

    private fun threshold(): Int = prefs.getInt(KEY_THRESHOLD, 60)
    private fun effectiveLimit(): Int = roadLimit ?: threshold()
    private fun isOverspeed(): Boolean = speedKmh > effectiveLimit() + 2

    private fun refreshLimitLabel() {
        val road = roadLimit
        limitText.text = if (road != null) "Giới hạn đường: $road km/h (OSM)"
        else "Giới hạn: ${threshold()} km/h (tự chọn, chưa có dữ liệu đoạn này)"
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
        val prev = lastLocation
        speedKmh = when {
            location.hasSpeed() -> (location.speed * 3.6f).roundToInt()
            prev != null && location.time > prev.time -> {
                val meters = prev.distanceTo(location)
                val seconds = (location.time - prev.time) / 1000.0
                if (seconds > 0) (meters / seconds * 3.6).roundToInt() else 0
            }
            else -> 0
        }.coerceAtLeast(0)
        lastLocation = location

        speedText.text = speedKmh.toString()
        bubble.text = speedKmh.toString()
        mapWebView.evaluateJavascript(
            "if(window.setPos) setPos(${location.latitude}, ${location.longitude});", null
        )

        val now = System.currentTimeMillis()
        if (now - lastRoadFetchAt > 20_000) {
            lastRoadFetchAt = now
            fetchRoadInfo(location.latitude, location.longitude)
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
            isOverspeed() -> "⚠ QUÁ TỐC ĐỘ! Giới hạn ${effectiveLimit()} km/h"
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
                speak("Quá tốc độ. Giới hạn ${effectiveLimit()} ki lô mét giờ.")
            }
        }
        if (cameraWarn && prefs.getBoolean(KEY_VOICE, false) && now - lastCameraVoiceAt > 60_000) {
            lastCameraVoiceAt = now
            speak("Phía trước có camera tốc độ, khoảng $cameraDist mét.")
        }
    }

    // ---------- Dữ liệu miễn phí: Overpass (OSM) & Open-Meteo ----------

    private fun fetchRoadInfo(lat: Double, lon: Double) {
        Thread {
            try {
                val query = """
                    [out:json][timeout:12];
                    way(around:60,$lat,$lon)["maxspeed"];
                    out tags 5;
                    node(around:2000,$lat,$lon)["highway"="speed_camera"];
                    out body 20;
                    node(around:2000,$lat,$lon)["enforcement"="maxspeed"];
                    out body 20;
                """.trimIndent()
                val body = httpPost(
                    "https://overpass-api.de/api/interpreter",
                    "data=" + URLEncoder.encode(query, "UTF-8")
                )
                val limit = Regex(""""maxspeed"\s*:\s*"(\d+)""")
                    .find(body)?.groupValues?.get(1)?.toIntOrNull()
                var nearest: Int? = null
                val nodeRegex = Regex(""""lat"\s*:\s*([0-9.]+)\s*,\s*"lon"\s*:\s*([0-9.]+)""")
                for (match in nodeRegex.findAll(body)) {
                    val camLat = match.groupValues[1].toDoubleOrNull() ?: continue
                    val camLon = match.groupValues[2].toDoubleOrNull() ?: continue
                    val result = FloatArray(1)
                    Location.distanceBetween(lat, lon, camLat, camLon, result)
                    val dist = result[0].roundToInt()
                    if (nearest == null || dist < nearest) nearest = dist
                }
                runOnUiThread {
                    roadLimit = limit
                    cameraDistanceM = nearest
                    refreshLimitLabel()
                    updateWarnings(System.currentTimeMillis())
                }
            } catch (e: Exception) {
                // Mất mạng/quá tải: giữ nguyên dữ liệu cũ, không bịa số.
            }
        }.start()
    }

    private fun fetchWeather(lat: Double, lon: Double) {
        Thread {
            try {
                val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                    "&current=temperature_2m,relative_humidity_2m,weather_code&timezone=auto"
                val body = httpGet(url)
                val temp = Regex(""""temperature_2m"\s*:\s*([0-9.]+)""")
                    .find(body)?.groupValues?.get(1)?.toDoubleOrNull()
                val humidity = Regex(""""relative_humidity_2m"\s*:\s*(\d+)""")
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
        conn.setRequestProperty("User-Agent", "BachHoDrive/1.0 (Android)")
        return conn.inputStream.bufferedReader().use { it.readText() }
    }

    private fun httpPost(url: String, body: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.connectTimeout = 10_000
        conn.readTimeout = 20_000
        conn.setRequestProperty("User-Agent", "BachHoDrive/1.0 (Android)")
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

        private const val MAP_HTML = """
<!DOCTYPE html>
<html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<link rel="stylesheet" href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css">
<style>html,body,#map{height:100%;margin:0;background:#111}</style>
</head><body><div id="map"></div>
<script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script>
<script>
var map = L.map('map', {zoomControl:false, attributionControl:true})
  .setView([16.4637, 107.5909], 15);
L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
  maxZoom: 19,
  attribution: '&copy; OpenStreetMap contributors'
}).addTo(map);
var marker = null;
function setPos(lat, lon) {
  if (!marker) { marker = L.marker([lat, lon]).addTo(map); }
  marker.setLatLng([lat, lon]);
  map.panTo([lat, lon]);
}
window.setPos = setPos;
</script></body></html>
"""
    }
}
