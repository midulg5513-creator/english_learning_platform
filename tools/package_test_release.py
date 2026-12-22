"""Package a debug APK and the optional complete offline ECDICT pack."""

from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile


ROOT = Path(__file__).resolve().parents[1]
VERSION = "0.9.12"
APK = ROOT / "app/build/outputs/apk/debug/app-debug.apk"
DICTIONARY = ROOT / ".toolchain/releases/ECDICT-Complete-English-Chinese-9c46923.zip"
OUTPUT = ROOT / f".toolchain/releases/EnglishStudy-Android-{VERSION}-complete-dictionary.zip"
README = """English Study for Android tablets
Version: 0.9.12-debug (version code 73)
Package: study.english

This is a debug-signed test APK. Install it by opening the APK on the Android device. It can upgrade an existing installation signed with the same development key. An official Play, GitHub, or F-Droid app may use a different signing key and may not accept this test build as an upgrade.

The app includes a 25,000-entry offline English-Chinese dictionary. This archive also includes the optional 770,611-entry ECDICT pack. In the app, open Offline dictionary > Manage dictionaries > Import CSV or ZIP dictionary and select the included ECDICT ZIP. The import is streamed from the archive and may take several minutes on a tablet.

The dictionary card can show Collins star levels, Oxford 3000 membership, study tags, and corpus ranks. ECDICT does not contain ready-made example sentences. Examples requested from AI are labelled as generated.

The APK is debug-signed and can upgrade a test installation signed with the same key. It may not upgrade an app installed from a store that uses another signing key. Back up important notes before installing test builds.

This archive includes the APK, complete dictionary pack, upstream data license, app license, and verification notes. Automated tests cover ZIP reading and dictionary parsing. Full-tablet import time and storage usage still need device verification.
"""


def main():
    for required in (APK, DICTIONARY):
        if not required.is_file():
            raise SystemExit(f"Create the required release file first: {required}")
    (ROOT / ".toolchain/releases").mkdir(parents=True, exist_ok=True)
    with ZipFile(OUTPUT, "w", ZIP_DEFLATED, compresslevel=6) as archive:
        archive.writestr("README.txt", README)
        archive.write(APK, f"EnglishStudy-Android-{VERSION}-debug.apk")
        archive.write(DICTIONARY, DICTIONARY.name)
        archive.write(ROOT / "docs/full-offline-dictionary.md", "full-offline-dictionary.md")
        archive.write(ROOT / "docs/offline-dictionary-verification.md", "offline-dictionary-verification.md")
        archive.write(ROOT / "app/src/main/assets/ECDICT-LICENSE.txt", "ECDICT-LICENSE.txt")
        archive.write(ROOT / "LICENSE", "APP-LICENSE.txt")
    with ZipFile(OUTPUT) as archive:
        broken = archive.testzip()
        if broken:
            raise SystemExit(f"Corrupt release archive entry: {broken}")
        for item in archive.infolist():
            print(f"{item.filename}: {item.file_size:,} bytes")
    print(f"Created {OUTPUT}")


if __name__ == "__main__":
    main()
