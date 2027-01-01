package de.tageslicht.launcher

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Rechnet, was in der Suche steht. null, wenn es keine Rechnung ist. */
object Calc {
    private val SHAPE = Regex("[0-9+\\-*/×÷:x^%(),.\\s]{3,60}")
    fun solve(q: String): String? {
        val s = q.trim().lowercase().removeSuffix("=").trim()
        if (!SHAPE.matches(s) || s.none { it.isDigit() } || s.drop(1).none { it in "+-*/×÷:x^%" }) return null
        val v = runCatching { Reader(s.filterNot { it.isWhitespace() }.replace(',', '.')).all() }.getOrNull() ?: return null
        if (v.isNaN() || v.isInfinite()) return null
        val t = java.math.BigDecimal(v).round(java.math.MathContext(12)).stripTrailingZeros()
        val plain = if (t.signum() == 0) "0" else if (kotlin.math.abs(t.precision() - t.scale()) > 15) t.toString() else t.toPlainString()
        return if (Sprache.en) plain else plain.replace('.', ',')
    }
    private class Reader(val s: String) {
        var i = 0
        fun all(): Double { val v = sum(); require(i == s.length); return v }
        private fun eat(c: String): Char? = s.getOrNull(i)?.takeIf { it in c }?.also { i++ }
        private fun sum(): Double { var v = product(); while (true) { val o = eat("+-") ?: return v; val w = product(); v = if (o == '+') v + w else v - w } }
        private fun product(): Double { var v = signed(); while (true) { val o = eat("*x×/÷:") ?: return v; val w = signed(); v = if (o in "*x×") v * w else v / w } }
        private fun signed(): Double { val o = eat("+-") ?: return power(); val v = signed(); return if (o == '-') -v else v }
        private fun power(): Double { var v = atom(); while (eat("%") != null) v /= 100; return if (eat("^") != null) Math.pow(v, signed()) else v }
        private fun atom(): Double {
            if (eat("(") != null) { val v = sum(); require(eat(")") != null); return v }
            val from = i; while (s.getOrNull(i)?.let { it.isDigit() || it == '.' } == true) i++
            return s.substring(from, i).toDouble()
        }
    }
}

private class Person(val id: Long, val key: String, val name: String, val phone: Boolean)

private fun find(c: Context, q: String): List<Person> = runCatching {
    c.contentResolver.query(Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_FILTER_URI, Uri.encode(q)), arrayOf("_id", "lookup", "display_name", "has_phone_number"), null, null, null)?.use { r ->
        buildList { while (size < 3 && r.moveToNext()) add(Person(r.getLong(0), r.getString(1) ?: "", r.getString(2) ?: continue, r.getInt(3) > 0)) }
    }
}.getOrNull().orEmpty()

private fun number(c: Context, id: Long): String? = runCatching { c.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, arrayOf("data1"), "contact_id=?", arrayOf("$id"), "is_super_primary DESC, is_primary DESC")?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull()

/** Rechnung und Kontakte über den gefundenen Apps. Alles bleibt auf dem Handy. */
@Composable
fun SearchExtras(a: MainActivity, query: String) {
    val m = a.model; val q = query.trim(); val tint = Color(m.design.tint)
    val shape = RoundedCornerShape(20.dp)
    val sum = remember(q, Sprache.en) { Calc.solve(q) }
    if (sum != null) Row(Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(shape).background(Color.White.copy(.1f)).clickable { a.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("", sum)); m.toast(tr("Kopiert", "Copied")) }.padding(18.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("= $sum", Modifier.weight(1f), fontSize = 28.sp, fontWeight = FontWeight.Light, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(tr("Kopieren", "Copy"), color = tint, fontSize = 15.sp)
    }
    if (!m.design.searchPeople || q.length < 2 || sum != null) return
    val may = remember(a.checks) { a.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED }
    if (!may) {
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(shape).background(Color.White.copy(.07f)).padding(start = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Auch Kontakte finden?", "Find contacts too?"), Modifier.weight(1f), fontSize = 15.sp)
            Text(tr("Erlauben", "Allow"), Modifier.clickable { a.askContacts() }.padding(12.dp, 14.dp), color = tint, fontSize = 15.sp)
            GlyphButton(Glyphs.close, tr("Nicht mehr fragen", "Do not ask again"), 18.dp) { m.change("searchPeople", false) }
        }
        return
    }
    val people by produceState(emptyList<Person>(), q) { delay(120); value = withContext(Dispatchers.IO) { find(a, q) } }
    for (p in people) Row(Modifier.fillMaxWidth().clip(shape).clickable { a.open(Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.getLookupUri(p.id, p.key) ?: ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, p.id))) }.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(tint.copy(.3f)), Alignment.Center) { Text(p.name.take(1).uppercase(), fontSize = 20.sp) }
        Text(p.name, Modifier.weight(1f).padding(start = 16.dp), fontSize = 19.sp, fontWeight = FontWeight.Light, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (p.phone) GlyphButton(Glyphs.phone, tr("${p.name} anrufen", "Call ${p.name}"), 22.dp) { number(a, p.id)?.let { a.open(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", it, null))) } }
    }
}
