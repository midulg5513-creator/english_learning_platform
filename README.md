<p align="center">
  <img src="docs/readme-banner.png" width="100%" alt="xnotes: a handwriting-first notebook for Android" />
</p>

<p align="center">
  <a href="https://github.com/shardulvs/xnotes-android/releases/latest"><img src="https://img.shields.io/github/v/release/shardulvs/xnotes-android?style=flat-square&label=release&color=blue" alt="Release" /></a>
  <a href="https://f-droid.org/en/packages/com.xnotes"><img src="https://img.shields.io/f-droid/v/com.xnotes?style=flat-square" alt="F-Droid" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-orange?style=flat-square" alt="License" /></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3ddc84?style=flat-square&logo=android&logoColor=white" alt="Android 8.0+" />
  <a href="https://github.com/sponsors/shardulvs"><img src="https://img.shields.io/badge/sponsor-%E2%9D%A4-ec6cb9?style=flat-square&logo=githubsponsors&logoColor=white" alt="Sponsor" /></a>
</p>

<p align="center">
  <a href="https://f-droid.org/en/packages/com.xnotes"><img src="https://fdroid.gitlab.io/artwork/badge/get-it-on.png" height="70" alt="Get it on F-Droid" /></a>
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/shardulvs/xnotes-android"><img src="https://raw.githubusercontent.com/ImranR98/Obtainium/fcd1807c8f8d2b8a5e27d4214ac4d472ed045598/assets/graphics/badge_obtainium.png" height="70" alt="Get it on Obtainium" /></a>
  <a href="https://play.google.com/store/apps/details?id=com.xnotes"><img src="https://play.google.com/intl/en_us/badges/static/images/badges/en_badge_web_generic.png" height="70" alt="Get it on Google Play" /></a>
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

The English study assistant sends requests to the HTTPS provider you configure. Requests include
your question, selected text, limited nearby text, a compact excerpt of earlier context and up
to twelve recent turns from the same conversation. A confirmed crop can be recognized on-device
or sent to a separately configured vision provider. Conversations retain up to fifty turns and are
stored on the device and can be cleared from the assistant. The provider key is encrypted using
Android Keystore. Text-to-speech availability depends on the installed Android speech engine.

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
| [GitHub Releases](https://github.com/shardulvs/xnotes-android/releases/latest) | Signed APK |
| [F-Droid](https://f-droid.org/en/packages/com.xnotes) | Built reproducibly from source |
| [Google Play](https://play.google.com/store/apps/details?id=com.xnotes) | Automatic updates |

GitHub and F-Droid ship the same signed APK, so you can switch between them without reinstalling.

## Build from source

Needs JDK 17, NDK 27.0.12077973 and CMake 3.22.1.

```bash
git clone https://github.com/shardulvs/xnotes-android.git
cd xnotes-android
JAVA_HOME=/path/to/jdk-17 ./gradlew assembleDebug
```
