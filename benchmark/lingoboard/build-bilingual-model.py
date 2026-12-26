#!/usr/bin/env python3
"""Builds the bilingual "English + Español" typing model (enes.*) this comparison ran against, from the two shipped
single-language ones, en.* and es.*: no corpus, no network, the same bytes for the same inputs. The app had it before
its Automatic layout's model of five languages (../typing/build-multilingual-model.py) took its place.

    python3 benchmark/lingoboard/build-bilingual-model.py --out DIR

- enes.hextm (HXTM v3, build-typing-model.py's format, language tag "enes"): the words of both on the union of
  their alphabets. Whoever types is as likely to write either language, so P(w) = ½ P_en(w) + ½ P_es(w), and
  P(b | a) = the two languages' own P(b | a), each weighted by its share of a's uses. A language without the pair
  counts it at the decoder's own backoff (0.92 nats over P(b)). Pairs no likelier than the merged backoff tell the
  decoder nothing and are dropped.
- enes.langs: one byte per word, in the model's order: English's share of its uses, 0 (Spanish alone) to 255
  (English alone). LanguageLean (LanguageLean.kt) weighs words with it by the language of the words before.
- enes.valid: both lists less the merged model's words. A Spanish spelling keeps its count's cost at half the weight,
  which the lean raises after English; English's (SCOWL) has no counts. es.valid is every spelling the books attest,
  so it does hold English typos, but leaving its rare tail out measured no fewer errors in English and more correctly
  typed Spanish words changed. A spelling that is an accented word without its accent
  ("tambien") is left out of both.
- enes.capitals: the capitalised share over both languages' uses, so an English name that is an ordinary Spanish
  word ("paso", "julio", "marco") stays lowercase.
- enes.spellings: English's, less the ordinary Spanish words."""
import argparse, math, struct, sys, unicodedata
from pathlib import Path

ASSETS = Path(__file__).resolve().parents[2] / "app/src/main/assets/typing"
CODE = "enes"
BACKOFF = 0.92          # TypingModel.languageCost's, in nats.
NAME = 95               # The percent from which the keyboard gives a word its capital (TypingWord.modelCased).
UNLISTED_CAPITAL = 20   # A model word its capitals list lacks is written with one less than half the time.


def fold(word):
    return "".join(c for c in unicodedata.normalize("NFD", word) if not unicodedata.combining(c))


def fold_accents(word):
    """Without the accents a typist leaves out; ñ is a letter of its own with its own key."""
    return "".join(c if c == "ñ" else fold(c) for c in word)


def quantized(p):
    return max(0, min(255, round(-8 * math.log(p))))


def read_model(path):
    """(language, words, unigram cost bytes, first pair of each word, second words, pair cost bytes)."""
    data = Path(path).read_bytes()
    assert data[:4] == b"HXTM"
    version, n, pairs, blob, alphabet = struct.unpack_from("<5I", data, 4)
    assert version == 3
    language = data[24:28].rstrip(b"\0").decode("ascii")
    letters = {}
    for i in range(alphabet):
        scalar, code, _, _ = struct.unpack_from("<IBBH", data, 28 + 8 * i)
        letters[code] = chr(scalar)
    at = 28 + 8 * alphabet
    offsets = struct.unpack_from(f"<{n + 1}I", data, at)
    at += 4 * (n + 1)
    unigram = data[at:at + n]
    at = (at + n + 3) & -4
    rows = struct.unpack_from(f"<{n + 1}I", data, at)
    at += 4 * (n + 1)
    seconds = struct.unpack_from(f"<{pairs}I", data, at)
    at += 4 * pairs
    costs = data[at:at + pairs]
    at += pairs
    assert at + blob == len(data) and offsets[n] == blob and rows[n] == pairs
    words = ["".join(letters[b] for b in data[at + offsets[i]:at + offsets[i + 1]]) for i in range(n)]
    return language, words, unigram, rows, seconds, costs


def write_model(path, unigram, pairs):
    """[unigram] word -> cost byte, [pairs] (first, second) -> cost byte. Returns the words in the file's order."""
    scalars = sorted({c for w in unigram for c in w})
    code = {c: i + 1 for i, c in enumerate(scalars)}
    encoded = {w: bytes(code[c] for c in w) for w in unigram}
    words = sorted(unigram, key=encoded.__getitem__)
    index = {w: i for i, w in enumerate(words)}
    kept = sorted((index[a], index[b], cost) for (a, b), cost in pairs.items())
    rows = [0] * (len(words) + 1)
    for a, _, _ in kept:
        rows[a + 1] += 1
    for i in range(len(words)):
        rows[i + 1] += rows[i]
    offsets = [0]
    for w in words:
        offsets.append(offsets[-1] + len(encoded[w]))
    out = bytearray(b"HXTM" + struct.pack("<5I", 3, len(words), len(kept), offsets[-1], len(scalars)))
    out += CODE.encode("ascii").ljust(4, b"\0")
    for c in scalars:
        out += struct.pack("<IBBH", ord(c), code[c], code.get(fold(c), code[c]), 0)
    out += struct.pack(f"<{len(offsets)}I", *offsets)
    out += bytes(unigram[w] for w in words)
    out += b"\0" * (-len(out) % 4)
    out += struct.pack(f"<{len(rows)}I", *rows)
    out += struct.pack(f"<{len(kept)}I", *(b for _, b, _ in kept))
    out += bytes(cost for _, _, cost in kept)
    out += b"".join(encoded[w] for w in words)
    # TypingModel's own limits.
    assert len(words) <= 250_000 and len(kept) <= 2_000_000 and len(scalars) <= 250 and len(out) <= 32_000_000
    Path(path).write_bytes(out)
    return words


