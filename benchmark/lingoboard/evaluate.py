#!/usr/bin/env python3
"""Lingoboard against Hex's English + Español word model on noisy taps, clean typing, accents and completions.

    python evaluate.py OUT_DIR ENES_DIR {tune,noisy,sweep,clean,strip,probes} [--limit 500] [--weight W --scale S]

OUT_DIR is export_onnx.py's; ENES_DIR has the bilingual model (build-bilingual-model.py --out ENES_DIR).
Three systems share one search and one set of margins:
  hex       the bilingual n-gram model with its language lean (hex_decoder.py)
  rescored  hex decides whether to fix a word; which reading goes in is chosen again with the language cost
            w * Lingoboard + (1 - w) * n-gram ("gated"). `tune` and `sweep` also show it without the gate
  alone     Lingoboard's own trie and network, no Hex data: upstream's design, with its protected words kept
Constants are chosen on `tune`'s set, half of sentences.tsv; everything else is reported on the rest and on the repo's
held-out sentences, moved onto the Spanish keys and spliced as quality-gate.py does."""
import argparse, collections, gzip, itertools, random, sys
from pathlib import Path

from hex_decoder import INF, Decoder, HexModel, Tap, centres, english_fixes, fold
from lingo_ranker import LingoTrie, Ranker

HERE = Path(__file__).resolve().parent
TYPING = HERE.parent / "typing"
ASSETS = HERE.parents[1] / "app/src/main/assets/typing"
sys.path.insert(0, str(TYPING))
import multilingual_set  # noqa: E402

KEYS = centres("es")
# Mean aim off each key's centre on the held-out Spanish taps, in points; every key's spread is about 9 x 10.5.
OFFSETS = {"a": (-2, -2), "b": (-2, -3), "c": (-9, -4), "d": (-3, -12), "e": (-1, -5), "f": (-5, -9), "g": (-7, -9),
           "h": (-7, 11), "i": (-1, 14), "j": (-4, 5), "k": (-2, 11), "l": (-3, 7), "m": (3, -1), "n": (-1, -2),
           "o": (-2, 20), "p": (-6, 13), "q": (-2, 4), "r": (-5, -2), "s": (-3, -7), "t": (-2, -3), "u": (-3, 9),
           "v": (1, -5), "w": (1, 0), "x": (-2, -5), "y": (-3, 6), "z": (-2, -2), "ñ": (-3, -2)}
FIXES = english_fixes()


def base(c):
    return c if c == "ñ" else fold(c)


def plain(text):
    return "".join(c for c in text.lower() if c.isalpha() or c in "' ")


def held_out(limit):
    def rows(language):
        with gzip.open(TYPING / f"held-out/{language}.tsv.gz", "rt", encoding="utf-8") as file:
            return [line.rstrip("\n").split("\t") for line in file]
    english, spanish = [multilingual_set.on_spanish_keys(r) for r in rows("en")], rows("es")
    sets = {"English": english, "Spanish": spanish, "Spliced": multilingual_set.code_switched(english, spanish)}
    return {name: [split(r[2], r[3], [tuple(map(float, t.split(","))) for t in r[4].split()]) for r in rs[:limit]]
            for name, rs in sets.items()}


def split(reference, typed, taps):
    """(reference, [(typed word, its taps)])."""
    out, at = [], 0
    for word in typed.split(" "):
        if word:
            out.append((word, taps[at:at + len(word)]))
        at += len(word) + 1
    return reference, out


def tapped(text, rng):
    """`text` typed with the held-out sets' noise (accents and apostrophes left out), or on the centres without rng."""
    typed, taps = [], []
    for c in "".join(x for x in text if x != "'"):
        if c == " ":
            if rng is None or rng.random() >= .02:
                typed.append(c); taps.append((201.0, 234.5))
            continue
        x, y = KEYS[base(c.lower())]
        if rng is not None:
            dx, dy = OFFSETS.get(base(c.lower()), (0, 0))
            x, y = rng.gauss(x + dx, 9), min(206, max(44.5, rng.gauss(y + dy, 10.5)))
            hit = multilingual_set.key_at(x, y)
        else:
            hit = base(c.lower())
        typed.append(hit.upper() if c.isupper() else hit); taps.append((x, y))
    return split(text, "".join(typed), taps)


