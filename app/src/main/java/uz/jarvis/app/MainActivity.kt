package uz.jarvis.app

import android.app.*
import android.content.*
import android.net.ConnectivityManager
import android.net.Uri
import android.os.*
import android.provider.AlarmClock
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.EditText
import android.widget.FrameLayout
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var web: WebView
    private lateinit var tts: TextToSpeech
    private val history = mutableListOf<JSONObject>()
    private val prefs by lazy { getSharedPreferences("s", MODE_PRIVATE) }
    private val system = """Ты Jarvis, голосовой помощник на Android-планшете. Отвечай по-русски, кратко.
Верни только JSON: {"say":"ответ","html":"","action":null}.
html: только если просят интерфейс или инструмент, полная самодостаточная страница без внешних ссылок.
action: {"type":"open","app":"название"}, {"type":"alarm","hour":7,"minute":0}, {"type":"task","text":"задача"}, {"type":"remember","text":"факт"} или null.
Не говори, что сделал то, чего нет в этих действиях."""

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        web = WebView(this).apply {
            settings.javaScriptEnabled = true; settings.domStorageEnabled = true; settings.blockNetworkLoads = true
            setBackgroundColor(0xFF030A14.toInt())
            addJavascriptInterface(Bridge(), "A")
            loadUrl("file:///android_asset/ui.html")
        }
        val root = FrameLayout(this).apply {
            setBackgroundColor(0xFF030A14.toInt()); addView(web)
            setOnApplyWindowInsetsListener { v, i -> v.setPadding(i.systemWindowInsetLeft, i.systemWindowInsetTop, i.systemWindowInsetRight, i.systemWindowInsetBottom); i }
        }
        setContentView(root)
        tts = TextToSpeech(this) { if (it == TextToSpeech.SUCCESS) tts.language = Locale("ru", "RU") }
        if (prefs.getString("key", "").isNullOrEmpty()) askKey()
        update()
    }

    override fun onDestroy() { tts.shutdown(); super.onDestroy() }

    inner class Bridge {
        @JavascriptInterface fun listen() = runOnUiThread {
            tts.stop()
            try {
                startActivityForResult(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU"), 1)
            } catch (e: ActivityNotFoundException) { js("onError", "Ovozni tanish xizmati topilmadi") }
        }
        @JavascriptInterface fun ask(q: String, context: String) { runOnUiThread { request(q, context) } }
        @JavascriptInterface fun setKey() { runOnUiThread { askKey() } }
        @JavascriptInterface fun calendar() { runOnUiThread { launch(Intent(Intent.ACTION_VIEW, Uri.parse("content://com.android.calendar/time"))) } }
        @JavascriptInterface fun stats(): String {
            val m = ActivityManager.MemoryInfo()
            getSystemService(ActivityManager::class.java).getMemoryInfo(m)
            val d = StatFs(filesDir.path)
            return JSONObject()
                .put("ram", 100 - m.availMem * 100 / m.totalMem)
                .put("disk", 100 - d.availableBytes * 100 / d.totalBytes)
                .put("bat", getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY))
                .put("net", getSystemService(ConnectivityManager::class.java).activeNetwork != null)
                .toString()
        }
    }

    private fun js(fn: String, arg: String) = web.evaluateJavascript("$fn(${JSONObject.quote(arg)})", null)

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(r: Int, c: Int, d: Intent?) {
        super.onActivityResult(r, c, d)
        if (r == 1) d?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { js("send", it) }
    }

    private fun askKey() {
        val e = EditText(this)
        AlertDialog.Builder(this).setTitle("Gemini API kalit").setView(e)
            .setPositiveButton("Saqlash") { _, _ -> prefs.edit().putString("key", e.text.toString().trim()).apply() }
            .setNegativeButton("Bekor qilish", null).show()
    }

    private fun msg(role: String, t: String) = JSONObject().put("role", role).put("parts", JSONArray().put(JSONObject().put("text", t)))

    private fun request(q: String, context: String) {
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", "$system\n$context"))))
            .put("contents", JSONArray(history + msg("user", q)))
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json"))
            .toString()
        thread {
            val result = runCatching {
                val c = post(body)
                val parts = JSONObject(c.inputStream.bufferedReader().readText()).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
                JSONObject((0 until parts.length()).map { parts.getJSONObject(it) }.filter { !it.optBoolean("thought") }.joinToString("") { it.optString("text") })
            }
            runOnUiThread {
                result.onSuccess { r ->
                    history.add(msg("user", q)); history.add(msg("model", r.toString()))
                    while (history.size > 12) history.removeAt(0)
                    js("onReply", r.toString())
                    tts.speak(r.optString("say"), TextToSpeech.QUEUE_FLUSH, null, "a")
                    val html = r.optString("html")
                    if (html.isNotBlank()) show(html)
                    r.optJSONObject("action")?.let { act(it) }
                }.onFailure { js("onError", it.message ?: "noma'lum xato") }
            }
        }
    }

    private fun post(body: String): HttpURLConnection {
        var code = 0
        for ((i, m) in listOf("gemini-flash-latest", "gemini-flash-latest", "gemini-3.5-flash-lite").withIndex()) {
            if (i > 0) Thread.sleep(2000)
            val c = URL("https://generativelanguage.googleapis.com/v1beta/models/$m:generateContent").openConnection() as HttpURLConnection
            c.connectTimeout = 15000; c.readTimeout = 120000; c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("x-goog-api-key", prefs.getString("key", ""))
            c.outputStream.use { it.write(body.toByteArray()) }
            code = c.responseCode
            if (code == 200) return c
            if (code != 429 && code < 500) break
        }
        error("Server xatosi $code: " + if (code == 429) "limit tugadi, keyinroq urining" else if (code >= 500) "Google serveri band, keyinroq urining" else "API kalitni tekshiring")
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

    private fun act(a: JSONObject) {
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
            val page = Uri.parse("https://github.com/${BuildConfig.REPO}/releases/latest")
            runOnUiThread {
                AlertDialog.Builder(this).setTitle("Yangi versiya bor")
                    .setPositiveButton("Ochish") { _, _ -> launch(Intent(Intent.ACTION_VIEW, page)) }
                    .setNegativeButton("Keyin", null).show()
            }
        }
    }
}
