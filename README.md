<p align="center">
  <img src="docs/icon.png" width="112" alt="Github Autopilot app icon">
</p>

<h1 align="center">Github Autopilot</h1>

<p align="center">
  <b>Publish a project on GitHub from a single ZIP</b><br>
  repository · all files in one commit · topics · release with files · works in the background · 11 languages
</p>

<p align="center">
  <a href="LICENSE"><img alt="License: Apache-2.0" src="https://img.shields.io/badge/License-Apache--2.0-blue"></a>
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-3DDC84">
  <a href="../../releases/latest"><img alt="Version 1.0" src="https://img.shields.io/badge/Version-1.0-success"></a>
  <img alt="Connects only to the GitHub API" src="https://img.shields.io/badge/Internet-GitHub%20API%20only-lightgrey">
</p>

<p align="center">
  <b>English</b> ·
  <a href="README.fr.md">Français</a> ·
  <a href="README.de.md">Deutsch</a> ·
  <a href="README.ru.md">Русский</a> ·
  <a href="README.zh.md">中文</a> ·
  <a href="README.hi.md">हिन्दी</a>
</p>

---

One ZIP goes in. The Android app creates the GitHub repository, uploads all files, sets the topics
and publishes the release with its files. No browser, no dragging files around, no limit of
100 files per upload.

**Download:** the APK is on the [Releases page](../../releases/latest). Requires Android 8.0 or later.

<p>
  <img src="docs/screenshots/en/01-form.png" width="200" alt="Form filled in from the ZIP">
  <img src="docs/screenshots/en/02-running.png" width="200" alt="Progress with elapsed and remaining time">
  <img src="docs/screenshots/en/03-done.png" width="200" alt="Finished run">
  <img src="docs/screenshots/en/04-settings.png" width="200" alt="Settings">
</p>

## What it does

| Part | What happens |
|---|---|
| **A · Repository** | Creates the repository with name, description, website, public or private, and the switches for Issues, Projects, Wiki and Discussions. |
| **B · Files** | Uploads every file of the project in one commit, however many there are. |
| **C · Topics** | Sets the topics of the repository. |
| **D · Release** | Creates the release with tag, title and description, attaches the release files and publishes it. |

Each part can be switched off. The app therefore also handles a single step, for example a new
release for a repository that already exists. With "If the repository already exists: update it",
a new version of a project becomes one more commit plus a new release.

Two things stay manual because GitHub offers no interface for them: creating the access token
(once) and the social preview image of a repository.

## Installation

Download `Github-Autopilot-v1.0.apk` from the [latest release](../../releases/latest) and open it
on the phone. Android asks once whether the browser or file manager may install apps.

SHA-256 of the signing certificate:
`e2639f43243a5a78e650652ac6b237b507109bbb28cae1acc94f8cc37b689474`

## Getting started

1. **Create a token** on GitHub, either way works:
   - *Classic token*: scope `repo`, plus `workflow` if your projects contain files in
     `.github/workflows/`.
   - *Fine-grained token*: "All repositories", repository permissions **Administration**,
     **Contents** (and, if needed, **Workflows**) set to *Read and write*.

   The token belongs to the account you are signed in with in the browser.
2. In the app: *Menu → Settings → GitHub token*, paste it, **Save**, then **Check**.
3. **Choose the ZIP**, or share it with the app from a file manager.
4. Check the fields the app filled in from the ZIP and press **Start**.

While it runs, the app shows the progress in percent, the elapsed time and the estimated
remaining time, in the app and in a notification. The work continues when another app is in
front or the screen is off. If something fails, **Continue** picks up where it stopped; nothing
that is already on GitHub is sent twice.

## The ZIP

```
My-App-autopilot.zip
├── autopilot.json        texts and settings
├── RELEASE_NOTES.md      description of the release
├── repo/                 becomes the content of the repository
└── release/              files attached to the release
```

The full description of the format is in
[`app/src/main/assets/universal-prompt.md`](app/src/main/assets/universal-prompt.md)
([German version](docs/universal-prompt-de.md)). It is written as a prompt: give it to any AI
assistant together with your project and it answers with a ZIP in exactly this format. The app
contains the same text under *Menu → ZIP format & help*, ready to copy.

A plain ZIP without these folders works as well: all of its files go into the repository and you
fill in the fields by hand.

## How it works

- Files are written through GitHub's Git database interface. Text files travel inside the request
  that describes the folder tree, all other files as individual blobs. That keeps the number of
  requests small.
- Before the commit is created, the app reads the finished tree back and compares every file with
  the checksum calculated on the phone. A file that differs is sent again.
- A new repository gets exactly one commit. An existing repository gets one commit on top; files
  that are not in the ZIP are removed.
- The release is first created as a draft, then the files are attached, then it is published.
  A half-finished release never becomes visible.
- Between two writing requests the app waits one second, as GitHub recommends, and it waits out
  rate limits instead of failing.
- Before the first write it checks everything it can: the token, the name, whether the repository
  or the tag already exists, sizes and naming rules.

## Further features

- 11 languages: English, German, Mandarin Chinese, Hindi, Spanish, French, Arabic, Bengali,
  Portuguese, Russian and Urdu. On the first start the app asks for the language.
- Debug log as a text file (*Menu → Debug log*: view, share, save, delete). Active for 24 hours
  after the first installation, afterwards for one minute after each start. The time can be set
  in minutes, logging can be switched on permanently or activated on the spot. The token is never
  written to the log.
- **Reset** clears the chosen ZIP and all fields; **Exit** cancels a running job and closes the
  app.

## Privacy

The app talks to `api.github.com` and `uploads.github.com` and to nothing else. No tracking, no
advertising. The token is encrypted with a key from the Android Keystore. Backups and device
transfer are switched off, so the token and the log stay on the phone.

## Building

Open the folder in Android Studio, or use the Gradle wrapper:

```
./gradlew assembleGithubRelease        (Windows: gradlew.bat assembleGithubRelease)
./gradlew testGithubDebugUnitTest
```

Without signing files the result is an unsigned release APK. To sign it, create
`signing/signing.properties` next to `app/`:

```
github.storeFile=<keystore file inside signing/>
github.storePassword=<password>
github.keyAlias=<alias>
github.keyPassword=<password>
```

The unit tests run the complete job against a simulated GitHub server: more than 150 files of
every awkward kind, rate limits, lost answers, cancelling and continuing. `ReadmeScreenshotTest`
renders the pictures in this README to `app/build/outputs/readme-screens`.

## License

Apache License 2.0, see [LICENSE](LICENSE).

The app uses AndroidX, Jetpack Compose, Kotlin, kotlinx.coroutines and OkHttp, all under the
Apache License 2.0.
