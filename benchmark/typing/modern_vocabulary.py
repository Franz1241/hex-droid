#!/usr/bin/env python3
"""Audit Automatic and derive missing words from Tatoeba's 19 December 2026 detailed exports (CC BY 2.0 FR).
Usage: python3 benchmark/typing/modern_vocabulary.py /tmp/hex-vocab-work [--write]
Put each archive in ROOT/ISO/ISO_sentences_detailed.tsv.bz2, from https://downloads.tatoeba.org/exports/per_language/ISO/.
The offline builder needs only the derived table. Never unpack archives into the project or run their contents.
"""
import argparse
import bz2
from collections import Counter, defaultdict
import gzip
import hashlib
import math
from pathlib import Path
import re
import runpy
import textwrap
import unicodedata

HERE = Path(__file__).resolve().parent
BUILDER = runpy.run_path(str(HERE / 'build-multilingual-model.py'))
ASSETS = BUILDER['ASSETS']
EXPORTS = {
    'en': ('eng', '78882e1309849bc7e58f3a5e3528588a64d51eb868f670a0ad04e11cf4b4fc62'),
    'es': ('spa', '727197de7bc6303dfb566e913a829ee2a4b5950a51fda6225ebcd7021260f8f7'),
    'pt': ('por', '6e3fd8dcee1a8496c1714eed81031dfda2913740d8512a86dd7471631c00d668'),
    'fr': ('fra', 'd353c3f11199300d199045209b666648e39888022772602ec9c8d37697947558'),
    'it': ('ita', '56cd050cf46fbf59d50c89bc503492638b7faef3f48f2f7c45212a6c9bd6f3a9'),
}
TOKEN = re.compile(r"[^\W\d_]+(?:['-][^\W\d_]+)*")


def counts(root, lang, alphabet):
    iso, digest = EXPORTS[lang]
    path = root / iso / (iso + '_sentences_detailed.tsv.bz2')
    if hashlib.sha256(path.read_bytes()).hexdigest() != digest:
        raise ValueError(f'{path}: unexpected snapshot')
    with gzip.open(HERE / 'held-out' / (lang + '.tsv.gz'), 'rt', encoding='utf-8') as f:
        rows = [line.split('\t') for line in f]
    held = {r[0] for r in rows}
    texts = {r[2].lower() for r in rows}
    allowed = re.compile('[' + re.escape(alphabet.replace("'", "")) + ']+').fullmatch
    uses, lower, title, authors = Counter(), Counter(), Counter(), defaultdict(set)
    with bz2.open(path, 'rt', encoding='utf-8') as f:
        for line in f:
            number, code, sentence, owner, _, _ = line.split('\t')
            if number in held or code != iso:
                continue
            tokens = TOKEN.findall(unicodedata.normalize('NFC', sentence).replace('’', "'"))
            if ' '.join(tokens).lower() in texts:
                continue
            for token in tokens:
                word = token.lower()
                if not allowed(word):
                    continue
                uses[word] += 1
                if token == word:
                    lower[word] += 1
                elif token.istitle():
                    title[word] += 1
                if owner != r'\N':
                    authors[word].add(owner)
    return uses, lower, title, authors


def supplement(root, lang, before, alphabet, blocked):
    uses, lower, title, authors = counts(root, lang, alphabet)
    top = sorted(uses, key=lambda w: (-uses[w], w))[:50000]
    assert len(top) == 50000
    valid = BUILDER['table'](ASSETS / (lang + '.valid'))
    capitals = BUILDER['table'](ASSETS / (lang + '.capitals'))
    fold = BUILDER['fold_accents']
    plain = {fold(w) for w in before if fold(w) != w}
    total = sum(uses.values())
    credit, lines = set(), []
    for w in sorted(top):
        n = uses[w]
        if w in before or w in blocked or w in plain or n < 2 or not 4 <= len(w) <= 24:
            continue
        # Corroborate suggested spellings with the existing dictionaries or several contributors.
        # Weak evidence can protect a literal, never propose an output. Keep newer names out of
        # the suggestions unless independently attested with that capital.
        common = lower[w] * 2 >= n and (w in valid or len(authors[w]) >= 3)
        name = title[w] >= .95*n and int(capitals.get(w, 0)) >= 95
        if n >= 4 and (common or name):
            kind = 'word'
        elif w not in valid and w not in capitals and (lower[w] or title[w] >= .95*n):
            kind = 'valid'
        else:
            continue
        # A themed run of example sentences can make a rare name as common as a pronoun.
        # Cap at 12 nats, retain the original dictionaries' probabilities wherever they exist.
        cost = max(96, round(8 * math.log(total / n)))
        lines.append(f'{lang}\t{kind}\t{w}\t{cost}\n')
        credit.update(authors[w])
    return top, lines, credit


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('root', type=Path)
    parser.add_argument('--write', action='store_true', help='regenerate the derived table and contributor notice')
    parser.add_argument('--models', type=Path, default=ASSETS, help='Automatic files to audit')
    args = parser.parse_args()
    with (args.models / 'auto.langs').open('rb') as f:
        letters = dict(field.split(' ') for field in f.readline().decode().strip().split('\t'))
        shares = f.read()
    words = BUILDER['read_model'](args.models / 'auto.hextm')[1]
    blocked = {line.split('\t')[2] for line in (ASSETS / 'never-suggest.tsv').read_text().splitlines()
               if line and not line.startswith('#') and line.split('\t')[1] != 'allow'}
    data, credits = [], set()
    for k, lang in enumerate(letters):
        original = set(BUILDER['read_model'](ASSETS / (lang + '.hextm'))[1])
        scored = {w for i, w in enumerate(words) if shares[i*len(letters) + k]}
        top, lines, contributors = supplement(args.root, lang, original, letters[lang], blocked)
        data.extend(lines)
        credits.update(contributors)
        print(lang, 'missing in Automatic by language (20k/50k):', len(set(top[:20000])-scored),
              len(set(top)-scored), 'first gaps:', *[w for w in top if w not in scored][:8], flush=True)
    table = '# Tatoeba, CC BY 2.0 FR. See modern_vocabulary.py and licenses/tatoeba-typing.txt.\n' + ''.join(data)
    notice = ('Tatoeba sentence contributors, detailed exports, 19 December 2026.\n'
              'https://tatoeba.org/en/downloads  https://creativecommons.org/licenses/by/2.0/fr/\n'
              'Hex derived spelling counts for Automatic from English, Spanish, Portuguese, French and Italian.\n'
              'Contributors to the retained counts, where credited in the exports\n\n' +
              textwrap.fill(', '.join(sorted(credits)), width=105, break_long_words=False) + '\n')
    for path, text in [(HERE / 'automatic-counts.tsv', table), (ASSETS.parent / 'licenses/tatoeba-typing.txt', notice)]:
        if args.write:
            path.write_text(text, encoding='utf-8')
        elif path.read_text(encoding='utf-8') != text:
            raise ValueError(f'{path} is stale')


if __name__ == '__main__':
    main()
