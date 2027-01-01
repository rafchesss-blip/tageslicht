package de.tageslicht.launcher

import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import java.net.Inet4Address

/**
 * Für Entwickler: Android schaltet „Debugging über WLAN“ bei jedem Verlassen des WLANs ab.
 * Im gemerkten Heimnetz schaltet der Wächter es wieder ein, in anderen Netzen nie. Das geht nur mit einer Erlaubnis,
 * die sich allein am Computer erteilen lässt (aufspielen.py --debugging). Verbinden dürfen sich weiter nur gekoppelte Computer.
 */
class Debugging(private val c: Context) {
    private val model = (c.applicationContext as TagesApp).model
    private val net = c.getSystemService(ConnectivityManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var here: String? = null
    /** Vertraut Android dem Netz nicht, soll die Nachfrage nicht endlos wiederkommen. */
    private var tries = 0
    private val again = Runnable {
        if (allowed(c) && here != null && here == model.design.adbHome && !isOn(c) && tries < 3) { tries++; set(c, true); main.removeCallbacks(calm); main.postDelayed(calm, 600_000) }
    }
    /** Hat es zehn Minuten gehalten, zählen die alten Versuche nicht mehr. */
    private val calm = Runnable { if (isOn(c)) { tries = 0 } }
    private fun soon(ms: Long) { main.removeCallbacks(again); main.postDelayed(again, ms) }
    private val wifi = object : ConnectivityManager.NetworkCallback() {
        override fun onLinkPropertiesChanged(n: Network, p: LinkProperties) { val s = sign(p); main.post { if (s != here) { here = s; tries = 0; soon(3000) } } }
        override fun onLost(n: Network) { main.post { here = null } }
    }
    private val watch = object : ContentObserver(main) { override fun onChange(self: Boolean) = soon(20_000) }

    fun start() {
        if (!allowed(c)) return
        runCatching {
            net.registerNetworkCallback(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), wifi)
            c.contentResolver.registerContentObserver(Settings.Global.getUriFor(KEY), false, watch)
        }
    }
    fun stop() { main.removeCallbacksAndMessages(null); runCatching { net.unregisterNetworkCallback(wifi) }; c.contentResolver.unregisterContentObserver(watch) }

    companion object {
        private const val KEY = "adb_wifi_enabled"
        fun allowed(c: Context) = c.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED
        fun isOn(c: Context) = Settings.Global.getInt(c.contentResolver, KEY, 0) == 1
        fun set(c: Context, on: Boolean) { runCatching { Settings.Global.putInt(c.contentResolver, KEY, if (on) 1 else 0) } }
        /**
         * Woran das Netz wiedererkannt wird. Die normale Adresse ist bei fast jeder Fritzbox gleich,
         * die lokale IPv6-Adresse des Routers enthält meist seine Gerätenummer und ist je Router anders.
         */
        private fun sign(p: LinkProperties): String? {
            val router = p.routes.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway?.hostAddress ?: return null
            val own = p.routes.firstOrNull { it.isDefaultRoute && it.gateway is java.net.Inet6Address }?.gateway?.hostAddress?.substringBefore('%').orEmpty()
            return router + "/" + p.linkAddresses.firstOrNull { it.address is Inet4Address }?.prefixLength + if (own.startsWith("fe80")) " $own" else ""
        }
        /** Falsch, wenn das Netz kein eigenes Merkmal hat und mit anderen verwechselt werden kann. */
        fun unique(sign: String) = " " in sign
        /** Das WLAN, mit dem das Handy gerade verbunden ist. */
        fun home(c: Context): String? {
            val n = c.getSystemService(ConnectivityManager::class.java)
            @Suppress("DEPRECATION")
            return n.allNetworks.firstOrNull { n.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }?.let { n.getLinkProperties(it) }?.let(::sign)
        }
    }
}