def chat(half, seeds):
    lines = [line.split("\t") for line in (HERE / "sentences.tsv").read_text("utf-8").splitlines()]
    out = collections.defaultdict(list)
    for i, (kind, text) in enumerate(lines):
        if i % 2 == half:
            text = "".join(c for c in text if c not in "¿?")
            for seed in seeds:
                out[{"en": "Chat English", "es": "Chat Spanish", "mix": "Chat mixed"}[kind]].append(
                    tapped(text, random.Random(f"{i}/{seed}")))
    return dict(out)


def align(reference, output):
    """(errors, for each reference word the output word it aligns with or None)."""
    n, m = len(reference), len(output)
    d = [[0] * (m + 1) for _ in range(n + 1)]
    for i, j in itertools.product(range(n + 1), range(m + 1)):
        d[i][j] = i + j if not i or not j else min(d[i - 1][j] + 1, d[i][j - 1] + 1,
                                                 d[i - 1][j - 1] + (reference[i - 1] != output[j - 1]))
    pairs, i, j = [None] * n, n, m
    while i and j:
        if d[i][j] == d[i - 1][j - 1] + (reference[i - 1] != output[j - 1]):
            i, j = i - 1, j - 1
            pairs[i] = output[j]
        elif d[i][j] == d[i - 1][j] + 1:
            i -= 1
        else:
            j -= 1
    return d[n][m], pairs


class System:
    """`weight` is Lingoboard's share of the language cost; `scale` brings its nats onto the n-gram's margins."""

    def __init__(self, name, model, ranker=None, weight=0.0, scale=1.0, margins=(2.0, 7.0), gated=False):
        self.name, self.model, self.decoder = name, model, Decoder(model)
        self.ranker, self.weight, self.scale, self.margins = ranker, weight, scale, margins
        self.gated = gated
        self.keep = getattr(model, "protected", set())

    def analyse(self, word, points, before):
        """Every reading of one word with both language costs, or None when space leaves the word alone."""
        typed, model = word.lower(), self.model
        if not 2 <= len(typed) <= 32 or typed in model.blocked or typed in self.keep or any(c not in model.base for c in typed):
            return None
        previous = model.index.get(before[-1].lower(), -1) if before else -1
        lean = model.lean(before)
        taps = [Tap(model, KEYS, x, y) for x, y in points]
        literal, known, listed, others = self.decoder.readings(typed, taps, previous, lean)
        if literal.spatial == INF:
            return None
        if not known and len(typed) >= 5:
            for extra in (self.decoder.slipped(typed, taps, previous, lean), self.decoder.segmented(typed, taps, previous, lean)):
                if extra:
                    others.append(extra)
        best = {}
        for r in sorted(others, key=self.decoder.total):
            best.setdefault(r.text, r)
        others = list(best.values())[:8]
        if not others:
            return None
        margins = [self.decoder.margin(typed, r.text, known, listed, lean) for r in others]
        lingo = [0.0] * (len(others) + 1)
        if self.ranker and self.weight:
            shape = str.capitalize if word[0].isupper() else str
            lingo = self.ranker.costs(" ".join(before), [word] + [shape(r.text) for r in others])
        return literal, others, margins, lingo

    def choose(self, analysis, weight=None, scale=None, margins=None, gated=None):
        gated = self.gated if gated is None else gated
        weight = self.weight if weight is None else weight
        scale = scale or self.scale
        small, large = margins or self.margins
        literal, others, asked, lingo = analysis
        if gated and weight and self.choose(analysis, 0, 1, margins, False) is None:
            return None

        def total(r, l):
            return r.spatial + self.model.weight * ((1 - weight) * r.language + weight * scale * l)
        costs = [total(r, l) for r, l in zip(others, lingo[1:])]
        at = min(range(len(costs)), key=costs.__getitem__)
        if gated and weight:
            return others[at].text
        return others[at].text if total(literal, lingo[0]) - costs[at] >= (small if asked[at] == 2.0 else large) else None

    def fix(self, word, points, before):
        fixed = FIXES.get(word.lower())
        if fixed and not (word.lower() == "adn" and self.model.lean(before) <= 4):
            return fixed
        analysis = self.analyse(word, points, before)
        text = analysis and self.choose(analysis)
        return text and (text[0].upper() + text[1:] if word[0].isupper() else text)

    def type(self, sentence):
        out = []
        for word, points in sentence[1]:
            out += (self.fix(word, points, out) or word).split()
        return out


