#!/usr/bin/env python3
"""Builds the Automatic layout's typing model, app/src/main/assets/typing/auto.{hextm,langs,valid,capitals}, from
the shipped English, Spanish, Portuguese, French and Italian ones, plus automatic-chat.tsv (Hex)
and automatic-counts.tsv (modern_vocabulary.py). One file serves every choice among them.

    python3 benchmark/typing/build-multilingual-model.py [--out DIR] [--check]

- auto.hextm: every word any of the five has, its unigram the sum of theirs, P1(w) + P2(w) + ..., so that a word costs
  what it does in its own model until its language's odds are counted. A word pair is as likely as in the languages
  whose books have it, on average, the main ones' (English, Spanish) counting ten times a guest's; which those are is
  in the high bits of the pair's second word.
- auto.langs: a line naming each language and its letters, then a byte per word and language: which share of the word's
  sum is that language's, 0 for one without it. LanguageLean.kt reads it: a word, or pair, of languages not chosen is
  as if it weren't there, and the others count for as much as the text before leans to them. The last
  28³ bytes are language masks for common three-key sequences, including word boundaries.
- auto.valid and auto.capitals: each language's lists in one, every entry tagged a to e for the language it is from
  ("ab121": English's without a count, Spanish's at 121 eighths of a nat). A main language's accentless slip
  ("tambien") is in no list, whichever language has it, nor is a word 100 times rarer than itself with an accent.

en.spellings and never-suggest.tsv are shared with the other layouts. Nothing is downloaded, and the same inputs build
the same bytes: --check compares them with the shipped files."""
import argparse, math, re, struct, sys, unicodedata
from pathlib import Path

ASSETS = Path(__file__).resolve().parents[2] / "app/src/main/assets/typing"
CODE = "auto"
# The files' order: LanguageShares reads it from auto.langs.
MAIN = ("en", "es")
GUESTS = ("pt", "fr", "it")
LANGUAGES = MAIN + GUESTS
# How much each language's word pairs weigh in a pair several write ("la casa").
WEIGHT = {**{l: 10 for l in MAIN}, **{l: 1 for l in GUESTS}}
BACKOFF = 0.92          # TypingModel.languageCost's, in nats.
# A word this many times rarer than itself with an accent ("nao" beside "não") is that word mistyped in some list.
SLIP = 100
# A pair's second word is its index in these bits, and above them a bit for each language that has the pair.
SECOND_BITS = 19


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
    """[unigram] word -> cost byte, [pairs] (first, second) -> (cost byte, its languages' bits). Returns the words in the file's order."""
    scalars = sorted({c for w in unigram for c in w})
    code = {c: i + 1 for i, c in enumerate(scalars)}
    encoded = {w: bytes(code[c] for c in w) for w in unigram}
    words = sorted(unigram, key=encoded.__getitem__)
    index = {w: i for i, w in enumerate(words)}
    kept = sorted((index[a], index[b], cost, owners) for (a, b), (cost, owners) in pairs.items())
    rows = [0] * (len(words) + 1)
    for a, _, _, _ in kept:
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
    out += struct.pack(f"<{len(kept)}I", *(b | owners << SECOND_BITS for _, b, _, owners in kept))
    out += bytes(cost for _, _, cost, _ in kept)
    out += b"".join(encoded[w] for w in words)
    # TypingModel's own limits.
    assert len(words) < 1 << SECOND_BITS and len(kept) <= 2_000_000 and len(scalars) <= 250 and len(out) <= 32_000_000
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
    """One language's model as probabilities, its spellings list's costs (None without a count) and its capitals."""
    def __init__(self, language):
        tag, self.words, cost, rows, seconds, costs = read_model(ASSETS / f"{language}.hextm")
        assert tag == language
        self.cost = dict(zip(self.words, cost))
        self.p = {w: math.exp(-c / 8) for w, c in self.cost.items()}
        self.pairs = {}
        for a, first in enumerate(self.words):
            for k in range(rows[a], rows[a + 1]):
                self.pairs[first, self.words[seconds[k]]] = math.exp(-costs[k] / 8)
        self.valid = {w: None if c is None else int(c) for w, c in table(ASSETS / f"{language}.valid").items()}
        self.capitals = table(ASSETS / f"{language}.capitals")


