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


ROOT = Path(__file__).resolve().parents[1]
BUNDLE = ROOT / "app/src/main/assets/study-dictionary-ecdict-v1.db"
BUILDER = ROOT / "tools/build_study_dictionary.py"


class BundledDictionaryTest(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(f"{BUNDLE.as_uri()}?mode=ro", uri=True)
        self.addCleanup(self.db.close)

    def test_integrity_and_count(self):
        self.assertEqual(("ok",), self.db.execute("PRAGMA integrity_check").fetchone())
        self.assertEqual((1,), self.db.execute("PRAGMA user_version").fetchone())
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


class BuildDictionaryTest(unittest.TestCase):
    def test_build_is_deterministic_and_preserves_existing_output(self):
        with tempfile.TemporaryDirectory() as directory:
            folder = Path(directory)
            source = folder / "fixture.csv"
            fields = ("word", "phonetic", "definition", "translation", "pos", "exchange", "bnc", "frq", "collins", "oxford")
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
                self.assertEqual([("swam", "swim"), ("swum", "swim")],
                    db.execute("SELECT form, lemma FROM forms ORDER BY form").fetchall())
            finally:
                db.close()
            result = subprocess.run([sys.executable, str(BUILDER), str(source), str(outputs[0])], capture_output=True)
            self.assertNotEqual(0, result.returncode)
            self.assertEqual(before, outputs[0].read_bytes())


if __name__ == "__main__":
    unittest.main()
