package de.tageslicht.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.KeyguardManager
import android.app.WallpaperManager
import android.app.role.RoleManager
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK
import android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.PowerManager
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.animation.ValueAnimator
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlin.concurrent.thread

class MainActivity : ComponentActivity() {
    val model: Model get() = (application as TagesApp).model
    lateinit var volume: VolumeView
    /** Offenes Kontextmenü einer App. */
    var menu by mutableStateOf<MenuTarget?>(null)
    /** Kennung des offenen Ordners, und ob gerade Apps dafür ausgesucht werden. */
    var folder by mutableStateOf<String?>(null)
    var folderPick by mutableStateOf(false)
    /** Seite der Gestaltung, die von der Insel aus aufgehen soll. */
    var openTab by mutableStateOf<Int?>(null)
    /** Geladene Datei, die noch auf ein Ja wartet: woher und was drin ist. */
    var incoming by mutableStateOf<Pair<Uri, String>?>(null)
    private val saveFile = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { if (it != null) model.backup(it) }
    private val loadFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) lifecycleScope.launch { val what = model.peek(u); if (what == null) model.toast(tr("Diese Datei passt nicht zu Tageslicht", "This file does not fit Tageslicht")) else incoming = u to what } }
    fun saveAll() { runCatching { saveFile.launch("Tageslicht-" + Modes.day(java.util.Calendar.getInstance()) + ".zip") }.onFailure { model.toast(tr("Keine passende App gefunden", "No matching app found")) } }
    fun loadAll() { runCatching { loadFile.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed")) }.onFailure { model.toast(tr("Keine passende App gefunden", "No matching app found")) } }
    fun shareLook() {
        val f = model.lookFile() ?: return
        val u = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.teilen", f)
        open(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = android.content.ClipData.newRawUri("", u) }, null))
    }
    /** Zählt hoch, damit Seiten nach der Rückkehr aus Android ihre Berechtigungen neu prüfen. */
    var checks by mutableIntStateOf(0); private set
    private var photosForLock = false
    private val pickPhotos = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30)) { if (it.isNotEmpty()) model.addPhotos(photosForLock, it) }
    lateinit var city: SceneView
    lateinit var widgetHost: AppWidgetHost
    val widgetManager: AppWidgetManager by lazy { AppWidgetManager.getInstance(this) }

    var secretOpen by mutableStateOf(false)
    /** Zählt bei jedem Druck auf Home hoch, die Oberfläche geht dann zur ersten Seite zurück. */
    var homePresses by mutableIntStateOf(0)
    var now by mutableLongStateOf(System.currentTimeMillis()); private set
    private var pendingWidget = -1
    /** Widget, das gerade bearbeitet wird, sonst -1. */
    var widgetEdit by androidx.compose.runtime.mutableIntStateOf(-1)

    private val clock = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { now = System.currentTimeMillis(); city.refreshTime(); model.refreshInfo() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        pendingWidget = savedInstanceState?.getInt("pending", -1) ?: -1
        widgetHost = AppWidgetHost(applicationContext, 4711)
        city = SceneView(this)
        setContent { LauncherUi(this) }
        volume = VolumeView(this)
        placeVolume()
        if (savedInstanceState == null) openTab = intent.tab()
    }
    private fun Intent.tab() = if (hasExtra("gestalten")) getIntExtra("gestalten", 0).coerceIn(0, 7) else null

    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); outState.putInt("pending", pendingWidget) }
    override fun onStart() {
        super.onStart()
        runCatching { widgetHost.startListening() }
        now = System.currentTimeMillis()
        registerReceiver(clock, IntentFilter(Intent.ACTION_TIME_TICK).apply { addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED) })
        model.refreshInfo()
        model.media.start()
        syncLock()
    }

    override fun onResume() {
        super.onResume()
        // Nach dem Festlegen startet Android die Seite neu, darum merkt sich das Model, dass nur noch das fehlte.
        if (model.awaitHome && isHome(this)) { model.awaitHome = false; model.changeSetup(true) }
        // Hier statt in onStart, denn hinter den kleinen Fragefenstern von Android läuft die Seite weiter.
        checks++
        applySaving()
        city.running = true
    }

    override fun onPause() { city.running = false; super.onPause() }
    override fun onStop() { unregisterReceiver(clock); runCatching { widgetHost.stopListening() }; secretOpen = false; super.onStop() }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); secretOpen = false; menu = null; folder = null; folderPick = false; openTab = intent.tab(); homePresses++; VolumeKeys.live?.closePanel() }

    fun placeVolume() {
        val d = resources.displayMetrics.density
        volume.design = model.design
        val lp = FrameLayout.LayoutParams((66 * d).toInt(), (236 * d).toInt(), Gravity.CENTER_VERTICAL or if (model.design.volumeLeft) Gravity.START else Gravity.END)
        if (volume.parent == null) addContentView(volume, lp) else volume.layoutParams = lp
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val dir = VolumeView.direction(e)
        if (dir != 0 && model.timers.ringing) { model.timers.stop(); return true }
        if (dir == 0 || !VolumeView.mayHandle(this)) return super.dispatchKeyEvent(e)
        if (e.action == KeyEvent.ACTION_DOWN) volume.step(dir)
        return true
    }

    fun choosePhotos(lock: Boolean) { photosForLock = lock; pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

    /** Der eigene Sperrbildschirm braucht einen laufenden Dienst, sonst verpasst er das Ausschalten des Displays. */
    fun syncLock() {
        val i = Intent(this, LockService::class.java)
        if (model.design.lockOn && Settings.canDrawOverlays(this)) runCatching { startForegroundService(i) } else stopService(i)
    }

    /** Setzt das Sperrbild von Android passend zum eigenen. */
    fun setSystemLockImage() {
        val v = SceneView(this)
        val w = window.decorView.width
        val h = window.decorView.height
        v.lat = model.lat; v.lon = model.lon
        v.backdrop = model.design.lock; v.turn = model.photoTurn(model.design.lock)
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        // Fotos laden im Hintergrund, danach ist auch das Einblenden vorbei.
        window.decorView.postDelayed({
            val b = v.snapshot()
            thread {
                val ok = runCatching { WallpaperManager.getInstance(this).setBitmap(b, null, true, WallpaperManager.FLAG_LOCK) }.isSuccess
                runOnUiThread { model.toast(if (ok) tr("Sperrbild gesetzt", "Lock screen picture set") else tr("Das hat nicht geklappt", "That did not work")) }
            }
        }, 1800)
    }

    fun applySaving() {
        city.saving = model.saving || getSystemService(PowerManager::class.java).isPowerSaveMode || !ValueAnimator.areAnimatorsEnabled()
    }

    // Versteckte Apps

    @Suppress("DEPRECATION")
    fun unlockSecret() {
        if (!getSystemService(KeyguardManager::class.java).isDeviceSecure) {
            model.toast(tr("Ohne Displaysperre ist das Versteck nicht geschützt", "Without a screen lock the hidden apps are not protected"))
            secretOpen = true
            return
        }
        val prompt = BiometricPrompt.Builder(this).setTitle(tr("Versteckte Apps", "Hidden apps"))
        if (Build.VERSION.SDK_INT >= 30) prompt.setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL) else prompt.setDeviceCredentialAllowed(true)
        prompt.build().authenticate(CancellationSignal(), mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { secretOpen = true }
        })
    }

    // Widgets

    fun addWidget(info: AppWidgetProviderInfo) {
        val id = widgetHost.allocateAppWidgetId()
        pendingWidget = id
        if (widgetManager.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null)) configureWidget(id)
        else startForResult(Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile), BIND)
    }

    private fun configureWidget(id: Int) {
        val info = widgetManager.getAppWidgetInfo(id)
        val optional = Build.VERSION.SDK_INT >= 28 && info != null &&
            info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0
        if (info?.configure != null && !optional) {
            runCatching { widgetHost.startAppWidgetConfigureActivityForResult(this, id, 0, CONFIGURE, null) }.onFailure { finishWidget(id) }
        } else finishWidget(id)
    }

    private fun finishWidget(id: Int) {
        pendingWidget = -1
        val info = widgetManager.getAppWidgetInfo(id)
        if (info == null) { widgetHost.deleteAppWidgetId(id); return }
        val density = resources.displayMetrics.density
        model.saveWidgets(model.widgets + WidgetItem(id, 0f, 0f, if (info.minWidth / density < 170) WidgetItem.HALF else WidgetItem.FULL, (info.minHeight / density).coerceIn(80f, 400f)))
        widgetEdit = id
    }

    fun removeWidget(id: Int) { widgetHost.deleteAppWidgetId(id); model.saveWidgets(model.widgets.filter { it.id != id }) }

    @Suppress("DEPRECATION")
    private fun startForResult(i: Intent, code: Int) { runCatching { startActivityForResult(i, code) }.onFailure { model.toast(tr("Das geht auf diesem Gerät nicht", "Not possible on this device")) } }

    @SuppressLint("MissingSuperCall")
    @Deprecated("AppWidgetHost liefert sein Ergebnis nur über diesen Weg")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        val id = pendingWidget
        if (id == -1 || requestCode != BIND && requestCode != CONFIGURE) return
        when {
            resultCode != Activity.RESULT_OK -> { widgetHost.deleteAppWidgetId(id); pendingWidget = -1 }
            requestCode == BIND -> configureWidget(id)
            else -> finishWidget(id)
        }
    }

    // Kleine Wege nach draußen

    fun open(i: Intent) { runCatching { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { model.toast(tr("Keine passende App gefunden", "No matching app found")) } }
    fun openClock() = open(Intent(AlarmClock.ACTION_SHOW_ALARMS))
    fun openEvent(e: Event) = open(Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, e.id)))
    fun openCalendar() = open(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR))
    fun uninstall(a: App) = open(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", a.component.packageName, null)).putExtra(Intent.EXTRA_USER, a.user))
    fun askCalendar() {
        ask(Manifest.permission.READ_CALENDAR, CALENDAR)
    }

    fun askSound() = ask(Manifest.permission.RECORD_AUDIO, SOUND)

    fun askContacts() = ask(Manifest.permission.READ_CONTACTS, CONTACTS)
    /** Sperrt wie die Einschalttaste, Fingerabdruck geht danach noch. */
    fun lockNow() {
        val s = VolumeKeys.live
        if (s == null) model.toast(tr("Zum Sperren muss die Bedienungshilfe an sein", "Locking needs the accessibility service to be on"))
        else { model.buzz(); s.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN) }
    }

    private val asked = mutableSetOf<String>()
    private fun ask(permission: String, code: Int) {
        // Nach zweimaligem Ablehnen fragt Android nicht mehr, dann bleibt nur die App-Info.
        if (!asked.add(permission) && !shouldShowRequestPermissionRationale(permission)) open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        else requestPermissions(arrayOf(permission), code)
    }

    @Deprecated("Einfachster Weg für eine einzelne Berechtigung")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        @Suppress("DEPRECATION") super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        checks++
        model.refreshInfo()
    }

    fun askOverlay() = open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.fromParts("package", packageName, null)))

    fun askDefault() {
        val roles = getSystemService(RoleManager::class.java)
        if (roles.isRoleAvailable(RoleManager.ROLE_HOME) && !roles.isRoleHeld(RoleManager.ROLE_HOME)) startForResult(roles.createRequestRoleIntent(RoleManager.ROLE_HOME), ROLE)
        else open(Intent(Settings.ACTION_HOME_SETTINGS))
    }

    @SuppressLint("WrongConstant", "PrivateApi")
    fun openNotifications() { runCatching { Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(getSystemService("statusbar")) } }

    private companion object { const val BIND = 1; const val CONFIGURE = 2; const val CALENDAR = 3; const val ROLE = 4; const val SOUND = 5; const val CONTACTS = 6 }
}
