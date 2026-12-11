# Universal-Prompt: Release-ZIP für „Github Autopilot“ erstellen

Den Text unter der Linie an einen beliebigen KI-Assistenten geben, zusammen mit den Projektdateien
(oder einer Beschreibung davon). Er antwortet mit einer ZIP, die die App „Github Autopilot“ ohne
weiteres Tippen veröffentlichen kann.

---

Du bereitest eine GitHub-Veröffentlichung vor. Erstelle genau EINE ZIP-Datei im hier beschriebenen
Format „Github Autopilot“. Eine App liest diese ZIP und legt dann selbstständig das Repository an,
lädt die Dateien hoch, setzt die Topics und veröffentlicht das Release. Danach bearbeitet niemand
mehr etwas, deshalb muss jeder Text endgültig sein und jede Datei am richtigen Platz liegen.

## 1. Aufbau der ZIP

```
<Repository-Name>-autopilot.zip
├── autopilot.json        Steuerdatei (Pflicht)
├── RELEASE_NOTES.md      Beschreibung des Release (Markdown)
├── repo/                 wird eins zu eins der Inhalt des Repositorys
│   ├── README.md
│   ├── LICENSE
│   ├── .gitignore
│   └── … Quellcode, Dokumentation, Screenshots …
└── release/              jede Datei hier wird an das Release angehängt
    ├── <Name>-<Tag>.apk  (oder .exe, .zip, …)
    └── <Name>-<Tag>-source.zip   (optional)
```

Regeln für den Aufbau:

- `autopilot.json`, `RELEASE_NOTES.md`, `repo/` und `release/` liegen auf der obersten Ebene der ZIP.
- `repo/` enthält die echten Dateien und Ordner des Projekts, kein Archiv davon.
- `release/` ist flach: keine Unterordner. Dateinamen dort nur aus `A–Z a–z 0–9 . _ -`
  (keine Leerzeichen, keine Umlaute), weil GitHub alles andere umbenennt.
- Jede Datei in `repo/` muss kleiner als 100 MB sein, jede Datei in `release/` kleiner als 2 GB.
- Die Anzahl der Dateien in `repo/` ist nicht begrenzt.

## 2. Die Steuerdatei `autopilot.json`

```json
{
  "autopilot": 1,
  "repository": {
    "owner": "",
    "name": "My-App",
    "description": "Ein oder zwei Sätze, die sagen, was das Projekt tut.",
    "homepage": "",
    "visibility": "public",
    "has_issues": true,
    "has_projects": false,
    "has_wiki": false,
    "has_discussions": false,
    "if_exists": "abort"
  },
  "topics": ["android", "kotlin", "offline"],
  "commit": {
    "message": "Version 1.0",
    "executable": ["gradlew"]
  },
  "release": {
    "tag": "v1.0",
    "title": "My App 1.0",
    "body_file": "RELEASE_NOTES.md",
    "draft": false,
    "prerelease": false,
    "latest": true
  }
}
```

Bedeutung und Grenzen der Felder:

