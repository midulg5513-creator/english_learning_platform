"""Build the bundled SQLite dictionary from the pinned ECDICT CSV."""

import argparse
import csv
import re
import sqlite3
from pathlib import Path


def normalize(term):
    return " ".join(term.replace("’", "'").lower().split())


def rank(row):
    ranks = [int(row[field]) for field in ("bnc", "frq") if row[field].isdigit()]
    return min((value for value in ranks if value > 0), default=1_000_000)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("csv", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    pattern = re.compile(r"[a-z]+(?:['-][a-z]+)*(?: [a-z]+(?:['-][a-z]+)*){0,7}")
    with args.csv.open(encoding="utf-8-sig", newline="") as source:
        entries = [
            row for row in csv.DictReader(source)
            if row["translation"].strip() and pattern.fullmatch(normalize(row["word"]))
            and (rank(row) < 1_000_000 or row["collins"] or row["oxford"])
        ]
    entries.sort(key=lambda row: (rank(row), normalize(row["word"])))
    words = {}
    for row in entries:
        word = normalize(row["word"])
        words.setdefault(word, row)
        if len(words) == 25_000:
            break
    if args.output.exists():
        parser.error("Choose an output path that does not exist")
    with sqlite3.connect(args.output) as db:
        db.executescript("""
            CREATE TABLE entries(
                word TEXT PRIMARY KEY, phonetic TEXT NOT NULL, definition TEXT NOT NULL,
                translation TEXT NOT NULL, pos TEXT NOT NULL
            ) WITHOUT ROWID;
            CREATE TABLE forms(form TEXT, lemma TEXT, PRIMARY KEY(form, lemma)) WITHOUT ROWID;
        """)
        for word, row in sorted(words.items()):
            db.execute("INSERT INTO entries VALUES (?, ?, ?, ?, ?)", (
                word, row["phonetic"][:256], row["definition"][:16000].replace(r"\n", "\n"),
                row["translation"][:16000].replace(r"\n", "\n"), row["pos"][:256],
            ))
            for item in row["exchange"].split("/"):
                kind, _, value = item.partition(":")
                form = normalize(value)
                if not pattern.fullmatch(form) or form == word:
                    continue
                if kind == "0" and form in words:
                    db.execute("INSERT OR IGNORE INTO forms VALUES (?, ?)", (word, form))
                elif kind in {"p", "d", "i", "3", "s", "r", "t"}:
                    db.execute("INSERT OR IGNORE INTO forms VALUES (?, ?)", (form, word))
        db.execute("PRAGMA user_version = 1")
    print(f"Generated {len(words):,} entries")


if __name__ == "__main__":
    main()
