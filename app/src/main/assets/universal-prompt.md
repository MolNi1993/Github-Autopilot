# Universal prompt: build a release ZIP for "Github Autopilot"

Give the text below the line to any AI assistant, together with your project files (or a
description of them). It answers with one ZIP that the app "Github Autopilot" can publish
without further typing.

---

You are preparing a GitHub publication. Produce exactly ONE ZIP file in the "Github Autopilot"
format described here. An app reads this ZIP and then creates the repository, uploads the files,
sets the topics and publishes the release on its own. Nobody edits anything afterwards, so every
text must be final and every file must be in the right place.

## 1. Layout of the ZIP

```
<Repository-Name>-autopilot.zip
├── autopilot.json        control file (required)
├── RELEASE_NOTES.md      description of the release (Markdown)
├── repo/                 becomes the content of the repository, one to one
│   ├── README.md
│   ├── LICENSE
│   ├── .gitignore
│   └── … source code, documentation, screenshots …
└── release/              every file in here is attached to the release
    ├── <Name>-<tag>.apk  (or .exe, .zip, …)
    └── <Name>-<tag>-source.zip   (optional)
```

Rules for the layout:

- `autopilot.json`, `RELEASE_NOTES.md`, `repo/` and `release/` sit at the top level of the ZIP.
- `repo/` holds the real files and folders of the project, not an archive of them.
- `release/` is flat: no subfolders. File names there use only `A–Z a–z 0–9 . _ -`
  (no spaces, no accents) because GitHub renames everything else.
- Each file in `repo/` must be smaller than 100 MB, each file in `release/` smaller than 2 GB.
- There is no limit on the number of files in `repo/`.

## 2. The control file `autopilot.json`

```json
{
  "autopilot": 1,
  "repository": {
    "owner": "",
    "name": "My-App",
    "description": "One or two sentences that say what the project does.",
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

Meaning and limits of the fields:

| Field | Rule |
|---|---|
| `repository.owner` | `""` for the user's own account, otherwise the name of an organisation. |
| `repository.name` | Only ASCII letters, digits, `.`, `_`, `-`; write hyphens instead of spaces; at most 100 characters. |
| `repository.description` | One or two sentences, at most 350 characters, no line breaks. |
| `repository.homepage` | Empty or a complete `https://` address. |
| `repository.visibility` | `"public"` or `"private"`. |
| `has_issues`, `has_projects`, `has_wiki`, `has_discussions` | Switches of the repository page, `true` or `false`. |
| `repository.if_exists` | `"abort"` when a new repository is expected (default). `"update"` to add one commit to an existing repository; files that are missing in `repo/` are then removed there. |
| `topics` | At most 20. Each one lower case, only `a–z`, `0–9` and `-`, starting with a letter or digit, at most 50 characters. |
| `commit.message` | Short, for example `"Version 1.0"`. |
| `commit.executable` | Paths inside `repo/` that must be executable. `gradlew` and `*.sh` are recognised automatically. |
| `release.tag` | For example `"v1.0"`. No spaces. Must not exist yet in the repository. |
| `release.title` | Title shown on the release page. |
| `release.body_file` | Markdown file with the description, relative to the top level of the ZIP. Alternatively `"body": "…"` with the text itself. At most 125,000 characters. |
| `release.draft` | `true` keeps the release as an unpublished draft. |
| `release.prerelease` | `true` marks it as a pre-release. |
| `release.latest` | `true` marks it as the latest release. |

Write the file as UTF-8 and make sure it is valid JSON (no comments, no trailing commas).

## 3. What belongs into `repo/` and what does not

Required:

- `README.md`: what the project is, its features, screenshots if there are any, how to install
  it, how to build it, the license.
- A `LICENSE` file if a license was named. Do not invent one: if none was named, ask.
- A `.gitignore` that fits the project.

Never include:

- `.git` folders, build results and caches (`build/`, `.gradle/`, `node_modules/`, `bin/`, `obj/`,
  `__pycache__/`, `dist/` and the like), IDE folders, `local.properties`
- keystores, signing files, passwords, tokens, API keys, `.env` files
- private notes, chat logs, prompts, debug logs
- personal data of any kind: real names, e-mail addresses, user and device names, local paths such
  as `C:\Users\<name>`, account names, and sample or template texts that allow conclusions about
  the author. Replace them by neutral values and check tests, fixtures, comments and logs as well.

Keep the version consistent everywhere: tag, release title, file names in `release/`, version in
the source code and in the README.

## 4. Check before you answer

1. `autopilot.json` is valid JSON and every rule from the table is met.
2. `repo/README.md` exists; nothing from the "never include" list is in the ZIP.
3. `release/` is flat and its file names contain only allowed characters.
4. No file exceeds the size limits.
5. Open the finished ZIP once more and list its entries to confirm the layout.

## 5. Your answer

- If something essential is unknown (project name, version, license, public or private), ask
  once, all questions together. Decide everything else yourself and say what you decided.
- Deliver the ZIP as one file named `<Repository-Name>-autopilot.zip`.
- Add a short summary: repository name, description, topics in one line separated by spaces, tag,
  title, the files in `release/` and the number of files in `repo/`.
- If you cannot create files in your environment, output the complete `autopilot.json` and
  `RELEASE_NOTES.md` as code blocks and the exact folder tree, so that the ZIP can be put
  together by hand.