def supplement(sides):
    """Add only missing unigrams. A language with no pair for the word keeps the ordinary backoff."""
    def rows(name):
        for line in Path(__file__).with_name(name).read_text(encoding="utf-8").splitlines():
            if line and not line.startswith("#"):
                yield line.split("\t")

    blocked = {line.split("\t")[2] for line in (ASSETS / "never-suggest.tsv").read_text(encoding="utf-8").splitlines()
               if line and not line.startswith("#") and line.split("\t")[1] != "allow"}
    letters = {l: set("".join(side.words)) for l, side in sides.items()}
    plain = {l: {fold_accents(w) for w in side.words if fold_accents(w) != w} for l, side in sides.items()}

    def add(lang, word, kind, cost):
        side = sides[lang]
        assert 0 < cost < 256 and word.islower() and set(word) <= letters[lang]
        if word in blocked or word in side.p or word in plain[lang]:
            return
        if kind == "valid":
            side.valid.setdefault(word, cost)
        else:
            assert kind == "word"
            side.p[word] = math.exp(-cost / 8)

    for language, nats, words in rows("automatic-chat.tsv"):
        for lang in LANGUAGES if language == "*" else [language]:
            for word in words.split():
                add(lang, word, "word", round(float(nats) * 8))
    # Sentences teaching another language quote its words ("bonjour" in an English
    # sentence). Preserve the original language tags except for names independently
    # attested in the local capitals list and intentionally shared chat terms above.
    existing = set().union(*(side.words for side in sides.values()))
    for lang, kind, word, cost in rows("automatic-counts.tsv"):
        if word in existing and int(sides[lang].capitals.get(word, 0)) < 95:
            continue
        add(lang, word, kind, int(cost))


def trigrams(sides):
    """Which languages have each three-key sequence in at least ten distinct dictionary words."""
    keys = " abcdefghijklmnopqrstuvwxyzñ"
    index = {c: i for i, c in enumerate(keys)}
    masks = bytearray(len(keys)**3)
    for k, side in enumerate(sides.values()):
        counts = [0] * len(masks)
        for word in side.words:
            letters = fold_accents(word).replace("'", "")
            if any(c not in index for c in letters):
                continue
            codes = [index[c] for c in " " + letters + " "]
            for at in {(a*28+b)*28+c for a, b, c in zip(codes, codes[1:], codes[2:])}:
                counts[at] += 1
                if counts[at] == 10:
                    masks[at] |= 1 << k
    return masks


def context_words():
    """The words ContextWords.kt chooses between: none of them is a slip."""
    source = (ASSETS.parents[1] / "java/com/hex/droid/typing/ContextWords.kt").read_text(encoding="utf-8")
    groups = source[source.index("private val groups"):source.index("private val groupOf")]
    return {w.lower() for w in re.findall(r'"([^"]+)"', groups)}


