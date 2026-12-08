"""Перевіряє, що в рядках Android-застосунку та повідомленнях бекенду немає довгих тире (U+2014, U+2013).

Сканує рядкові літерали (не коментарі) у:
  - diet-optimizer-android/app/src/main/**/*.kt
  - diet-optimizer-android/app/src/main/res/**/*.xml
  - diet-optimizer-backend/src/main/java/**/*.java
  - diet-optimizer-backend/src/main/resources/**/*.properties, *.yml

Виняток: підказка «Від ~2800 ₴ …» (її приберуть окремо).

Запуск:  python scripts/check_dashes.py   (код виходу 1, якщо знайдено тире)
"""
from __future__ import annotations

import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
DASHES = ("—", "–")
ALLOWED_SUBSTRINGS = ("Від ~2800",)


def string_literals(source: str):
    """Повертає (номер рядка, текст) для рядкових літералів Kotlin/Java, пропускаючи коментарі."""
    i, n, line = 0, len(source), 1
    while i < n:
        ch = source[i]
        if ch == "\n":
            line += 1
            i += 1
        elif source.startswith("//", i):
            j = source.find("\n", i)
            i = n if j < 0 else j
        elif source.startswith("/*", i):
            j = source.find("*/", i + 2)
            j = n if j < 0 else j + 2
            line += source.count("\n", i, j)
            i = j
        elif source.startswith('"""', i):
            j = source.find('"""', i + 3)
            j = n if j < 0 else j + 3
            yield line, source[i + 3:j - 3]
            line += source.count("\n", i, j)
            i = j
        elif ch == '"':
            j = i + 1
            while j < n and source[j] != '"' and source[j] != "\n":
                j += 2 if source[j] == "\\" else 1
            yield line, source[i + 1:j]
            i = j + 1
        elif ch == "'":
            # символьний літерал: '—' теж рахується рядком
            m = re.match(r"'(\\.|[^'\\\n])'", source[i:])
            if m:
                yield line, m.group(1)
                i += m.end()
            else:
                i += 1
        else:
            i += 1


def check_code(path: pathlib.Path):
    for line, text in string_literals(path.read_text(encoding="utf-8")):
        if any(d in text for d in DASHES) and not any(a in text for a in ALLOWED_SUBSTRINGS):
            yield line, text


def check_plain(path: pathlib.Path):
    for number, text in enumerate(path.read_text(encoding="utf-8").splitlines(), start=1):
        stripped = text.strip()
        if stripped.startswith(("#", "<!--")):
            continue
        if any(d in text for d in DASHES) and not any(a in text for a in ALLOWED_SUBSTRINGS):
            yield number, stripped


def main() -> int:
    targets = [
        (ROOT / "diet-optimizer-android/app/src/main", "*.kt", check_code),
        (ROOT / "diet-optimizer-android/app/src/main/res", "*.xml", check_plain),
        (ROOT / "diet-optimizer-backend/src/main/java", "*.java", check_code),
        (ROOT / "diet-optimizer-backend/src/main/resources", "*.properties", check_plain),
        (ROOT / "diet-optimizer-backend/src/main/resources", "*.yml", check_plain),
    ]
    found = 0
    for base, pattern, check in targets:
        if not base.exists():
            continue
        for path in sorted(base.rglob(pattern)):
            for line, text in check(path):
                found += 1
                print(f"{path.relative_to(ROOT).as_posix()}:{line}: {text}")
    if found:
        print(f"\nЗнайдено рядків із довгим тире: {found}")
        return 1
    print("Довгих тире в рядках Android і повідомленнях бекенду немає (крім підказки «Від ~2800 ₴ …»).")
    return 0


if __name__ == "__main__":
    sys.exit(main())