def rate(errors, words):
    return f"{100 * errors / words:.2f}%"


def errors(system, sentences, words):
    """Word errors of each sentence, and how many English words came out Spanish and Spanish ones English. A word is one
    language's when nine in ten of its uses in the bilingual model are."""
    def language(word):
        i = words.index.get(word)
        return None if i is None else "en" if words.shares[i] >= 230 else "es" if words.shares[i] <= 25 else None
    wrong, flips = [], collections.Counter()
    for sentence in sentences:
        reference = plain(sentence[0]).split()
        count, pairs = align(reference, plain(" ".join(system.type(sentence))).split())
        wrong.append(count)
        for want, got in zip(reference, pairs):
            if got and {language(want), language(got)} == {"en", "es"}:
                flips[language(want)] += 1
    return wrong, flips


def interval(a, b, texts, rounds=2000):
    """95% paired bootstrap interval of how many more errors `b` makes than `a`, over sentences: a sentence typed several
    times with different noise is drawn as one."""
    rng, grouped = random.Random(1), collections.Counter()
    for x, y, text in zip(a, b, texts):
        grouped[text] += y - x
    difference = list(grouped.values())
    sums = sorted(sum(rng.choices(difference, k=len(difference))) for _ in range(rounds))
    return sums[int(.025 * rounds)], sums[int(.975 * rounds) - 1]


def forced(system, sentences):
    """Each typed word that lines up with one reference word, analysed after the true words before it."""
    out = []
    for reference, typed in sentences:
        words = reference.split()
        if len(words) != len(typed):
            continue
        for i, (word, points) in enumerate(typed):
            want = plain(words[i])
            if word.lower() in FIXES:
                continue
            out.append((want, word.lower(), system.analyse(word, points, words[:i])))
    return out


def sweep(system, sets, weights, scales, margins, gates=(False,)):
    data = {name: forced(system, s) for name, s in sets.items()}
    print("| gated | weight | scale | margins | " + " | ".join(f"{n} ({len(d)})" for n, d in data.items()) + " | all |")
    print("|---|---:|---:|---|" + "---:|" * (len(data) + 1))
    rows = []
    for g, w, s, m in itertools.product(gates, weights, scales, margins):
        if not w and (s != scales[0] or g):
            continue
        wrong = [sum((a and system.choose(a, w, s, m, g) or typed) != want for want, typed, a in d) for d in data.values()]
        rows.append((sum(x / len(d) for x, d in zip(wrong, data.values())) / len(data), g, w, s, m, wrong))
    for mean, g, w, s, m, wrong in sorted(rows, key=lambda r: r[0]) if len(sets) < 4 else rows:
        print(f"| {'yes' if g else 'no'} | {w} | {s} | {m[0]:g} / {m[1]:g} | " + " | ".join(rate(x, len(d)) for x, d in zip(wrong, data.values())) + f" | {100 * mean:.2f}% |")


