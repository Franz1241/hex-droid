// Whether the NPU's encoder works on this phone: each model reads one made-up sound, and 128 samples of what its encoder
// leaves for the decoder are compared with what the same file gives on a CPU (self-check.inc, written by
// benchmark/npu-reference.cpp). A driver that computes garbage, as Vulkan's did on this chip, shows at once. It takes one
// encode, which the first dictation would otherwise spend on setting the graph up.
#pragma once
#include <whisper.h>

#include <algorithm>
#include <cmath>
#include <iterator>
#include <memory>
#include <vector>

constexpr int kSamples = 128;

// Ten seconds of a voice-like tone: a gliding pitch and its harmonics, louder and softer like syllables.
inline std::vector<float> check_sound() {
    std::vector<float> sound(160000);
    double phase = 0;
    for (size_t i = 0; i < sound.size(); ++i) {
        const double t = i / 16000.0, pitch = 140 + 40 * std::sin(1.7 * t);
        phase += 2 * M_PI * pitch / 16000;
        double v = 0;
        for (int h = 1; h <= 20; ++h) {
            const double f = h * pitch, first = 500 + 250 * std::sin(5.1 * t), second = 1500 + 600 * std::sin(3.3 * t);
            v += std::sin(h * phase) * (std::exp(-std::pow((f - first) / 200, 2)) + 0.5 * std::exp(-std::pow((f - second) / 300, 2)));
        }
        sound[i] = static_cast<float>(0.12 * v * std::max(0.0, std::sin(2 * M_PI * 2.2 * t)));
    }
    return sound;
}

// [window] in 20 ms frames, 0 for the full 30 s. False when an encode failed. When [keep] says so as this returns or
// throws, the state is left as it is: the NPU may still be using its buffers (session.h).
inline bool check_encode(whisper_context *ctx, int threads, int window, float (&out)[kSamples], bool (*keep)() = nullptr) {
    std::unique_ptr<whisper_state, decltype(&whisper_free_state)> state(whisper_init_state(ctx), whisper_free_state);
    if (!state) return false;
    struct Kept { // after [state], so it runs first
        std::unique_ptr<whisper_state, decltype(&whisper_free_state)> &state;
        bool (*keep)();
        ~Kept() { if (keep && keep()) (void)state.release(); }
    } kept{state, keep};
    auto params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.n_threads = threads;
    params.audio_ctx = window;
    params.language = "en";
    params.no_timestamps = params.single_segment = true;
    params.max_tokens = 1;
    params.temperature_inc = 0;
    params.print_progress = false;
    const auto sound = check_sound();
    return whisper_full_with_state(ctx, state.get(), params, sound.data(), static_cast<int>(sound.size())) == 0 &&
        hex_whisper_state_encoded(ctx, state.get(), out, kSamples);
}

// How alike two runs are: 1 the same, near 0 unrelated, 0 with anything that isn't a number.
inline float alike(const float *a, const float *b) {
    double ab = 0, aa = 0, bb = 0;
    for (int i = 0; i < kSamples; ++i) { ab += a[i] * b[i]; aa += a[i] * a[i]; bb += b[i] * b[i]; }
    const double r = aa > 0 && bb > 0 ? ab / std::sqrt(aa * bb) : 0;
    return std::isfinite(r) ? static_cast<float>(r) : 0;
}
