#!/usr/bin/env python3
"""Build the small Spanish morphology index shared by es and auto. See README.md for inputs."""
import argparse
from collections import Counter, defaultdict
import gzip
import hashlib
from multiprocessing import Pool
from pathlib import Path
import re
import runpy

MODEL = runpy.run_path(str(Path(__file__).with_name("build-multilingual-model.py")))
ASSETS = MODEL["ASSETS"]
OUTPUT = ASSETS / "es.derived"
# LibreOffice/dictionaries 762abe74008b94b2ff06db6f4024b59a8254c467, MPL 1.1.
DICTIONARY = "6975dddec3d5d2c676069537bc67b4b5f786c65c5d4cf6703a82acf779ac9ec1"
AFFIXES = "e73a9bf8e1383f4986a5dc9e2fbed49371c0c61f511c626d15586bd433c1cad9"
# Google Books Ngram v3 (2020-02-17), spa 1-grams, CC BY 3.0.
BOOKS = [
    "c28dfa7f433317baf75429a57b1dab1d6ec016ad325feef0f30ab4f79d63f386",
    "b6396078773aa299ea010d6cfdef437a97055532df7d65c0a90914141e7ef0f6",
    "720b00fde16df0854dd8ccf1a37dcc021d37a568a9c71f063cd995124d001e3e",
]


def checked(path, digest):
    sha = hashlib.sha256()
    with path.open("rb") as f:
        for block in iter(lambda: f.read(1 << 20), b""):
            sha.update(block)
    if sha.hexdigest() != digest:
        raise ValueError(f"Wrong checksum: {path}")
    return path


def vocabulary(language):
    _, words, costs, *_ = MODEL["read_model"](ASSETS / f"{language}.hextm")
    return dict(zip(words, costs))


def count_shard(job):
    folder, index = job
    path = checked(folder / str(index) / f"1-{index:05d}-of-00003.gz", BOOKS[index])
    keys = {w.encode() for w in vocabulary("es")}
    counts = Counter()
    with gzip.open(path) as f:
        for line in f:
            token, _, fields = line.partition(b"\t")
            word, _, tag = token.partition(b"_")
            if tag not in (b"", b"ADJ", b"NOUN", b"VERB"):
                continue
            if word not in keys and (tag or not word.endswith(b"mente")):
                continue
            total = sum(int(field.split(b",")[1]) for field in fields.split(b"\t") if b"1980" <= field[:4] <= b"2019")
            if total:
                counts[token.decode()] += total
    return counts


def book_counts(folder):
    counts = Counter()
    with Pool(3) as pool:
        for shard in pool.map(count_shard, [(folder, index) for index in range(3)]):
            counts.update(shard)
    return counts


def dictionary(folder):
    entries, rules = defaultdict(set), defaultdict(list)
    for line in checked(folder / "dic/es_ES.dic", DICTIONARY).read_text(encoding="utf-8").splitlines()[1:]:
        word, _, flags = line.partition("/")
        if re.fullmatch("[a-zñáéíóúü]+", word):
            entries[word].update(flags)
    # Only the present indicative/subjunctive, gerund and feminine rules of this pinned
    # dictionary. X shares a flag across many tenses, including the imperfect subjunctive.
    for i, line in enumerate(checked(folder / "aff/es_ES.aff", AFFIXES).read_text(encoding="utf-8").splitlines(), 1):
        fields = line.split()
        if len(fields) != 5 or fields[0] != "SFX":
            continue
        _, flag, strip, add, condition = fields
        if flag == "X" and not (1397 <= i <= 1534 or 1850 <= i <= 2014 or 2481 <= i <= 2533):
            continue
        if flag == "R" and not (376 <= i <= 381 or add.endswith("ndo")):
            continue
        if flag in "REIXG":
            rules[flag].append((re.compile(condition + "$"), strip.replace("0", ""), add.replace("0", "")))
    return entries, rules


