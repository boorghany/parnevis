#!/usr/bin/env python3
"""Build the Persian word list (AOSP "combined" format) from two corpora, for dicttool to compile.

Usage: build_fa_dict.py LEIPZIG.combined SUBS_PREFIX OUT.combined

- LEIPZIG.combined: main_fa_IR__experimental.combined from codeberg.org/Helium314/aosp-dictionaries (formal written
  Persian: news, Wikipedia and web text from the Leipzig corpora; CC BY 4.0). Its f is log(count) scaled to 15..254.
- SUBS_PREFIX: output of count_corpus.py on the OpenSubtitles Persian corpus (OPUS), i.e. spoken, colloquial Persian.

Each word's probability is a mix of the two (SUBS_WEIGHT for the subtitles), so both «می‌دانم» and «می‌دونم» are
words, ranked by how often people actually use them. Words seen only once or twice in the formal corpus and never in
the subtitles (mostly typos and fragments) are left out, so swipe and autocorrect stop choosing them. The same word
written without its ZWNJ («میدونم», «کتابها») gives most of its weight to the ZWNJ form when that form is common too.
f is log(probability) scaled to 15..254, as upstream does (values below 15 are reserved).
"""
import math
import re
import sys
import time
from collections import defaultdict

ZWNJ = "\u200c"
SUBS_WEIGHT = 0.6              # share of the subtitles (colloquial) in the mixed probability
MIN_SUBS_COUNT = 10            # a word seen this often in the subtitles is kept
GLUED_MIN_LENGTH = 8           # a subtitles-only word this long that splits into two common words is dropped
GLUED_PART_COUNT = 300         # ... where common = seen this often in the subtitles
MAX_SEGMENT = 13               # letters between ZWNJs; longer runs are words glued without spaces
MIN_LEIPZIG_F = 26             # f 15 = seen once in the formal corpus, 26 = twice
ZWNJ_MERGE_SHARE = 0.9         # share of the no-ZWNJ spelling's weight moved to the ZWNJ spelling
ZWNJ_MERGE_MIN_RATIO = 0.1     # ... only if the ZWNJ spelling is at least this common relative to it
BIGRAM_HEADS = 80_000          # words that get next-word data from the subtitles
BIGRAMS_PER_WORD = 5
MIN_BIGRAM_COUNT = 5
BIGRAM_MAX_LIFT = 500
MIN_F, MAX_F = 15, 254

PERSIAN_WORD = re.compile(r"^[\u0621-\u063a\u0641-\u064a\u067e\u0686\u0698\u06a9\u06af\u06c0\u06cc\u06d5\u0654"
                          + ZWNJ + r"]+$")
REPEATED = re.compile(r"(.)\1\1")
SINGLE_LETTER_WORDS = {"و", "آ"}
PREFIXES = ("نمی", "می")
# Vulgar stems, mostly from the subtitles: such words are marked possibly_offensive, which the keyboard's "block
# offensive words" setting (on by default) keeps out of suggestions and swipe. Stems are matched at the start of a
# word or of a part after a ZWNJ; «کس» and «کون» alone are left alone, they are common ordinary words.
OFFENSIVE_STEMS = ("کیر", "جنده", "کسکش", "کس‌کش", "کسخل", "کس‌خل", "کسشر", "کس‌شر", "کصکش", "جاکش", "گاییدم",
                   "گاییدی", "گایید", "بگای", "میگام", "می‌گام", "حرومزاد", "حرامزاد", "لاشی", "تخمی", "کونی",
                   "کون‌کش", "ممه", "پفیوز", "قرمساق", "دیوث", "سگ‌پدر", "پدرسگ", "مادرجنده", "خارکسه", "خارکصه")
SUFFIXES = ("هایشان", "هایتان", "هایمان", "هاشون", "هاتون", "هامون", "هایی", "های", "ها", "ترین", "تر")


