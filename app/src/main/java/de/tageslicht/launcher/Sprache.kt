package de.tageslicht.launcher

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/** Deutsch oder Englisch. Ohne eigene Wahl gilt die Sprache des Handys, alles außer Deutsch wird Englisch. */
object Sprache {
    /** "auto", "de" oder "en" */
    var wahl by mutableStateOf("auto")
    /** Sprache des Handys, die Application meldet jede Änderung. */
    var system by mutableStateOf(Locale.getDefault().language)
    val en get() = if (wahl == "auto") system != "de" else wahl == "en"
    val code get() = if (en) "en" else "de"
    /** Für Datum und Wochentag, mit dem Land des Handys, wenn die Sprache passt. */
    val ort: Locale get() = Locale.getDefault().takeIf { it.language == code } ?: if (en) Locale.ENGLISH else Locale.GERMANY
}

/** Jeder sichtbare Text steht hier in beiden Sprachen nebeneinander. */
fun tr(de: String, en: String) = if (Sprache.en) en else de
