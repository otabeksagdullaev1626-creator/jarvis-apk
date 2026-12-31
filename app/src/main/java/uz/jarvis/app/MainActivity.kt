package uz.jarvis.app

import android.app.*
import android.content.*
import android.net.Uri
import android.os.*
import android.provider.AlarmClock
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.view.View
import android.view.inputmethod.EditorInfo
import android.webkit.WebView
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var log: TextView
    private lateinit var web: WebView
    private lateinit var input: EditText
    private lateinit var tts: TextToSpeech
    private val history = mutableListOf<JSONObject>()
    private val prefs by lazy { getSharedPreferences("s", MODE_PRIVATE) }
    private var busy = false
    private var downloadId = -1L

    private val system = """Ты Jarvis, голосовой помощник на Android-планшете. Отвечай по-русски, кратко.
Верни только JSON: {"say":"текст ответа","html":"","action":null}.
html: если просят интерфейс или инструмент, дай полную самодостаточную HTML-страницу без внешних ссылок.
action: {"type":"open","app":"название"} или {"type":"alarm","hour":7,"minute":0}, иначе null.
Не говори, что сделал то, чего нет в этих действиях."""

    private val done = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -2) != downloadId) return
            val uri = getSystemService(DownloadManager::class.java).getUriForDownloadedFile(downloadId) ?: return
            startActivity(Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32); setBackgroundColor(0xFF10233F.toInt()); fitsSystemWindows = true }
        log = TextView(this).apply { textSize = 20f; setTextColor(-1); text = "Gapiring yoki yozing." }
        val scroll = ScrollView(this).apply { addView(log) }
        web = WebView(this).apply { settings.javaScriptEnabled = true; settings.blockNetworkLoads = true; visibility = View.GONE }
        input = EditText(this).apply {
            hint = "Buyruq yozing"; setTextColor(-1); setHintTextColor(0xFF9FB3D1.toInt()); isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEND
            setOnEditorActionListener { _, _, _ -> val t = text.toString().trim(); if (t.isNotEmpty() && ask(t)) setText(""); true }
        }
        val mic = Button(this).apply { text = "Gapirish"; textSize = 24f; setOnClickListener { listen() } }
        val key = Button(this).apply { text = "API kalit"; setOnClickListener { askKey() } }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(web, LinearLayout.LayoutParams(-1, 0, 2f))
        root.addView(input); root.addView(mic, LinearLayout.LayoutParams(-1, 160)); root.addView(key)
        setContentView(root)
        tts = TextToSpeech(this) { if (it == TextToSpeech.SUCCESS) tts.language = Locale("ru", "RU") }
        val f = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(done, f, RECEIVER_EXPORTED) else registerReceiver(done, f)
        if (prefs.getString("key", "").isNullOrEmpty()) askKey()
        update()
    }

    override fun onDestroy() { unregisterReceiver(done); tts.shutdown(); super.onDestroy() }

    private fun askKey() {
        val e = EditText(this)
        AlertDialog.Builder(this).setTitle("Gemini API kalit").setView(e)
            .setPositiveButton("Saqlash") { _, _ -> prefs.edit().putString("key", e.text.toString().trim()).apply() }
            .setNegativeButton("Bekor qilish", null).show()
    }

    private fun listen() {
        tts.stop()
        try {
            startActivityForResult(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU"), 1)
        } catch (e: ActivityNotFoundException) { add("Ovozni tanish xizmati topilmadi. Google ilovasini o'rnating.") }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(r: Int, c: Int, d: Intent?) {
        super.onActivityResult(r, c, d)
        if (r == 1) d?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { ask(it) }
    }

    private fun add(s: String) { log.append("\n\n$s"); (log.parent as ScrollView).post { (log.parent as ScrollView).fullScroll(View.FOCUS_DOWN) } }

    private fun msg(role: String, t: String) = JSONObject().put("role", role).put("parts", JSONArray().put(JSONObject().put("text", t)))

    private fun ask(q: String): Boolean {
        if (busy) return false
        busy = true; add("Siz: $q"); add("O'ylayapman…")
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", JSONArray(history + msg("user", q)))
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json"))
        thread {
            val result = runCatching {
                val c = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-flash-latest:generateContent").openConnection() as HttpURLConnection
                c.connectTimeout = 15000; c.readTimeout = 120000; c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.setRequestProperty("x-goog-api-key", prefs.getString("key", ""))
                c.outputStream.use { it.write(body.toString().toByteArray()) }
                if (c.responseCode != 200) error("Server xatosi ${c.responseCode}" + if (c.responseCode == 429) ": limit tugadi, birozdan keyin urining" else ": API kalitni tekshiring")
                val parts = JSONObject(c.inputStream.bufferedReader().readText()).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
                JSONObject((0 until parts.length()).map { parts.getJSONObject(it) }.filter { !it.optBoolean("thought") }.joinToString("") { it.optString("text") })
            }
            runOnUiThread {
                busy = false
                result.onSuccess { r ->
                    val say = r.optString("say")
                    history.add(msg("user", q)); history.add(msg("model", r.toString()))
                    while (history.size > 12) history.removeAt(0)
                    add("Jarvis: $say"); tts.speak(say, TextToSpeech.QUEUE_FLUSH, null, "a")
                    val html = r.optString("html")
                    if (html.isNotBlank()) { web.visibility = View.VISIBLE; web.loadDataWithBaseURL(null, html, "text/html", "utf-8", null) }
                    r.optJSONObject("action")?.let { act(it) }
                }.onFailure { add("Xato: ${it.message}") }
            }
        }
        return true
    }

    private fun act(a: JSONObject) {
        try {
            if (a.optString("type") == "alarm") {
                startActivity(Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, a.getInt("hour")).putExtra(AlarmClock.EXTRA_MINUTES, a.getInt("minute")))
            } else if (a.optString("type") == "open") {
                val name = a.getString("app")
                val apps = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                val hit = apps.firstOrNull { name.isNotBlank() && it.loadLabel(packageManager).toString().contains(name, true) }
                if (hit == null) add("\"$name\" ilovasi topilmadi.")
                else startActivity(packageManager.getLaunchIntentForPackage(hit.activityInfo.packageName)!!)
            }
        } catch (e: Exception) { add("Bajarib bo'lmadi: ${e.message}") }
    }

    private fun update() = thread {
        runCatching {
            val j = JSONObject(URL("https://api.github.com/repos/${BuildConfig.REPO}/releases/latest").readText())
            val v = j.getString("tag_name").removePrefix("v").toLong()
            if (v <= packageManager.getPackageInfo(packageName, 0).longVersionCode) return@runCatching
            val url = j.getJSONArray("assets").getJSONObject(0).getString("browser_download_url")
            runOnUiThread {
                add("Yangi versiya yuklanyapti…")
                downloadId = getSystemService(DownloadManager::class.java).enqueue(DownloadManager.Request(Uri.parse(url))
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalFilesDir(this, null, "jarvis-$v.apk"))
            }
        }
    }
}