def inflect(word, flags, rules):
    return {word.removesuffix(strip) + add for flag in flags for condition, strip, add in rules[flag]
            if word.endswith(strip) and condition.search(word)}


# Positive tú, usted, nosotros and gerund for verbs listed as individual forms in RLA-ES.
SPECIAL = {
    "andar": ("anda", "ande", "andemos", "andando"),
    "dar": ("da", "dé", "demos", "dando"),
    "estar": ("está", "esté", "estemos", "estando"),
    "ir": ("ve", "vaya", "vayamos", "yendo"),
    "jugar": ("juega", "juegue", "juguemos", "jugando"),
    "oler": ("huele", "huela", "olamos", "oliendo"),
    "ver": ("ve", "vea", "veamos", "viendo"),
}
SHORT = {"decir": "di", "salir": "sal", "hacer": "haz", "poner": "pon", "tener": "ten", "venir": "ven"}
ACUTE = str.maketrans("aeiou", "áéíóú")
PLAIN = str.maketrans("áéíóú", "aeiou")
VOWELS = "aeiouáéíóúü"


def nuclei(word):
    """Indices of vowels that can take stress. Skip silent u, join orthographic diphthongs."""
    last = -2
    for i, letter in enumerate(word):
        if letter not in VOWELS or (letter == "u" and i and word[i-1] in "gq" and word[i+1:i+2] in ("e", "i", "é", "í")):
            continue
        if last == i-1 and letter != word[last] and (letter in "iuü" or word[last] in "iuü"):
            if word[last] in "iuü":
                last = i
            continue
        if last >= 0:
            yield last
        last = i
    if last >= 0:
        yield last


def stress(word):
    """Marked stem for two pronouns and whether it needs the mark even with just one."""
    vowels = list(nuclei(word))
    default = -2 if len(vowels) > 1 and word[-1] in "aeiouns" else -1
    i = next((i for i, c in enumerate(word) if c in "áéíóú"), vowels[default])
    marked = word[:i] + word[i].translate(ACUTE) + word[i+1:]
    return marked, i != vowels[-1] or word.endswith(("ír", "íd"))


def conjugate(lemma, flags, rules, counts):
    """Pick present forms from RLA-ES. Where a stem alternates, prefer the verb reading in the books."""
    if lemma in SPECIAL:
        informal, formal, plural, gerund = SPECIAL[lemma]
    else:
        forms = inflect(lemma, flags & set("REIX"), rules)
        def best(ending):
            choices = [word for word in forms if word.endswith(ending)]
            return max(choices, key=lambda w: (counts[w + "_VERB"], w), default=None)
        ar = lemma.endswith("ar")
        informal = best("a" if ar else "e")
        for verb, short in SHORT.items():
            if lemma == verb or (verb in ("poner", "tener", "venir", "hacer") and lemma.endswith(verb)):
                informal = lemma.removesuffix(verb) + short
                if lemma != verb and short.endswith("n"):
                    informal = informal[:-2] + informal[-2].translate(ACUTE) + "n"
                break
        formal = best("e" if ar else "a")
        plural = best("emos" if ar else "amos")
        gerund = best(("ando", "iendo", "yendo", "ñendo", "llendo"))
    yield lemma, "I"
    yield gerund, "G"
    yield informal, "T"
    yield formal, "U"
    if formal:
        yield ("de" if formal == "dé" else formal) + "n", "U"
    yield plural, "N"
    yield lemma[:-1] + "d", "D"
    if lemma == "ir":
        yield "vamos", "N"


