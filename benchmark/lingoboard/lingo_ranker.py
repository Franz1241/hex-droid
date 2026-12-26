"""Lingoboard as a candidate ranker: the executable spec for the Android port.

A word's cost after a context is -ln P(its tokens | <bos> + context), plus -ln P(the word ends there), the second summed
over every token that starts with something other than a letter, digit or apostrophe. The context runs once and its KV
cache is reused for every set of candidates until the context changes."""
import numpy as np
import onnxruntime as ort

from lingo_text import BOS, EOS, PAD, Tokenizer, Trie

EMPTY = np.zeros((8, 2, 1, 8, 0, 64), np.float32)
LENGTH = 32
PREFIX = 20  # Context tokens kept, <bos> included; the other 12 are for the candidate.


def log_softmax(x):
    x = x - x.max(-1, keepdims=True)
    return x - np.log(np.exp(x).sum(-1, keepdims=True))


class Ranker:
    def __init__(self, model, tokenizer, threads=1):
        options = ort.SessionOptions()
        options.intra_op_num_threads = threads
        options.inter_op_num_threads = 1
        options.log_severity_level = 3
        self.session = ort.InferenceSession(str(model), options, providers=["CPUExecutionProvider"])
        self.tokenizer = Tokenizer(tokenizer)
        self.ends = np.array([i == EOS or (i > 10 and not (chr(b[0]).isalnum() or b[0] >= 128 or b[:1] == b"'"))
                              for i, b in enumerate(self.tokenizer.bytes)])
        self.context = None

    def prefix(self, text):
        """The cache for `text`, the field's text before the word, without the space before the cursor."""
        text = " ".join(text.split())[-200:]
        if text != self.context:
            ids = self.tokenizer.encode(text)
            ids = [BOS] + ids[-(PREFIX - 1):]
            logits, self.past = self.session.run(None, {"input_ids": np.array([ids]), "past": EMPTY})
            self.first = log_softmax(logits[0, -1])
            self.context = text
        return self.first

    def costs(self, context, candidates):
        first = self.prefix(context)
        space = " " if self.context else ""
        ids = [self.tokenizer.encode(space + c)[:LENGTH - self.past.shape[4]] for c in candidates]
        batch = np.full((len(ids), max(map(len, ids))), PAD, np.int64)
        for row, tokens in zip(batch, ids):
            row[:len(tokens)] = tokens
        logits = log_softmax(self.session.run(["logits"], {"input_ids": batch, "past": self.past})[0])
        out = []
        for row, tokens in zip(logits, ids):
            cost = -first[tokens[0]] - sum(row[i, t] for i, t in enumerate(tokens[1:]))
            out.append(float(cost - np.logaddexp.reduce(row[len(tokens) - 1][self.ends])))
        return out

    def likely_starts(self, context, count):
        """Words one token long the context alone makes likely: free, since the prefix has already run."""
        first = self.prefix(context)
        out = []
        for i in np.argsort(-first)[:count * 4]:
            text = self.tokenizer.bytes[i]
            if text[:1] == b" " and len(text) > 1 or not self.context:
                word = text.decode("utf-8", "replace").strip()
                if word.isalpha():
                    out.append(word)
        return out[:count]


class LingoTrie:
    """The LBT1 words of a set of languages as Decoder's lexicon: scores in place of counts, no word pairs."""

    def __init__(self, path, languages=("en", "es")):
        mask = sum(1 << Trie.LANGUAGES.index(l) for l in languages)
        self.base = {c: c for c in "abcdefghijklmnopqrstuvwxyzñ'"}
        self.base.update({"á": "a", "é": "e", "í": "i", "ó": "o", "ú": "u", "ü": "u"})
        self.words, self.unigram, self.protected, self.index = [], [], set(), {}
        self.trie, self.blocked, self.weight, self.space_taps = [{}, -1], set(), 1.5, False
        self.shares = None
        for word, languages, score, protected in sorted(Trie(path).entries()):
            if not languages & mask or any(c not in self.base for c in word):
                continue
            self.index[word] = len(self.words)
            if protected & mask:
                self.protected.add(word)
            node = self.trie
            for c in word:
                node = node[0].setdefault(c, [{}, -1])
            node[1] = len(self.words)
            self.words.append(word)
            self.unigram.append(min(255, round(-score * 8)))

    def cost(self, previous, word, lean=4):
        return self.unigram[word] / 8

    def literal_cost(self, typed, previous, lean):
        i = self.index.get(typed)
        return (22.0, False, False) if i is None else (self.unigram[i] / 8, True, False)

    def lean(self, words):
        return 4
