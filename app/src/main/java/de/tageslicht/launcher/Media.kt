package de.tageslicht.launcher

import android.app.Notification
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap

class Track(val title: String, val artist: String, val art: ImageBitmap?, val playing: Boolean, val duration: Long, private val position: Long, private val at: Long, private val speed: Float,
    val extras: List<Extra> = emptyList(), val seekable: Boolean = false) {
    /** Zusatzknopf der Musik-App, zum Beispiel Zufall, Wiederholen oder Gefällt mir. */
    class Extra(val name: String, val icon: ImageBitmap?, val action: String)
    fun progress(): Float = if (duration <= 0) 0f else ((position + if (playing) ((android.os.SystemClock.elapsedRealtime() - at) * speed).toLong() else 0L).toFloat() / duration).coerceIn(0f, 1f)
}
class Note(val key: String, val pkg: String, val app: String, val title: String, val text: String, val secret: Boolean, val intent: PendingIntent?, val autoCancel: Boolean, val full: String = text, val actions: List<Pair<String, PendingIntent>> = emptyList(), val reply: Reply? = null)

/** Antworten direkt aus der Mitteilung, so wie es die App anbietet. */
class Reply(private val intent: PendingIntent, private val inputs: Array<android.app.RemoteInput>) {
    fun send(c: Context, text: String): Boolean = runCatching {
        val i = android.content.Intent()
        android.app.RemoteInput.addResultsToIntent(inputs, i, android.os.Bundle().apply { for (r in inputs) if (r.allowFreeFormInput) putCharSequence(r.resultKey, text) })
        android.app.RemoteInput.setResultsSource(i, android.app.RemoteInput.SOURCE_FREE_FORM_INPUT)
        intent.send(c, 0, i)
    }.isSuccess
}

/** Ein Anruf, so wie ihn die Telefon-App als Mitteilung meldet. Gilt auch für WhatsApp und andere. */
class Call(val key: String, val pkg: String, val name: String, val app: String, val incoming: Boolean, val since: Long, val answer: PendingIntent?, val end: PendingIntent?, val more: List<Pair<String, PendingIntent>>, val open: PendingIntent?)