def diminutives(word):
    """Stems before -ito/-ita. Include common American alternatives (panecito/pancito)."""
    base = word.translate(PLAIN)
    if word == "pie":
        yield "piecec"
    elif word == "mano":
        yield "man"
        yield "manec"
    elif word[-1] in "áé" or word in {"ají", "maní"}:
        yield base + "c"
    elif word.endswith(("a", "o", "e")):
        root = base[:-1]
        if word.endswith("e"):
            yield root + "ec"
            if len(list(nuclei(word))) < 3:
                return
        if word.endswith(("io", "ia")):
            yield root + "ec"
            yield root[:-1]
            return
        if word.endswith(("ío", "ía")):
            yield root
            return
        if re.search("(ie|ue)[^aeiou]+[ao]$", base):
            yield root + "ec"
        if root.endswith(("c", "g", "z")) and not word.endswith("e"):
            root = root[:-1] + {"c": "qu", "g": "gu", "z": "c"}[root[-1]]
        yield root
    elif word.endswith(("n", "r", "l", "z", "s", "d", "j", "t")):
        root = base[:-1] + "c" if base.endswith("z") else base
        syllables = len(list(nuclei(word)))
        if syllables == 1:
            yield root + "ec"
            if word.endswith(("n", "r", "l")):
                yield root + "c"
        elif word.endswith("n") or (word.endswith("r") and base == word and word != "señor"):
            yield root + "c"
        elif not word.endswith("d") or syllables == 2:
            yield root


