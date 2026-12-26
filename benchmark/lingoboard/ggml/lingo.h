// Lingoboard on ggml, the library Hex already links for speech: a reference for a JNI port, not part of the app.
#pragma once
#include "ggml-alloc.h"
#include "ggml-backend.h"
#include "ggml-cpu.h"
#include "ggml.h"
#include "gguf.h"

#include <cmath>
#include <cstdint>
#include <cstdio>
#include <string>
#include <vector>

class Lingo {
    static constexpr int LAYERS = 8, HEADS = 8, WIDTH = 512, HEAD = 64, VOCAB = 3072;
    struct Layer { ggml_tensor *attn_norm, *q, *k, *v, *o, *mlp_norm, *gate, *up, *down; };
    ggml_context *weights = nullptr;
    gguf_context *file = nullptr;
    ggml_backend_t cpu = nullptr;
    ggml_gallocr_t memory = nullptr;
    ggml_tensor *embed = nullptr, *norm = nullptr;
    std::vector<Layer> layers;
    std::vector<float> pastK[LAYERS], pastV[LAYERS]; // [HEAD, HEADS, cached] of the context
    int cached = 0;

    static ggml_tensor *rms(ggml_context *c, ggml_tensor *x, ggml_tensor *w) { return ggml_mul(c, ggml_rms_norm(c, x, 1e-5f), w); }

public:
    static constexpr int vocabulary = VOCAB;

    explicit Lingo(const char *path, int threads) {
        gguf_init_params params = {false, &weights};
        file = gguf_init_from_file(path, params);
        if (!file) return;
        auto get = [&](const std::string &name) { return ggml_get_tensor(weights, name.c_str()); };
        embed = get("embed_tokens.weight"); norm = get("norm.weight");
        for (int i = 0; i < LAYERS; i++) {
            const std::string p = "layers." + std::to_string(i) + ".";
            layers.push_back({get(p + "attn_norm.weight"), get(p + "attn.q_proj.weight"), get(p + "attn.k_proj.weight"),
                get(p + "attn.v_proj.weight"), get(p + "attn.o_proj.weight"), get(p + "mlp_norm.weight"),
                get(p + "mlp.gate_proj.weight"), get(p + "mlp.up_proj.weight"), get(p + "mlp.down_proj.weight")});
        }
        cpu = ggml_backend_cpu_init();
        ggml_backend_cpu_set_n_threads(cpu, threads);
        memory = ggml_gallocr_new(ggml_backend_get_default_buffer_type(cpu));
    }
    ~Lingo() {
        if (memory) ggml_gallocr_free(memory);
        if (cpu) ggml_backend_free(cpu);
        if (file) gguf_free(file);
        if (weights) ggml_free(weights);
    }
    bool ready() const { return file != nullptr; }

