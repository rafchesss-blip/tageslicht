package de.tageslicht.launcher

import android.Manifest
import android.app.Application
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.AudioManager
import android.net.Uri
import android.os.UserHandle
import android.os.UserManager
import android.provider.CalendarContract
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Collator
import java.util.TimeZone
import java.util.UUID
import kotlin.math.roundToInt

class App(val key: String, val label: String, val component: ComponentName, val user: UserHandle, val icon: ImageBitmap)
/** Platz und Größe in dp. Eine Breite unter null heißt: noch nicht platziert. */
data class WidgetItem(val id: Int, val x: Float, val y: Float, val w: Float, val h: Float) { companion object { const val HALF = -1f; const val FULL = -2f } }
data class Event(val id: Long, val title: String, val begin: Long)

class TagesApp : Application() { val model by lazy { Model(this) } }

/** Lebt so lange wie der Prozess, denn Homescreen, Sperrbildschirm und Dienste teilen ihn sich. */
class Model(app: Application) {
    private val scope = MainScope()
    private val ctx: Context = app
    private val prefs = app.getSharedPreferences("tageslicht", Context.MODE_PRIVATE)
    private val launcherApps = app.getSystemService(LauncherApps::class.java)
    private val users = app.getSystemService(UserManager::class.java)

    var apps by mutableStateOf<List<App>>(emptyList()); private set
    var slots by mutableStateOf(readSlots()); private set
    var hidden by mutableStateOf(prefs.getStringSet("hidden", emptySet())!!.toSet()); private set
    var widgets by mutableStateOf(readWidgets()); private set
    var design by mutableStateOf(readDesign()); private set
    var notes by mutableStateOf<List<Note>>(emptyList()); private set
    var turn by mutableStateOf(prefs.getInt("turn", 0)); private set
    val media = Media(app)
    var saving by mutableStateOf(prefs.getBoolean("saving", false)); private set
    var hintSeen by mutableStateOf(prefs.getBoolean("hint", false)); private set
    var place by mutableStateOf(prefs.getString("place", null)); private set
    var lat by mutableStateOf(prefs.getString("lat", null)?.toDoubleOrNull()); private set
    var lon by mutableStateOf(prefs.getString("lon", null)?.toDoubleOrNull()); private set
    var temperature by mutableStateOf<Int?>(null); private set
    var weatherText by mutableStateOf(""); private set
    var event by mutableStateOf<Event?>(null); private set
    var calendarAllowed by mutableStateOf(false); private set
    private var weatherAt = 0L
    private var loading: Job? = null

