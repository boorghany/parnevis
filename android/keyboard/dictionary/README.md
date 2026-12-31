# Persian dictionary

`app/src/main/assets/dicts/main_fa.dict` is built here from two corpora:

- **Formal Persian:** `main_fa_IR__experimental.combined` from
  [aosp-dictionaries](https://codeberg.org/Helium314/aosp-dictionaries/src/branch/main/wordlists) (news, Wikipedia and
  web text of the Leipzig Corpora, CC BY 4.0). Its upstream `.dict` was shipped up to 1.1.5.
- **Colloquial Persian:** the Persian OpenSubtitles corpus of [OPUS](https://opus.nlpl.eu/) (`v2024/mono/fa.txt.gz`,
  about 2 GB), counted by `count_corpus.py`.

Why: the upstream list has 1.5 million words, 92% of them seen once (typos and fragments) and squeezed into the same
low frequencies, and it lacks spoken forms such as «یه», «داره», «میشه», «می‌دونم». Swipe chose rare words and
autocorrect replaced colloquial words. `build_fa_dict.py` mixes both corpora's probabilities (60% subtitles), drops
words seen only once in the formal corpus and never in the subtitles, gives a joined spelling's weight to its ZWNJ
spelling («میدونم» → «می‌دونم»), and adds next-word data with real values (upstream's ranks were below every word's
frequency, so dicttool clamped them to the follower's own f and they carried no context).

```sh
curl -LO https://codeberg.org/Helium314/aosp-dictionaries/raw/branch/main/wordlists/main_fa_IR__experimental.combined
curl -LO https://codeberg.org/Helium314/aosp-dictionaries/raw/branch/main/dicttool_aosp.jar
curl -L -o os2024_fa.txt.gz https://object.pouta.csc.fi/OPUS-OpenSubtitles/v2024/mono/fa.txt.gz
python3 count_corpus.py os2024_fa.txt.gz os2024          # about an hour, under 1 GB of memory
python3 build_fa_dict.py main_fa_IR__experimental.combined os2024 main_fa.combined
java -jar dicttool_aosp.jar makedict -s main_fa.combined -d main_fa.dict
```

Spelling (1.1.7):
- **Half-space:** where the Academy's orthography writes one (verb prefix می/نمی, plural ها, comparative تر/ترین except
  بهتر/بیشتر/کمتر…, suffixes after a final silent ه, prefix بی), the joined spelling is replaced by the attested
  half-space spelling.
- **Hamza and madda:** «آ», «أ», «ؤ» and a medial «ئ» replace the bare spelling the subtitles use when the corpora
  attest them enough (per-letter thresholds, so «الا», «افت», «قایم», «برایت» stay); «هٔ/ۀ» and, where common, «ائی»
  are folded into «ه» and «ایی». A final «ء» is a different word and both stay.
- **Swipe spellings:** «آ أ إ ء ئ ؤ» are long-press popups and the half-space is no key, so swipe can only follow base
  keys. Each word with them is also entered under its base-key spelling («اقا», «مسیله», «میدونم») as not_a_word with
  a whitelist shortcut to the real word: swipe and autocorrect then write «آقا», «مسئله», «می‌دونم». If the base-key
  spelling is a word of its own («جز»), the other word is a plain shortcut next to it.

The corpora and intermediate files stay out of git.
