"""Offline checks for the bundled dictionary and its reproducible build tool.

Run from the repository root with python -m unittest discover -s tools -p test_*.py.
"""

import csv
import sqlite3
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from package_full_dictionary import git_blob_sha, validate_source


ROOT = Path(__file__).resolve().parents[1]
BUNDLE = ROOT / "app/src/main/assets/study-dictionary-ecdict-v2.db"
BUILDER = ROOT / "tools/build_study_dictionary.py"


class BundledDictionaryTest(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(f"{BUNDLE.as_uri()}?mode=ro", uri=True)
        self.addCleanup(self.db.close)

    def test_integrity_and_count(self):
        self.assertEqual(("ok",), self.db.execute("PRAGMA integrity_check").fetchone())
        self.assertEqual((2,), self.db.execute("PRAGMA user_version").fetchone())
        self.assertEqual((25_000,), self.db.execute("SELECT COUNT(*) FROM entries").fetchone())
        self.assertEqual((0,), self.db.execute(
            "SELECT COUNT(*) FROM entries WHERE trim(word) = '' OR trim(translation) = ''"
        ).fetchone())

    def test_usable_offline_examples_and_chinese_text(self):
        for word in ("evidence", "resilience", "swim", "go"):
            with self.subTest(word=word):
                row = self.db.execute("SELECT translation FROM entries WHERE word = ?", (word,)).fetchone()
                self.assertIsNotNone(row)
                self.assertTrue(any("\u4e00" <= char <= "\u9fff" for char in row[0]))

    def test_forms_have_valid_targets_and_use_an_index(self):
        self.assertEqual((0,), self.db.execute(
            "SELECT COUNT(*) FROM forms f LEFT JOIN entries e ON e.word = f.lemma WHERE e.word IS NULL"
        ).fetchone())
        self.assertIn(("swim",), self.db.execute("SELECT lemma FROM forms WHERE form = 'swum'").fetchall())
        plan = str(self.db.execute("EXPLAIN QUERY PLAN SELECT lemma FROM forms WHERE form = 'swum'").fetchall())
        self.assertIn("SEARCH", plan)

    def test_dictionary_metadata_is_preserved_for_rich_cards(self):
        row = self.db.execute(
            "SELECT collins, oxford, tags, bnc, frq FROM entries WHERE word = 'go'"
        ).fetchone()
        self.assertEqual((5, 1, "zk gk ielts", 44, 35), row)


class BuildDictionaryTest(unittest.TestCase):
    def test_build_is_deterministic_and_preserves_existing_output(self):
        with tempfile.TemporaryDirectory() as directory:
            folder = Path(directory)
            source = folder / "fixture.csv"
            fields = ("word", "phonetic", "definition", "translation", "pos", "exchange", "bnc", "frq", "collins", "oxford", "tag")
            with source.open("w", encoding="utf-8-sig", newline="") as output:
                writer = csv.DictWriter(output, fields)
                writer.writeheader()
                for values in (
                    dict(word="Swim", definition=r"move\nin water", translation="游泳", exchange="p:swam/d:swum", bnc="10"),
                    dict(word="swam", translation="swim 的过去式", exchange="0:swim", bnc="20"),
                    dict(word="swim", translation="duplicate", bnc="30"),
                    dict(word="invalid123", translation="invalid", bnc="1"),
                    dict(word="unknown", translation="unranked"),
                ):
                    writer.writerow({field: values.get(field, "") for field in fields})
            outputs = [folder / "first.db", folder / "second.db"]
            for path in outputs:
                subprocess.run([sys.executable, str(BUILDER), str(source), str(path)], check=True, capture_output=True)
            before = outputs[0].read_bytes()
            self.assertEqual(before, outputs[1].read_bytes())
            db = sqlite3.connect(outputs[0])
            try:
                self.assertEqual((2,), db.execute("SELECT COUNT(*) FROM entries").fetchone())
                self.assertEqual(("游泳", "move\nin water"), db.execute(
                    "SELECT translation, definition FROM entries WHERE word = 'swim'"
                ).fetchone())
                self.assertEqual((0, 0, "", 10, 0), db.execute(
                    "SELECT collins, oxford, tags, bnc, frq FROM entries WHERE word = 'swim'"
                ).fetchone())
                self.assertEqual([("swam", "swim"), ("swum", "swim")],
                    db.execute("SELECT form, lemma FROM forms ORDER BY form").fetchall())
            finally:
                db.close()
            result = subprocess.run([sys.executable, str(BUILDER), str(source), str(outputs[0])], capture_output=True)
            self.assertNotEqual(0, result.returncode)
            self.assertEqual(before, outputs[0].read_bytes())

    def test_full_dictionary_source_validator_checks_headers_count_and_git_blob(self):
        with tempfile.TemporaryDirectory() as directory:
            source = Path(directory) / "fixture.csv"
            source.write_text(
                "word,phonetic,definition,translation,pos,exchange,collins,oxford,tag,bnc,frq\n"
                "one,/wʌn/,single,一,n.,,0,1,zk,1,2\n"
                "two,/tuː/,second,二,n.,,0,0,,3,4\n",
                encoding="utf-8",
            )
            self.assertEqual(git_blob_sha(source), validate_source(
                source, expected_blob=git_blob_sha(source), expected_count=2,
            ))
            with self.assertRaisesRegex(ValueError, "Expected 3"):
                validate_source(source, expected_blob=None, expected_count=3)


if __name__ == "__main__":
    unittest.main()