    /// Runs `batch` rows of `length` tokens after the kept context (none when `keep`), writing [batch, length, VOCAB]
    /// logits. `keep` makes this one row the context of the calls after it.
    bool run(const int32_t *tokens, int batch, int length, bool keep, std::vector<float> &logits) {
        const int before = keep ? 0 : cached, total = before + length;
        std::vector<uint8_t> scratch(ggml_tensor_overhead() * 1024 + ggml_graph_overhead());
        ggml_context *c = ggml_init({scratch.size(), scratch.data(), true});
        ggml_tensor *ids = ggml_new_tensor_1d(c, GGML_TYPE_I32, batch * length), *at = ggml_new_tensor_1d(c, GGML_TYPE_I32, length);
        ggml_tensor *mask = ggml_new_tensor_2d(c, GGML_TYPE_F32, total, length);
        for (auto *t : {ids, at, mask}) ggml_set_input(t);
        std::vector<ggml_tensor *> oldK, oldV, newK, newV;
        ggml_tensor *x = ggml_get_rows(c, embed, ids);
        for (auto &l : layers) {
            auto *n = rms(c, x, l.attn_norm);
            auto heads = [&](ggml_tensor *w) { return ggml_reshape_4d(c, ggml_mul_mat(c, w, n), HEAD, HEADS, length, batch); };
            auto turn = [&](ggml_tensor *t) { return ggml_rope_ext(c, t, at, nullptr, HEAD, GGML_ROPE_TYPE_NEOX, 0, 10000.f, 1.f, 0.f, 1.f, 0.f, 0.f); };
            auto *q = turn(heads(l.q)), *k = turn(heads(l.k)), *v = heads(l.v);
            if (keep) {
                newK.push_back(k = ggml_cont(c, k)); newV.push_back(v = ggml_cont(c, v));
                ggml_set_output(k); ggml_set_output(v);
            } else if (before) {
                auto past = [&](std::vector<ggml_tensor *> &list, ggml_tensor *now) {
                    auto *t = ggml_new_tensor_3d(c, GGML_TYPE_F32, HEAD, HEADS, before);
                    ggml_set_input(t); list.push_back(t);
                    return ggml_concat(c, ggml_repeat_4d(c, t, HEAD, HEADS, before, batch), now, 2);
                };
                k = past(oldK, k); v = past(oldV, v);
            }
            auto *scores = ggml_mul_mat(c, ggml_permute(c, k, 0, 2, 1, 3), ggml_permute(c, q, 0, 2, 1, 3));
            scores = ggml_soft_max_ext(c, scores, mask, 1.f / std::sqrt(float(HEAD)), 0.f);
            auto *mixed = ggml_mul_mat(c, ggml_cont(c, ggml_permute(c, v, 1, 2, 0, 3)), scores);
            mixed = ggml_cont_2d(c, ggml_permute(c, mixed, 0, 2, 1, 3), WIDTH, length * batch);
            x = ggml_add(c, x, ggml_mul_mat(c, l.o, mixed));
            n = rms(c, x, l.mlp_norm);
            x = ggml_add(c, x, ggml_mul_mat(c, l.down, ggml_mul(c, ggml_silu(c, ggml_mul_mat(c, l.gate, n)), ggml_mul_mat(c, l.up, n))));
        }
        auto *out = ggml_mul_mat(c, embed, rms(c, x, norm));
        ggml_set_output(out);
        auto *graph = ggml_new_graph(c);
        ggml_build_forward_expand(graph, out);
        bool ok = ggml_gallocr_alloc_graph(memory, graph);
        if (ok) {
            std::vector<int32_t> positions(length);
            std::vector<float> hide(size_t(total) * length, 0.f);
            for (int i = 0; i < length; i++) {
                positions[i] = before + i;
                for (int j = before + i + 1; j < total; j++) hide[size_t(i) * total + j] = -INFINITY;
            }
            ggml_backend_tensor_set(ids, tokens, 0, ggml_nbytes(ids));
            ggml_backend_tensor_set(at, positions.data(), 0, ggml_nbytes(at));
            ggml_backend_tensor_set(mask, hide.data(), 0, ggml_nbytes(mask));
            for (size_t i = 0; i < oldK.size(); i++) {
                ggml_backend_tensor_set(oldK[i], pastK[i].data(), 0, ggml_nbytes(oldK[i]));
                ggml_backend_tensor_set(oldV[i], pastV[i].data(), 0, ggml_nbytes(oldV[i]));
            }
            ok = ggml_backend_graph_compute(cpu, graph) == GGML_STATUS_SUCCESS;
        }
        if (ok) {
            logits.resize(size_t(batch) * length * VOCAB);
            ggml_backend_tensor_get(out, logits.data(), 0, ggml_nbytes(out));
            for (size_t i = 0; i < newK.size(); i++) {
                pastK[i].resize(ggml_nelements(newK[i])); pastV[i].resize(ggml_nelements(newV[i]));
                ggml_backend_tensor_get(newK[i], pastK[i].data(), 0, ggml_nbytes(newK[i]));
                ggml_backend_tensor_get(newV[i], pastV[i].data(), 0, ggml_nbytes(newV[i]));
            }
            if (keep) cached = length;
        }
        ggml_free(c);
        return ok;
    }
};