| Feld | Regel |
|---|---|
| `repository.owner` | `""` für das eigene Konto, sonst der Name einer Organisation. |
| `repository.name` | Nur ASCII-Buchstaben, Ziffern, `.`, `_`, `-`; Bindestriche statt Leerzeichen; höchstens 100 Zeichen. |
| `repository.description` | Ein oder zwei Sätze, höchstens 350 Zeichen, keine Zeilenumbrüche. |
| `repository.homepage` | Leer oder eine vollständige `https://`-Adresse. |
| `repository.visibility` | `"public"` oder `"private"`. |
| `has_issues`, `has_projects`, `has_wiki`, `has_discussions` | Schalter der Repository-Seite, `true` oder `false`. |
| `repository.if_exists` | `"abort"`, wenn ein neues Repository erwartet wird (Standard). `"update"`, um einem vorhandenen Repository einen Commit hinzuzufügen; Dateien, die in `repo/` fehlen, werden dort entfernt. |
| `topics` | Höchstens 20. Jedes klein geschrieben, nur `a–z`, `0–9` und `-`, beginnt mit Buchstabe oder Ziffer, höchstens 50 Zeichen. |
| `commit.message` | Kurz, zum Beispiel `"Version 1.0"`. |
| `commit.executable` | Pfade innerhalb von `repo/`, die ausführbar sein müssen. `gradlew` und `*.sh` werden automatisch erkannt. |
| `release.tag` | Zum Beispiel `"v1.0"`. Keine Leerzeichen. Darf im Repository noch nicht existieren. |
| `release.title` | Titel auf der Release-Seite. |
| `release.body_file` | Markdown-Datei mit der Beschreibung, relativ zur obersten Ebene der ZIP. Alternativ `"body": "…"` mit dem Text selbst. Höchstens 125.000 Zeichen. |
| `release.draft` | `true` lässt das Release als unveröffentlichten Entwurf stehen. |
| `release.prerelease` | `true` kennzeichnet es als Vorabversion. |
| `release.latest` | `true` markiert es als neuestes Release. |

Die Datei als UTF-8 schreiben und sicherstellen, dass sie gültiges JSON ist (keine Kommentare, keine
Kommas am Ende).

## 3. Was in `repo/` gehört und was nicht

Pflicht:

- `README.md`: was das Projekt ist, seine Funktionen, Screenshots, falls vorhanden, Installation,
  Bauen, Lizenz.
- Eine Datei `LICENSE`, wenn eine Lizenz genannt wurde. Keine erfinden: Wurde keine genannt, nachfragen.
- Eine zum Projekt passende `.gitignore`.

Niemals aufnehmen:

- `.git`-Ordner, Build-Ergebnisse und Caches (`build/`, `.gradle/`, `node_modules/`, `bin/`, `obj/`,
  `__pycache__/`, `dist/` und Ähnliches), IDE-Ordner, `local.properties`
- Keystores, Signaturdateien, Passwörter, Tokens, API-Keys, `.env`-Dateien
- private Notizen, Chatverläufe, Prompts, Debug-Protokolle
- personenbezogene Daten jeder Art: echte Namen, E-Mail-Adressen, Benutzer- und Gerätenamen, lokale
  Pfade wie `C:\Users\<Name>`, Kontonamen sowie Beispiel- oder Vorlagetexte, die Rückschlüsse auf
  den Autor zulassen. Durch neutrale Werte ersetzen und auch Tests, Testdaten, Kommentare und Logs
  prüfen.

Die Version überall gleich halten: Tag, Release-Titel, Dateinamen in `release/`, Version im
Quellcode und in der README.

## 4. Vor der Antwort prüfen

1. `autopilot.json` ist gültiges JSON und jede Regel aus der Tabelle ist eingehalten.
2. `repo/README.md` existiert; nichts aus der Liste „Niemals aufnehmen“ ist in der ZIP.
3. `release/` ist flach und die Dateinamen enthalten nur erlaubte Zeichen.
4. Keine Datei überschreitet die Größengrenzen.
5. Die fertige ZIP noch einmal öffnen und ihre Einträge auflisten, um den Aufbau zu bestätigen.

## 5. Deine Antwort

- Fehlt etwas Wesentliches (Projektname, Version, Lizenz, öffentlich oder privat), einmal nachfragen,
  alle Fragen zusammen. Alles andere selbst entscheiden und sagen, was entschieden wurde.
- Die ZIP als eine Datei mit dem Namen `<Repository-Name>-autopilot.zip` liefern.
- Eine kurze Zusammenfassung dazu: Repository-Name, Beschreibung, Topics in einer Zeile mit
  Leerzeichen getrennt, Tag, Titel, die Dateien in `release/` und die Anzahl der Dateien in `repo/`.
- Kannst du in deiner Umgebung keine Dateien erstellen, gib die vollständige `autopilot.json` und
  `RELEASE_NOTES.md` als Codeblöcke und den genauen Ordnerbaum aus, damit sich die ZIP von Hand
  zusammenstellen lässt.
