<p align="center">
  <img src="docs/readme-banner.png" width="100%" alt="xnotes: a handwriting-first notebook for Android" />
</p>

<p align="center">
  <a href="https://github.com/midulg5513-creator/english_learning_platform/releases/latest"><img src="https://img.shields.io/github/v/release/midulg5513-creator/english_learning_platform?style=flat-square&label=release&color=blue" alt="Release" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-orange?style=flat-square" alt="License" /></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3ddc84?style=flat-square&logo=android&logoColor=white" alt="Android 8.0+" />
  <a href="https://github.com/midulg5513-creator/english_learning_platform"><img src="https://img.shields.io/badge/open%20source-MIT-ec6cb9?style=flat-square" alt="Open source" /></a>
</p>

<p align="center">
  <img src="docs/screenshots/editor.png" width="90%" alt="The xnotes editor with a PDF open in dark mode, annotated by hand with a note, an arrow, a highlight and an underline, and page thumbnails down the left" />
  <br />
  <em>Annotating a PDF in dark mode, with the pages inverted</em>
</p>

<p align="center">
  <img src="docs/screenshots/explorer.png" width="90%" alt="The xnotes file explorer in gallery view, showing a grid of imported book covers with page counts" />
  <br />
  <em>Browsing imported PDFs in the gallery view</em>
</p>

---

## Features

- **Ink that feels like a pen**: pressure-sensitive and low latency, with pens and highlighters.
- **Neon glow**: make any pen glow.
- **Disappearing ink**: ink that fades away on its own, great for teaching and presenting.
- **Tape**: cover answers with tape and tap to peel it back, for testing yourself.
- **Shape snapping**: draw a rough shape, hold, and it snaps clean.
- **Sharp at any zoom**: ink and PDFs stay crisp however far you zoom in.
- **Notebooks and an infinite canvas**: pages when you want structure, endless space when you don't.
- **Book layouts**: single, double or cover pages, scrolling or page flips.
- **PDF import**: bring in any PDF and write all over it.
- **Room for side notes**: widen a PDF's margins on any edge and take notes on the side.
- **Insert space**: drag anywhere on a page to open up room there, even in the middle of a PDF.
- **PDF text markups**: highlight, underline and strike out text, add comments, search it.
- **PDF colour filters**: invert, sepia, contrast, brightness, multiply and screen.
- **Images stay untouched**: filter a PDF and its photos and images keep their true colours.
- **Dark and OLED modes**: easy on the eyes at night, true black on OLED screens.
- **Real PDF export**: sharp vector output with selectable text, links and bookmarks.
- **Markdown**: write in markdown and it formats as you type.
- **Typed notes**: tables, LaTeX equations and code highlighting, right on the page.
- **Audio recording**: record a lecture as you write, and your ink replays in sync with it.
- **20+ page templates**: Cornell, planners, music staves, isometric and more.
- **Endless themes**: any accent colour, eight styles for each, dual tone and Material You.
- **Make it yours**: rearrange the toolbar, float it or dock it on any edge, and pick its size.
- **Split view**: two notes side by side.
- **A real file explorer**: grid, gallery, list, column and timeline views, with plenty to customise.
- **Your notes, your folders**: notes are saved as files in a folder you choose, not locked away in an app's database, so you stay in full control of them.
- **Works with stylus pens**: S Pen and many others.
- **Always editable**: nothing gets flattened, so every stroke can be moved, restyled or erased later.
- **Local documents**: reading, annotation and file management work offline.

The English study assistant sends requests directly to the provider you configure. The project does
not require or operate a central application server. Requests include
your question, selected text, limited nearby text, a compact excerpt of earlier context and up
to twelve recent turns from the same conversation. A confirmed crop can be recognized on-device
or sent to a separately configured vision provider. Conversations retain up to fifty turns and are
stored on the device and can be cleared from the assistant. The provider key is encrypted using
Android Keystore. Text-to-speech availability depends on the installed Android speech engine.

### Local AI deployment

