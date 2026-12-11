<p align="center">
  <img src="docs/icon.png" width="112" alt="App-Symbol von Github Autopilot">
</p>

<h1 align="center">Github Autopilot</h1>

<p align="center">
  <b>Ein Projekt aus einer einzigen ZIP auf GitHub veröffentlichen</b><br>
  Repository · alle Dateien in einem Commit · Topics · Release mit Dateien · arbeitet im Hintergrund · 11 Sprachen
</p>

<p align="center">
  <a href="LICENSE"><img alt="Lizenz: Apache-2.0" src="https://img.shields.io/badge/License-Apache--2.0-blue"></a>
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-3DDC84">
  <a href="../../releases/latest"><img alt="Version 1.0" src="https://img.shields.io/badge/Version-1.0-success"></a>
  <img alt="Verbindet sich nur mit der GitHub-API" src="https://img.shields.io/badge/Internet-GitHub%20API%20only-lightgrey">
</p>

<p align="center">
  <a href="README.md">English</a> ·
  <a href="README.fr.md">Français</a> ·
  <b>Deutsch</b> ·
  <a href="README.ru.md">Русский</a> ·
  <a href="README.zh.md">中文</a> ·
  <a href="README.hi.md">हिन्दी</a>
</p>

---

Eine ZIP hinein – die Android-App legt das GitHub-Repository an, lädt alle Dateien hoch, setzt die
Topics und veröffentlicht das Release samt Dateien. Kein Browser, kein Hin- und Herschieben von
Dateien, keine Grenze von 100 Dateien pro Upload.

**Download:** Die APK liegt auf der [Releases-Seite](../../releases/latest). Benötigt Android 8.0 oder neuer.

<p>
  <img src="docs/screenshots/de/01-form.png" width="200" alt="Aus der ZIP ausgefülltes Formular">
  <img src="docs/screenshots/de/02-running.png" width="200" alt="Fortschritt mit vergangener Zeit und Restzeit">
  <img src="docs/screenshots/de/03-done.png" width="200" alt="Abgeschlossener Durchlauf">
  <img src="docs/screenshots/de/04-settings.png" width="200" alt="Einstellungen">
</p>

## Was die App erledigt

| Teil | Was passiert |
|---|---|
| **A · Repository** | Legt das Repository an: Name, Beschreibung, Website, öffentlich oder privat sowie die Schalter für Issues, Projects, Wiki und Discussions. |
| **B · Dateien** | Lädt alle Dateien des Projekts in einem einzigen Commit hoch, egal wie viele es sind. |
| **C · Topics** | Setzt die Topics des Repositorys. |
| **D · Release** | Erstellt das Release mit Tag, Titel und Beschreibung, hängt die Release-Dateien an und veröffentlicht es. |

Jeder Teil lässt sich abschalten. Die App erledigt deshalb auch einen einzelnen Schritt, zum
Beispiel ein neues Release für ein schon vorhandenes Repository. Mit „Falls das Repository schon
existiert: aktualisieren“ wird aus einer neuen Version eines Projekts ein weiterer Commit plus ein
neues Release.

Zwei Dinge bleiben Handarbeit, weil GitHub dafür keine Schnittstelle anbietet: das Zugriffstoken
(einmalig) und das Vorschaubild (Social Preview) eines Repositorys.

## Installation

`Github-Autopilot-v1.0.apk` aus dem [neuesten Release](../../releases/latest) herunterladen und auf
dem Handy öffnen. Android fragt einmal, ob der Browser bzw. Dateimanager Apps installieren darf.

SHA-256 des Signaturzertifikats:
`e2639f43243a5a78e650652ac6b237b507109bbb28cae1acc94f8cc37b689474`

## Erste Schritte

1. **Token auf GitHub erstellen**, beide Arten funktionieren:
   - *Klassisches Token*: Bereich `repo`, dazu `workflow`, wenn deine Projekte Dateien in
     `.github/workflows/` enthalten.
   - *Fine-grained-Token*: „All repositories“, Repository-Rechte **Administration**,
     **Contents** (und bei Bedarf **Workflows**) jeweils auf *Read and write*.

   Das Token gehört zu dem Konto, mit dem du im Browser angemeldet bist.
2. In der App: *Menü → Einstellungen → GitHub-Token*, einfügen, **Speichern**, dann **Prüfen**.
3. **ZIP auswählen** oder aus einem Dateimanager heraus mit der App teilen.
4. Die Felder kontrollieren, die die App aus der ZIP ausgefüllt hat, und **Start** drücken.

Während des Laufs zeigt die App den Fortschritt in Prozent, die vergangene Zeit und die
voraussichtliche Restzeit, in der App und in einer Benachrichtigung. Die Arbeit läuft weiter, wenn
eine andere App im Vordergrund oder der Bildschirm aus ist. Schlägt etwas fehl, macht
**Fortsetzen** an der Abbruchstelle weiter; was schon auf GitHub liegt, wird nicht doppelt
gesendet.

