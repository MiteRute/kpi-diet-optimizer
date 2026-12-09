"""Перевіряє, що в проєкті немає довгих тире (U+2014, U+2013): ні в рядках застосунку, ні в коментарях, ні в документації.

Сканує файли проєкту з розширеннями:
  - код: .kt, .kts, .java, .gradle, .py (рядки й коментарі);
  - документація: .md;
  - конфігурація й дані: .yml, .yaml, .xml, .properties, .sql.

Пропускає `local.properties` і `.env` (не відкриває їх), каталоги збірки, IDE, `db-backups/`, `Claude outputs/` і вже застосовані міграції Flyway
(`V1`-`V24`): Flyway рахує контрольну суму разом із коментарями, тож зміна старої міграції зламала б
перевірку під час старту. Нові міграції перевіряються.

Діапазони пишуться через дефіс (90-120 г, A-H), решта через кому, двокрапку або крапку.

Запуск:  python scripts/check_dashes.py   (код виходу 1, якщо знайдено тире)
"""
from __future__ import annotations

import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
DASHES = (chr(0x2014), chr(0x2013))
EXTENSIONS = {".kt", ".kts", ".java", ".gradle", ".py", ".md", ".yml", ".yaml", ".xml", ".properties", ".sql"}
SKIP_DIRS = {".git", ".gradle", ".idea", "build", "node_modules", "db-backups", "Claude outputs"}
# Локальні файли з секретами не відкриваються взагалі
SKIP_FILES = {"local.properties", ".env", ".silpo-tokens.json"}
# Остання міграція, вже застосована до робочої БД: її текст змінювати не можна
LAST_APPLIED_MIGRATION = 24
MIGRATION = re.compile(r"^V(\d+)__.*\.sql$")


def is_frozen_migration(path: pathlib.Path) -> bool:
    m = MIGRATION.match(path.name)
    return bool(m) and "migration" in path.parts and int(m.group(1)) <= LAST_APPLIED_MIGRATION


def files():
    for path in sorted(ROOT.rglob("*")):
        rel = path.relative_to(ROOT)
        if any(part in SKIP_DIRS for part in rel.parts) or path.name in SKIP_FILES:
            continue
        if path.is_file() and path.suffix in EXTENSIONS and not is_frozen_migration(path):
            yield path


def main() -> int:
    found = 0
    for path in files():
        try:
            text = path.read_text(encoding="utf-8")
        except UnicodeDecodeError:
            continue
        for number, line in enumerate(text.splitlines(), start=1):
            if any(d in line for d in DASHES):
                found += 1
                print(f"{path.relative_to(ROOT).as_posix()}:{number}: {line.strip()}")
    if found:
        print(f"\nЗнайдено рядків із довгим тире: {found}")
        return 1
    print("Довгих тире немає (код, коментарі, документація, конфігурація; застосовані міграції V1-V%d не перевіряються)."
          % LAST_APPLIED_MIGRATION)
    return 0


if __name__ == "__main__":
    sys.exit(main())
