#!/usr/bin/env python3
"""Count Persian words and word pairs in a plain-text corpus (one sentence or subtitle line per line).

Usage: count_corpus.py CORPUS.txt.gz OUT_PREFIX
Writes OUT_PREFIX.unigrams.tsv (word<TAB>count) and OUT_PREFIX.bigrams.tsv (word1<TAB>word2<TAB>count).

Text is normalized the way a Persian keyboard writes it: Arabic ي/ى/ك become ی/ک, diacritics and tatweel are
removed, and the prefix «می»/«نمی» and the suffixes «ها»/«های»/«تر»/«ترین»… written with a space are joined with
a ZWNJ («مي دونم» → «می‌دونم», «شماره هاي» → «شماره‌های»). Pairs never cross punctuation. Pair counts are
pruned of rare pairs as the count grows (lossy counting), so memory stays bounded; frequent pairs are exact
enough for next-word suggestions.
"""
import gzip
import re
import sys
from collections import Counter

ZWNJ = "\u200c"
TRANSLATE = str.maketrans({
    "\u064a": "\u06cc", "\u0649": "\u06cc", "\u0643": "\u06a9",  # ي ى → ی, ك → ک
    "\u00ac": ZWNJ, "\u200d": None, "\u200e": None, "\u200f": None, "\u0640": None,  # ¬ as ZWNJ, ZWJ, marks, tatweel
    **{chr(c): None for c in range(0x064B, 0x0653)}, "\u0670": None,  # harakat, superscript alef
})
SEGMENT_SPLIT = re.compile(r"[.!?؟,،:;؛\"«»()\[\]{}…\-–—/\\|*#@<>]+|\s{2,}")
TOKEN = re.compile(r"[\u0621-\u063a\u0641-\u064a\u067e\u0686\u0698\u06a9\u06af\u06c0\u06cc\u06d5" + ZWNJ + r"]+")
VERB_PREFIXES = {"می", "نمی"}
SUFFIXES = {"ها", "های", "هایی", "هایم", "هایت", "هایش", "هایمان", "هایتان", "هایشان", "هام", "هات", "هاش",
            "هامون", "هاتون", "هاشون", "تر", "ترین", "تری"}
PRUNE_AT = 3_000_000  # pair entries before a prune pass


def tokens(segment: str) -> list[str]:
    raw = [t.strip(ZWNJ) for t in TOKEN.findall(segment)]
    raw = [re.sub(ZWNJ + "+", ZWNJ, t) for t in raw if t]
    out: list[str] = []
    i = 0
    while i < len(raw):
        t = raw[i]
        if t in VERB_PREFIXES and i + 1 < len(raw) and len(raw[i + 1]) >= 2 and raw[i + 1] not in VERB_PREFIXES:
            t = t + ZWNJ + raw[i + 1]
            i += 1
        if t in SUFFIXES and out and len(out[-1]) >= 2:
            out[-1] = out[-1] + ZWNJ + t
        else:
            out.append(t)
        i += 1
    return out


def main() -> None:
    corpus, prefix = sys.argv[1], sys.argv[2]
    unigrams: Counter[str] = Counter()
    bigrams: dict[tuple[str, str], int] = {}
    prune_floor = 1
    lines = 0
    with gzip.open(corpus, "rt", encoding="utf-8", errors="replace") as f:
        for line in f:
            lines += 1
            line = line.translate(TRANSLATE)
            for segment in SEGMENT_SPLIT.split(line):
                words = tokens(segment)
                if not words:
                    continue
                unigrams.update(words)
                for a, b in zip(words, words[1:]):
                    key = (a, b)
                    bigrams[key] = bigrams.get(key, 0) + 1
            if len(bigrams) > PRUNE_AT:
                bigrams = {k: v for k, v in bigrams.items() if v > prune_floor}
                if len(bigrams) > PRUNE_AT * 0.6:
                    prune_floor += 1
                print(f"{lines:,} lines, {len(unigrams):,} words, {len(bigrams):,} pairs (floor {prune_floor})",
                      file=sys.stderr, flush=True)
    with open(prefix + ".unigrams.tsv", "w", encoding="utf-8") as out:
        for w, c in unigrams.most_common():
            out.write(f"{w}\t{c}\n")
    with open(prefix + ".bigrams.tsv", "w", encoding="utf-8") as out:
        for (a, b), c in sorted(bigrams.items(), key=lambda kv: -kv[1]):
            if c >= 3:
                out.write(f"{a}\t{b}\t{c}\n")
    print(f"done: {lines:,} lines, {len(unigrams):,} words, {len(bigrams):,} pairs", file=sys.stderr)


if __name__ == "__main__":
    main()