    val visible get() = apps.filter { it.key !in hidden }
    val secret get() = apps.filter { it.key in hidden }
    fun slotApp(i: Int): App? = slots[i]?.let { k -> if (k in hidden) null else apps.find { it.key == k } }

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(p: String, u: UserHandle) = reload()
        override fun onPackageAdded(p: String, u: UserHandle) = reload()
        override fun onPackageChanged(p: String, u: UserHandle) = reload()
        override fun onPackagesAvailable(p: Array<out String>, u: UserHandle, r: Boolean) = reload()
        override fun onPackagesUnavailable(p: Array<out String>, u: UserHandle, r: Boolean) = reload()
    }

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            turn++
            prefs.edit { putInt("turn", turn) }
            val quiet = ctx.getSystemService(AudioManager::class.java).mode == AudioManager.MODE_NORMAL
            if (design.lockOn && quiet && Settings.canDrawOverlays(ctx))
                runCatching { ctx.startActivity(Intent(ctx, LockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)) }
        }
    }

    init {
        launcherApps.registerCallback(callback)
        app.registerReceiver(screen, IntentFilter(Intent.ACTION_SCREEN_OFF))
        media.start()
        reload()
    }

    private fun readDesign(): Design {
        prefs.getString("design", null)?.let { s -> runCatching { return Design(JSONObject(s)) } }
        return Design(JSONObject().put("look", if (prefs.getBoolean("colorful", false)) "original" else "glas"))
    }

    fun change(k: String, v: Any) {
        val old = design
        design = old.with(k, v)
        prefs.edit { putString("design", design.j.toString()) }
        if (old.iconKey != design.iconKey) reload()
    }

    fun resetIsle() { design = design.without("isle"); prefs.edit { putString("design", design.j.toString()) } }
    /** Zeigt die Insel in den Einstellungen mit Beispielinhalt in dieser Form. */
    var islePreview by mutableStateOf<Isle?>(null)

    fun backdrop(lock: Boolean) = if (lock) design.lock else design.home
    fun changeBackdrop(lock: Boolean, k: String, v: Any) = change(if (lock) "lock" else "home", backdrop(lock).with(k, v))

    /** Welches Foto gerade dran ist. */
    fun photoTurn(b: Backdrop): Int = when (b.every) {
        "stunde" -> (System.currentTimeMillis() / 3_600_000).toInt()
        "tag" -> ((System.currentTimeMillis() + TimeZone.getDefault().getOffset(System.currentTimeMillis())) / 86_400_000).toInt()
        else -> turn
    }

    /** Kopiert Fotos verkleinert in die App, damit sie auch bleiben, wenn das Original gelöscht wird. */
    fun addPhotos(lock: Boolean, uris: List<Uri>) = scope.launch {
        val names = withContext(Dispatchers.IO) {
            val dir = File(ctx.filesDir, "bg").apply { mkdirs() }
            uris.mapNotNull { u ->
                runCatching {
                    val b = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, u)) { d, info, _ ->
                        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        val k = 2400f / maxOf(info.size.width, info.size.height)
                        if (k < 1) d.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1))
                    }
                    val name = UUID.randomUUID().toString() + ".jpg"
                    File(dir, name).outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                    name
                }.getOrNull()
            }
        }
        if (names.size < uris.size) toast("Einige Fotos konnten nicht geladen werden")
        if (names.isNotEmpty()) { changeBackdrop(lock, "photos", backdrop(lock).photos + names); changeBackdrop(lock, "kind", "fotos") }
    }

    fun removePhoto(lock: Boolean, name: String) {
        changeBackdrop(lock, "photos", backdrop(lock).photos - name)
        if (name !in design.home.photos && name !in design.lock.photos) File(ctx.filesDir, "bg/" + name).delete()
    }

    fun showNotes(all: List<Note>) { notes = all }
    /** Laufender oder eingehender Anruf und die eben eingetroffene Mitteilung, beides für die Insel. */
    var call by mutableStateOf<Call?>(null); private set
    var pop by mutableStateOf<Note?>(null); private set
    fun showCall(c: Call?) { call = c }
    fun showPop(n: Note?) { pop = if (n != null && hidden.any { it.startsWith(n.pkg + "/") }) null else n }
    fun appOf(pkg: String) = apps.find { it.component.packageName == pkg }

    private val vibrator = @Suppress("DEPRECATION") app.getSystemService(android.os.Vibrator::class.java)
    /** Kleiner Tick, zum Beispiel pro Buchstabe. */
    fun buzz() {
        if (!design.buzz) return
        runCatching {
            val e = android.os.VibrationEffect.createPredefined(android.os.VibrationEffect.EFFECT_TICK)
            if (android.os.Build.VERSION.SDK_INT >= 33) vibrator.vibrate(e, android.os.VibrationAttributes.createForUsage(android.os.VibrationAttributes.USAGE_TOUCH)) else vibrator.vibrate(e)
        }
    }
    /** Mitteilungen versteckter Apps erscheinen nicht auf dem Sperrbildschirm. */
    val lockNotes get() = notes.filter { n -> hidden.none { it.startsWith(n.pkg + "/") } }

    class Shortcut(val label: String, val icon: ImageBitmap?, val start: () -> Unit)
    fun shortcuts(app: App): List<Shortcut> = runCatching {
        if (!launcherApps.hasShortcutHostPermission()) return emptyList()
        val q = LauncherApps.ShortcutQuery().setPackage(app.component.packageName).setActivity(app.component)
            .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST)
        launcherApps.getShortcuts(q, app.user).orEmpty().filter { it.isEnabled }.sortedBy { it.rank }.take(4).map { s ->
            val icon = runCatching { launcherApps.getShortcutIconDrawable(s, ctx.resources.displayMetrics.densityDpi)?.let { IconStudio.render(it, "original", 0, "rund", 72).asImageBitmap() } }.getOrNull()
            Shortcut((s.shortLabel ?: "").toString(), icon) { runCatching { launcherApps.startShortcut(s, null, null) } }
        }
    }.getOrDefault(emptyList())

    fun reload() {
        loading?.cancel()
        loading = scope.launch {
            val list = withContext(Dispatchers.IO) {
                val size = (68 * ctx.resources.displayMetrics.density).roundToInt()
                val look = design
                val collator = Collator.getInstance()
                users.userProfiles.flatMap { user ->
                    val serial = users.getSerialNumberForUser(user)
                    runCatching { launcherApps.getActivityList(null, user) }.getOrDefault(emptyList())
                        .filter { it.componentName.packageName != ctx.packageName }
                        .mapNotNull { a ->
                            runCatching {
                                val d = a.getIcon(0)
                                App(a.componentName.flattenToString() + "#" + serial, a.label.toString(), a.componentName, user, IconStudio.render(d, look.look, look.tint, look.shape, size).asImageBitmap())
                            }.getOrNull()
                        }
                }.sortedWith { a, b -> collator.compare(a.label, b.label) }
            }
            apps = list
            if (!prefs.contains("slots") && list.isNotEmpty()) seedSlots(list)
        }
    }

    /** Erste Belegung: Reihe Musik, Karten, Mail, Fotos; Leiste Telefon, Nachrichten, Browser, Kamera. */
    private fun seedSlots(list: List<App>) {
        fun cat(c: String) = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, c)
        val intents = listOf(
            cat(Intent.CATEGORY_APP_MUSIC), cat(Intent.CATEGORY_APP_MAPS), cat(Intent.CATEGORY_APP_EMAIL), cat(Intent.CATEGORY_APP_GALLERY),
            Intent(Intent.ACTION_DIAL), cat(Intent.CATEGORY_APP_MESSAGING), Intent(Intent.ACTION_VIEW, Uri.parse("https://example.org")), Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
        val used = mutableSetOf<String>()
        saveSlots(List(16) { null }.let { empty -> intents.map { i ->
            val candidates = listOfNotNull(ctx.packageManager.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY)) + ctx.packageManager.queryIntentActivities(i, 0)
            candidates.firstNotNullOfOrNull { r -> list.find { it.component.packageName == r.activityInfo.packageName && it.key !in used } }?.key?.also { used += it }
        } + empty.drop(8) })
    }

    private fun readSlots(): List<String?> {
        val a = JSONArray(prefs.getString("slots", "[]"))
        return List(16) { i -> a.optString(i, "").ifEmpty { null } }
    }

    private fun saveSlots(s: List<String?>) { slots = s; prefs.edit { putString("slots", JSONArray(s.map { it ?: "" }).toString()) } }
    fun setSlot(i: Int, key: String?) = saveSlots(slots.mapIndexed { n, k -> if (n == i) key else if (key != null && k == key) null else k })
    fun addToHome(app: App) {
        if (app.key in slots) return
        val free = slots.indices.firstOrNull { it < 8 + 4 * (design.rows - 1) && slotApp(it) == null }
        if (free == null) toast("Der Homescreen ist voll. Entferne zuerst eine App.") else setSlot(free, app.key)
    }

    fun setHidden(app: App, hide: Boolean) {
        hidden = if (hide) hidden + app.key else hidden - app.key
        prefs.edit { putStringSet("hidden", hidden) }
        if (hide && app.key in slots) saveSlots(slots.map { if (it == app.key) null else it })
        toast(if (hide) "${app.label} ist versteckt" else "${app.label} ist wieder sichtbar")
    }

    fun changeSaving(v: Boolean) { saving = v; prefs.edit { putBoolean("saving", v) } }
    fun closeHint() { hintSeen = true; prefs.edit { putBoolean("hint", true) } }

    private fun readWidgets(): List<WidgetItem> {
        val a = JSONArray(prefs.getString("widgets", "[]"))
        return List(a.length()) { a.getJSONObject(it).run { WidgetItem(getInt("id"), optDouble("x", 0.0).toFloat(), optDouble("y", 0.0).toFloat(), if (has("w")) getDouble("w").toFloat() else if (optBoolean("half")) WidgetItem.HALF else WidgetItem.FULL, getDouble("h").toFloat()) } }
    }

    fun saveWidgets(w: List<WidgetItem>) {
        widgets = w
        prefs.edit { putString("widgets", JSONArray(w.map { JSONObject().put("id", it.id).put("x", it.x.toDouble()).put("y", it.y.toDouble()).put("w", it.w.toDouble()).put("h", it.h.toDouble()) }).toString()) }
    }

    fun launch(app: App) { runCatching { launcherApps.startMainActivity(app.component, app.user, null, null) }.onFailure { toast("${app.label} lässt sich nicht öffnen") } }
    fun info(app: App) { runCatching { launcherApps.startAppDetailsActivity(app.component, app.user, null, null) } }
    fun drawable(app: App) = runCatching { launcherApps.getActivityList(app.component.packageName, app.user).first { it.componentName == app.component }.getIcon(0) }.getOrNull()
    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show()

    fun refreshInfo() {
        loadEvent()
        if (System.currentTimeMillis() - weatherAt > 30 * 60_000) loadWeather()
    }

    private fun loadEvent() {
        calendarAllowed = ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
        if (!calendarAllowed) return
        scope.launch {
            event = withContext(Dispatchers.IO) {
                runCatching {
                    val now = System.currentTimeMillis()
                    val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().appendPath("$now").appendPath("${now + 7 * 86_400_000L}").build()
                    ctx.contentResolver.query(uri, arrayOf("event_id", "title", "begin"), "allDay=0 AND begin>=? AND visible=1", arrayOf("$now"), "begin ASC")?.use { c ->
                        if (c.moveToFirst()) Event(c.getLong(0), c.getString(1) ?: "Termin", c.getLong(2)) else null
                    }
                }.getOrNull()
            }
        }
    }

    fun changePlace(name: String) = scope.launch {
        if (name.isBlank()) {
            place = null; lat = null; lon = null; temperature = null
            prefs.edit { remove("place"); remove("lat"); remove("lon") }
            return@launch
        }
        val result = runCatching { withContext(Dispatchers.IO) { get("https://geocoding-api.open-meteo.com/v1/search?count=1&language=de&name=" + URLEncoder.encode(name.trim(), "UTF-8")) } }
        val hit = result.getOrElse { toast("Keine Verbindung zum Wetterdienst"); return@launch }.optJSONArray("results")?.optJSONObject(0)
        if (hit == null) { toast("Ort nicht gefunden"); return@launch }
        place = hit.getString("name"); lat = hit.getDouble("latitude"); lon = hit.getDouble("longitude")
        prefs.edit { putString("place", place); putString("lat", "$lat"); putString("lon", "$lon") }
        loadWeather()
    }

    private fun loadWeather() {
        val la = lat ?: return
        val lo = lon ?: return
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { get("https://api.open-meteo.com/v1/forecast?latitude=$la&longitude=$lo&current=temperature_2m,weather_code") } }.onSuccess {
                val c = it.getJSONObject("current")
                temperature = c.getDouble("temperature_2m").roundToInt()
                weatherText = when (c.getInt("weather_code")) {
                    0 -> "Klar"; 1, 2 -> "Leicht bewölkt"; 3 -> "Bedeckt"; 45, 48 -> "Nebel"
                    in 51..57 -> "Nieselregen"; in 61..67 -> "Regen"; in 71..77 -> "Schnee"
                    in 80..82 -> "Schauer"; 85, 86 -> "Schneeschauer"; else -> "Gewitter"
                }
                weatherAt = System.currentTimeMillis()
            }
        }
    }

    private fun get(url: String): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        try { return JSONObject(c.inputStream.bufferedReader().readText()) } finally { c.disconnect() }
    }
}