/** Führt aus, was hinter einer Mitteilung steckt. */
fun PendingIntent.go(c: Context) {
    runCatching {
        val o = android.app.ActivityOptions.makeBasic()
        @Suppress("DEPRECATION")
        if (android.os.Build.VERSION.SDK_INT >= 34) o.setPendingIntentBackgroundActivityStartMode(android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
        send(c, 0, null, null, null, null, o.toBundle())
    }
}

/** Android gibt Musik und Mitteilungen nur über den Mitteilungszugriff heraus. */
class NoteService : NotificationListenerService() {
    private val model get() = (application as TagesApp).model
    override fun onListenerConnected() { live = this; model.media.start(); push() }
    override fun onListenerDisconnected() { live = null; model.showNotes(emptyList()); model.showCall(null) }
    override fun onNotificationPosted(n: StatusBarNotification, map: RankingMap) {
        push()
        val rank = Ranking()
        if (!map.getRanking(n.key, rank) || rank.importance < android.app.NotificationManager.IMPORTANCE_DEFAULT || !rank.matchesInterruptionFilter() && !model.design.popQuiet) return
        val note = model.notes.find { it.key == n.key } ?: return
        // Fortschrittsanzeigen und stille Aktualisierungen sollen nicht ständig aufpoppen.
        // Chats melden jede weitere Nachricht unter demselben Eintrag, die gehört trotzdem gezeigt.
        val chat = n.notification.category == Notification.CATEGORY_MESSAGE || n.notification.extras.containsKey(Notification.EXTRA_MESSAGES)
        val text = note.title + note.text
        if (shown[n.key] == text || n.notification.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0 && n.key in shown && !chat) return
        if (shown.size > 60) shown.clear()
        shown[n.key] = text
        if (System.currentTimeMillis() - n.postTime < 10_000) model.showPop(note)
    }
    private val shown = HashMap<String, String>()
    /** Beim Aufräumen kommen viele Meldungen auf einmal, eine Runde am Ende reicht. */
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val tidy = Runnable { push() }
    override fun onNotificationRemoved(n: StatusBarNotification?) { main.removeCallbacks(tidy); main.postDelayed(tidy, 60) }

    private fun push() {
        val list = runCatching { activeNotifications }.getOrNull() ?: return
        model.showCall(list.filter { it.notification.category == Notification.CATEGORY_CALL }.firstNotNullOfOrNull { call(it) })
        model.showNotes(list.filter { it.notification.category != Notification.CATEGORY_CALL }.sortedByDescending { it.postTime }.filter { it.isClearable && it.packageName != packageName && it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 && it.notification.visibility != Notification.VISIBILITY_SECRET && it.notification.category != Notification.CATEGORY_TRANSPORT }.map { s ->
            val n = s.notification
            val app = appName(s.packageName)
            Note(s.key, s.packageName, app, n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: "", n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: "", n.visibility != Notification.VISIBILITY_PUBLIC, n.contentIntent, n.flags and Notification.FLAG_AUTO_CANCEL != 0, fullText(n), n.actions.orEmpty().filter { it.actionIntent != null && !it.title.isNullOrBlank() && it.remoteInputs.isNullOrEmpty() }.take(3).map { it.title.toString() to it.actionIntent },
                n.actions.orEmpty().firstOrNull { x -> x.actionIntent != null && x.remoteInputs.orEmpty().any { it.allowFreeFormInput } }?.let { Reply(it.actionIntent, it.remoteInputs) })
        })
    }

    /** Der ganze Text: bei Chats die letzten Nachrichten, sonst die lange Fassung. */
    @Suppress("DEPRECATION")
    private fun fullText(n: Notification): String {
        val x = n.extras
        val chat = runCatching { Notification.MessagingStyle.Message.getMessagesFromBundleArray(x.getParcelableArray(Notification.EXTRA_MESSAGES)) }.getOrNull().orEmpty().mapNotNull { m ->
            m.text?.let { t -> (if (x.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION)) (m.senderPerson?.name?.toString()?.plus(": ") ?: "") else "") + t }
        }.takeLast(4)
        val lines = x.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString("\n")
        return (chat.joinToString("\n").ifBlank { null } ?: x.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.ifBlank { null } ?: lines?.ifBlank { null } ?: x.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: "").trim()
    }

    private fun appName(p: String) = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(p, 0)).toString() }.getOrDefault(tr("Mitteilung", "Notification"))

    @Suppress("DEPRECATION")
    private fun call(s: StatusBarNotification): Call? {
        val n = s.notification
        val x = n.extras
        val actions = n.actions.orEmpty().filter { it.actionIntent != null && !it.title.isNullOrBlank() }
        fun act(words: String) = actions.find { Regex(words, RegexOption.IGNORE_CASE).containsMatchIn(it.title) }
        val yes = act("annehmen|answer|accept"); val no = act("ablehnen|auflegen|beenden|decline|reject|hang|end")
        val answer = x.getParcelable<PendingIntent>("android.answerIntent") ?: yes?.actionIntent
        val end = x.getParcelable<PendingIntent>("android.hangUpIntent") ?: x.getParcelable<PendingIntent>("android.declineIntent") ?: no?.actionIntent
        if (answer == null && end == null) return null
        val type = x.getInt("android.callType", 0)
        val incoming = type == 1 || type != 2 && answer != null
        val name = x.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.ifBlank { null } ?: tr("Anruf", "Call")
        val more = actions.filter { it !== yes && it !== no && it.actionIntent != answer && it.actionIntent != end }.take(2).map { it.title.toString() to it.actionIntent }
        return Call(s.key, s.packageName, name, appName(s.packageName), incoming, if (n.`when` > 0) n.`when` else s.postTime, if (incoming) answer else null, end, more, n.contentIntent)
    }

    companion object {
        private var live: NoteService? = null
        fun dismiss(keys: List<String>) { runCatching { live?.cancelNotifications(keys.toTypedArray()) } }
        fun dismiss(key: String) { runCatching { live?.cancelNotification(key) } }
        fun allowed(c: Context) = android.provider.Settings.Secure.getString(c.contentResolver, "enabled_notification_listeners")?.contains(c.packageName + "/") == true
    }
}

