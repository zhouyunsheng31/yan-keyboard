#!/usr/bin/env python3
"""Build the offline 9-key Wubi 86 lexicon for 妍键盘.

Reads the Rime wubi86 dictionary, picks for every single Han character the
longest code that does not contain `z` (the Wubi wildcard key), pads 3-letter
full codes with `1` to 4 digits, maps letters to the 9-key phone digits:

    2=abc  3=def  4=ghi  5=jkl  6=mno  7=pqrs  8=tuv  9=wxyz

and writes a TSV asset:

    字<TAB>4位数字码<TAB>freq

Coverage: all 6763 GB2312 Han characters (plus any Han characters found in
tests/sentences.jsonl when that file is present). Frequency is jieba's
single-character frequency (0 when jieba does not know the character).

Usage:
    python3 tools/build_wubi_lexicon.py \
        --wubi /tmp/wubi86.yaml \
        --out app/src/main/assets/wubi_lexicon.tsv

If --wubi is omitted, /tmp/wubi86.yaml is used when present, otherwise the
dictionary is downloaded from rime/rime-wubi on GitHub.
"""
import argparse
import collections
import json
import os
import sys
import urllib.request

WUBI_URL = "https://raw.githubusercontent.com/rime/rime-wubi/master/wubi86.dict.yaml"
DIGIT_OF_LETTER = {}
for _digit, _letters in (
    ("2", "abc"), ("3", "def"), ("4", "ghi"), ("5", "jkl"),
    ("6", "mno"), ("7", "pqrs"), ("8", "tuv"), ("9", "wxyz"),
):
    for _ch in _letters:
        DIGIT_OF_LETTER[_ch] = _digit


def is_gb2312(ch):
    try:
        ch.encode("gb2312")
        return True
    except UnicodeEncodeError:
        return False


def is_han(ch):
    return "\u4e00" <= ch <= "\u9fff"


def read_codes(path):
    """char -> longest code (a-z only, no z)."""
    codes = collections.defaultdict(list)
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.rstrip("\n")
            if not line or line.startswith("#") or line.startswith(" ") or "\t" not in line:
                continue
            parts = line.split("\t")
            if len(parts) < 2:
                continue
            word, code = parts[0], parts[1].strip()
            if len(word) != 1 or not word.isalpha():
                continue
            if not (code.isascii() and code.isalpha() and code.islower()):
                continue
            if "z" in code:
                continue
            codes[word].append(code)
    return {ch: max(cs, key=lambda c: (len(c), c)) for ch, cs in codes.items()}


def code_to_digits(code):
    if len(code) > 4:
        code = code[:4]
    digits = "".join(DIGIT_OF_LETTER[c] for c in code)
    if len(digits) < 4:
        digits = digits + "1" * (4 - len(digits))
    return digits


def test_chars(repo_root):
    path = os.path.join(repo_root, "..", "tests", "sentences.jsonl")
    chars = set()
    if os.path.exists(path):
        with open(path, encoding="utf-8") as f:
            for line in f:
                line = line.strip()
                if not line:
                    continue
                try:
                    text = json.loads(line).get("text", "")
                except ValueError:
                    continue
                for ch in text:
                    if is_han(ch):
                        chars.add(ch)
    return chars


def main():
    here = os.path.dirname(os.path.abspath(__file__))
    repo_root = os.path.dirname(here)
    ap = argparse.ArgumentParser()
    ap.add_argument("--wubi", default="/tmp/wubi86.yaml")
    ap.add_argument("--out", default=os.path.join(repo_root, "app", "src", "main", "assets", "wubi_lexicon.tsv"))
    ap.add_argument("--no-jieba", action="store_true", help="set all frequencies to 0")
    args = ap.parse_args()

    wubi_path = args.wubi
    if not os.path.exists(wubi_path):
        print("downloading", WUBI_URL, "->", wubi_path)
        urllib.request.urlretrieve(WUBI_URL, wubi_path)

    codes = read_codes(wubi_path)

    freq = {}
    if not args.no_jieba:
        try:
            import jieba
            jieba.initialize()
            freq = {k: int(v) for k, v in jieba.dt.FREQ.items() if len(k) == 1}
        except Exception as exc:  # pragma: no cover - jieba is optional
            print("warning: jieba unavailable, frequencies = 0:", exc, file=sys.stderr)

    targets = set(ch for ch in codes if is_han(ch) and is_gb2312(ch))
    extra = test_chars(repo_root)
    for ch in extra:
        if ch in codes:
            targets.add(ch)

    rows = []
    missing = []
    for ch in sorted(targets):
        code = codes.get(ch)
        if not code:
            missing.append(ch)
            continue
        digits = code_to_digits(code)
        if len(digits) != 4 or not digits.isdigit():
            continue
        rows.append((ch, digits, max(0, freq.get(ch, 0))))

    rows.sort(key=lambda r: (r[1], -r[2], r[0]))
    os.makedirs(os.path.dirname(args.out), exist_ok=True)
    with open(args.out, "w", encoding="utf-8", newline="\n") as f:
        for ch, digits, fr in rows:
            f.write(f"{ch}\t{digits}\t{fr}\n")

    patterns = len({r[1] for r in rows})
    print(f"wrote {len(rows)} chars ({len(targets)} targets, {len(missing)} missing) "
          f"in {patterns} distinct codes -> {args.out}")
    if missing:
        print("missing chars:", "".join(sorted(missing)))


if __name__ == "__main__":
    main()