def clean(systems, sets):
    """Correct text on the key centres. Accents left out are the typist's; anything else changed is the keyboard's."""
    print("| Set | System | Words | Correct words changed | Accents restored | Accents wrongly added | Examples |")
    print("|---|---|---:|---:|---:|---:|---|")
    for name, sentences in sets.items():
        typed = [tapped(plain(text), None) for text, _ in sentences]
        for system in systems:
            words = changed = accents = restored = added = 0
            seen = collections.Counter()
            for text, taps in typed:
                reference = text.split()
                _, pairs = align(reference, plain(" ".join(system.type((text, taps)))).split())
                for want, got in zip(reference, pairs):
                    bare = "".join(map(base, want))
                    if "'" in want:
                        continue
                    if bare != want:
                        accents += 1
                        restored += got == want
                        if got != want and got != bare:
                            seen[f"{want}→{got}"] += 1
                        continue
                    words += 1
                    if got != want:
                        changed += 1
                        added += got is not None and "".join(map(base, got)) == want
                        seen[f"{want}→{got}"] += 1
            print(f"| {name} | {system.name} | {words} | {changed} ({rate(changed, words)}) | "
                  f"{f'{restored}/{accents} ({rate(restored, accents)})' if accents else '–'} | {added} | "
                  + ", ".join(k for k, _ in seen.most_common(8)) + " |")


def strip(system, sets, weights):
    """The right word among three suggestions: before it is typed, and after its first one, two and three letters."""
    model, ranker = system.model, system.ranker
    print("| Set | Letters typed | Words | n-gram | in its 12 | " + " | ".join(f"w={w}" for w in weights) + " |")
    print("|---|---:|---:|---:|---:|" + "---:|" * len(weights))
    for name, sentences in sets.items():
        for letters in range(4):
            total, inside, hits = 0, 0, collections.Counter()
            for text, _ in sentences:
                words = text.split()
                for i, word in enumerate(words):
                    want = plain(word)
                    if not want or len(want) <= letters or not letters and not i:
                        continue
                    total += 1
                    before = words[:i]
                    previous = model.index.get(plain(before[-1]), -1) if before else -1
                    lean = model.lean(before)
                    prefix = want[:letters]
                    pool = model.completions(prefix, previous, lean, 12) if letters else model.next_words(previous, lean, 12)
                    ngram = [model.cost(previous, model.index[w], lean) for w in pool]
                    hits["n-gram"] += want in pool[:3]
                    inside += want in pool
                    for w in ranker.likely_starts(" ".join(before), 40):
                        w = w.lower()
                        if w.startswith(prefix) and w != prefix and w not in pool and w in model.index and w not in model.blocked and len(pool) < 20:
                            pool.append(w)
                            ngram.append(model.cost(previous, model.index[w], lean))
                    if not pool:
                        continue
                    lingo = ranker.costs(" ".join(before), pool)
                    for weight in weights:
                        order = sorted(range(len(pool)), key=lambda k: (1 - weight) * ngram[k] + weight * lingo[k])[:3]
                        hits[weight] += want in [pool[k] for k in order]
            print(f"| {name} | {letters} | {total} | {rate(hits['n-gram'], total)} | {rate(inside, total)} | "
                  + " | ".join(rate(hits[w], total) for w in weights) + " |")


