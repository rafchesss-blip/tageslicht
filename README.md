# Tageslicht

Ein Android-Launcher mit einer lebendigen Stadt als Hintergrund. Sonne und Mond stehen dort, wo sie gerade wirklich stehen, und wenn es bei dir regnet oder schneit, dann auch im Hintergrund. Dazu kommen Jahreszeiten, Feuerwerk an Silvester, Züge, Flugzeuge und Fenster, die zur Musik tanzen oder mit dem Akku ausgehen. Modi für Schule, Zuhause und Schlafen haben eigene Apps und Hintergründe. „Schule“ bleibt in Ferien und an Feiertagen aus, die Termine kommen von openholidaysapi.org, übertragen wird nur das Bundesland. Ein Timer steht in der Insel. Der Mond zeigt seine echte Phase, und die Stadt fängt mit zwei Häusern an und wächst ein ganzes Jahr lang, mit Baustellen und Kränen.

| Home | Insel | Zentrale | Widgets |
|---|---|---|---|
| ![Homescreen](bilder/home.png) | ![Dynamic Island mit Plattenspieler](bilder/insel.png) | ![Eigenes Menü von oben](bilder/zentrale.png) | ![Widgets frei verschieben](bilder/widgets.png) |

## Was er kann

- **Insel an der Frontkamera** für Nachrichten, Anrufe und Musik, mit Plattenspieler. Offen blätterst du zur Seite zwischen Musik, Timer, Heute und Schnellzugriff
- **Eigene Knöpfe in der Insel** (ab 3.13): bis zu acht Funktionen, Apps, App-Kurzbefehle oder Webseiten, dazu eine eigene Aktion für langes Drücken
- **In der Insel antworten**, Stundenplan im Modus „Schule“ und ein Countdown in der letzten Minute des Jahres
- **Mitteilungen in der Stadt**: jede ungelesene Nachricht leuchtet als Fenster in der Farbe ihrer App
- **Seltene Momente**: Sternschnuppen in den echten Nächten, Regenbogen nach dem Regen und mehr
- **Eigene Zentrale** statt der klassischen Leiste, mit Schaltern zum Selbstaussuchen
- **App-Looks** wie Fluffig, Knete, Lava, Galaxie, Hologramm, Gestrickt oder Glas
- **Lautstärkeleiste** mit vier Formen und vielen Skins, die Welle bewegt sich zur Musik
- **App-Liste** mit Buchstabenwelle und kleiner Vibration. Die Suche findet auch Kontakte und rechnet
- **Ordner** auf dem Homescreen, Doppeltippen sperrt
- **Sichern und teilen**: alles in einer Datei oder nur den Look für Freunde. Versteckte Apps und Widgets sind nicht dabei
- **Widget-Seite**, auf der sich alles frei verschieben und in der Größe ziehen lässt
- **Eigener Sperrbildschirm**, auf dem die Zentrale auch funktioniert, und **versteckte Apps**
- **Deutsch und Englisch** (ab 3.11), umschaltbar unter „Allgemein“

## Installieren

Unter [Releases](../../releases) die APK laden und öffnen. Nötig ist Android 10 oder neuer.

Beim ersten Öffnen zeigt Tageslicht alle Berechtigungen mit ihrem Stand. Erst am Ende legst du es als Launcher fest. Später geht das unter „Allgemein“ → „Einrichtung öffnen“.

Danach eine freie Stelle auf dem Homescreen gedrückt halten, um alles zu gestalten.

## Berechtigungen

Alles ist freiwillig, ohne Erlaubnis fehlt nur die jeweilige Funktion.

| Erlaubnis | Wofür |
|---|---|
| Bedienungshilfe | Insel, Zentrale und Lautstärkeleiste in allen Apps. Um WLAN, mobile Daten, Bluetooth und Ähnliches umzuschalten, legt sie den Schalter auf der Einstellungsseite von Android um. Nur dabei wird der Bildschirm gelesen, nur Einstellungen und Systemoberfläche, außerdem erfährt sie den Namen der App, die gerade vorn ist, damit die Insel beim Videoschauen wegbleibt. Nichts wird gespeichert oder verschickt. |
| Mitteilungszugriff | Nachrichten, Anrufe und Musik anzeigen |
| Über anderen Apps einblenden | Sperrbildschirm, und damit die Insel im Vollbild verschwindet |
| Mikrofon | Android verlangt sie, um die Form des laufenden Tons zu lesen. Es wird nichts aufgenommen. |
| Systemeinstellungen ändern | Helligkeit, Drehen und Bildschirmzeit |
| Geräte in der Nähe | Bluetooth direkt umschalten und gekoppelte Geräte zeigen |
| Kalender | Nächster Termin |
| Kontakte | Leute in der Suche finden. Bleibt auf dem Handy. |
| Geschützte Einstellungen | Nur für Entwickler und nur am Computer erteilbar (`aufspielen.py --debugging`): hält „Debugging über WLAN“ im eigenen WLAN an |

Ins Internet geht die App nur für zwei Dinge: Trägst du einen Ort ein, wird er für das Wetter an [Open-Meteo](https://open-meteo.com) geschickt. Schaltet sich der Modus „Schule“ von selbst ein und soll in den Ferien aus bleiben, holt sie die Termine von [OpenHolidays](https://www.openholidaysapi.org) und überträgt dabei nur das Bundesland.

## Grenzen

- Kurzbefehle von Apps gibt Android nur dem Standard-Launcher.
- Doppeltippen zum Sperren braucht die Bedienungshilfe.
- WLAN, mobile Daten und Bluetooth lassen sich nur mit eingeschalteter Bedienungshilfe direkt umschalten. Sonst öffnet sich die passende Seite von Android. Beim Flugmodus ist das immer so.
- Androids eigene Pop-ups erscheinen weiterhin.

## Selbst bauen

```
./bauen.sh
```

`aufspielen.py` installiert eine `Tageslicht.apk` aus dem Projektordner per WLAN auf ein gekoppeltes Handy.

Gebaut mit [Claude Code](https://claude.com/claude-code).
