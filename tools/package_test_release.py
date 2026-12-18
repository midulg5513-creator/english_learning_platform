"""Package a debug APK and its offline dictionary test record."""

from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile


ROOT = Path(__file__).resolve().parents[1]
VERSION = "0.9.11"
APK = ROOT / "app/build/outputs/apk/debug/app-debug.apk"
OUTPUT = ROOT / f".toolchain/releases/EnglishStudy-Android-{VERSION}-offline-dictionaries.zip"
README = """English Study for Android tablets
Version: 0.9.11-debug (version code 72)
Package: study.english

This is a debug-signed test APK. Install it by opening the APK on the Android device. It can upgrade an existing installation signed with the same development key. An official Play, GitHub, or F-Droid app may use a different signing key and may not accept this test build as an upgrade.

Dictionary: bundled 25,000-entry ECDICT-derived English-Chinese dictionary, available offline. The tested upgrade preserved the existing user dictionaries and notes.

Includes the APK, ECDICT license, and offline verification record. See the verification record for test coverage and device limitations.
"""


def main():
    if not APK.is_file():
        raise SystemExit(f"Build the debug APK first: {APK}")
    (ROOT / ".toolchain/releases").mkdir(parents=True, exist_ok=True)
    with ZipFile(OUTPUT, "w", ZIP_DEFLATED, compresslevel=6) as archive:
        archive.writestr("README.txt", README)
        archive.write(APK, f"EnglishStudy-Android-{VERSION}-debug.apk")
        archive.write(ROOT / "docs/offline-dictionary-verification.md", "offline-dictionary-verification.md")
        archive.write(ROOT / "app/src/main/assets/ECDICT-LICENSE.txt", "ECDICT-LICENSE.txt")
    with ZipFile(OUTPUT) as archive:
        broken = archive.testzip()
        if broken:
            raise SystemExit(f"Corrupt release archive entry: {broken}")
        for item in archive.infolist():
            print(f"{item.filename}: {item.file_size:,} bytes")
    print(f"Created {OUTPUT}")


if __name__ == "__main__":
    main()
