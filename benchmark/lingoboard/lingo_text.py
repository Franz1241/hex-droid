"""The tokenizer and the LBT1 word trie in plain Python (standard library only): the reference for a Kotlin port."""
import json, struct, unicodedata
from functools import lru_cache
from pathlib import Path

PAD, BOS, EOS = 0, 1, 2
CONTRACTIONS = ("'s", "'t", "'re", "'ve", "'m", "'ll", "'d")


def _word(c):
    return unicodedata.category(c)[0] in "LN"


def _space(c):
    return c.isspace() and c not in "\x1c\x1d\x1e\x1f"


def pieces(text):
    """GPT-2's pre-tokenizer pattern with letters and digits in one class:
    's|'t|'re|'ve|'m|'ll|'d| ?[\\p{L}\\p{N}]+| ?[^\\s\\p{L}\\p{N}]+|\\s+(?!\\S)|\\s+"""
    out, i, n = [], 0, len(text)
    while i < n:
        mark = next((c for c in CONTRACTIONS if text.startswith(c, i)), None)
        if mark:
            out.append(mark); i += len(mark); continue
        j = i + 1 if text[i] == " " and i + 1 < n and not _space(text[i + 1]) else i
        if not _space(text[j]):
            kind, k = _word(text[j]), j
            while k < n and not _space(text[k]) and _word(text[k]) == kind:
                k += 1
        else:
            k = i
            while k < n and _space(text[k]):
                k += 1
            if k < n and k - i > 1:
                k -= 1  # \s+(?!\S): the last space belongs to the word after it.
        out.append(text[i:k]); i = k
    return out


class Tokenizer:
    """Byte-level BPE from tokenizer_mobile.json."""

    def __init__(self, path):
        data = json.loads(Path(path).read_text("utf-8"))
        self.ids = data["token_to_id"]
        self.byte = data["byte_encoder"]
        self.ranks = {tuple(pair): i for i, pair in enumerate(data["merges"])}
        tokens = data["id_to_token"]
        decode = data["byte_decoder"]
        self.bytes = [b"" if i < 11 else bytes(decode[c] for c in t) for i, t in enumerate(tokens)]
        self._piece = lru_cache(65536)(self._merge)

    def _merge(self, piece):
        parts = [self.byte[b] for b in piece.encode("utf-8")]
        while len(parts) > 1:
            rank, at = min((self.ranks.get((parts[i], parts[i + 1]), 1 << 30), i) for i in range(len(parts) - 1))
            if rank == 1 << 30:
                break
            pair, merged, i = (parts[at], parts[at + 1]), [], 0
            while i < len(parts):
                if i + 1 < len(parts) and (parts[i], parts[i + 1]) == pair:
                    merged.append(parts[i] + parts[i + 1]); i += 2
                else:
                    merged.append(parts[i]); i += 1
            parts = merged
        return tuple(self.ids[p] for p in parts)

    def encode(self, text):
        return [i for p in pieces(text) for i in self._piece(p)]

    def decode(self, ids):
        return b"".join(self.bytes[i] for i in ids).decode("utf-8", "replace")


class Trie:
    """LBT1, little-endian: a 24-byte header (magic, nodes, edges, words, two zeros), 16-byte nodes
    (first edge u32, edge count u16, languages u8, flags u8, score f32, protected u32), then 8-byte edges
    (child u32, UTF-8 byte u32), sorted by byte. Flag 1 ends a word; flag 2 says `protected` is not zero.
    Language bits from the lowest: en, es, fr, pt, it, roman_urdu, hinglish, arabizi."""
    LANGUAGES = ("en", "es", "fr", "pt", "it", "roman_urdu", "hinglish", "arabizi")

    def __init__(self, path):
        self.data = Path(path).read_bytes()
        magic, self.nodes, self.edges, self.words, _, _ = struct.unpack_from("<4s5I", self.data)
        assert magic == b"LBT1" and len(self.data) == 24 + 16 * self.nodes + 8 * self.edges
        self.first_edge = 24 + 16 * self.nodes

    def node(self, i):
        return struct.unpack_from("<IHBBfI", self.data, 24 + 16 * i)

    def children(self, i):
        first, count = struct.unpack_from("<IH", self.data, 24 + 16 * i)
        for e in range(first, first + count):
            child, byte = struct.unpack_from("<II", self.data, self.first_edge + 8 * e)
            yield byte, child

    def find(self, word):
        at = 0
        for b in word.encode("utf-8"):
            at = dict(self.children(at)).get(b)
            if at is None:
                return None
        _, _, languages, flags, score, protected = self.node(at)
        return (languages, score, protected) if flags & 1 else None

    def entries(self):
        """Every word: (spelling, languages, score, protected)."""
        stack = [(0, b"")]
        while stack:
            at, prefix = stack.pop()
            _, _, languages, flags, score, protected = self.node(at)
            if flags & 1:
                yield prefix.decode("utf-8"), languages, score, protected
            stack.extend((child, prefix + bytes([byte])) for byte, child in self.children(at))
