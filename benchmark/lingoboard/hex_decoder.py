"""Hex's own typing decoder, ported from the app's Kotlin as the baseline and as Lingoboard's candidate source:
TypingModel (HXTM v3 and its sidecars), LanguageLean and SpatialDecoder.decide with its missed-space readings.

Left out, so absolute numbers are a little worse than the app's: likelierKey, ContextWords, merges of two words,
personal words, Adaptive touch and the Labs options. Nothing here writes to the app."""
import math, re, struct, unicodedata
from functools import lru_cache
from pathlib import Path

EDIT, MAX_TAP, ACCENT = 7.0, 9.0, 1.0
INF = float("inf")
KOTLIN = Path(__file__).resolve().parents[2] / "app/src/main/java/com/hex/droid/typing/EnglishFixes.kt"
ROWS = {"en": ("qwertyuiop", "asdfghjkl", "zxcvbnm"), "es": ("qwertyuiop", "asdfghjklñ", "zxcvbnm")}
PITCH_X, PITCH_Y, SPACE_BAR = 39.5, 56.0, (64.76, 212.0, 303.1, 257.0)
SPREAD_X, SPREAD_Y, MISSED_SPACE = PITCH_X * .29, PITCH_Y * .26, 6.0


def centres(layout):
    return {c: (201 + (i - (len(row) - 1) / 2) * PITCH_X, 66.5 + 56 * r)
            for r, row in enumerate(ROWS[layout]) for i, c in enumerate(row)}


def fold(text):
    return "".join(c for c in unicodedata.normalize("NFD", text) if not "\u0300" <= c <= "\u036f")


def english_fixes():
    return dict(re.findall(r'"([^"]+)" to "([^"]+)"', KOTLIN.read_text("utf-8")))


