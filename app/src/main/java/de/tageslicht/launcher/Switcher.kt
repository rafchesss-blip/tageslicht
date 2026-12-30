package de.tageslicht.launcher

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.provider.Settings
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.delay

/**
 * WLAN, mobile Daten und Ähnliches darf keine normale App schalten. Darum öffnet sich verdeckt hinter der Zentrale
 * die Seite von Android, der Schalter dort wird umgelegt und die Seite wieder geschlossen.
 * Fenster werden nur währenddessen gelesen und nur die der Einstellungen und der Systemoberfläche.
 */
object Switcher {
    private const val UI = "com.android.systemui"
    private const val SET = "com.android.settings"

    /** Gesucht wird erst die Kennung, dann die Beschriftung. Ohne beides gilt der erste Schalter der Seite. */
    private class Job(val page: String, val id: String? = null, val label: Regex? = null, val old: String? = null)
    /** Hier zählt die Sprache des Handys, nicht die der App. Android schreibt Wi-Fi oft mit geschütztem Bindestrich (u2011). */
    private fun words(s: String) = Regex("^(" + s + ")$", RegexOption.IGNORE_CASE)
    private val jobs = mapOf(
        "wlan" to Job(Settings.Panel.ACTION_INTERNET_CONNECTIVITY, "wifi_toggle", words("wlan|wi[-\u2011]?fi")),
        "daten" to Job(Settings.Panel.ACTION_INTERNET_CONNECTIVITY, "mobile_toggle", words("mobile daten|mobile data")),
        "bluetooth" to Job("android.settings.BLUETOOTH_DASHBOARD_SETTINGS", old = Settings.ACTION_BLUETOOTH_SETTINGS),
        "standort" to Job(Settings.ACTION_LOCATION_SOURCE_SETTINGS),
        "sparen" to Job(Settings.ACTION_BATTERY_SAVER_SETTINGS),
        // Den Flugmodus verbirgt Android vor Bedienungshilfen, er öffnet weiter die Seite von Android.
        "hotspot" to Job("android.settings.TETHER_SETTINGS", null, words("(wlan|wi[-\u2011]?fi)[-\u2011 ]hotspot|hotspot")),
    )
    fun can(key: String) = key in jobs && VolumeKeys.live != null

    /** Legt den Schalter um. false heißt: nicht gefunden oder Android hat nicht reagiert. */
    suspend fun flip(s: VolumeKeys, key: String, want: Boolean): Boolean {
        val job = jobs[key] ?: return false
        val before = s.serviceInfo ?: return false
        val plain = before.flags
        try {
            s.serviceInfo = before.apply { flags = plain or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS }
            s.focusPanel(false)
            delay(80)
            fun open(page: String) = runCatching { s.startActivity(Intent(page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)) }.isSuccess
            if (!open(job.page) && (job.old == null || !open(job.old))) return false
            var node: AccessibilityNodeInfo? = null
            for (i in 0 until 40) { delay(100); node = find(s, job, i > 12); if (node?.isEnabled == true) break; if (job.label != null && (i == 16 || i == 24)) scroll(s) }
            if (node == null) return false
            var ok = node.isChecked == want
            if (!ok) {
                delay(120)
                press(find(s, job) ?: node)
                // Mobile Daten ausschalten fragt manchmal nach.
                for (i in 0 until 30) {
                    delay(120)
                    val yes = roots(s).firstNotNullOfOrNull { it.findAccessibilityNodeInfosByViewId("android:id/button1").firstOrNull() }
                    if (yes != null) { press(yes); continue }
                    if (find(s, job)?.isChecked == want) { ok = true; break }
                }
            }
            return ok
        } finally {
            // Nur zurück, solange die Seite noch da ist, sonst träfe es die App darunter.
            for (i in 0 until 4) { if (find(s, job) == null) break; s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK); delay(260) }
            s.focusPanel(true)
            s.serviceInfo = s.serviceInfo?.apply { flags = plain }
        }
    }

    private fun roots(s: AccessibilityService) = runCatching { s.windows.mapNotNull { it.root }.filter { it.packageName == UI || it.packageName == SET } }.getOrDefault(emptyList())

    private fun all(n: AccessibilityNodeInfo, out: MutableList<AccessibilityNodeInfo> = ArrayList()): List<AccessibilityNodeInfo> {
        if (out.size < 900) { out += n; for (i in 0 until n.childCount) n.getChild(i)?.let { all(it, out) } }
        return out
    }
    private fun isSwitch(n: AccessibilityNodeInfo) = n.isCheckable && n.className?.contains("Switch") == true

    /** deep sucht bei bekannter Kennung zusätzlich nach der Beschriftung, das dauert länger. */
    private fun find(s: AccessibilityService, job: Job, deep: Boolean = false): AccessibilityNodeInfo? {
        val roots = roots(s)
        if (job.id != null) for (r in roots) r.findAccessibilityNodeInfosByViewId(UI + ":id/" + job.id).firstOrNull { it.isCheckable }?.let { return it }
        if (job.id != null && !deep) return null
        for (r in roots) {
            if (job.id == null && r.packageName != SET) continue
            if (job.label == null) { all(r).firstOrNull(::isSwitch)?.let { return it }; continue }
            for (t in all(r)) if (t.text?.trim()?.let { job.label.matches(it) } == true) {
                // Von der Beschriftung nach oben, bis genau ein Schalter dazugehört.
                var up: AccessibilityNodeInfo? = t
                for (i in 0 until 5) { up = up?.parent ?: break; val hits = all(up).filter(::isSwitch); if (hits.size == 1) return hits[0]; if (hits.size > 1) break }
            }
        }
        return null
    }
    private fun press(n: AccessibilityNodeInfo) { var t: AccessibilityNodeInfo? = n; while (t != null && !t.isClickable) t = t.parent; (t ?: n).performAction(AccessibilityNodeInfo.ACTION_CLICK) }
    private fun scroll(s: AccessibilityService) { roots(s).filter { it.packageName == SET }.firstNotNullOfOrNull { r -> all(r).firstOrNull { it.isScrollable } }?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) }
}

/** Fragt nach einer Erlaubnis, ohne die App darunter zu verlassen. */
class AskActivity : android.app.Activity() {
    private var showed = false
    override fun onCreate(b: android.os.Bundle?) { super.onCreate(b); if (b == null) { showed = shouldShowRequestPermissionRationale(NEARBY); requestPermissions(arrayOf(NEARBY), 1) } }
    override fun onRequestPermissionsResult(code: Int, names: Array<out String>, results: IntArray) {
        // Zweimal abgelehnt fragt Android nicht mehr, dann hilft nur die App-Info.
        if (results.firstOrNull() == android.content.pm.PackageManager.PERMISSION_DENIED && !showed && !shouldShowRequestPermissionRationale(NEARBY))
            runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", packageName, null))) }
        finish()
    }
    companion object {
        const val NEARBY = "android.permission.BLUETOOTH_CONNECT"
        fun allowed(c: android.content.Context) = android.os.Build.VERSION.SDK_INT < 31 || c.checkSelfPermission(NEARBY) == android.content.pm.PackageManager.PERMISSION_GRANTED
        fun show(c: android.content.Context) { runCatching { c.startActivity(Intent(c, AskActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)) } }
    }
}
