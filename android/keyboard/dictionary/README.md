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

The corpora and intermediate files stay out of git.
