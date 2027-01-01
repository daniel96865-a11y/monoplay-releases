# Monoplay

IPTV-Player für Android-Handy, Tablet und Android TV. Spielt Xtream-Zugänge und M3U-Playlists ab. Enthält selbst keine Sender.

## APK bauen

**Android Studio:** Ordner öffnen, Synchronisierung abwarten, dann Build > Generate App Bundles or APKs > Generate APKs.
Für die schnelle, fertige Version im Terminal `./gradlew assembleRelease` ausführen. Die Datei liegt danach in `app/build/outputs/apk/release/`.

## Fernbedienung im Player

| Taste | Live-TV | Filme und Serien |
|---|---|---|
| Hoch / Runter | Sender wechseln | Bedienelemente |
| Links | Senderliste | Zurückspulen |
| Rechts | Infos und Bedienelemente | Vorspulen |
| OK | Infos und Bedienelemente | Bedienelemente |
| Ziffern | Sendernummer | |

OK gedrückt halten: Favorit (Poster) oder Sendermenü (Live-Liste).

## Aufbau

- `data/` Playlist-, Xtream- und EPG-Leser, Einstellungen
- `ui/` Design, Startseite, Programmführer, Detailseiten, Einstellungen
- `player/` Wiedergabe mit Media3

Name der App: `app/src/main/res/values/strings.xml`. Farben: `ui/Theme.kt`.

Der Signaturschlüssel ist hier bewusst nicht enthalten. Zum Bauen `./gradlew assembleDebug` nutzen oder einen eigenen Schlüssel eintragen.

## Hinweise

- Live-Sender werden über mehrere Wege geöffnet (`data/Attempts.kt`). Der funktionierende Weg wird je Sender gemerkt.
- `media3-ffmpeg-decoder` (Jellyfin) steht unter GPL 3.0. Wer die App weitergibt, muss den Quellcode mitgeben oder diese Zeile aus `app/build.gradle.kts` entfernen.