The app supports a bring-your-own-provider setup. You can run a model on your own computer or
network and enter its OpenAI-compatible Chat Completions address in **AI settings**. Ollama,
LM Studio and `llama.cpp` server can be used when they expose that compatible endpoint. A local
provider may leave the API key empty. Remote providers should use HTTPS and their own account or
API key.

Typical addresses are `http://127.0.0.1:11434/v1` for Ollama on the same Android device,
`http://10.0.2.2:11434/v1` for Ollama running on the host computer from the Android emulator,
and `http://192.168.x.x:11434/v1` for a computer on the same Wi-Fi network. The Android app sends
the selected text, document excerpts and questions directly to that address. Documents, notes,
conversation history and learning records remain on the device unless you configure a remote
provider yourself. There is no project-owned inference service, account system, telemetry backend
or required subscription.

Select a word or short phrase in a PDF, EPUB or TXT and tap **Look up** to open the
offline dictionary. The English study assistant also has an **Offline dictionary**
button. The app bundles a 25,000-entry offline English–Chinese dictionary built from
[ECDICT](https://github.com/skywind3000/ECDICT/tree/9c46923fb81a2eb6c264a3a1689562ea7bc56b6a).
Choose **Manage dictionaries** from the dictionary menu to import a UTF-8 CSV or a ZIP
containing one CSV. The complete 770,611-entry snapshot is distributed as a separate
open-source data pack so the app download stays smaller. ZIP import streams the CSV
directly without extracting a second full-size copy. The dictionary card can show
ECDICT's Collins stars, Oxford 3000 marker, study tags and corpus ranks. ECDICT's
current snapshot does not provide ready-made example sentences, so any examples
generated with AI are labelled as AI-created and only requested when tapped.
A CSV needs a `word` column and at least one of `translation` or `definition`.
Optional columns include `phonetic`, `pos`, ECDICT's `exchange`, `collins`,
`oxford`, `tag`, `bnc` and `frq`. Each import
creates a separate dictionary that you can enable, disable, or delete. The last
dictionary from older versions appears as **Previously imported dictionary**.
For duplicate headwords, the newest enabled import takes priority. Lookups and
saving definitions to notes work offline. Long definitions can be expanded and
indexed word forms link to the base entry when available. The bundled database
is generated with `python tools/build_study_dictionary.py ecdict.csv study-dictionary-ecdict-v2.db`
and ships with the upstream license. **Ask AI about this
term** sends the term and any saved English learning preference to the configured
provider when tapped. The **in context** action also sends nearby source text,
up to 800 characters on each side of the selected text.

Run `python -m unittest discover -s tools -p "test_*.py" -v` to check the bundled
dictionary and its reproducible database builder offline.
After building the debug APK, `python tools/package_test_release.py` creates a test
archive with the APK, license, and [offline verification record](docs/offline-dictionary-verification.md).

**Ask this document** searches the current PDF text layer, paged note text, or EPUB/TXT text on-device.
For a question in a different language from the source, enter optional keywords from the original text.
Choose a result to return to its page or section. Sending the results to AI is a separate
action that sends the question and up to four displayed excerpts to the configured provider.
From the file browser, **Ask AI** → **问资料库** searches supported documents in the active
library root and its subfolders. Results show the local path and page or chapter. The
provider receives the question, excerpt text and citation numbers.

Dictionary entries can be collected for offline spaced review. Cards can store a source
selection and a personal note. English learning preferences can be edited in the assistant.
When set, they accompany English text requests for explanation and follow-up.

## Install

| Channel | |
|---|---|
| [GitHub Releases](https://github.com/midulg5513-creator/english_learning_platform/releases/latest) | Signed APK |

The project does not require an app store or a hosted backend. You can build the APK locally or use
a release artifact published by the repository owner.

## Build from source

Needs JDK 17, NDK 27.0.12077973 and CMake 3.22.1.

```bash
git clone https://github.com/midulg5513-creator/english_learning_platform.git
cd english_learning_platform
JAVA_HOME=/path/to/jdk-17 ./gradlew assembleDebug
```
