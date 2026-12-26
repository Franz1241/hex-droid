"""Lingoboard's network, written from the published checkpoint's tensor names and the Core ML graph (its own Python
source is not public): a LLaMA-style decoder with pre-RMSNorm, rotary positions, SwiGLU and tied embeddings.

Rotary pairs are (first half, second half) of each head, not interleaved, and there are no biases."""
import torch
import torch.nn.functional as F
from torch import nn

LAYERS, HEADS, WIDTH, FEED, VOCAB, EPS, THETA = 8, 8, 512, 1344, 3072, 1e-5, 10000.0
HEAD = WIDTH // HEADS
MAX_LENGTH = 32


class Norm(nn.Module):
    def __init__(self):
        super().__init__()
        self.weight = nn.Parameter(torch.ones(WIDTH))

    def forward(self, x):
        return x * torch.rsqrt(x.pow(2).mean(-1, keepdim=True) + EPS) * self.weight


def rotate(x, cos, sin):
    a, b = x[..., :HEAD // 2], x[..., HEAD // 2:]
    return torch.cat((a * cos - b * sin, b * cos + a * sin), -1)


class Attention(nn.Module):
    def __init__(self):
        super().__init__()
        for name in ("q_proj", "k_proj", "v_proj", "o_proj"):
            setattr(self, name, nn.Linear(WIDTH, WIDTH, bias=False))

    def forward(self, x, cos, sin, mask, past):
        def heads(y):
            return y.reshape(y.shape[0], -1, HEADS, HEAD).transpose(1, 2)
        q, k, v = heads(self.q_proj(x)), heads(self.k_proj(x)), heads(self.v_proj(x))
        q, k = rotate(q, cos, sin), rotate(k, cos, sin)
        if past is not None:
            k, v = torch.cat((past[0], k), 2), torch.cat((past[1], v), 2)
        scores = q @ k.transpose(-1, -2) * HEAD ** -0.5 + mask
        out = (scores.softmax(-1) @ v).transpose(1, 2).reshape(x.shape[0], -1, WIDTH)
        return self.o_proj(out), torch.stack((k, v))


class Feed(nn.Module):
    def __init__(self):
        super().__init__()
        self.gate_proj = nn.Linear(WIDTH, FEED, bias=False)
        self.up_proj = nn.Linear(WIDTH, FEED, bias=False)
        self.down_proj = nn.Linear(FEED, WIDTH, bias=False)

    def forward(self, x):
        return self.down_proj(F.silu(self.gate_proj(x)) * self.up_proj(x))


class Layer(nn.Module):
    def __init__(self):
        super().__init__()
        self.attn_norm, self.attn, self.mlp_norm, self.mlp = Norm(), Attention(), Norm(), Feed()

    def forward(self, x, cos, sin, mask, past):
        out, cache = self.attn(self.attn_norm(x), cos, sin, mask, past)
        x = x + out
        return x + self.mlp(self.mlp_norm(x)), cache


class Lingoboard(nn.Module):
    """input_ids [batch, time] -> logits [batch, time, 3072]. With `past` [8, 2, batch, 8, before, 64], the ids are the
    ones after those positions; the second output is the new cache in the same shape."""

    def __init__(self):
        super().__init__()
        self.embed_tokens = nn.Embedding(VOCAB, WIDTH)
        self.layers = nn.ModuleList(Layer() for _ in range(LAYERS))
        self.norm = Norm()
        self.lm_head = nn.Linear(WIDTH, VOCAB, bias=False)
        self.lm_head.weight = self.embed_tokens.weight
        angles = torch.outer(torch.arange(MAX_LENGTH).float(), THETA ** (-torch.arange(0, HEAD, 2).float() / HEAD))
        self.register_buffer("cos", angles.cos(), persistent=False)
        self.register_buffer("sin", angles.sin(), persistent=False)
        self.register_buffer("mask", torch.full((MAX_LENGTH, MAX_LENGTH), -1e4).triu(1), persistent=False)

    def forward(self, input_ids, past):
        before, end = past.shape[4], past.shape[4] + input_ids.shape[1]
        cos, sin, mask = self.cos[before:end], self.sin[before:end], self.mask[before:end, :end]
        x = self.embed_tokens(input_ids)
        caches = []
        for i, layer in enumerate(self.layers):
            x, cache = layer(x, cos, sin, mask, past[i])
            caches.append(cache)
        return self.lm_head(self.norm(x)), torch.stack(caches)


def empty_cache(batch=1):
    return torch.zeros(LAYERS, 2, batch, HEADS, 0, HEAD)


def load(path):
    """The checkpoint holds only tensors and plain values, so weights_only=True reads it: never unpickle it otherwise."""
    checkpoint = torch.load(path, map_location="cpu", weights_only=True)
    model = Lingoboard()
    model.load_state_dict(checkpoint["model"], strict=True)
    assert torch.equal(checkpoint["model"]["lm_head.weight"], checkpoint["model"]["embed_tokens.weight"])
    return model.eval()
