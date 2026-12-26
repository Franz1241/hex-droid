// lingo MODEL.gguf THREADS < token lines > logits   each line's logits as float32: its first half as the context, the rest
//                                                    after it in a batch of two, whose second row is the one written
// lingo MODEL.gguf THREADS bench                     the latencies latency.py measures, single process
#include "lingo.h"
#include <algorithm>
#include <chrono>
#include <iostream>
#include <sstream>
#include <sys/resource.h>

static double now() { return std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now().time_since_epoch()).count(); }

int main(int argc, char **argv) {
    if (argc < 3) return 2;
    ggml_log_set([](ggml_log_level, const char *, void *) {}, nullptr);
    const double start = now();
    Lingo lingo(argv[1], atoi(argv[2]));
    if (!lingo.ready()) return 1;
    const double load = now() - start;
    std::vector<float> logits;
    if (argc > 3) {
        auto time = [&](const char *what, int batch, int length, int context) {
            std::vector<int32_t> ids(size_t(batch) * length), first(std::max(context, 1));
            for (size_t i = 0; i < ids.size(); i++) ids[i] = 11 + int(i * 397 % 3000);
            for (size_t i = 0; i < first.size(); i++) first[i] = 11 + int(i * 631 % 3000);
            if (context) lingo.run(first.data(), 1, context, true, logits);
            std::vector<double> times;
            for (int i = 0; i < 210; i++) {
                const double t = now();
                lingo.run(ids.data(), batch, length, !context, logits);
                if (i >= 10) times.push_back(now() - t);
            }
            std::sort(times.begin(), times.end());
            printf("| %s | %d x %d (+%d) | %.2f / %.2f |\n", what, batch, length, context, times[100], times[190]);
        };
        printf("| Session load | | %.0f |\n", load);
        time("prefix after a space", 1, 8, 0);
        time("prefix after a space", 1, 24, 0);
        time("one more context word", 1, 2, 20);
        time("8 candidates, 2 tokens", 8, 2, 20);
        time("8 candidates, 4 tokens", 8, 4, 20);
        time("12 candidates, 4 tokens", 12, 4, 20);
        time("20 completions, 3 tokens", 20, 3, 20);
        rusage usage;
        getrusage(RUSAGE_SELF, &usage);
#ifdef __APPLE__
        printf("| Peak memory of the process, MB | | %.0f |\n", usage.ru_maxrss / 1e6);
#else
        printf("| Peak memory of the process, MB | | %.0f |\n", usage.ru_maxrss / 1e3);
#endif
        return 0;
    }
    for (std::string line; std::getline(std::cin, line);) {
        std::istringstream in(line);
        std::vector<int32_t> ids((std::istream_iterator<int32_t>(in)), {});
        const int cut = std::max<int>(1, int(ids.size()) / 2), rest = int(ids.size()) - cut;
        if (!lingo.run(ids.data(), 1, cut, true, logits)) return 1;
        fwrite(logits.data(), 4, logits.size(), stdout);
        if (!rest) continue;
        std::vector<int32_t> twice(ids.begin() + cut, ids.end());
        twice.insert(twice.end(), ids.begin() + cut, ids.end());
        if (!lingo.run(twice.data(), 2, rest, false, logits)) return 1;
        fwrite(logits.data() + logits.size() / 2, 4, logits.size() / 2, stdout);
    }
}
