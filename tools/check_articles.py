#!/usr/bin/env python3
"""Проверка согласованности базы: articles.json <-> triggers.json."""
import json, re, sys
from pathlib import Path

A = Path(__file__).resolve().parent.parent / "legal" / "src" / "main" / "assets"

def main() -> int:
    arts = json.loads((A / "articles.json").read_text(encoding="utf-8"))
    trig = json.loads((A / "triggers.json").read_text(encoding="utf-8"))
    codes = [a["code"] for a in arts["articles"]]
    errs = []
    if len(set(codes)) != len(codes):
        errs.append("повторяющиеся коды статей")
    for c in codes:
        if not re.fullmatch(r"[0-9.\-]+", c):
            errs.append(f"код не ASCII-безопасен: {c!r}")
    used = set()
    for i, g in enumerate(trig["groups"]):
        for c in g["codes"]:
            used.add(c)
            if c not in codes:
                errs.append(f"группа {i}: неизвестная статья {c}")
        if not g["words"]:
            errs.append(f"группа {i}: нет слов")
    for c in codes:
        if c not in used:
            errs.append(f"статья {c} недостижима из триггеров")
    for a in arts["articles"]:
        for f in ("title", "summary", "penalty", "act"):
            if not a.get(f):
                errs.append(f"{a['code']}: пустое поле {f}")
        if a.get("act") not in arts["acts"]:
            errs.append(f"{a['code']}: акт {a.get('act')!r} не описан в acts")
    print(f"статей: {len(codes)}, групп триггеров: {len(trig['groups'])}")
    for e in errs:
        print("ОШИБКА:", e)
    return 1 if errs else 0

sys.exit(main())
