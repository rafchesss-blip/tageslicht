#!/bin/sh
# Baut Tageslicht.apk schonend: eigener Bereich mit Speichergrenze, zwei Kerne, niedriger Vorrang.
# Wird der Speicher knapp, endet nur der Bau und nicht das Terminal, aus dem er gestartet wurde.
cd "$(dirname "$0")" || exit 1
frei=$(awk '/MemAvailable/ {print int($2/1024)}' /proc/meminfo)
if [ "$frei" -lt 5000 ]; then echo "Nur $frei MB Speicher frei, 5000 werden gebraucht. Bitte erst etwas schließen (zum Beispiel den Emulator)."; exit 1; fi
python3 pruefe_sprache.py || exit 1
systemd-run --user --scope -q -p MemoryMax=4G -p MemorySwapMax=0 \
    nice -n 19 ionice -c3 taskset -c 0,1 ./gradlew --no-daemon :app:assembleRelease || exit 1
cp app/build/outputs/apk/release/app-release.apk Tageslicht.apk && ls -l Tageslicht.apk