def build(folder, counts):
    entries, rules = dictionary(folder)
    es = vocabulary("es")
    blocked = {line.split("\t")[2] for line in (ASSETS / "never-suggest.tsv").read_text().splitlines()
               if line.startswith(("es\t", "*\t")) and "\tallow\t" not in line}
    words = {}
    genders = defaultdict(set)
    formal_stems = set()
    # A model word such as crédito must still be reachable from credito. The same
    # holds for verbs like visitó, even if a noun admits an identical diminutive.
    accented = {w.translate(PLAIN).removesuffix("s") for w in es if w.translate(PLAIN) != w}
    # Possessive pronouns are often tagged as adjectives or nouns.
    possessives = {"mío", "mía", "tuyo", "tuya", "suyo", "suya", "nuestro", "nuestra", "vuestro", "vuestra"}
    for spelling in es:
        # Sometimes the dictionary's infinitive appears in the books only with se.
        word = spelling
        if spelling.endswith(("arse", "erse", "irse", "írse")) and spelling[:-2] not in es and "ñ" in entries.get(spelling[:-2], set()):
            word = spelling[:-2]
        flags = entries.get(word, set())
        if word in blocked or spelling in blocked or word in possessives:
            continue
        def tagged(tag):
            return counts[spelling + "_" + tag] >= max(250, counts[spelling] // 5)
        if (word.endswith(("ar", "er", "ir", "ír")) and (flags & set("REIX") or word in SPECIAL)
                and tagged("VERB") and word not in {"llover", "nevar", "amanecer", "anochecer"}):
            # An object pronoun flag in the dictionary licenses direct objects. Allow reflexives
            # separately, e.g. véngase, vámonos. A double always has one more syllable.
            direct = bool(flags & set("ÀÃÄÈ") or word in {"dar", "jugar", "oler", "ver", "dormir"})
            for form, kind in conjugate(word, flags, rules, counts):
                if not form or form in blocked:
                    continue
                marked, always = stress(form)
                key = "v" + form.translate(PLAIN)
                cost = max(100, es[spelling] + (24 if kind == "I" else 30))
                value = (kind if direct else kind.lower()) + ("+" if always else "-") + str(cost) + marked
                if kind == "U":
                    formal_stems.add(key)
                if key not in words or (not direct, cost) < (words[key][0].islower(), int(words[key][2:5])):
                    words[key] = value
        if spelling != word or len(word) < 3 or word.endswith("mente"):
            continue
        adjective = tagged("ADJ")
        feminine = next((w for w in sorted(inflect(word, flags & {"G"}, rules)) if w.endswith("a")), word)
        if adjective and word.endswith("o"):
            feminine = word[:-1] + "a"
        if (adjective and feminine.endswith(("a", "e", "l", "n", "r", "z")) and
                (counts[feminine + "mente"] >= 10 or flags & {"🧠", "🥇", "🏅"} or
                 (counts[word + "_ADJ"] * 2 > counts[word] and feminine.endswith(("osa", "iva", "ble", "az", "iz"))))):
            key = "m" + feminine.translate(PLAIN)
            if key not in words or counts[feminine + "mente"] > counts[words[key] + "mente"]:
                words[key] = feminine
        if ("S" in flags and counts[word + "_ADJ"] + counts[word + "_NOUN"] >= max(250, counts[word] // 5)
                or word in {"poco", "ahora", "luego", "pronto", "cerca", "despacio", "temprano", "tarde"}):
            for base in {word, feminine}:
                if base.endswith(("ito", "ita", "ísimo", "ísima")):
                    continue
                gender = "ao" if base[-1] not in "ao" else base[-1]
                if base == "mano":
                    gender = "ao"
                if base in {"día", "problema", "tema", "mapa", "sistema", "programa", "idioma", "clima"}:
                    gender = "o"
                for stem in diminutives(base):
                    if stem:
                        genders[stem].update(gender)
    # A stem can be tú for one verb and usted for another (siente from sentir and sentar).
    # Keep the latter's ability to take se even when the former is more frequent.
    for key in formal_stems:
        if words[key][0].upper() == "T":
            words[key] = ("U" if words[key][0] == "T" else "u") + words[key][1:]
    # té and fe have no plural flags in the dictionary.
    genders["tec"].add("o")
    genders["fec"].add("a")
    for stem, endings in genders.items():
        allowed = "".join(s for s in sorted(endings) if stem + "it" + s not in accented)
        if allowed:
            words["d" + stem] = allowed
    prefixes(words, es)
    # The key already stores the plain stem. One letter gives the index of its stressed vowel.
    for key, value in words.items():
        if key.startswith("v"):
            i = next(i for i, c in enumerate(value[5:]) if c in "áéíóú")
            if key[1:][i] not in "aeiou" or not value[2:5].isdigit():
                raise ValueError(f"Invalid verb stem {key}")
            words[key] = value[:5] + chr(ord("a") + i)
        elif key.startswith("m"):
            # Adjectives with two endings can appear in the model under either one.
            masculine = value[:-1] + "o" if value.endswith("a") else value
            cost = max(108, min(es.get(value, 135), es.get(masculine, 135)) + 22)
            words[key] = str(cost) + value
    return words


def prefixes(words, es):
    """One attested completion before the first pronoun, for explicitly accented prefixes.
    Share Spanish's existing Automatic frequencies on both layouts. Never use guest counts."""
    ranked = {w: int(cost) for w, cost in MODEL["table"](ASSETS / "es.valid").items()}
    ranked.update(es)
    for line in Path(__file__).with_name("automatic-counts.tsv").read_text(encoding="utf-8").splitlines():
        if line.startswith("es\tword\t"):
            _, _, word, cost = line.split("\t")
            ranked[word] = min(int(cost), ranked.get(word, 255))
    suffixes = "me te se nos os lo la los las le les".split()
    suffixes += [a + b for a in suffixes[:5] for b in suffixes[5:]]
    for word in sorted(ranked, key=lambda w: (ranked[w], w)):
        if word == word.translate(PLAIN):
            continue
        for suffix in suffixes:
            if not word.endswith(suffix):
                continue
            stem = word[:-len(suffix)]
            entry = words.get("v" + stem.translate(PLAIN))
            if entry and entry[5:] == stem:
                for i in range(3, len(stem) + 1):
                    prefix = word[:i]
                    if prefix != prefix.translate(PLAIN):
                        words.setdefault("p" + prefix, word)
                break


def encode(words):
    print(Counter(key[0] for key in words))
    return "".join(f"{key}\t{words[key]}\n" for key in sorted(words)).encode()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("inputs", type=Path)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    data = encode(build(args.inputs, book_counts(args.inputs)))
    if args.check:
        if data != OUTPUT.read_bytes():
            raise SystemExit(f"{OUTPUT} differs")
    else:
        OUTPUT.write_bytes(data)
    print(len(data), hashlib.sha256(data).hexdigest())


if __name__ == "__main__":
    main()
