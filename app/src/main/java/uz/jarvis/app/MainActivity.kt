package uz.jarvis.app

import android.app.*
import android.content.*
import android.net.ConnectivityManager
import android.net.Uri
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.view.View
import android.widget.Button
import androidx.activity.ComponentActivity
import androidx.camera.view.PreviewView
import android.os.*
import android.provider.AlarmClock
import android.provider.Settings
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.TextToSpeech
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.EditText
import android.widget.FrameLayout
import org.json.JSONArray
import org.xmlpull.v1.XmlPullParser
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : ComponentActivity() {
    private var unlocked = false
    private var prompting = false
    private var leftAt = 0L
    private var gestOn = true
    private lateinit var preview: PreviewView
    private lateinit var enter: Button
    private val gestures by lazy {
        Gestures(this, ::gesture, { m -> runOnUiThread { js("onError", m) } }) { x, y, p, w, h -> web.evaluateJavascript("window.hand&&hand($x,$y,$p,$w,$h)", null) }
    }
    private lateinit var web: WebView
    private lateinit var tts: TextToSpeech
    private val history = mutableListOf<JSONObject>()
    private val prefs by lazy { getSharedPreferences("s", MODE_PRIVATE) }
    private var ear: SpeechRecognizer? = null
    private var auto = true
    private var voice = true
    private var lang = "ru-RU"
    private var canSpeak = true
    @Volatile private var searched = false
    private var active = false
    private var hearing = false
    private var thinking = false
    private var speaking = false
    private val handler = Handler(Looper.getMainLooper())
    private val again = Runnable { hear(false) }
    private val system = """Ты Jarvis, голосовой помощник на Android-планшете. Отвечай на языке пользователя (русский или узбекский латиницей), точно и по делу. Свежие факты проверяй поиском. Не знаешь или не расслышал - скажи или переспроси, не выдумывай.
Верни только JSON: {"say":"ответ","html":"","action":null}.
html: только если просят интерфейс или инструмент, полная самодостаточная страница без внешних ссылок.
action: {"type":"open","app":"название"}, {"type":"alarm","hour":7,"minute":0}, {"type":"task","text":"задача"}, {"type":"remember","text":"факт"}, {"type":"timer","value":"секунды"}, {"type":"torch","value":"on|off"}, {"type":"volume","value":"up|down"}, {"type":"search|youtube|maps","value":"запрос"}, {"type":"dial","value":"номер"}, {"type":"settings","value":"wifi|bluetooth|sound|display"} или null.
Не говори, что сделал то, чего нет в этих действиях."""

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        web = WebView(this).apply {
            settings.javaScriptEnabled = true; settings.domStorageEnabled = true; settings.blockNetworkLoads = true
            setBackgroundColor(0)
            addJavascriptInterface(Bridge(), "A")
            loadUrl("file:///android_asset/ui.html")
        }
        val root = FrameLayout(this).apply {
            setBackgroundColor(0xFF030A14.toInt()); addView(web)
            setOnApplyWindowInsetsListener { v, i -> v.setPadding(i.systemWindowInsetLeft, i.systemWindowInsetTop, i.systemWindowInsetRight, i.systemWindowInsetBottom); i }
        }
        enter = Button(this).apply { text = "Jarvis qulflangan. Kirish uchun bosing"; setOnClickListener { lock() } }
        root.addView(enter, FrameLayout.LayoutParams(-2, -2, android.view.Gravity.CENTER))
        web.visibility = View.INVISIBLE
        preview = PreviewView(this).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE; visibility = View.GONE }
        root.addView(preview, 0)
        setContentView(root)
        tts = TextToSpeech(this) { if (it == TextToSpeech.SUCCESS) applyLang() }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) = runOnUiThread { quiet() }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) = runOnUiThread { quiet() }
        })
        if (SpeechRecognizer.isRecognitionAvailable(this)) ear = SpeechRecognizer.createSpeechRecognizer(this).apply { setRecognitionListener(listener) }
        if (prefs.getString("key", "").isNullOrEmpty()) askKey()
    }

    override fun onDestroy() { handler.removeCallbacks(again); ear?.destroy(); tts.shutdown(); super.onDestroy() }
    override fun onResume() { super.onResume(); active = true; later(800); eye() }
    override fun onPause() { active = false; deaf(); gestures.stop(); super.onPause() }
    override fun onStart() {
        super.onStart()
        if (unlocked && SystemClock.elapsedRealtime() - leftAt > 30000) unlocked = false
        if (!unlocked) lock()
    }
    override fun onStop() { if (unlocked) leftAt = SystemClock.elapsedRealtime(); super.onStop() }

    private fun lock() {
        if (prompting) return
        prompting = true
        web.visibility = View.INVISIBLE; enter.visibility = View.VISIBLE
        deaf(); tts.stop(); ar(false)
        gestures.stop()
        BiometricPrompt.Builder(this).setTitle("Jarvis").setSubtitle("Yuzingiz yoki ekran qulfi bilan tasdiqlang")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
            .build().authenticate(CancellationSignal(), mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                    prompting = false; unlocked = true
                    web.visibility = View.VISIBLE; enter.visibility = View.GONE
                    val need = arrayOf(android.Manifest.permission.RECORD_AUDIO, android.Manifest.permission.CAMERA).filter { checkSelfPermission(it) != 0 }
                    if (need.isNotEmpty()) requestPermissions(need.toTypedArray(), 2)
                    later(500); eye()
                }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                    prompting = false; enter.text = "$errString\nQayta urinish uchun bosing"
                }
            })
    }

    private fun ar(on: Boolean) {
        gestures.stop()
        gestures.view = if (on) preview else null
        preview.visibility = if (on) View.VISIBLE else View.GONE
        js("arState", if (on) "1" else "")
        eye()
    }

    private fun eye() {
        if (active && unlocked && (gestOn || gestures.view != null) && checkSelfPermission(android.Manifest.permission.CAMERA) == 0) gestures.start()
    }

    private fun gesture(g: String) {
        if (!unlocked) return
        if (g == "Open_Palm") { tts.stop(); quiet() }
        if (g == "Thumb_Up") { tts.stop(); speaking = false; deaf(); hear(true) }
        js("gesture", g)
    }
    override fun onRequestPermissionsResult(c: Int, p: Array<String>, g: IntArray) { super.onRequestPermissionsResult(c, p, g); later(300); eye() }

    private fun later(ms: Long) { handler.removeCallbacks(again); handler.postDelayed(again, ms) }
    private fun deaf() { handler.removeCallbacks(again); ear?.cancel(); hearing = false; js("ear", "off") }
    private fun quiet() { speaking = false; js("ear", "off"); later(500) }

    private fun hear(force: Boolean) {
        if (!active || !unlocked || thinking || speaking || hearing || (!auto && !force)) return
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != 0) return
        val e = ear ?: return js("onError", "Ovozni tanish xizmati topilmadi")
        hearing = true; js("ear", "listen")
        e.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true))
    }

    private fun words(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: ""

    private val listener = object : RecognitionListener {
        override fun onResults(b: Bundle?) { hearing = false; js("ear", "off"); js("heard", words(b)); later(900) }
        override fun onPartialResults(b: Bundle?) { js("partial", words(b)) }
        override fun onError(error: Int) {
            hearing = false; js("ear", "off")
            if (error != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) later(if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 2000 else 700)
        }
        override fun onReadyForSpeech(p: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(v: Float) {}
        override fun onBufferReceived(b: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(t: Int, p: Bundle?) {}
    }

    inner class Bridge {
        @JavascriptInterface fun listen() { runOnUiThread { tts.stop(); speaking = false; deaf(); hear(true) } }
        @JavascriptInterface fun run(type: String, value: String) { runOnUiThread { act(JSONObject().put("type", type).put("value", value)) } }
        @JavascriptInterface fun setVoice(on: Boolean) { voice = on }
        @JavascriptInterface fun setLang(code: String) { runOnUiThread { lang = code; applyLang() } }
        @JavascriptInterface fun feeds(city: String, l: String) { loadFeeds(city, l) }
        @JavascriptInterface fun search(q: String, l: String) { thread {
            runCatching { rss("https://news.google.com/rss/search?q=" + Uri.encode(q) + if (l == "uz-UZ") "&hl=uz&gl=UZ" else "&hl=ru&gl=UZ&ceid=UZ:ru") }
                .onSuccess { a -> runOnUiThread { js("onFound", a.toString()) } }
        } }
        @JavascriptInterface fun open(url: String) { runOnUiThread { if (url.startsWith("https://")) openUrl(url) } }
        @JavascriptInterface fun checkUpdate() { update() }
        @JavascriptInterface fun releases() { runOnUiThread { openUrl("https://github.com/${BuildConfig.REPO}/releases/latest") } }
        @JavascriptInterface fun setGestures(on: Boolean) { runOnUiThread { gestOn = on; if (on) eye() else if (gestures.view == null) gestures.stop() } }
        @JavascriptInterface fun setAr(on: Boolean) { runOnUiThread { ar(on) } }
        @JavascriptInterface fun stop() { runOnUiThread { tts.stop(); quiet() } }
        @JavascriptInterface fun setAuto(on: Boolean) { runOnUiThread { auto = on; if (on) later(300) else deaf() } }
        @JavascriptInterface fun ask(q: String, context: String) { runOnUiThread { request(q, context) } }
        @JavascriptInterface fun setKey() { runOnUiThread { askKey() } }
        @JavascriptInterface fun calendar() { runOnUiThread { launch(Intent(Intent.ACTION_VIEW, Uri.parse("content://com.android.calendar/time"))) } }
        @JavascriptInterface fun stats(): String {
            val m = ActivityManager.MemoryInfo()
            getSystemService(ActivityManager::class.java).getMemoryInfo(m)
            val d = StatFs(filesDir.path)
            return JSONObject()
                .put("ver", packageManager.getPackageInfo(packageName, 0).versionName)
                .put("up", SystemClock.elapsedRealtime() / 3600000)
                .put("ram", 100 - m.availMem * 100 / m.totalMem)
                .put("disk", 100 - d.availableBytes * 100 / d.totalBytes)
                .put("bat", getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY))
                .put("net", getSystemService(ConnectivityManager::class.java).activeNetwork != null)
                .toString()
        }
    }

    private fun js(fn: String, arg: String) = web.evaluateJavascript("$fn(${JSONObject.quote(arg)})", null)

    private fun askKey() {
        val e = EditText(this)
        AlertDialog.Builder(this).setTitle("Gemini API kalit").setView(e)
            .setPositiveButton("Saqlash") { _, _ -> prefs.edit().putString("key", e.text.toString().trim()).apply() }
            .setNegativeButton("Bekor qilish", null).show()
    }

    private fun msg(role: String, t: String) = JSONObject().put("role", role).put("parts", JSONArray().put(JSONObject().put("text", t)))

    private fun request(q: String, context: String) {
        thinking = true; deaf()
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", "$system\nСейчас: ${java.time.ZonedDateTime.now()}\n$context"))))
            .put("contents", JSONArray(history + msg("user", q)))
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json")
                .put("thinkingConfig", JSONObject().put("thinkingLevel", "low")))
        thread {
            val result = runCatching {
                val c = post(body, q)
                val top = JSONObject(c.inputStream.bufferedReader().readText()).getJSONArray("candidates").getJSONObject(0)
                val parts = top.getJSONObject("content").getJSONArray("parts")
                val text = (0 until parts.length()).map { parts.getJSONObject(it) }.filter { !it.optBoolean("thought") }.joinToString("") { it.optString("text") }
                val o = runCatching { JSONObject(text.substring(text.indexOf('{'), text.lastIndexOf('}') + 1)) }.getOrElse { JSONObject().put("say", text) }
                val g = top.optJSONObject("groundingMetadata")?.optJSONArray("groundingChunks")
                if (g != null) o.put("sources", (0 until g.length()).mapNotNull { g.getJSONObject(it).optJSONObject("web")?.optString("title") }.distinct().take(4).joinToString(", "))
                if (!searched && Regex("найди|интернет|новост|qidir|internet|yangilik", RegexOption.IGNORE_CASE).containsMatchIn(q)) o.put("nosearch", true)
                o
            }
            runOnUiThread {
                thinking = false
                result.onSuccess { r ->
                    history.add(msg("user", q)); history.add(msg("model", JSONObject().put("say", r.optString("say")).toString()))
                    while (history.size > 12) history.removeAt(0)
                    js("onReply", r.toString())
                    speaking = true; js("ear", "speak")
                    if (!voice || !canSpeak || tts.speak(r.optString("say"), TextToSpeech.QUEUE_FLUSH, null, "a") != TextToSpeech.SUCCESS) quiet()
                    val html = r.optString("html")
                    if (html.isNotBlank()) show(html)
                    r.optJSONObject("action")?.let { act(it) }
                }.onFailure { js("onError", it.message ?: "noma'lum xato"); later(1000) }
            }
        }
    }

    private fun post(body: JSONObject, q: String): HttpURLConnection {
        fun has(r: String) = Regex(r, RegexOption.IGNORE_CASE).containsMatchIn(q)
        val fresh = has("новост|погод|курс|сейчас|найди|последн|сегодня|интернет|yangilik|ob-havo|hozir|qidir|bugun|internet")
        val heavy = fresh || has("интерфейс|создай|сделай|код|объясни|yarat|tushuntir|kalkulyator")
        val models = listOf("gemini-flash-latest", "gemini-3.5-flash-lite")
        var fail = ""
        for ((i, m) in models.withIndex()) {
            if (fresh && i == 0) body.put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject()))) else body.remove("tools")
            try {
                val c = URL("https://generativelanguage.googleapis.com/v1beta/models/$m:generateContent").openConnection() as HttpURLConnection
                c.connectTimeout = 8000; c.readTimeout = if (heavy) 60000 else 25000; c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.setRequestProperty("x-goog-api-key", prefs.getString("key", ""))
                c.outputStream.use { it.write(body.toString().toByteArray()) }
                val code = c.responseCode
                if (code == 200) { searched = fresh && i == 0; return c }
                fail = "Server xatosi $code: " + if (code == 429) "limit tugadi" else if (code >= 500) "Google serveri band" else c.errorStream?.bufferedReader()?.readText()?.let { t -> runCatching { JSONObject(t).getJSONObject("error").getString("message").take(200) }.getOrNull() } ?: "so'rov rad etildi"
                if (code == 401) break
            } catch (e: java.io.IOException) { fail = "Javob kechikdi yoki internet uzildi" }
        }
        error(fail)
    }

    // Generated pages get their own WebView, without access to the bridge.
    private fun show(html: String) {
        val w = WebView(this).apply { settings.javaScriptEnabled = true; settings.blockNetworkLoads = true; minimumHeight = 900 }
        w.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
        AlertDialog.Builder(this).setView(w).setPositiveButton("Yopish", null).show()
    }

    private fun launch(i: Intent) {
        try { startActivity(i) } catch (e: Exception) { js("onError", "Ochib bo'lmadi") }
    }

    private fun openUrl(url: String) = launch(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    private fun device(type: String, v: String) {
        try {
            when (type) {
                "timer" -> launch(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, v.toInt()).putExtra(AlarmClock.EXTRA_SKIP_UI, true))
                "torch" -> {
                    val cm = getSystemService(CameraManager::class.java)
                    val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
                    if (id == null) js("onError", "Qurilmada chiroq topilmadi") else cm.setTorchMode(id, v == "on")
                }
                "volume" -> getSystemService(AudioManager::class.java).adjustStreamVolume(AudioManager.STREAM_MUSIC,
                    if (v == "up") AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                "search" -> openUrl("https://www.google.com/search?q=" + Uri.encode(v))
                "youtube" -> openUrl("https://www.youtube.com/results?search_query=" + Uri.encode(v))
                "maps" -> openUrl("geo:0,0?q=" + Uri.encode(v))
                "dial" -> openUrl("tel:" + Uri.encode(v))
                "settings" -> launch(Intent(when (v) {
                    "wifi" -> Settings.ACTION_WIFI_SETTINGS
                    "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
                    "sound" -> Settings.ACTION_SOUND_SETTINGS
                    "display" -> Settings.ACTION_DISPLAY_SETTINGS
                    else -> Settings.ACTION_SETTINGS
                }))
            }
        } catch (e: Exception) { js("onError", "Bajarib bo'lmadi") }
    }

    private fun applyLang() { canSpeak = tts.setLanguage(Locale.forLanguageTag(lang)) >= TextToSpeech.LANG_AVAILABLE }

    private fun connect(url: String) = URL(url).openConnection().apply {
        connectTimeout = 8000; readTimeout = 12000; setRequestProperty("User-Agent", "Mozilla/5.0 Jarvis")
    }.getInputStream()

    private fun rss(url: String): JSONArray {
        val out = JSONArray()
        connect(url).use { input ->
            val p = android.util.Xml.newPullParser(); p.setInput(input, null)
            var inside = false; var title = ""; var link = ""
            while (out.length() < 6 && p.next() != XmlPullParser.END_DOCUMENT) {
                if (p.eventType == XmlPullParser.START_TAG) {
                    if (p.name == "item") inside = true
                    else if (inside && p.name == "title") title = p.nextText()
                    else if (inside && p.name == "link") link = p.nextText()
                } else if (p.eventType == XmlPullParser.END_TAG && p.name == "item") {
                    inside = false; out.put(JSONObject().put("t", title).put("u", link.trim()))
                }
            }
        }
        return out
    }

    private fun get(url: String) = JSONObject(connect(url).bufferedReader().use { it.readText() })

    private fun loadFeeds(city: String, l: String) {
        thread {
            runCatching {
                val g = get("https://geocoding-api.open-meteo.com/v1/search?count=1&name=" + Uri.encode(city)).getJSONArray("results").getJSONObject(0)
                get("https://api.open-meteo.com/v1/forecast?latitude=${g.getDouble("latitude")}&longitude=${g.getDouble("longitude")}&current=temperature_2m,relative_humidity_2m,wind_speed_10m,weather_code").getJSONObject("current")
            }.onSuccess { w -> runOnUiThread { js("onWeather", w.toString()) } }
             .onFailure { runOnUiThread { js("onWeather", "{}") } }
        }
        thread {
            runCatching { rss("https://www.gazeta.uz/" + (if (l == "uz-UZ") "uz" else "ru") + "/rss/") }
                .onSuccess { a -> runOnUiThread { js("onNews", a.toString()) } }
                .onFailure { runOnUiThread { js("onNews", "[]") } }
        }
    }

    private fun act(a: JSONObject) {
        device(a.optString("type"), a.optString("value"))
        if (a.optString("type") == "alarm") {
            launch(Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, a.optInt("hour")).putExtra(AlarmClock.EXTRA_MINUTES, a.optInt("minute")))
        } else if (a.optString("type") == "open") {
            val name = a.optString("app")
            val hit = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .firstOrNull { name.isNotBlank() && it.loadLabel(packageManager).toString().contains(name, true) }
            val i = hit?.let { packageManager.getLaunchIntentForPackage(it.activityInfo.packageName) }
            if (i == null) js("onError", "\"$name\" ilovasi topilmadi") else launch(i)
        }
    }

    private fun update() = thread {
        runCatching {
            val j = JSONObject(URL("https://api.github.com/repos/${BuildConfig.REPO}/releases/latest").readText())
            val v = j.getString("tag_name").removePrefix("v").toLong()
            if (v <= packageManager.getPackageInfo(packageName, 0).longVersionCode) return@runCatching
            runOnUiThread { js("onUpdate", v.toString()) }
        }
    }
}