class HexModel:
    """HXTM's words, costs and pairs, with a letter trie for the search. `directory` also holds the sidecars."""

    def __init__(self, directory, language, assets=None):
        directory, assets = Path(directory), Path(assets or directory)
        data = (directory / f"{language}.hextm").read_bytes()
        version, n, pairs, blob, alphabet = struct.unpack_from("<5I", data, 4)
        assert data[:4] == b"HXTM" and version == 3
        self.language, letters, self.base = language, {}, {}
        for i in range(alphabet):
            scalar, code, base = struct.unpack_from("<IBB", data, 28 + 8 * i)
            letters[code], self.base[chr(scalar)] = chr(scalar), base
        self.base = {c: letters[b] for c, b in self.base.items()}
        at = 28 + 8 * alphabet
        starts = struct.unpack_from(f"<{n + 1}I", data, at)
        at += 4 * (n + 1)
        self.unigram = data[at:at + n]
        at = (at + n + 3) & -4
        self.rows = struct.unpack_from(f"<{n + 1}I", data, at)
        at += 4 * (n + 1)
        self.seconds = struct.unpack_from(f"<{pairs}I", data, at)
        at += 4 * pairs
        self.pairs = data[at:at + pairs]
        at += pairs
        self.words = ["".join(letters[b] for b in data[at + starts[i]:at + starts[i + 1]]) for i in range(n)]
        self.index = {w: i for i, w in enumerate(self.words)}
        langs = directory / f"{language}.langs"
        self.shares = langs.read_bytes() if langs.is_file() else None
        self.valid = {}
        for line in (directory / f"{language}.valid").read_text("utf-8").splitlines():
            word, _, cost = line.partition("\t")
            self.valid[word] = int(cost) if cost else None
        capitals = directory / f"{language}.capitals"
        self.names = {line.split("\t")[0] for line in capitals.read_text("utf-8").splitlines()} if capitals.is_file() else set()
        written = {"enes": ("en", "es")}.get(language, (language,))
        self.blocked = set()
        for line in (assets / "never-suggest.tsv").read_text("utf-8").splitlines():
            if line and line[0] != "#":
                code, kind, spelling = line.split("\t")
                if code in ("*",) + written:
                    self.blocked.add(spelling)
        self.trie = ({}, -1)
        root = [{}, -1]
        for i, word in enumerate(self.words):
            node = root
            for c in word:
                node = node[0].setdefault(c, [{}, -1])
            node[1] = i
        self.trie = root
        self.weight = 1.5 if language in ("en", "enes") else 1.25
        self.space_taps = language == "en"

    def speaks(self, code):
        return code in {"enes": ("en", "es")}.get(self.language, (self.language,))

    def lean_cost(self, share, lean):
        if self.shares is None or lean == 4:
            return 0.0
        english, r = (lean + 1) / 10, share / 255
        return -math.log(2 * (english * r + (1 - english) * (1 - r)))

    def lean(self, words):
        """Which language the words before lean to, 0 (Spanish) to 8 (English); 4 in a model of one."""
        if self.shares is None:
            return 4
        odds, weight = 0.0, 1.0
        for word in reversed(words[-6:]):
            i = self.index.get(word.lower().strip(".,!?¿¡;:"))
            if i is None:
                continue
            share = self.shares[i] / 255
            odds += weight * math.log((share + .05) / (1 - share + .05))
            weight *= .7
        return min(8, max(0, math.floor(10 / (1 + math.exp(-odds)) - 1 + .5)))

    def pair(self, previous, word):
        lo, hi = self.rows[previous], self.rows[previous + 1]
        from bisect import bisect_left
        at = bisect_left(self.seconds, word, lo, hi)
        return self.pairs[at] if at < hi and self.seconds[at] == word else None

    def cost(self, previous, word, lean=4):
        backoff = .92 + self.unigram[word] * .125
        if self.shares is not None:
            backoff += self.lean_cost(self.shares[word], lean)
        pair = self.pair(previous, word) if previous >= 0 else None
        return backoff if pair is None else min(backoff, pair * .125)

    def literal_cost(self, typed, previous, lean):
        """(cost, known, listed) of a spelling as typed."""
        i = self.index.get(typed)
        if i is not None:
            return self.cost(previous, i, lean), True, False
        if self.valid.get(typed) is not None:
            return .92 + self.valid[typed] * .125 + self.lean_cost(0, lean), True, True
        if typed in self.valid or typed in self.names:
            return (15.0 if self.shares is None else 18.0 + self.lean_cost(255, lean)), True, False
        return 22.0, False, False

    def completions(self, prefix, previous, lean, count):
        """The likeliest longer words for a prefix after the word before, as completionsAfter ranks them."""
        node = self.trie
        for c in prefix:
            node = node[0].get(c)
            if node is None:
                return []
        out, stack = [], [node]
        while stack:
            children, word = stack.pop()
            if word >= 0 and len(self.words[word]) > len(prefix) and self.words[word] not in self.blocked:
                out.append(word)
            stack.extend(children.values())
        if len(out) > 4000:
            out = sorted(out, key=lambda w: self.unigram[w])[:4000]
            out += [w for w in self.after(previous) if self.words[w].startswith(prefix) and self.words[w] != prefix]
        ranked = sorted(set(out), key=lambda w: (self.cost(previous, w, lean), self.unigram[w]))
        return [self.words[w] for w in ranked[:count]]

    def after(self, previous):
        return self.seconds[self.rows[previous]:self.rows[previous + 1]] if previous >= 0 else ()

    def next_words(self, previous, lean, count):
        row = [w for w in self.after(previous) if self.words[w] not in self.blocked]
        ranked = sorted(row, key=lambda w: self.cost(previous, w, lean))[:count]
        for w in self.common():
            if len(ranked) >= count:
                break
            if w not in ranked:
                ranked.append(w)
        return [self.words[w] for w in ranked]

    @lru_cache(1)
    def common(self):
        return sorted(range(len(self.words)), key=lambda w: self.unigram[w])[:64]


class Tap:
    def __init__(self, model, keys, x, y):
        cost = {c: .5 * (((x - kx) / SPREAD_X) ** 2 + ((y - ky) / SPREAD_Y) ** 2) for c, (kx, ky) in keys.items()}
        raw, low = dict(cost), min(cost.values())
        for c, base in model.base.items():
            if base != c and base in raw:
                cost[c] = min(raw.get(c, INF), raw[base] + ACCENT)
        self.cost = {c: v - low for c, v in cost.items()}
        self.choices = sorted((c for c, v in self.cost.items() if v <= MAX_TAP), key=self.cost.get)
        self.below = y > 178.5
        self.space = INF
        left, top, right, bottom = SPACE_BAR
        if model.space_taps and left - PITCH_X / 2 <= x <= right + PITCH_X / 2 and 178.5 - 28 < y <= 178.5:
            bar, row = (y - (top + bottom) / 2) / SPREAD_Y, (y - 178.5) / SPREAD_Y
            self.space = 5.0 + .25 * max(0.0, .5 * (bar * bar - row * row))


