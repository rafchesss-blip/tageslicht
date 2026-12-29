# Tageslicht

Ein Android-Launcher mit einer lebendigen Stadt als Hintergrund. Sonne und Mond stehen dort, wo sie gerade wirklich stehen.

| Home | Insel | Zentrale | Widgets |
|---|---|---|---|
| ![Homescreen](bilder/home.png) | ![Dynamic Island mit Plattenspieler](bilder/insel.png) | ![Eigenes Menü von oben](bilder/zentrale.png) | ![Widgets frei verschieben](bilder/widgets.png) |

## Was er kann

- **Insel an der Frontkamera** für Nachrichten, Anrufe und Musik, mit Plattenspieler
- **Eigene Zentrale** statt der klassischen Leiste, mit Schaltern zum Selbstaussuchen
- **App-Looks** wie Fluffig, Knete, Lava, Galaxie, Hologramm, Gestrickt oder Glas
- **Lautstärkeleiste** mit vier Formen und vielen Skins, die Welle bewegt sich zur Musik
- **App-Liste** mit Buchstabenwelle und kleiner Vibration
- **Widget-Seite**, auf der sich alles frei verschieben und in der Größe ziehen lässt
- **Eigener Sperrbildschirm** und **versteckte Apps**

## Installieren

Unter [Releases](../../releases) die APK laden und öffnen. Nötig ist Android 10 oder neuer.

Danach eine freie Stelle auf dem Homescreen gedrückt halten, um alles zu gestalten.

## Berechtigungen

Alles ist freiwillig, ohne Erlaubnis fehlt nur die jeweilige Funktion.

| Erlaubnis | Wofür |
|---|---|
| Bedienungshilfe | Insel, Zentrale und Lautstärkeleiste in allen Apps. Bildschirminhalte werden nicht gelesen. |
| Mitteilungszugriff | Nachrichten, Anrufe und Musik anzeigen |
| Über anderen Apps einblenden | Sperrbildschirm, und damit die Insel im Vollbild verschwindet |
| Mikrofon | Android verlangt sie, um die Form des laufenden Tons zu lesen. Es wird nichts aufgenommen. |
| Systemeinstellungen ändern | Helligkeit, Drehen und Bildschirmzeit |
| Kalender | Nächster Termin |

Ins Internet geht die App nur für das Wetter: Trägst du einen Ort ein, wird er an [Open-Meteo](https://open-meteo.com) geschickt.

## Grenzen

- WLAN, mobile Daten und Bluetooth darf nur Android selbst umschalten, die Schalter öffnen die passende Seite.
- Androids eigene Pop-ups erscheinen weiterhin.

## Selbst bauen

```
./gradlew :app:assembleRelease
```

`aufspielen.py` installiert eine `Tageslicht.apk` aus dem Projektordner per WLAN auf ein gekoppeltes Handy.

Gebaut mit [Claude Code](https://claude.com/claude-code).