def build(out):
    sides = {l: Side(l) for l in LANGUAGES}
    supplement(sides)
    chosen = context_words()
    vocabulary = set().union(*(side.p for side in sides.values()))
    accented = {}
    for l in LANGUAGES:
        for w, p in sides[l].p.items():
            if fold_accents(w) != w:
                accented[fold_accents(w)] = max(p, accented.get(fold_accents(w), 0))
    mains = set().union(*(sides[l].p for l in MAIN))
    mistyped = {w for w in set().union(*(side.p for side in sides.values()), *(side.valid for side in sides.values()))
                if w not in mains and w not in chosen
                and max([sides[l].p.get(w, 0) for l in GUESTS]) * SLIP < accented.get(w, 0)}
    vocabulary -= mistyped
    unigram, shares = {}, {}
    for w in vocabulary:
        p = [sides[l].p.get(w, 0.0) for l in LANGUAGES]
        unigram[w] = quantized(min(1.0, sum(p)))
        shares[w] = bytes(max(1, round(255 * x / sum(p))) if x else 0 for x in p)
    pairs = {}
    for pair in {p for side in sides.values() for p in side.pairs}:
        a, b = pair
        if a not in vocabulary or b not in vocabulary:
            continue
        # The languages whose books have the pair, and how likely it is there: what the others say of it is their backoff.
        owners = [k for k, l in enumerate(LANGUAGES) if pair in sides[l].pairs
                  and sides[l].pairs[pair] > math.exp(-BACKOFF) * sides[l].p[b] * 1.0001]
        if not owners:
            continue
        weights = [WEIGHT[LANGUAGES[k]] * shares[a][k] for k in owners]
        cost = quantized(sum(w * sides[LANGUAGES[k]].pairs[pair] for w, k in zip(weights, owners)) / sum(weights))
        if cost < 255:
            pairs[pair] = cost, sum(1 << k for k in owners)
    words = write_model(out / f"{CODE}.hextm", unigram, pairs)
    letters = {l: "".join(sorted({c for w in sides[l].words for c in w})) for l in LANGUAGES}
    header = "\t".join(f"{l} {letters[l]}" for l in LANGUAGES) + "\n"
    masks = trigrams(sides)
    (out / f"{CODE}.langs").write_bytes(header.encode("utf-8") + b"".join(shares[w] for w in words) + masks)

    # An accented word without its accent ("tambien") is a slip, whichever list has it: a main language's, or its own.
    accentless = {l: {fold_accents(w) for w in side.p if fold_accents(w) != w} for l, side in sides.items()}
    slips = set().union(*(accentless[l] for l in MAIN))
    valid = {}
    for k, (l, side) in enumerate(sides.items()):
        # Also a word another language's model has: here it is a rare spelling still, as in this language's own layout.
        for w, cost in side.valid.items():
            if w not in side.p and w not in mistyped and w not in slips and w not in accentless[l]:
                valid[w] = valid.get(w, "") + chr(ord("a") + k) + ("" if cost is None else str(cost))
    write_table(out / f"{CODE}.valid", valid)
    capitals = {}
    for k, side in enumerate(sides.values()):
        for w, share in side.capitals.items():
            capitals[w] = capitals.get(w, "") + chr(ord("a") + k) + share
    write_table(out / f"{CODE}.capitals", capitals)
    check(out, unigram, pairs, shares, masks)
    print(f"{CODE}: {len(words):,} words, {len(pairs):,} pairs; " +
          ", ".join(f"{f.suffix[1:]} {f.stat().st_size:,}" for f in sorted(out.glob(f"{CODE}.*"))) + " bytes")


def check(out, unigram, pairs, shares, masks):
    """Reads the written files back: the words sorted by their codes, and every cost and share as computed."""
    tag, words, cost, rows, seconds, costs = read_model(out / f"{CODE}.hextm")
    langs = (out / f"{CODE}.langs").read_bytes()
    langs = langs[langs.index(b"\n") + 1:]
    assert langs[-28**3:] == masks
    langs = langs[:-28**3]
    assert tag == CODE and len(langs) == len(LANGUAGES) * len(words) and len(words) == len(set(words))
    order = {c: i for i, c in enumerate(sorted({c for w in words for c in w}))}
    keys = [[order[c] for c in w] for w in words]
    assert all(a < b for a, b in zip(keys, keys[1:]))
    assert dict(zip(words, cost)) == unigram
    read = {}
    for a, first in enumerate(words):
        row = [b & (1 << SECOND_BITS) - 1 for b in seconds[rows[a]:rows[a + 1]]]
        assert all(x < y for x, y in zip(row, row[1:]))
        for b, k in zip(row, range(rows[a], rows[a + 1])):
            read[first, words[b]] = costs[k], seconds[k] >> SECOND_BITS
    assert read == pairs
    assert all(langs[i * len(LANGUAGES):(i + 1) * len(LANGUAGES)] == shares[w] for i, w in enumerate(words))
    for name in ("valid", "capitals"):
        data = (out / f"{CODE}.{name}").read_bytes()
        keys = [line.split(b"\t")[0] for line in data.splitlines()]
        assert data.endswith(b"\n") and keys == sorted(set(keys))


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--out", type=Path, default=ASSETS)
    parser.add_argument("--check", action="store_true", help="rebuild in a temporary folder and compare with the shipped files")
    args = parser.parse_args()
    if not args.check:
        args.out.mkdir(parents=True, exist_ok=True)
        build(args.out)
        return 0
    import tempfile
    with tempfile.TemporaryDirectory() as folder:
        build(Path(folder))
        stale = [f.name for f in sorted(Path(folder).iterdir()) if not (ASSETS / f.name).is_file()
                 or (ASSETS / f.name).read_bytes() != f.read_bytes()]
    print("stale: " + ", ".join(stale) if stale else "the shipped files are what this script builds")
    return int(bool(stale))


if __name__ == "__main__":
    sys.exit(main())