class Media(private val ctx: Context) {
    var track by mutableStateOf<Track?>(null); private set
    /** App, die gerade abspielt. */
    var pkg by mutableStateOf<String?>(null); private set
    /** Zuletzt gehört. Bleibt erhalten, wenn die Musik-App längst zu ist. */
    class Last(val title: String, val artist: String, val pkg: String, val art: ImageBitmap?)
    private val store = ctx.getSharedPreferences("musik", Context.MODE_PRIVATE)
    private val cover = java.io.File(ctx.filesDir, "zuletzt.png")
    var last by mutableStateOf(store.getString("pkg", null)?.let { p -> Last(store.getString("title", "") ?: "", store.getString("artist", "") ?: "", p, runCatching { android.graphics.BitmapFactory.decodeFile(cover.path)?.asImageBitmap() }.getOrNull()) }); private set
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    private fun remember(t: Track, pkg: String) {
        val old = last
        if (old != null && old.title == t.title && old.artist == t.artist && old.pkg == pkg && (old.art != null || t.art == null)) return
        last = Last(t.title, t.artist, pkg, t.art)
        store.edit().putString("title", t.title).putString("artist", t.artist).putString("pkg", pkg).apply()
        val b = t.art?.asAndroidBitmap()
        kotlin.concurrent.thread { runCatching { if (b == null) cover.delete() else cover.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } } }
    }

    fun openLast() { last?.let { l -> runCatching { ctx.startActivity(ctx.packageManager.getLaunchIntentForPackage(l.pkg)!!.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } } }

    /** Weiterhören: erst höflich über die Play-Taste, rührt sich nichts, öffnet sich die Musik-App. */
    fun resume() {
        val audio = ctx.getSystemService(android.media.AudioManager::class.java)
        for (a in intArrayOf(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP)) audio.dispatchMediaKeyEvent(android.view.KeyEvent(a, android.view.KeyEvent.KEYCODE_MEDIA_PLAY))
        main.postDelayed({ if (track?.playing != true && !audio.isMusicActive) openLast() }, 2500)
    }

    private val sessions = ctx.getSystemService(MediaSessionManager::class.java)
    private val component = ComponentName(ctx, NoteService::class.java)
    private var current: MediaController? = null
    private var watching = false

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(s: PlaybackState?) { choose() }
        override fun onMetadataChanged(m: MediaMetadata?) = read()
        override fun onSessionDestroyed() { choose() }
    }

    fun start() {
        if (!NoteService.allowed(ctx)) { track = null; return }
        runCatching {
            if (!watching) { sessions.addOnActiveSessionsChangedListener({ choose() }, component); watching = true }
            choose()
        }
    }

    private fun choose() {
        val all = runCatching { sessions.getActiveSessions(component) }.getOrDefault(emptyList())
        val next = all.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: all.firstOrNull { it.sessionToken == current?.sessionToken } ?: all.firstOrNull { it.metadata != null }
        if (next?.sessionToken != current?.sessionToken) { current?.unregisterCallback(callback); current = next; next?.registerCallback(callback) }
        read()
    }

    private fun read() {
        val c = current; val m = c?.metadata; val s = c?.playbackState
        pkg = c?.packageName
        val title = m?.getString(MediaMetadata.METADATA_KEY_TITLE)
        if (title.isNullOrBlank() || s == null || s.state == PlaybackState.STATE_STOPPED || s.state == PlaybackState.STATE_NONE) { track = null; return }
        val art = (m.getBitmap(MediaMetadata.METADATA_KEY_ART) ?: m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART))?.let { runCatching { Bitmap.createScaledBitmap(it, 300, 300, true).asImageBitmap() }.getOrNull() }
        track = Track(title, m.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: "", art, s.state == PlaybackState.STATE_PLAYING, m.getLong(MediaMetadata.METADATA_KEY_DURATION), s.position, s.lastPositionUpdateTime, s.playbackSpeed, extras(c, s), s.actions and PlaybackState.ACTION_SEEK_TO != 0L).also { remember(it, c.packageName) }
    }

    /** Die Zeichen liegen in der Musik-App selbst und werden nur einmal geladen. */
    private val icons = HashMap<String, ImageBitmap?>()
    private fun extras(c: MediaController, s: PlaybackState) = s.customActions.orEmpty().take(2).map { a ->
        val icon = icons.getOrPut(c.packageName + a.icon) { runCatching {
            val d = ctx.packageManager.getResourcesForApplication(c.packageName).getDrawable(a.icon, null).mutate()
            d.setTint(android.graphics.Color.WHITE)
            Bitmap.createBitmap(72, 72, Bitmap.Config.ARGB_8888).also { d.setBounds(0, 0, 72, 72); d.draw(android.graphics.Canvas(it)) }.asImageBitmap()
        }.getOrNull() }
        Track.Extra(a.name?.toString() ?: tr("Mehr", "More"), icon, a.action)
    }

    fun extra(e: Track.Extra) { runCatching { current?.transportControls?.sendCustomAction(e.action, null) } }
    fun seek(p: Float) { track?.let { t -> if (t.seekable && t.duration > 0) current?.transportControls?.seekTo((p * t.duration).toLong()) } }
    fun toggle() { current?.transportControls?.run { if (track?.playing == true) pause() else play() } }
    fun next() { current?.transportControls?.skipToNext() }
    fun previous() { current?.transportControls?.skipToPrevious() }
    fun openApp(): PendingIntent? = current?.sessionActivity
}
