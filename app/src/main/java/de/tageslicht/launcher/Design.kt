package de.tageslicht.launcher

import org.json.JSONArray
import org.json.JSONObject

/** Ein Hintergrund. Unveränderlich, with() liefert eine geänderte Kopie. */
class Backdrop(val j: JSONObject) {
    val kind: String = j.optString("kind", "stadt")
    /** -1 folgt der echten Uhrzeit, sonst feste Szenenstunde. */
    val mood: Int = j.optInt("mood", -1)
    val c1: Int = j.optInt("c1", 0xFF31407F.toInt())
    val c2: Int = j.optInt("c2", 0xFFE08A7B.toInt())
    val photos: List<String> = j.optJSONArray("photos")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList()
    val every: String = j.optString("every", "oeffnen")
    val dim: Float = j.optDouble("dim", .15).toFloat()
    val hasBody get() = kind != "verlauf" && kind != "fotos"
    val id: String = j.toString()
    fun with(k: String, v: Any) = Backdrop(JSONObject(id).put(k, if (v is List<*>) JSONArray(v) else v))
}

/** Alles, was man gestalten kann, an einer Stelle. Jede Oberfläche liest daraus. */
class Design(val j: JSONObject) {
    val look: String = j.optString("look", "glas")
    val tint: Int = j.optInt("tint", 0xFFFFC27D.toInt())
    val shape: String = j.optString("shape", "weich")
    val iconSize: Int = j.optInt("iconSize", 56)
    val labels: Boolean = j.optBoolean("labels", true)
    val rows: Int = j.optInt("rows", 1)
    val font: String = j.optString("font", "duenn")
    val clockSize: Int = j.optInt("clockSize", 78)
    val clockTint: Boolean = j.optBoolean("clockTint", false)
    val clockCenter: Boolean = j.optBoolean("clockCenter", false)
    /** Wetter im Hintergrund: echt, aus oder fest gewählt. */
    val sky: String = j.optString("sky", "echt")
    /** Jahreszeit im Hintergrund: echt, aus oder fest gewählt. */
    val season: String = j.optString("season", "echt")
    /** Züge, Flugzeuge und Vögel. */
    val alive: Boolean = j.optBoolean("alive", true)
    val cityBeat: Boolean = j.optBoolean("cityBeat", true)
    /** Nachts leuchten nur so viele Fenster, wie Akku da ist. */
    val cityPower: Boolean = j.optBoolean("cityPower", true)
    /** Jede Mitteilung leuchtet als Fenster in der Farbe ihrer App. */
    val cityNotes: Boolean = j.optBoolean("cityNotes", true)
    /** Die Stadt fängt klein an und wächst mit den Wochen. */
    val cityGrow: Boolean = j.optBoolean("cityGrow", true)
    /** Sternschnuppen, Regenbogen und noch etwas. */
    val rare: Boolean = j.optBoolean("rare", true)
    /** Doppelt auf den Homescreen tippen sperrt das Handy. */
    val tapLock: Boolean = j.optBoolean("tapLock", true)
    val searchPeople: Boolean = j.optBoolean("searchPeople", true)
    val weather: Boolean = j.optBoolean("weather", true)
    val event: Boolean = j.optBoolean("event", true)
    val music: Boolean = j.optBoolean("music", false)
    val lockOn: Boolean = j.optBoolean("lockOn", false)
    val lockFont: String = j.optString("lockFont", "duenn")
    val lockClockSize: Int = j.optInt("lockClockSize", 96)
    val lockBattery: Boolean = j.optBoolean("lockBattery", true)
    val lockWeather: Boolean = j.optBoolean("lockWeather", true)
    val lockEvent: Boolean = j.optBoolean("lockEvent", false)
    val lockMusic: Boolean = j.optBoolean("lockMusic", true)
    val lockNotes: Boolean = j.optBoolean("lockNotes", true)
    val lockNoteText: Boolean = j.optBoolean("lockNoteText", false)
    val lockPanel: Boolean = j.optBoolean("lockPanel", true)
    val lockButtons: Boolean = j.optBoolean("lockButtons", true)
    val volume: String = j.optString("volume", "pille")
    val volumeLeft: Boolean = j.optBoolean("volumeLeft", false)
    val volumeSkin: String = j.optString("volumeSkin", "look")
    /** Der Skin, der wirklich gezeichnet wird. */
    val skin: String get() = when { volumeSkin != "look" -> volumeSkin; look in Materials.TEXTURED || look == "neon" -> look; else -> "farbe" }
    val waveAudio: Boolean = j.optBoolean("waveAudio", true)
    val island: Boolean = j.optBoolean("island", true)
    /** Verhalten der Insel je Situation (ruhe, musik, anruf, hinweis): klein, gross, punkt oder aus. */
    fun isle(situation: String): String = j.optString("isle_" + situation, if (situation == "ruhe") "aus" else "klein")
    /** Maße der Insel: W und H gelten für die kleine Form, B für die Breite der großen. */
    fun isleSize(which: String, situation: String): Float = j.optDouble("isle" + which + "_" + situation, 1.0).toFloat()
    val isleX: Float = j.optDouble("isleX", 0.0).toFloat()
    val isleY: Float = j.optDouble("isleY", 0.0).toFloat()
    /** Countdown in der letzten Minute des Jahres. */
    val newYear: Boolean = j.optBoolean("newYear", true)
    /** Die laufende Schulstunde in der Insel. */
    val planIsle: Boolean = j.optBoolean("planIsle", true)
    /** Eigene Knöpfe im Schnellzugriff, siehe Actions. */
    val isleActions: List<String> = j.optJSONArray("isleActions")?.let { a -> List(a.length()) { a.optString(it) }.filter { it.isNotBlank() }.distinct().take(Actions.MAX) } ?: listOf("licht", "foto", "sperren", "zentrale")
    /** Was langes Drücken auf die Insel macht. */
    val isleHold: String = j.optString("isleHold", "musik")
    val isleStay: Int = j.optInt("isleStay", 5)
    /** Netz, in dem „Debugging über WLAN“ anbleiben soll. Leer heißt aus. */
    val adbHome: String = j.optString("adbHome", "")
    val islandLook: Boolean = j.optBoolean("islandLook", false)
    val panel: Boolean = j.optBoolean("panel", true)
    /** Schalter der Zentrale in ihrer Reihenfolge. Apps stehen als app:Schlüssel darin. */
    val tiles: List<String> = j.optString("tiles", "wlan,daten,bluetooth,licht,vibration,stoeren,drehen,foto,sperren,auto,wach,wecker,kamera,timer,modus,standort,flug").split(",").filter { it.isNotBlank() }
    /** Mitteilungen auch bei „Nicht stören“ in der Insel zeigen. */
    val popQuiet: Boolean = j.optBoolean("popQuiet", false)
    val panelAll: Boolean = j.optBoolean("panelAll", true)
    val buzz: Boolean = j.optBoolean("buzz", true)
    /** Bundesland für die Ferien, zum Beispiel BE. Leer heißt noch nicht gewählt. */
    val land: String = j.optString("land", "")
    /** In Ferien und an Feiertagen bleibt der Modus Schule aus. */
    val schoolFree: Boolean = j.optBoolean("schoolFree", true)
    fun modeQuiet(mode: String): Boolean = j.optBoolean("still_" + mode, false)
    val home = Backdrop(j.optJSONObject("home") ?: JSONObject())
    val lock = Backdrop(j.optJSONObject("lock") ?: JSONObject().put("kind", "berge"))
    fun with(k: String, v: Any) = Design(JSONObject(j.toString()).put(k, if (v is Backdrop) v.j else v))
    fun without(prefix: String) = Design(JSONObject(j.toString()).apply { keys().asSequence().toList().filter { it.startsWith(prefix) }.forEach { remove(it) } })
    /** Ändert sich dieser Text, müssen die Symbole neu gezeichnet werden. */
    val iconKey get() = look + tint + shape
}