## Die ZIP

```
My-App-autopilot.zip
├── autopilot.json        Texte und Einstellungen
├── RELEASE_NOTES.md      Beschreibung des Release
├── repo/                 wird Inhalt des Repositorys
└── release/              Dateien, die an das Release angehängt werden
```

Die vollständige Beschreibung des Formats steht in
[`docs/universal-prompt-de.md`](docs/universal-prompt-de.md)
([englische Fassung](app/src/main/assets/universal-prompt.md)). Sie ist als Prompt geschrieben:
zusammen mit dem eigenen Projekt an einen beliebigen KI-Assistenten geben, und er antwortet mit
einer ZIP in genau diesem Format. Die App enthält denselben Text unter *Menü → ZIP-Format & Hilfe*
zum Kopieren.

Eine einfache ZIP ohne diese Ordner funktioniert ebenfalls: Alle Dateien kommen ins Repository, die
Felder füllst du von Hand aus.

## Wie es funktioniert

- Die Dateien werden über die Git-Datenbank-Schnittstelle von GitHub geschrieben. Textdateien reisen
  in der Anfrage mit, die den Ordnerbaum beschreibt, alle anderen Dateien als einzelne Blobs. So
  bleibt die Zahl der Anfragen klein.
- Bevor der Commit entsteht, liest die App den fertigen Baum zurück und vergleicht jede Datei mit der
  auf dem Handy berechneten Prüfsumme. Weicht eine Datei ab, wird sie erneut gesendet.
- Ein neues Repository bekommt genau einen Commit. Ein vorhandenes Repository bekommt einen Commit
  obendrauf; Dateien, die nicht in der ZIP sind, werden entfernt.
- Das Release entsteht zuerst als Entwurf, dann werden die Dateien angehängt, dann wird es
  veröffentlicht. Ein halbfertiges Release ist nie sichtbar.
- Zwischen zwei schreibenden Anfragen wartet die App eine Sekunde, wie GitHub es empfiehlt, und sie
  wartet Ratenbegrenzungen ab, statt abzubrechen.
- Vor dem ersten Schreiben prüft sie alles, was sich prüfen lässt: das Token, den Namen, ob
  Repository oder Tag schon existieren, Größen und Namensregeln.

## Weitere Funktionen

- 11 Sprachen: Englisch, Deutsch, Mandarin-Chinesisch, Hindi, Spanisch, Französisch, Arabisch,
  Bengali, Portugiesisch, Russisch und Urdu. Beim ersten Start fragt die App nach der Sprache.
- Debug-Protokoll als Textdatei (*Menü → Debug-Protokoll*: anzeigen, teilen, speichern, löschen).
  24 Stunden nach der Erstinstallation aktiv, danach eine Minute nach jedem Start. Die Dauer lässt
  sich in Minuten einstellen, die Protokollierung dauerhaft einschalten oder sofort aktivieren.
  Das Token steht nie im Protokoll.
- **Zurücksetzen** leert die gewählte ZIP und alle Felder; **Beenden** bricht einen laufenden Auftrag
  ab und schließt die App.

## Datenschutz

Die App spricht mit `api.github.com` und `uploads.github.com` und mit nichts anderem. Kein Tracking,
keine Werbung. Das Token wird mit einem Schlüssel aus dem Android Keystore verschlüsselt. Sicherung
und Geräteübertragung sind ausgeschaltet, Token und Protokoll bleiben also auf dem Handy.

## Bauen

Den Ordner in Android Studio öffnen oder den Gradle-Wrapper verwenden:

```
./gradlew assembleGithubRelease        (Windows: gradlew.bat assembleGithubRelease)
./gradlew testGithubDebugUnitTest
```

Ohne Signaturdateien entsteht eine unsignierte Release-APK. Zum Signieren neben `app/` die Datei
`signing/signing.properties` anlegen:

```
github.storeFile=<Keystore-Datei in signing/>
github.storePassword=<Passwort>
github.keyAlias=<Alias>
github.keyPassword=<Passwort>
```

Die Unit-Tests spielen den kompletten Auftrag gegen einen simulierten GitHub-Server durch: mehr als
150 Dateien aller schwierigen Arten, Ratenbegrenzungen, verlorene Antworten, Abbrechen und
Fortsetzen. `ReadmeScreenshotTest` erzeugt die Bilder dieser README unter
`app/build/outputs/readme-screens`.

## Lizenz

Apache License 2.0, siehe [LICENSE](LICENSE).

Die App verwendet AndroidX, Jetpack Compose, Kotlin, kotlinx.coroutines und OkHttp, alle unter der
Apache License 2.0.