PROBES = """yo tambien quiero|si vienes me avisas|dijo que si|creo que si|no se si voy|se lo dije a el|el carro|como estas|no se como hacerlo
eres como mi hermano|esta casa es grande|mi mama esta en casa|donde esta|tengo un ano aqui|tiene cinco anos|mas o menos|quiero mas agua
the cat|give me the te|quiero un te|quiero the red one|i want to go to the store|no no no|we can come over|me gusta el pan|sin ti|sin of pride
once upon a time|son las once|he is my son|pie de limon|apple pie|red social|a red car|ten cuidado|ten minutes|come con nosotros|come with us
voy al mall later|nos vemos manana in the office|let me know si puedes|estoy en el parking|un link por favor|solo quiero dormir|the solo artist
vamos a la playa|que haces|que rico|mi papa llego tarde|la papa esta caliente|el papa francisco|hable con ella|hablo con ella ayer
teh cat|recieve the package|definately|xq no vienes|jajaja|lol ok|tqm|pls call me|gonna go|wanna eat""".replace("\n", "|").split("|")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("out", type=Path)
    parser.add_argument("enes", type=Path)
    parser.add_argument("what", choices=["tune", "noisy", "sweep", "clean", "strip", "probes"])
    parser.add_argument("--build", default="int8")
    parser.add_argument("--limit", type=int, default=500)
    parser.add_argument("--weight", type=float, default=.7)
    parser.add_argument("--scale", type=float, default=.8)
    parser.add_argument("--alone-scale", type=float, default=1.0)
    parser.add_argument("--alone-margins", type=float, nargs=2, default=(2.0, 5.0))
    parser.add_argument("--alone-weight", type=float, default=.8)
    parser.add_argument("--unprotected", action="store_true", help="let `alone` correct upstream's protected words")
    args = parser.parse_args()
    ranker = Ranker(args.out / f"lingoboard-{args.build}.onnx", args.out / "tokenizer_mobile.json")
    words = HexModel(args.enes, "enes", ASSETS)
    trie = LingoTrie(args.out / "lingoboard_vocab.lbtrie")
    plainly = System("hex", words)
    rescored = System("rescored", words, ranker, args.weight, args.scale, gated=True)
    alone = System("alone", trie, ranker, args.alone_weight, args.alone_scale, tuple(args.alone_margins))
    if args.unprotected:
        alone.keep = set()
    if args.what in ("tune", "sweep"):
        sets = chat(0, range(6)) if args.what == "tune" else {**held_out(args.limit), **chat(1, range(6))}
        print("Rescored: Hex's readings\n")
        sweep(rescored, sets, (0, .3, .5, .7, 1), (.8, 1, 1.2) if args.what == "tune" else (1,), ((2, 7),), (False, True))
        print("\nAlone: Lingoboard's trie and network\n")
        sweep(alone, sets, (.5, .8, 1), (.6, .8, 1) if args.what == "tune" else (args.alone_scale,), ((2, 5), (2, 7), (4, 9)) if args.what == "tune" else (tuple(args.alone_margins),))
        return
    systems = [plainly, rescored, alone]
    sets = {**held_out(args.limit), **chat(1, range(6))}
    if args.what == "noisy":
        print("| Set | Sentences | Words | As hit | " + " | ".join(s.name for s in systems) + " | rescored - hex, 95% interval | en→es / es→en: " + ", ".join(s.name for s in systems) + " |")
        print("|---|---:|---:|" + "---:|" * (len(systems) + 2) + "---|")
        for name, sentences in sets.items():
            raw = sum(align(plain(r).split(), plain(" ".join(w for w, _ in t)).split())[0] for r, t in sentences)
            results, flips = zip(*(errors(s, sentences, words) for s in systems))
            total = sum(len(plain(r).split()) for r, _ in sentences)
            low, high = interval(results[0], results[1], [r for r, _ in sentences])
            print(f"| {name} | {len(sentences)} | {total} | {rate(raw, total)} | " + " | ".join(f"{sum(e)} ({rate(sum(e), total)})" for e in results) + f" | {low:+d} to {high:+d} | " + ", ".join(f"{f['en']}/{f['es']}" for f in flips) + " |", flush=True)
    elif args.what in ("clean", "strip"):
        sets = {**held_out(args.limit), **chat(1, range(1))}
        clean(systems, sets) if args.what == "clean" else strip(rescored, sets, (.3, .5, .7, 1))
    else:
        print("| Typed | hex | rescored | alone |\n|---|---|---|---|")
        for text in PROBES:
            print(f"| {text} | " + " | ".join(" ".join(s.type(tapped(text, None))) for s in systems) + " |")


if __name__ == "__main__":
    main()
