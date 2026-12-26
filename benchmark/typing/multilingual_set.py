"""The Automatic layout's inputs, made from the held-out sets of its languages (held-out/LANG.tsv.gz) for
quality-gate.py auto: no new sentences or taps, nothing written to disk.

- Each language on the Spanish keys: ñ makes the second row ten keys wide, so its keys sit half a key (19.75 pt) left
  of English's, and French's letters are on other keys altogether. A tap moves with the key it was aimed at, and the key
  it hits is read again from the new layout: the same finger on this keyboard. Spanish's taps are already on it.
- Code-switched: sentences of two spliced at whole words, each word with its own taps. One in three starts in the first
  and ends in the second, one the other way round (each half three words or more where the sentence has them), and one
  is a sentence with a single word of the other language in it, each in turn. Only sentences whose spaces were all typed
  are used (2% of spaces are missed), so every word has its own taps. English with Spanish is "mix"; "mix-pt", "mix-fr"
  and "mix-it" splice a guest language into Spanish (the first half) and English."""
import random
import unicodedata

PITCH = 39.5
ROW_Y = (66.5, 122.5, 178.5)
ROWS = ("qwertyuiop", "asdfghjklñ", "zxcvbnm")
ENGLISH_ROWS = ("qwertyuiop", "asdfghjkl", "zxcvbnm")
FRENCH_ROWS = ("azertyuiop", "qsdfghjklm", "wxcvbn'")
SPACE = (64.76, 303.1)
SEED = 20261225


def centres(rows):
    return {c: (201 + (i - (len(row) - 1) / 2) * PITCH, y) for row, y in zip(rows, ROW_Y) for i, c in enumerate(row)}


def key_at(x, y):
    """The key under a tap, as the sets' generators read it."""
    if y >= ROW_Y[2] + 28:
        return " "
    row = 0 if y < ROW_Y[0] + 28 else 1 if y < ROW_Y[1] + 28 else 2
    keys = centres(ROWS)
    return min(ROWS[row], key=lambda c: abs(keys[c][0] - x))


def aimed(reference, typed, taps, keys):
    """The reference character each tap was aimed at, as indices into [reference] and a final space: in order, with
    only spaces and apostrophes missing. The nearest fit wins where a space could be missing in two places."""
    text = reference.lower() + " "
    n, m = len(text), len(taps)
    infinite = float("inf")

    def distance(i, j):
        if text[i] == " ":
            return 0 if typed[j] == " " else 40.0 if taps[j][1] > ROW_Y[2] - 28 else 400.0
        x, y = keys.get(text[i]) or keys[base(text[i])]
        return abs(taps[j][0] - x) + abs(taps[j][1] - y) + (100.0 if typed[j] == " " and taps[j][1] < ROW_Y[2] else 0)
    best = [[infinite] * (m + 1) for _ in range(n + 1)]
    best[0][0] = 0.0
    for i in range(n):
        for j in range(max(0, m - (n - i)), min(i, m) + 1):
            here = best[i][j]
            if here == infinite:
                continue
            if text[i] in " '":
                best[i + 1][j] = min(best[i + 1][j], here + (0 if text[i] == "'" else 30.0))
            if j < m and (text[i] != "'" or "'" in keys):
                best[i + 1][j + 1] = min(best[i + 1][j + 1], here + distance(i, j))
    out, j = [0] * m, m
    for i in range(n - 1, -1, -1):
        if j and (text[i] != "'" or "'" in keys) and best[i + 1][j] == best[i][j - 1] + distance(i, j - 1):
            j -= 1
            out[j] = i
    assert j == 0 and best[n][m] < infinite
    return out


def base(c):
    """The key a letter without one of its own is typed on."""
    return c if c == "ñ" else unicodedata.normalize("NFD", c)[0]


def parsed(row):
    return [tuple(map(float, point.split(","))) for point in row[4].split(" ")]


def joined(row, reference, typed, taps):
    return [row[0], row[1], reference, "".join(typed), " ".join(f"{round(x, 2)},{round(y, 2)}" for x, y in taps)]


def on_spanish_keys(row, rows=ENGLISH_ROWS):
    """A row's taps, made on the layout of [rows], on the Spanish one: each lands as far from the centre of its letter's
    key there as it did here, and types the key it hits. An apostrophe typed is an exact one, from the 123 page; one
    that missed its key on the French layout, which has one, is left out as on the others."""
    source, target = centres(rows), centres(ROWS)
    text = row[2] + " "
    kept = [j for j, c in enumerate(row[3]) if c != "'"]
    all_taps = parsed(row)
    taps, typed = [all_taps[j] for j in kept], [row[3][j] for j in kept]
    for j, i in enumerate(aimed(row[2], typed, taps, source)):
        letter = text[i].lower()
        if letter == "'":
            taps[j] = None
        if letter in " '":
            continue
        (fx, fy), (tx, ty) = (keys.get(letter) or keys[base(letter)] for keys in (source, target))
        if (fx, fy) == (tx, ty):
            continue
        taps[j] = (taps[j][0] + tx - fx, taps[j][1] + ty - fy)
        key = key_at(*taps[j])
        typed[j] = key.upper() if text[i].isupper() else key
    for j, c in enumerate(row[3]):
        if c == "'":
            taps.insert(j, (0.0, 0.0))
            typed.insert(j, c)
    typed = [c for c, tap in zip(typed, taps) if tap]
    taps = [tap for tap in taps if tap]
    return joined(row, row[2], typed, taps)


def words(row):
    """[(reference word, its typed letters and space, their taps)], or None when a space was missed."""
    taps, out, at = parsed(row), [], 0
    reference = row[2] if "'" in row[3] else row[2].replace("'", "")
    if len(row[3]) != len(reference) + 1:
        return None
    for word, letters in zip(row[2].split(), reference.split()):
        end = at + len(letters) + 1
        out.append((word, row[3][at:end], taps[at:end]))
        at = end
    return out


def code_switched(english, spanish, count=2000, seed=SEED):
    """Two languages' rows, [english] and [spanish], spliced; both already on the Spanish keys."""
    rng = random.Random(seed)
    pools = [[(row, w) for row in rows for w in [words(row)] if w] for rows in (english, spanish)]
    order = [rng.sample(range(len(pool)), len(pool)) for pool in pools]
    out = []
    for n in range(count):
        (a, first), (b, second) = (pools[k][order[k][n % len(order[k])]] for k in (0, 1))
        if n % 3 == 1 or n % 6 == 5:
            a, first, b, second = b, second, a, first
        if n % 3 == 2:
            # One word of the other language, three letters or more, inside the sentence.
            word = rng.choice([w for w in second if len(w[0]) >= 3] or second)
            at = rng.randint(1, len(first) - 1) if len(first) > 1 else 1
            mixed = first[:at] + [word] + first[at:]
        else:
            cut = rng.randint(min(3, len(first)), len(first))
            start = rng.randint(0, max(0, len(second) - 3))
            mixed = first[:cut] + second[start:]
        out.append(joined([f"{a[0]}+{b[0]}", f"{a[1]}+{b[1]}"], " ".join(w for w, _, _ in mixed),
                          "".join(t for _, t, _ in mixed), [p for _, _, points in mixed for p in points]))
    return out


def with_guest(english, spanish, guest, count=2000):
    """A guest language's words and phrases inside Spanish and English sentences, half of each."""
    half = count // 2
    return code_switched(spanish, guest)[:half] + code_switched(english, guest, seed=7)[half:]