def read_leipzig(path):
    words, bigrams = {}, defaultdict(dict)
    current = None
    with open(path, encoding="utf-8") as f:
        next(f)  # header
        for line in f:
            if line.startswith(" word="):
                m = re.match(r" word=([^,]*),f=(\d+)", line)
                current = m.group(1)
                words[current] = int(m.group(2))
            elif line.startswith("  bigram=") and current is not None:
                m = re.match(r"  bigram=([^,]*),f=(\d+)", line)
                bigrams[current][m.group(1)] = int(m.group(2))
    return words, bigrams


def read_tsv(path, columns):
    with open(path, encoding="utf-8") as f:
        for line in f:
            parts = line.rstrip("\n").split("\t")
            if len(parts) == columns:
                yield parts


def plausible(word):
    if not PERSIAN_WORD.match(word) or len(word) > 24:
        return False
    if len(word) == 1 and word not in SINGLE_LETTER_WORDS:
        return False
    if REPEATED.search(word) or word.startswith(ZWNJ) or word.endswith(ZWNJ) or ZWNJ * 2 in word:
        return False
    return all(len(part) <= MAX_SEGMENT for part in word.split(ZWNJ))


def glued(word, subs):
    """A subtitles-only word that is two common words written without a space («فکرنکنم», «اوناخودشون…»)."""
    if len(word) < GLUED_MIN_LENGTH:
        return False
    for i in range(2, len(word) - 1):
        a, b = word[:i], word[i:]
        if subs.get(a, 0) >= GLUED_PART_COUNT and subs.get(b, 0) >= GLUED_PART_COUNT:
            return True
    return False


def leipzig_slope(leipzig):
    """ln(count) per f step in the formal corpus. Its lowest f levels are exact counts (15 = seen once, the next
    level = seen twice), so the step follows from the gap between them."""
    levels = sorted(set(leipzig.values()))
    return math.log(2) / (levels[1] - levels[0])


def zwnj_form(word):
    """The standard ZWNJ spelling of a verb prefix or plural/comparative suffix written joined, or None."""
    for p in PREFIXES:
        if word.startswith(p) and len(word) > len(p) + 1 and word[len(p)] != ZWNJ:
            return p + ZWNJ + word[len(p):]
    for s in SUFFIXES:
        if word.endswith(s) and len(word) > len(s) + 1 and word[-len(s) - 1] != ZWNJ:
            return word[:-len(s)] + ZWNJ + word[-len(s):]
    return None


OFFENSIVE_EXCEPTIONS = ("تخمین", "تخمیر", "ممهور", "ممهو")  # ordinary words sharing a stem


def offensive(word):
    if any(word.startswith(e) for e in OFFENSIVE_EXCEPTIONS):
        return False
    parts = word.split(ZWNJ)
    return any(word.startswith(stem) for stem in OFFENSIVE_STEMS) or \
        any(p.startswith(stem) for p in parts for stem in OFFENSIVE_STEMS if ZWNJ not in stem)