def table(path):
    """A `word[<TAB>value]` list as a dict, None where there is no value."""
    rows = (line.split("\t") for line in Path(path).read_text(encoding="utf-8").splitlines())
    return {row[0]: row[1] if len(row) > 1 else None for row in rows}


def write_table(path, rows):
    data = "".join(w + ("" if rows[w] is None else f"\t{rows[w]}") + "\n" for w in sorted(rows, key=lambda w: w.encode("utf-8")))
    Path(path).write_bytes(data.encode("utf-8"))


class Side:
    """One language's model as probabilities."""
    def __init__(self, language):
        tag, self.words, cost, rows, seconds, costs = read_model(ASSETS / f"{language}.hextm")
        assert tag == language
        self.p = {w: math.exp(-c / 8) for w, c in zip(self.words, cost)}
        self.pairs = {}
        for a, first in enumerate(self.words):
            for k in range(rows[a], rows[a + 1]):
                self.pairs[first, self.words[seconds[k]]] = math.exp(-costs[k] / 8)

    def after(self, a, b):
        """P(b | a) as the decoder scores it: the pair, or the backoff when that is likelier."""
        return max(self.pairs.get((a, b), 0.0), math.exp(-BACKOFF) * self.p.get(b, 0.0))


def build(out):
    en, es = Side("en"), Side("es")
    p = {w: .5 * en.p.get(w, 0.0) + .5 * es.p.get(w, 0.0) for w in {**en.p, **es.p}}
    english = {w: .5 * en.p.get(w, 0.0) / p[w] for w in p}
    unigram = {w: quantized(p[w]) for w in p}
    pairs = {}
    for a, b in {**en.pairs, **es.pairs}:
        cost = quantized(english[a] * en.after(a, b) + (1 - english[a]) * es.after(a, b))
        if cost < unigram[b] + 8 * BACKOFF:
            pairs[a, b] = cost
    words = write_model(out / f"{CODE}.hextm", unigram, pairs)
    (out / f"{CODE}.langs").write_bytes(bytes(round(255 * english[w]) for w in words))

    en_valid, es_valid = table(ASSETS / "en.valid"), table(ASSETS / "es.valid")
    accentless = {fold_accents(w) for w in es.p if fold_accents(w) != w}
    valid = {w: str(min(255, int(cost) + round(8 * math.log(2)))) for w, cost in es_valid.items()}
    valid.update(en_valid)
    valid = {w: cost for w, cost in valid.items() if w not in p and w not in accentless}
    write_table(out / f"{CODE}.valid", valid)

    en_caps, es_caps = table(ASSETS / "en.capitals"), table(ASSETS / "es.capitals")

    def share(word):
        """The percent of the word's uses in both languages that have a capital."""
        if word not in p:
            # A name outside both models: one list's word for it, unless the other knows it as an ordinary word.
            ordinary = (word in es_valid and word not in es_caps) or (word in en_valid and word not in en_caps)
            return 0 if ordinary else max(int(caps.get(word, 0)) for caps in (en_caps, es_caps))
        total = 0.0
        for side, caps in ((en, en_caps), (es, es_caps)):
            total += .5 * side.p.get(word, 0.0) * int(caps.get(word, UNLISTED_CAPITAL))
        return round(total / p[word])
    capitals = {w: share(w) for w in {**en_caps, **es_caps}}
    write_table(out / f"{CODE}.capitals", {w: str(v) for w, v in capitals.items() if v >= 50})

    # A spelling of its own always goes in: only for a word that is English's, or a name to Spanish too.
    spellings = table(ASSETS / "en.spellings")
    write_table(out / f"{CODE}.spellings",
                {w: s for w, s in spellings.items() if w not in es.p or english[w] > .5 or int(es_caps.get(w, 0)) >= NAME})
    check(out, en, es, unigram, pairs, english)
    print(f"{CODE}: {len(words):,} words, {len(pairs):,} pairs, {(out / f'{CODE}.hextm').stat().st_size:,} bytes; "
          f"{len(valid):,} valid")


def check(out, en, es, unigram, pairs, english):
    """Reads the written files back: the words sorted by their codes, and every cost what the two models say."""
    tag, words, cost, rows, seconds, costs = read_model(out / f"{CODE}.hextm")
    langs = (out / f"{CODE}.langs").read_bytes()
    assert tag == CODE and len(langs) == len(words) == len(set(words))
    scalars = sorted({c for w in words for c in w})
    order = {c: i for i, c in enumerate(scalars)}
    keys = [[order[c] for c in w] for w in words]
    assert all(a < b for a, b in zip(keys, keys[1:]))
    assert set(words) == set(en.words) | set(es.words)
    assert {w: c for w, c in zip(words, cost)} == unigram
    read = {}
    for a, first in enumerate(words):
        row = seconds[rows[a]:rows[a + 1]]
        assert all(x < y for x, y in zip(row, row[1:]))
        for k in range(rows[a], rows[a + 1]):
            read[first, words[seconds[k]]] = costs[k]
    assert read == pairs
    for w, share in zip(words, langs):
        assert abs(share / 255 - english[w]) <= .5 / 255 + 1e-9
    for name in ("valid", "capitals", "spellings"):
        data = (out / f"{CODE}.{name}").read_bytes()
        keys = [line.split(b"\t")[0] for line in data.splitlines()]
        assert data.endswith(b"\n") and keys == sorted(set(keys))


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)
    build(args.out)
    return 0


if __name__ == "__main__":
    sys.exit(main())