class Reading:
    """`spatial` is the taps' cost (edits and missed spaces included), `language` the n-gram's -ln P, unweighted."""
    __slots__ = ("text", "spatial", "language")

    def __init__(self, text, spatial, language):
        self.text, self.spatial, self.language = text, spatial, language

    def __repr__(self):
        return f"{self.text}({self.spatial:.1f}+{self.language:.1f})"


class Decoder:
    def __init__(self, model):
        self.model = model

    def search(self, taps, edits):
        """{word index: cost} the taps read as, with at most `edits` letters missing, extra or swapped."""
        n, base = len(taps), self.model.base
        limit = n + edits + 2
        layers = [[] for _ in range(limit + 3)]
        layers[0].append((0.0, 0, 0, 0, self.model.trie))
        found, serial = {}, 1
        extra = []
        for i, tap in enumerate(taps):
            key = base[tap.choices[0]]
            if any(0 <= j < n and base[taps[j].choices[0]] == key for j in (i - 1, i + 1)):
                extra.append(EDIT)
            else:
                extra.append(EDIT + min(4.0, next((tap.cost[c] for c in tap.choices if base[c] != key), MAX_TAP)))
        for d in range(limit + 1):
            layer = layers[d]
            if len(layer) > 48:
                layer.sort(key=lambda s: s[0])
                del layer[48:]
            i = 0
            while i < len(layer):
                cost, _, t, used, node = layer[i]
                i += 1
                children, word = node
                if t == n and word >= 0 and cost < found.get(word, INF):
                    found[word] = cost
                if d == limit:
                    continue
                below = layers[d + 1]
                if t < n:
                    tap = taps[t]
                    for c in tap.choices:
                        child = children.get(c)
                        if child is not None:
                            below.append((cost + tap.cost[c], serial, t + 1, used, child))
                if d and "'" in children:
                    below.append((cost, serial, t, used, children["'"]))
                if used >= edits:
                    continue
                for c, child in children.items():
                    if c != "'":
                        below.append((cost + EDIT, serial, t, used + 1, child))
                if t < n:
                    layer.append((cost + extra[t], serial, t + 1, used + 1, node))
                if t + 1 >= n or d + 2 > limit:
                    continue
                first, second = taps[t + 1], taps[t]
                for a in first.choices[:3]:
                    middle = children.get(a)
                    if middle is None:
                        continue
                    for b in second.choices[:3]:
                        child = middle[0].get(b)
                        if b != a and child is not None:
                            layers[d + 2].append((cost + first.cost[a] + second.cost[b] + 5, serial, t + 2, used + 1, child))
        return found

    def best(self, taps, edits, count, alone=False):
        model = self.model
        found = [(c, w) for w, c in self.search(taps, edits).items() if model.words[w] not in model.blocked and
                 (not alone or len(model.words[w]) > 1 or model.unigram[w] < 56)]
        return sorted(found)[:count]

    def readings(self, typed, taps, previous, lean, count=5):
        """What the taps may be instead of `typed`: (literal reading, its known/listed flags, other readings)."""
        model, words = self.model, self.model.words
        cost, known, listed = model.literal_cost(typed, previous, lean)
        literal = Reading(typed, sum(t.cost.get(c, INF) for t, c in zip(taps, typed)), cost)
        out, n = [], len(taps)
        for spatial, w in self.best(taps, 1, count):
            if words[w] != typed:
                out.append(Reading(words[w], spatial, model.cost(previous, w, lean)))
        if n >= 3:
            def pair(left, right, extra):
                for a, l in left:
                    for b, r in right:
                        out.append(Reading(words[l] + " " + words[r], a + b + extra,
                                           model.cost(previous, l, lean) + model.cost(l, r, lean)))

            def exact(a, b):
                w = model.index.get(typed[a:b])
                if w is None or words[w] in model.blocked or (b - a == 1 and model.unigram[w] >= 56):
                    return []
                return [(sum(taps[i].cost[typed[i]] for i in range(a, b)), w)]
            for k in range(1, n):
                left = self.best(taps[:k], 0, 3, True)
                if left:
                    pair(left, self.best(taps[k:], 0, 3, True), MISSED_SPACE)
                if k + 1 < n:
                    if taps[k].below:
                        if left:
                            pair(left, self.best(taps[k + 1:], 0, 3, True), MISSED_SPACE)
                    elif taps[k].space < INF:
                        pair(exact(0, k), exact(k + 1, n), taps[k].space)
        return literal, known, listed, out

    def slipped(self, typed, taps, previous, lean):
        """A word as typed and one with a slip after a space nobody typed ("specialchsracter")."""
        model, best, n = self.model, None, len(typed)
        for k in range(2, n - 2):
            left = model.index.get(typed[:k])
            if left is None or model.words[left] in model.blocked or typed[k:] in model.index:
                continue
            a = sum(taps[i].cost[typed[i]] for i in range(k))
            right_literal = sum(taps[i].cost[typed[i]] for i in range(k, n)) + model.weight * 22.0
            for spatial, w in self.best(taps[k:], 1, 5):
                language = model.cost(left, w, lean)
                if right_literal - spatial - model.weight * language < 2.0:
                    continue
                reading = Reading(typed[:k] + " " + model.words[w], a + spatial + MISSED_SPACE,
                                  model.cost(previous, left, lean) + language)
                if best is None or self.total(reading) < self.total(best):
                    best = reading
        return best

    def segmented(self, typed, taps, previous, lean):
        """Three to six words typed with no space, each spelled as typed ("seeyoutomorrow")."""
        model, n, best = self.model, len(typed), None
        states = [{} for _ in range(n + 1)]
        states[0][(-1, 0)] = ((), 0.0)
        for start in range(n):
            for (last, count), (words, language) in list(states[start].items()):
                node = model.trie
                for end in range(start + 1, n + 1):
                    node = node[0].get(typed[end - 1])
                    if node is None:
                        break
                    w = node[1]
                    if w < 0 or model.words[w] in model.blocked or (end - start == 1 and model.unigram[w] >= 56):
                        continue
                    cost = language + model.cost(last if last >= 0 else previous, w, lean)
                    if end == n:
                        if 2 <= count <= 5 and (best is None or cost < best[1]):
                            best = (words + (w,), cost)
                    elif count < 5 and cost < states[end].get((w, count + 1), ((), INF))[1]:
                        states[end][(w, count + 1)] = (words + (w,), cost)
        if best is None:
            return None
        spatial = sum(t.cost[c] for t, c in zip(taps, typed)) + MISSED_SPACE * (len(best[0]) - 1)
        return Reading(" ".join(model.words[w] for w in best[0]), spatial, best[1])

    def total(self, reading):
        return reading.spatial + self.model.weight * reading.language

    def keeps_plain(self, typed, lean):
        model, i = self.model, self.model.index.get(typed)
        return i is not None and lean >= 4 and (model.shares[i] if model.shares else 0) > 127

    def margin(self, typed, text, known, listed, lean):
        same = fold(text) == fold(typed) and not self.keeps_plain(typed, lean)
        return 2.0 if not known or same or (listed and " " not in text) else 7.0

    def decide(self, typed, taps, previous, lean):
        """What space puts in place of `typed` (lowercase), or None."""
        if not 2 <= len(typed) <= 32 or typed in self.model.blocked or any(c not in self.model.base or c == "'" for c in typed):
            return None
        literal, known, listed, others = self.readings(typed, taps, previous, lean)
        cost = self.total(literal)
        if cost == INF:
            return None
        others.sort(key=lambda r: (self.total(r), r.text))
        if others and cost - self.total(others[0]) >= self.margin(typed, others[0].text, known, listed, lean):
            return others[0].text
        if not known and len(typed) >= 5:
            missed = [r for r in (self.slipped(typed, taps, previous, lean), self.segmented(typed, taps, previous, lean))
                      if r and self.total(r) - MISSED_SPACE * r.text.count(" ") <= cost]
            if missed:
                fallback = min(missed, key=self.total)
                if not others or self.total(others[0]) >= cost or self.total(fallback) <= self.total(others[0]):
                    return fallback.text
        return None
