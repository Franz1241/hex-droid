// Prints one row of app/src/main/cpp/npu/self-check.inc: what a model's encoder gives for the self-check's sound.
//   npu-reference <model.bin> <window: 512 for small, 0 for the large ones> <gpu: 0|1>
#include <ggml.h>
#include "self-check.h"
#include <cstdio>
#include <cstdlib>
#include <stdexcept>
#include "self-check.inc"
int main(int argc, char **argv) {
    if (argc < 4) return 2;
    whisper_log_set([](ggml_log_level l, const char *t, void *) { if (l >= GGML_LOG_LEVEL_WARN && l != GGML_LOG_LEVEL_CONT) fputs(t, stderr); }, nullptr);
    ggml_set_abort_callback([](const char *m) { throw std::runtime_error(m); });
    auto params = whisper_context_default_params();
    params.use_gpu = params.hex_decoder_on_cpu = argv[3][0] == '1';
    try {
        auto ctx = whisper_init_from_file_with_params_no_state(argv[1], params);
        if (!ctx) return 3;
        float got[kSamples];
        bool ok = false;
        try { ok = check_encode(ctx, 4, atoi(argv[2]), got); } catch (const std::exception &e) { fprintf(stderr, "threw: %s\n", e.what()); }
        if (ok) {
            for (float v : got) printf("%.3g,", v);
            printf("\n");
            for (const auto &row : kExpected) fprintf(stderr, "alike %.5f\n", alike(got, row));
        }
        whisper_free(ctx);
    } catch (const std::exception &e) { fprintf(stderr, "threw outside: %s\n", e.what()); return 4; }
    fprintf(stderr, "ended\n");
}
