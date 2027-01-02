<p align="center"><img src="bilder/banner.png" alt="Monoplay auf Fernseher und Handy"></p>

<p align="center"><b>Moderner IPTV-Player für Android-Handy, Tablet und Android TV.</b><br>Schlicht in Schwarz-Weiß, mit bunten Symbolen und vielen Einstellungen.</p>

<p align="center"><a href="https://github.com/daniel96865-a11y/monoplay-releases/raw/main/Monoplay-1.11.apk"><b>⬇️ Version 1.11 herunterladen</b></a> (9 MB, ab Android 7)</p>

> Monoplay enthält **keine Sender**, nur ein paar freie Testvideos. Du brauchst eine eigene Playlist, die du nutzen darfst.

## Das kann Monoplay

- 📺 **Live-TV, Filme und Serien** aus Xtream-Zugängen, M3U-Links und M3U-Dateien, sortiert wie in deiner Playlist
- 🗓️ **Programmführer** mit Zeitleiste. Öffentliches Programm füllt Lücken, vergleicht und korrigiert Uhrzeiten
- ⏪ **Rückblick** und „Von Anfang an“ bei Sendern mit Aufzeichnung
- 🎮 **Für die Fernbedienung gemacht:** Das Menü klappt weg, sobald du in der Senderliste bist
- ✨ **Neu hinzugefügt:** zeigt nach jeder Aktualisierung, was dazugekommen ist
- 🎨 **Dein Aussehen:** 8 Designs, 10 Akzentfarben, Ecken, Schrift- und Postergröße
- 🔊 **Player** mit Dolby-, DTS- und MP2-Ton, Untertiteln, Bild im Bild und Einschlaftimer
- 🔒 **Jugendschutz** mit PIN und ausblendbaren Kategorien
- 🔄 **Updates:** Die App meldet sich selbst, sobald es eine neue Version gibt

## Bilder

### Handy

<p align="center"><img src="bilder/handy-1.png" width="24%" alt="Kategorien"> <img src="bilder/handy-2.png" width="24%" alt="Senderliste"> <img src="bilder/handy-3.png" width="24%" alt="Programmführer"> <img src="bilder/handy-4.png" width="24%" alt="Einstellungen"></p>

### Android TV

<p align="center"><img src="bilder/tv-1.png" width="49%" alt="Übersicht"> <img src="bilder/tv-2.png" width="49%" alt="Senderliste"><br><img src="bilder/tv-3.png" width="49%" alt="Programmführer"> <img src="bilder/tv-4.png" width="49%" alt="Aussehen"></p>

<p align="center"><sub>Sender und Sendungen auf den Bildern sind erfunden.</sub></p>

## Installieren

1. [APK herunterladen](https://github.com/daniel96865-a11y/monoplay-releases/raw/main/Monoplay-1.11.apk) und öffnen.
2. Erlauben, dass aus dieser Quelle installiert werden darf.
3. App starten und Playlist eintragen.

Künftige Versionen bietet die App selbst an. Du musst nur noch bestätigen.

## Was ist neu

### 1.11

- Fernseher: Filme und Serien sollen gleichmäßiger laufen. Die App stellt den Bildschirm dafür auf einen passenden Bildtakt um, wenn er einen anbietet. Dabei kann das Bild am Anfang kurz schwarz werden.
- Abschalten lässt sich das unter „Bild und Empfang“ mit „Bildtakt anpassen“.
- Die drei Punkte im Player zeigen jetzt Bildrate, Bildschirmtakt und ausgelassene Bilder.

### 1.10

- Filme und Folgen in Dolby Vision („DV“) zeigen jetzt auch auf vielen Geräten ein Bild, die das Format selbst nicht beherrschen.
- Klappt das auf einem Gerät nicht, läuft wie bisher automatisch eine andere Fassung.
- Neuer Startbildschirm: Auf dem Fernseher passt alles ohne Scrollen auf den Bildschirm, Name und EPG-Link sind eingeklappt.
- Inhalte ab 18 sind von Anfang an sichtbar. Wer den Schalter selbst gestellt oder eine PIN eingerichtet hat, behält seine Einstellung.

### 1.9

- Kann dein Gerät das Bild einer Dolby-Vision-Fassung („DV“) nicht zeigen, läuft automatisch eine andere Fassung desselben Films oder derselben Folge.
- Gibt es keine andere Fassung, erklärt eine Meldung den Grund, statt nur Ton zu schwarzem Bild abzuspielen.

### 1.8

- Fernseher: Der Rahmen um den gewählten Eintrag ist in den Einstellungen jetzt sauber geschlossen.
- Fernseher: Das Einstellungsmenü merkt sich, bei welchem Eintrag du zuletzt warst.

### 1.7

- Rückblick-Knopf direkt im Player, mit Auswahl nach Tagen.
- „Von Anfang an“ für die laufende Sendung.
- Nach einem Rückblick führt Zurück wieder zum laufenden Sender.

### 1.6

- Updates: Die App meldet sich selbst, wenn es eine neue Version gibt, und zeigt, was neu ist.
- Fortschritt in Prozent beim Aktualisieren von Playlist und Programm.
- Danach siehst du, wie viele Sender, Filme, Serien und Sendungen neu sind.
- Neuer Bereich „Neu hinzugefügt“ in Live-TV, Filmen und Serien.
- Schnellerer Start und flüssigeres Scrollen.

### 1.5

- Fernseher: Menü und Kategorien klappen weg, sobald du in der Senderliste bist.
- Das Programm erscheint schneller und wird gespeichert.

### 1.4

- Öffentliches Programm mit Vergleich, Korrektur und Zuordnung von Hand.

### 1.3

- Übersicht mit Kategorien als Kacheln.

## Quellcode und Lizenz

Der Quellcode liegt im Ordner [`quellcode`](quellcode). Monoplay steht unter der [GNU General Public License 3.0](LICENSE).

Verwendet werden unter anderem AndroidX Media3, Jetpack Compose, Coil, der FFmpeg-Decoder von Jellyfin und die Schrift Manrope. Das öffentliche Programm kommt von iptv-epg.org und epgshare01.online.
