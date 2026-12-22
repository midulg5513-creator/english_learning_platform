"""Validate and package the pinned complete ECDICT snapshot."""

import argparse
import csv
import hashlib
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile


ROOT = Path(__file__).resolve().parents[1]
SOURCE_COMMIT = "9c46923fb81a2eb6c264a3a1689562ea7bc56b6a"
SOURCE_BLOB = "0e527e22e0e0d22f012b0ed251a8dddd5891773b"
SOURCE_SIZE = 66_009_548
ENTRY_COUNT = 770_611
REQUIRED_FIELDS = {
    "word", "phonetic", "definition", "translation", "pos", "exchange",
    "collins", "oxford", "tag", "bnc", "frq",
}


def git_blob_sha(path):
    digest = hashlib.sha1()
    size = path.stat().st_size
    digest.update(f"blob {size}\0".encode("ascii"))
    with path.open("rb") as source:
        for block in iter(lambda: source.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest()


def validate_source(path, expected_blob=SOURCE_BLOB, expected_count=ENTRY_COUNT):
    if not path.is_file():
        raise ValueError(f"ECDICT CSV not found: {path}")
    if expected_blob and git_blob_sha(path) != expected_blob:
        raise ValueError("ECDICT CSV does not match the pinned upstream commit")
    if expected_count is not None:
        with path.open(encoding="utf-8-sig", newline="") as source:
            rows = csv.DictReader(source)
            missing = REQUIRED_FIELDS.difference(rows.fieldnames or [])
            if missing:
                raise ValueError(f"ECDICT CSV is missing columns: {', '.join(sorted(missing))}")
            count = sum(1 for _ in rows)
        if count != expected_count:
            raise ValueError(f"Expected {expected_count:,} entries, received {count:,}")
    return git_blob_sha(path)


def package(source, output):
    if output.exists():
        raise ValueError(f"Choose a new output path that does not exist: {output}")
    blob = validate_source(source)
    readme = f"""ECDICT 完整英汉离线词库
数据版本：ECDICT Git commit {SOURCE_COMMIT}
词条数：{ENTRY_COUNT:,}
本 CSV 约 66 MB。ZIP 可直接在本应用词典管理中导入，无需先解压。
导入路径：打开资料库中的离线词典 → 右上角菜单 → 管理词库 → 导入 CSV 或 ZIP 词库 → 选择本 ZIP。
数据含中英文释义、词性前缀、音标、词形、学习标签、柯林斯星级、牛津 3000 标记及语料频率。
上游 detail 字段没有提供可用例句。应用的 AI 自拟例句会明确标注，并在用户点击后才生成。
许可证：本包内 LICENSE.txt。数据来源与修订见 SOURCE.txt。
CSV Git blob：{blob}
"""
    source_note = f"""Source: https://github.com/skywind3000/ECDICT
Pinned commit: {SOURCE_COMMIT}
Source path: ecdict.csv
Git blob: {blob}
This is the upstream CSV distributed with the upstream MIT license.
"""
    output.parent.mkdir(parents=True, exist_ok=True)
    with ZipFile(output, "x", ZIP_DEFLATED, compresslevel=6) as archive:
        archive.writestr("README.txt", readme.encode("utf-8-sig"))
        archive.writestr("SOURCE.txt", source_note.encode("utf-8"))
        archive.write(source, "ECDICT-770611.csv")
        archive.write(ROOT / "app/src/main/assets/ECDICT-LICENSE.txt", "LICENSE.txt")
    with ZipFile(output) as archive:
        broken = archive.testzip()
        if broken:
            output.unlink(missing_ok=True)
            raise ValueError(f"Corrupt release archive entry: {broken}")
        data = archive.read("ECDICT-770611.csv")
        if hashlib.sha1(f"blob {len(data)}\0".encode() + data).hexdigest() != SOURCE_BLOB:
            output.unlink(missing_ok=True)
            raise ValueError("Packaged CSV verification failed")
    return output


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    try:
        result = package(args.source, args.output)
    except (OSError, ValueError) as error:
        parser.error(str(error))
    print(f"Created {result} ({result.stat().st_size:,} bytes)")


if __name__ == "__main__":
    main()
