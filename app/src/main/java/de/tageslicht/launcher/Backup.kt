package de.tageslicht.launcher

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Sichern und Teilen der Gestaltung als Zip mit einer JSON-Datei und den eigenen Fotos.
 * Die Datei kann von jemand anderem kommen, darum wird beim Laden alles geprüft und begrenzt.
 */
object Backup {
    private const val MAIN = "tageslicht.json"
    private val PHOTO = Regex("[0-9a-f-]{36}\\.jpg")
    /** Das gehört zu einem Look. Alles andere, etwa Modi, Bundesland oder Schalter, bleibt beim Teilen draußen. */
    private val LOOK = setOf("look", "tint", "shape", "iconSize", "labels", "rows", "font", "clockSize", "clockTint", "clockCenter", "sky", "season", "alive", "cityBeat", "cityPower", "cityNotes", "cityGrow", "rare", "lockFont", "lockClockSize", "volume", "volumeLeft", "volumeSkin", "waveAudio", "islandLook", "home", "lock")
    private val RANGE = mapOf("iconSize" to 44.0..68.0, "clockSize" to 48.0..110.0, "lockClockSize" to 60.0..130.0, "rows" to 1.0..3.0, "isleX" to -170.0..170.0, "isleY" to -20.0..140.0, "isleStay" to 3.0..8.0)

    fun write(out: OutputStream, j: JSONObject, photos: List<File>) = ZipOutputStream(out).use { z ->
        z.putNextEntry(ZipEntry(MAIN)); z.write(j.toString().toByteArray()); z.closeEntry()
        for (f in photos) if (f.exists()) { z.putNextEntry(ZipEntry("bg/" + f.name)); f.inputStream().use { it.copyTo(z) }; z.closeEntry() }
    }

    /** Liest die Datei. Mit einem Ordner werden auch die Fotos abgelegt, ohne wird nur nachgesehen. */
    fun read(input: InputStream, photos: File?): JSONObject? = ZipInputStream(input).use { z ->
        var j: JSONObject? = null; var n = 0
        while (true) {
            val e = z.nextEntry ?: break
            if (++n > 400) break
            if (e.name == MAIN) { j = JSONObject(String(limited(z, 2_000_000))); if (photos == null) break }
            else if (photos != null && e.name.startsWith("bg/") && PHOTO.matches(e.name.drop(3))) { val b = limited(z, 30_000_000); photos.mkdirs(); File(photos, e.name.drop(3)).let { if (!it.exists()) it.writeBytes(b) } }
        }
        j?.takeIf { it.optString("art") in setOf("look", "alles") && it.optJSONObject("design") != null }
    }
    private fun limited(s: InputStream, max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream(); val b = ByteArray(16_384)
        while (true) { val k = s.read(b); if (k < 0) return out.toByteArray(); out.write(b, 0, k); require(out.size() <= max) }
    }

    /** Nur der Look, ohne eigene Fotos. */
    fun look(d: Design): JSONObject {
        val j = JSONObject()
        for (k in LOOK) if (d.j.has(k)) { if ((k == "home" || k == "lock") && d.j.optJSONObject(k)?.optString("kind") == "fotos") continue; j.put(k, d.j.get(k)) }
        for (k in listOf("home", "lock")) j.optJSONObject(k)?.let { j.put(k, JSONObject(it.toString()).apply { remove("photos") }) }
        return JSONObject().put("art", "look").put("design", j)
    }
    /** Ein geladener Look legt sich über die eigene Gestaltung, eigene Fotos bleiben erhalten. */
    fun mixLook(mine: Design, theirs: JSONObject): Design {
        val out = JSONObject(mine.j.toString()); val safe = clean(theirs)
        for (k in safe.keys()) if (k in LOOK) out.put(k, if (k == "home" || k == "lock") safe.getJSONObject(k).put("photos", JSONArray((if (k == "home") mine.home else mine.lock).photos)) else safe.get(k))
        return Design(out)
    }

    fun clean(d: JSONObject): JSONObject {
        val out = JSONObject()
        fun ok(k: String, all: List<String>) = d.optString(k) in all
        for (k in d.keys()) {
            val v = d.get(k); val r = RANGE[k]
            when {
                k == "adbHome" -> {}
                k == "home" || k == "lock" -> (v as? JSONObject)?.let { out.put(k, scene(it)) }
                r != null -> (v as? Number)?.let { out.put(k, it.toDouble().coerceIn(r).let { x -> if (x % 1 == 0.0) x.toInt() else x }) }
                k.startsWith("isleW_") || k.startsWith("isleH_") || k.startsWith("isleB_") -> (v as? Number)?.let { out.put(k, it.toDouble().coerceIn(.55, 2.1)) }
                k.startsWith("von_") || k.startsWith("bis_") -> (v as? Number)?.let { out.put(k, it.toInt().coerceIn(0, 1439)) }
                k == "look" -> if (ok(k, IconStudio.LOOKS.map { it.first })) out.put(k, v)
                k == "volumeSkin" -> if (ok(k, Materials.SKINS.map { it.first })) out.put(k, v)
                k == "season" -> if (ok(k, Life.PICKS.map { it.first })) out.put(k, v)
                k == "land" -> if (ok(k, Modes.LANDS.map { it.first })) out.put(k, v)
                v is Boolean || v is String || v is Number || k == "isleActions" && v is JSONArray -> out.put(k, v)
            }
        }
        return out
    }
    /** mood wählt eine Stunde aus einer Tabelle, dim ist eine Deckkraft. */
    fun scene(b: JSONObject): JSONObject {
        val out = JSONObject().put("kind", b.optString("kind").takeIf { k -> SceneView.KINDS.any { it.first == k } } ?: "stadt").put("mood", b.optInt("mood", -1).coerceIn(-1, 23)).put("dim", b.optDouble("dim", .15).coerceIn(0.0, .7)).put("every", b.optString("every", "oeffnen"))
        for (k in listOf("c1", "c2")) if (b.has(k)) out.put(k, b.optInt(k))
        b.optJSONArray("photos")?.let { a -> out.put("photos", JSONArray(List(a.length()) { a.optString(it) }.filter { PHOTO.matches(it) })) }
        return out
    }
}
