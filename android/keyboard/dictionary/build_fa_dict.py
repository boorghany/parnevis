#!/usr/bin/env python3
"""Build the Persian word list (AOSP "combined" format) from two corpora, for dicttool to compile.

Usage: build_fa_dict.py LEIPZIG.combined SUBS_PREFIX OUT.combined [REVIEW.tsv]

- LEIPZIG.combined: main_fa_IR__experimental.combined from codeberg.org/Helium314/aosp-dictionaries (formal written
  Persian: news, Wikipedia and web text from the Leipzig corpora; CC BY 4.0). Its f is log(count) scaled to 15..254.
- SUBS_PREFIX: output of count_corpus.py on the OpenSubtitles Persian corpus (OPUS), i.e. spoken, colloquial Persian.

Each word's probability is a mix of the two (SUBS_WEIGHT for the subtitles), so both «می‌دانم» and «می‌دونم» are
words, ranked by how often people actually use them. Words seen only once or twice in the formal corpus and never in
the subtitles (mostly typos and fragments) are left out, so swipe and autocorrect stop choosing them. Where the
Academy's orthography writes a half-space (verb prefix می/نمی, plural ها, comparative تر/ترین, suffixes after a final
silent ه, prefix بی), the joined spelling («میدونم», «کتابها») is replaced by the attested half-space spelling.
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
ZWNJ_MIN_RATIO = 0.05          # a ZWNJ spelling replaces the joined one if it is at least this common relative to it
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
# Where the Academy's orthography (دستور خط فارسی) writes a half-space, the joined spelling is replaced by the
# half-space one, when the corpora attest it (so «میز» never becomes «می‌ز», nor «دختر» «دخ‌تر»).
VERB_PREFIXES = ("نمی", "می")                    # می‌دونم، نمی‌خوام
PLURAL_SUFFIXES = ("هایشان", "هایتان", "هایمان", "هاشون", "هاتون", "هامون", "هاشو", "هامو", "هاتو", "هایی",
                   "هاش", "هام", "هات", "های", "هارو", "هاشم", "ها")        # کتاب‌ها، حرف‌هاتون
COMPARATIVE_SUFFIXES = ("ترین", "تری", "تر")      # سخت‌تر، سخت‌ترین
# joined by the Academy's rules or fused long ago: left as they are
COMPARATIVE_FUSED = ("بهتر", "بیشتر", "کمتر", "مهتر", "کهتر", "پیشتر", "بیش‌تر", "کم‌تر")
AFTER_SILENT_HE = ("هایی", "های", "ها", "ایی", "اید", "ایم", "اند", "اش", "ام", "ات", "ای",
                   "مون", "تون", "شون", "مو", "تو", "شو", "م", "ت", "ش", "ی")   # خونه‌م، خسته‌ام، خانه‌ای
BI_PREFIX = "بی"                                 # بی‌کار، بی‌خیال

# Hamza and madda: «آ», «أ», «ؤ» and a medial «ئ» are the customary spellings («آقا», «متأسفم», «سؤال», «مسئله»), so
# they replace the bare spelling the subtitles often use («اقا», «متاسفم», «سوال», «مسیله») when attested at least
# this share of it. «آ» needs a clear majority, since many short bare words and names are words of their own («الا»,
# «افت», «اتو», «امین»); «ئ» half, for «قایم», «برایت»; «أ»/«ؤ» little, the subtitles mostly drop them.
# The other way round, the Academy writes a plain «ه» before the ezafe («سابقه»), so «هٔ/ۀ» are folded into it, and «یی»
# after a long vowel («جایی», «طباطبایی»): «ائی/وئی» are folded when the «یی» spelling is common too (loanwords keep
# their «ئ»: «اسرائیل», «سوئیس»). A final «ء» makes a different word («جز», «جزء»): both stay.
HAMZA_MIN_RATIO = {"آ": 1.5, "ئ": 0.5, "أ": 0.05, "إ": 0.05, "ٱ": 1.5, "ؤ": 0.05}
YE_FOLD_MIN_RATIO = 0.3
SHORTCUT_MIN_RATIO = 0.2       # a rarer spelling is offered after a real word reached by the same swipe from this share
# Letters that have no key of their own on the Persian layout (they are long-press popups) and the half-space: swipe
# can only follow their base key, so every word containing them is also entered under its "swipe spelling" with a
# shortcut to the real word.
SWIPE_SPELLING = str.maketrans({"آ": "ا", "أ": "ا", "إ": "ا", "ٱ": "ا", "ؤ": "و", "ئ": "ی", "ء": None, "\u0654": None,
                                "ۀ": "ه", "ة": "ه", "ي": "ی", "ك": "ک", ZWNJ: None})
BARE_LETTERS = str.maketrans({"آ": "ا", "أ": "ا", "إ": "ا", "ٱ": "ا", "ؤ": "و", "ئ": "ی"})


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


def zwnj_candidates(word):
    """Half-space spellings of a joined word under the rules above (the corpora decide which one is real)."""
    out = []
    for p in VERB_PREFIXES:
        if word.startswith(p) and len(word) > len(p) + 1 and word[len(p)] != ZWNJ:
            out.append(p + ZWNJ + word[len(p):])
            break
    if word.startswith(BI_PREFIX) and len(word) > 3 and word[2] != ZWNJ:
        out.append(BI_PREFIX + ZWNJ + word[2:])
    for suffixes in (PLURAL_SUFFIXES, COMPARATIVE_SUFFIXES):
        for suffix in suffixes:
            stem = word[:-len(suffix)]
            if word.endswith(suffix) and len(stem) >= 2 and not stem.endswith(ZWNJ):
                if suffixes is COMPARATIVE_SUFFIXES and any(word.startswith(f) for f in COMPARATIVE_FUSED):
                    continue
                out.append(stem + ZWNJ + suffix)
    # a suffix after a word-final silent ه («خونهم» → «خونه‌م»): the ه then sits inside the word in its medial form
    for suffix in AFTER_SILENT_HE:
        stem = word[:-len(suffix)]
        if word.endswith(suffix) and len(stem) >= 3 and stem.endswith("ه") and not stem.endswith(ZWNJ + "ه"):
            out.append(stem + ZWNJ + suffix)
    return out


OFFENSIVE_EXCEPTIONS = ("تخمین", "تخمیر", "ممهور", "ممهو")  # ordinary words sharing a stem


def without_ezafe_hamza(word):
    return word.replace("ۀ", "ه").replace("ه\u0654", "ه")


def ye_plain(word):
    return re.sub(r"([او])ئی", r"\1یی", word)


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

    # Half-spaces: a joined spelling gives all its weight to its attested half-space spelling and leaves the
    # dictionary, so swipe writes the half-space form and autocorrect turns the joined one into it. Two passes, for
    # words with two boundaries («میکردنها»).
    alias = {}  # joined spelling -> half-space spelling, for next-word data
    for _ in range(2):
        for w in sorted(prob, key=prob.get, reverse=True):
            if w not in prob:
                continue
            best = max((z for z in zwnj_candidates(w) if z in prob and z != w), key=prob.get, default=None)
            if best and prob[best] >= ZWNJ_MIN_RATIO * prob[w]:
                prob[best] += prob.pop(w)
                alias[w] = best
    for w, z in list(alias.items()):  # follow chains to the final spelling
        while z in alias:
            z = alias[z]
        alias[w] = z
    merged = len(alias)

    def merge(src, dst):
        prob[dst] = prob.get(dst, 0) + prob.pop(src)
        alias[src] = dst

    folded = 0
    for w in list(prob):
        if w in prob and without_ezafe_hamza(w) != w:
            merge(w, without_ezafe_hamza(w))
            folded += 1
    for w in list(prob):
        y = ye_plain(w)
        if w in prob and y != w and y in prob and prob[y] >= YE_FOLD_MIN_RATIO * prob[w]:
            merge(w, y)
            folded += 1
    hamza = 0
    for w in sorted(prob, key=prob.get, reverse=True):
        if w not in prob:
            continue
        bare = w.translate(BARE_LETTERS)
        if bare == w or bare not in prob:
            continue
        need = max(HAMZA_MIN_RATIO[a] for a, b in zip(w, bare) if a != b)
        if prob[w] >= need * prob[bare]:
            merge(bare, w)
            hamza += 1
    for w, z in list(alias.items()):  # follow chains to the final spelling
        while z in alias:
            z = alias[z]
        alias[w] = z
    print(f"kept {len(prob):,} words; joined spellings replaced by the half-space one: {merged:,}; "
          f"«ائی»/«هٔ» folded: {folded:,}; bare spellings replaced by «آ/أ/ؤ/ئ»: {hamza:,}", file=sys.stderr)
    if len(sys.argv) > 4:  # optional review file: replaced<TAB>kept
        with open(sys.argv[4], "w", encoding="utf-8") as review:
            for w, z in sorted(alias.items()):
                review.write(f"{w}\t{z}\n")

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

    # Swipe spellings: each word with a popup letter or a half-space is also reachable by its base-key spelling. If that
    # spelling is no word of its own it becomes a not_a_word entry with the word's f and a whitelist shortcut (swipe
    # and autocorrect write the real word); if it is a word, the real word is offered next to it as a shortcut.
    targets = defaultdict(list)
    for w in freq:
        key = w.translate(SWIPE_SPELLING)
        if key != w and len(key) >= 1:
            targets[key].append(w)
    entries = {w: (freq[w], False, []) for w in freq}  # word -> (f, not_a_word, [(shortcut, whitelist)])
    skeleton_of = {}
    for key, words in targets.items():
        words.sort(key=prob.get, reverse=True)
        if key in entries:
            extra = [w for w in words if prob[w] >= SHORTCUT_MIN_RATIO * prob[key]][:2]
            entries[key][2].extend((w, False) for w in extra)
        else:
            top = words[0]
            shortcuts = [(top, True)] + [(w, False) for w in words[1:3] if prob[w] >= SHORTCUT_MIN_RATIO * prob[top]]
            entries[key] = (freq[top], True, shortcuts)
            for w in words:
                skeleton_of.setdefault(w, key)
    # next-word data also points at the swipe spelling, so context works for swiped words too
    for a in list(nexts):
        for b, f in list(nexts[a].items()):
            if b in skeleton_of and skeleton_of[b] not in nexts[a]:
                nexts[a][skeleton_of[b]] = f

    with open(out_path, "w", encoding="utf-8") as out:
        out.write(f"dictionary=main:fa_ir,locale=fa_IR,description=Persian (formal and colloquial),"
                  f"date={int(time.time())},version=19\n")
        for w in sorted(entries, key=lambda w: (-entries[w][0], w)):
            f, not_a_word, shortcuts = entries[w]
            flags = (",not_a_word=true" if not_a_word else "") + \
                (",possibly_offensive=true" if offensive(w) or any(offensive(t) for t, _ in shortcuts) else "")
            out.write(f" word={w},f={f}{flags}\n")
            for b, bf in sorted(nexts.get(w, {}).items(), key=lambda kv: -kv[1]):
                out.write(f"  bigram={b},f={bf}\n")
            for t, whitelist in shortcuts:
                out.write(f"  shortcut={t},f={'whitelist' if whitelist else 14}\n")
    print(f"swipe spellings: {sum(1 for e in entries.values() if e[1]):,} new entries, "
          f"{sum(len(e[2]) for e in entries.values()):,} shortcuts", file=sys.stderr)
    print(f"wrote {len(freq):,} words, {sum(len(v) for v in nexts.values()):,} next-word pairs", file=sys.stderr)


if __name__ == "__main__":
    main()
