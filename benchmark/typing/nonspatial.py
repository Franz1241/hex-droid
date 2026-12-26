#!/usr/bin/env python3
"""Deterministic centre-tap edits, on the same held-out sentences and Automatic geometry as the gate."""
import argparse
from pathlib import Path
import random
import runpy
import tempfile

import multilingual_set

HERE = Path(__file__).resolve().parent
gate = runpy.run_path(str(HERE / 'quality-gate.py'))
LAYOUT = 'auto:en,es,pt,fr,it'
KEYS = ''.join(multilingual_set.ROWS)
KINDS = ('substitute', 'swap', 'drop', 'insert')


def corrupt(text, kind, rng):
    # Use base keys for the damaged word so the decoder must restore accents. Keep ñ on its own key.
    words = text.split()
    choices = []
    for index, original in enumerate(words):
        word = ''.join(multilingual_set.base(c) for c in original.lower()).replace('œ', 'oe')
        if len(word) >= 3 and all(c in KEYS for c in word) and len(set(word)) > 1:
            choices.append((index, word))
    if not choices:
        return None
    index, word = rng.choice(choices)
    if kind == 'swap':
        i = rng.choice([i for i in range(len(word)-1) if word[i] != word[i+1]])
        typo = word[:i] + word[i+1] + word[i] + word[i+2:]
    elif kind == 'insert':
        i = rng.randrange(len(word)+1)
        typo = word[:i] + rng.choice(KEYS) + word[i:]
    else:
        i = rng.randrange(len(word))
        letter = '' if kind == 'drop' else rng.choice(KEYS.replace(word[i], ''))
        typo = word[:i] + letter + word[i+1:]
    if words[index][0].isupper():
        typo = typo.capitalize()
    words[index] = typo
    return ' '.join(words), index


def run(tmp, command, model, name, rows, time):
    rng = random.Random('hex-20261226-' + name)
    clean = [row[2] for row in rows]
    trials = []
    for i, text in enumerate(clean):
        kind = len(trials) % len(KINDS)
        trial = corrupt(text, KINDS[kind], rng)
        if trial:
            trials.append((i, *trial, kind))
    noisy = [text for _, text, _, _ in trials]
    path = tmp / 'cases.tsv'
    path.write_text(''.join(s + ' \n' for s in noisy + clean), encoding='utf-8')
    outputs, _ = gate['replay'](command, model, path, LAYOUT)
    assert len(outputs) == len(noisy) + len(clean)
    refs = [s.lower().split() for s in clean]
    right = gate['right_words']([refs[i] for i, *_ in trials], outputs[:len(trials)])
    good = [0] * len(KINDS)
    for j, (_, _, index, kind) in enumerate(trials):
        good[kind] += (j, index) in right
    total = sum(map(len, refs))
    changed = total - len(gate['right_words'](refs, outputs[len(trials):]))
    print(f'{name:3} fixed {sum(good)}/{len(trials)} ({100*sum(good)/len(trials):.2f}%) {good}'
          f'   clean changed {changed}/{total} ({100*changed/total:.3f}%)', flush=True)
    if time:
        path.write_text(''.join(s + ' \n' for s in noisy[:600]), encoding='utf-8')
        timed, _ = gate['replay'](command, model, path, LAYOUT, '--timing', 'true')
        assert timed[:-2] == outputs[:600]
        print('kind, n, median/p95/max ms after 100 warmup sentences', *timed[-2:], sep='\n')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--classpath', help='reuse compiled JVM classes, e.g. a saved baseline')
    parser.add_argument('--models', type=Path, default=gate['MODELS'])
    parser.add_argument('--timing', action='store_true', help='also measure mixed sentences with live suggestions')
    args = parser.parse_args()
    with tempfile.TemporaryDirectory() as folder:
        tmp = Path(folder)
        command = gate['host_command'](tmp, args.classpath)
        sets = {lang: gate['held_out'](lang) for lang in LAYOUT.split(':')[1].split(',')}
        en = [multilingual_set.on_spanish_keys(r) for r in sets['en']]
        sets['mix'] = multilingual_set.code_switched(en, sets['es'])
        print(LAYOUT, KINDS)
        for name, rows in sets.items():
            run(tmp, command, args.models/'auto.hextm', name, rows, args.timing and name == 'mix')


if __name__ == '__main__':
    main()
