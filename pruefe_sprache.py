#!/usr/bin/env python3
"""Findet sichtbare deutsche Texte, die nicht in tr("Deutsch", "English") stehen."""
import re, sys
from pathlib import Path

ORDNER = Path(__file__).parent / "app/src/main"
# Schlüssel, Namen und Bundesländer dürfen deutsch dastehen.
ERLAUBT = {"für Entwickler"}
DEUTSCH = re.compile(r"[äöüÄÖÜß„]|\b(der|die|das|und|ist|nicht|kein|keine|mit|von|für|Aus|Ein|Uhr|Heute|Morgen|Schule|Zuhause|Schlafen|Fertig|Entfernen|Farbe|Wetter|Musik|Anruf|Ruhe)\b")


def ohne_tr(s):
    """Quelltext ohne Kommentare und ohne die Klammern von tr(…)."""
    s = re.sub(r"/\*.*?\*/", lambda m: "\n" * m[0].count("\n"), s, flags=re.S)
    s = re.sub(r"(^|\s)//.*", r"\1", s)
    raus, i = [], 0
    while i < len(s):
        if s.startswith("tr(", i) and not (i and (s[i - 1].isalnum() or s[i - 1] in "_.")):
            tiefe, text = 0, False
            i += 2
            while True:
                c = s[i]
                if c == "\\": i += 1
                elif c == '"': text = not text
                elif not text and c == "(": tiefe += 1
                elif not text and c == ")":
                    tiefe -= 1
                    if not tiefe: break
                if c == "\n": raus.append(c)
                i += 1
        else:
            raus.append(s[i])
        i += 1
    return "".join(raus)


funde = []
for f in sorted(ORDNER.rglob("*.kt")):
    for n, zeile in enumerate(ohne_tr(f.read_text()).split("\n"), 1):
        if "@Deprecated" in zeile or "@Suppress" in zeile or ("LANDS" in zeile and "listOf" in zeile): continue
        for text in re.findall(r'"((?:[^"\\]|\\.)*)"', zeile):
            if DEUTSCH.search(text) and text not in ERLAUBT: funde.append(f"{f.name}:{n}: {text}")

namen = [set(re.findall(r'name="(\w+)"', (ORDNER / "res" / o / "strings.xml").read_text())) for o in ("values", "values-de")]
if namen[0] != namen[1]: funde.append(f"strings.xml: nur in einer Sprache: {namen[0] ^ namen[1]}")
print("\n".join(funde) or "Alle Texte sind zweisprachig.")
sys.exit(bool(funde))