def main():
    leipzig_path, subs_prefix, out_path = sys.argv[1:4]
    leipzig, leipzig_bigrams = read_leipzig(leipzig_path)
    subs = {w: int(c) for w, c in read_tsv(subs_prefix + ".unigrams.tsv", 2)}
    slope = leipzig_slope(leipzig)
    print(f"formal corpus: {len(leipzig):,} words; subtitles: {len(subs):,} words; "
          f"ln(count) per f step {slope:.4f}", file=sys.stderr)

    # probabilities in each corpus over the words we keep
    formal = {w for w, f in leipzig.items() if f >= MIN_LEIPZIG_F and plausible(w)}
    keep = formal | {w for w, c in subs.items()
                     if c >= MIN_SUBS_COUNT and w not in formal and plausible(w) and not glued(w, subs)}
    sub_total = sum(subs.values())
    leip_weight = {w: math.exp(slope * (f - MIN_F)) for w, f in leipzig.items()}
    leip_total = sum(leip_weight.values())
    prob = {}
    for w in keep:
        prob[w] = SUBS_WEIGHT * subs.get(w, 0) / sub_total + (1 - SUBS_WEIGHT) * leip_weight.get(w, 0) / leip_total

    alias = {}  # joined spelling -> ZWNJ spelling, for next-word data
    for w in list(prob):
        z = zwnj_form(w)
        if z and z in prob and prob[z] >= ZWNJ_MERGE_MIN_RATIO * prob[w]:
            moved = prob[w] * ZWNJ_MERGE_SHARE
            prob[z] += moved
            prob[w] -= moved
            alias[w] = z
    merged = len(alias)
    print(f"kept {len(prob):,} words; {merged:,} joined spellings gave their weight to the ZWNJ spelling",
          file=sys.stderr)

    lo, hi = math.log(min(prob.values())), math.log(max(prob.values()))
    freq = {w: max(MIN_F, min(MAX_F, round(MIN_F + (math.log(p) - lo) * (MAX_F - MIN_F) / (hi - lo))))
            for w, p in prob.items()}

    # next-word data: subtitles' most frequent followers for the most frequent words, then the formal corpus'.
    # dicttool stores a follower's f as one of 16 steps between the follower's own f and 255, so the f says how much
    # more likely the follower is after this word than anywhere: its own f at no gain, 255 at BIGRAM_MAX_LIFT or more.
    def boosted(follower, p_after):
        lift = p_after / max(subs_merged[follower] / sub_total, 1e-12)
        share = min(1.0, max(0.0, math.log(max(lift, 1.0)) / math.log(BIGRAM_MAX_LIFT)))
        return min(255, round(freq[follower] + (255 - freq[follower]) * share))

    heads = set(sorted(prob, key=prob.get, reverse=True)[:BIGRAM_HEADS])
    subs_merged = defaultdict(int)  # subtitle count of each word, its joined spelling included
    for w, c in subs.items():
        subs_merged[alias.get(w, w)] += c
    candidates = defaultdict(lambda: defaultdict(int))
    for a, b, c in read_tsv(subs_prefix + ".bigrams.tsv", 3):  # sorted by count, descending
        c = int(c)
        if c < MIN_BIGRAM_COUNT:
            break
        a, b = alias.get(a, a), alias.get(b, b)
        if a in heads and b in freq and (b in candidates[a] or len(candidates[a]) < 4 * BIGRAMS_PER_WORD):
            candidates[a][b] += c
    nexts = defaultdict(dict)
    for a, followers in candidates.items():
        for b, c in sorted(followers.items(), key=lambda kv: -kv[1])[:BIGRAMS_PER_WORD]:
            nexts[a][b] = boosted(b, c / subs_merged[a])
    for a, followers in leipzig_bigrams.items():
        if a not in freq:
            continue
        for b, _ in sorted(followers.items(), key=lambda kv: kv[1]):  # upstream: 1 = most likely
            if b in freq and b not in nexts[a] and len(nexts[a]) < BIGRAMS_PER_WORD + 1:
                nexts[a][b] = min(255, freq[b] + round((255 - freq[b]) * 0.3))

    with open(out_path, "w", encoding="utf-8") as out:
        out.write(f"dictionary=main:fa_ir,locale=fa_IR,description=Persian (formal and colloquial),"
                  f"date={int(time.time())},version=19\n")
        for w in sorted(freq, key=lambda w: (-freq[w], w)):
            flag = ",possibly_offensive=true" if offensive(w) else ""
            out.write(f" word={w},f={freq[w]}{flag}\n")
            for b, f in sorted(nexts.get(w, {}).items(), key=lambda kv: -kv[1]):
                out.write(f"  bigram={b},f={f}\n")
    print(f"wrote {len(freq):,} words, {sum(len(v) for v in nexts.values()):,} next-word pairs", file=sys.stderr)


if __name__ == "__main__":
    main()
