// Phone benchmark of the app's decode on whichever ggml backend this binary was built with (acceleration.md).
//   accel <model.bin> <threads> <list> [key=value ...]
// list: "id lang [prompt]" per line; wavs/<id>.wav, PCM16 mono 16 kHz, 44-byte header.
// keys: window=app|full  mask=<hex of cores, 0 none>  gpu=0|1  dev=<n>  flash=0|1  repeat=<n>  candidates=es,en
// Built with -DHEX_NPU_FAULTS (and npu/driver.cpp with it), HEX_NPU_FAIL_AFTER=<reads> acts out a DSP that is gone and
// HEX_NPU_SILENT_AFTER=<reads> one that never answers again. The decode must then fail, and freeing its state and the
// model must unmap nothing: "kept" is printed and the exit code is 0, "FREED" and 6 if any shared memory went.
#include <ggml-backend.h>
#include <ggml-cpu.h>
#include <whisper.h>
#ifdef HEX_NPU_FAULTS
#include <session.h>
#include <stdexcept>
#include <unistd.h>
#endif
#include <sched.h>
#include <sys/resource.h>
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <ctime>
#include <fstream>
#include <map>
#include <sstream>
#include <string>
#include <vector>
static double ms(clockid_t c = CLOCK_MONOTONIC) { timespec t{}; clock_gettime(c, &t); return t.tv_sec * 1000.0 + t.tv_nsec / 1e6; }
static long status_kib(const char *key) {
    std::ifstream f("/proc/self/status"); std::string l;
    while (std::getline(f, l)) if (!l.rfind(key, 0)) return atol(l.c_str() + strlen(key) + 1);
    return -1;
}
// Memory shared with the NPU or GPU isn't in VmRSS: the sizes of this process's dma-buf and device mappings.
static long device_mib() {
    std::ifstream f("/proc/self/maps"); std::string l; unsigned long long sum = 0;
    while (std::getline(f, l)) if (l.find("dmabuf") != l.npos || l.find("kgsl") != l.npos) { unsigned long long a, b; if (sscanf(l.c_str(), "%llx-%llx", &a, &b) == 2) sum += b - a; }
    return static_cast<long>(sum >> 20);
}
static std::string caps() { std::string r; for (int c : {2, 5, 7}) { std::ifstream f("/sys/devices/system/cpu/cpu" + std::to_string(c) + "/cpufreq/scaling_max_freq"); long k = 0; f >> k; r += (r.empty() ? "" : "/") + std::to_string(k / 100000); } return r; }
static int choose(const float *p, int n, void *) { return static_cast<int>(std::max_element(p, p + n) - p); }
int main(int argc, char **argv) {
    if (argc < 4) return 2;
    std::map<std::string, std::string> o{{"window", "full"}, {"mask", "0"}, {"gpu", "0"}, {"dev", "0"}, {"flash", "1"}, {"repeat", "1"}, {"candidates", ""}, {"pause", "0"}, {"deccpu", "0"}};
    for (int i = 4; i < argc; ++i) { std::string a = argv[i]; auto e = a.find('='); if (e == a.npos) return 2; o[a.substr(0, e)] = a.substr(e + 1); }
    const int threads = atoi(argv[2]);
    const uint64_t mask = strtoull(o["mask"].c_str(), nullptr, 16);
    if (!getenv("ACCEL_LOG")) whisper_log_set([](ggml_log_level l, const char *t, void *) { if (l >= GGML_LOG_LEVEL_WARN && l != GGML_LOG_LEVEL_CONT) fputs(t, stderr); }, nullptr);
    if (mask) { cpu_set_t s; CPU_ZERO(&s); for (int c = 0; c < 64; ++c) if (mask >> c & 1) CPU_SET(c, &s); if (sched_setaffinity(0, sizeof s, &s)) perror("affinity"); }
#ifdef HEX_NPU_FAULTS
    ggml_set_abort_callback([](const char *m) { hex_npu::fail(); fprintf(stderr, "abort: %s\n", m); throw std::runtime_error(m); });
#endif
    auto cp = whisper_context_default_params(); cp.use_gpu = o["gpu"] == "1"; cp.gpu_device = atoi(o["dev"].c_str()); cp.flash_attn = o["flash"] == "1";
#ifdef HEX_DECCPU
    cp.hex_decoder_on_cpu = o["deccpu"] == "1";
#endif
    const double t0 = ms();
    auto ctx = whisper_init_from_file_with_params_no_state(argv[1], cp);
    if (!ctx) return 3;
    const double load = ms() - t0;
    auto tp = ggml_threadpool_params_default(threads);
    for (int c = 0; c < 64; ++c) if (mask >> c & 1) tp.cpumask[c] = true;
    tp.paused = true;
    auto pool = ggml_threadpool_new(&tp);
    printf("id\twall\tinit\tmel_other\tencode\tdecode\ttokens\tcpu\tload\thwm_mib\trss_mib\tdev_mib\tlang\tcaps\ttext\n");
    for (int r = 0; r < atoi(o["repeat"].c_str()); ++r) {
        std::ifstream list(argv[3]); std::string line;
        while (std::getline(list, line)) {
            std::istringstream f(line); std::string id, lang, prompt; if (!(f >> id >> lang)) continue; std::getline(f >> std::ws, prompt);
            std::ifstream w("wavs/" + id + ".wav", std::ios::binary); char h[44]; w.read(h, 44); if (!w) { fprintf(stderr, "no %s\n", id.c_str()); return 4; }
            std::vector<char> raw((std::istreambuf_iterator<char>(w)), {}); std::vector<float> pcm(raw.size() / 2);
            for (size_t i = 0; i < pcm.size(); ++i) pcm[i] = reinterpret_cast<int16_t *>(raw.data())[i] / 32768.0f;
            const int count = static_cast<int>(pcm.size());
            if (int s = atoi(o["pause"].c_str())) { ggml_threadpool_pause(pool); timespec z{s, 0}; nanosleep(&z, nullptr); }
            const std::string cap = caps();
            const double wall = ms(), cpu = ms(CLOCK_PROCESS_CPUTIME_ID);
            auto p = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
            p.n_threads = threads; p.language = lang.c_str(); if (!prompt.empty()) p.initial_prompt = prompt.c_str();
            if (o["window"] == "app") {
                const int speech = static_cast<int>(std::ceil(count * 50.0 / 16000));
                const int frames = count <= 8 * 16000 ? std::min(512, (speech + 192 + 63) / 64 * 64) : (speech + 640 + 63) / 64 * 64;
                if (frames < 1500) p.audio_ctx = frames;
            } else if (o["window"] != "full") p.audio_ctx = atoi(o["window"].c_str());
            p.max_tokens = std::min(220, static_cast<int>(std::ceil(std::min(count, 30 * 16000) * 15.0 / 16000)) + 16);
            p.greedy.best_of = 1; p.temperature = -0.8f; p.temperature_inc = 1.0f; p.no_context = true; p.no_timestamps = count <= 30 * 16000;
            p.print_progress = p.print_realtime = p.print_timestamps = p.print_special = false; p.suppress_nst = true;
            auto st = whisper_init_state(ctx); if (!st) return 5;
            const double init = ms() - wall;
            hex_whisper_state_set_threadpool(st, pool);
            std::vector<int> ids, of; std::string all = o["candidates"] + ",";
            for (size_t at = 0, c; o["candidates"].size() && (c = all.find(',', at)) != all.npos; at = c + 1) { ids.push_back(whisper_lang_id(all.substr(at, c - at).c_str())); of.push_back(static_cast<int>(of.size())); }
            if (ids.size() > 1) hex_whisper_state_set_languages(st, ids.data(), of.data(), static_cast<int>(ids.size()), choose, nullptr, -1);
#ifdef HEX_NPU_FAULTS
            int rc = -1;
            try { rc = whisper_full_with_state(ctx, st, p, pcm.data(), count); } catch (const std::exception &) {}
            if (hex_npu::broken()) {
                // What the app never does after a failure, done here to see that the backend refuses: both frees must
                // leave every buffer shared with the DSP mapped. The process's end is what takes them back.
                const long before = device_mib();
                whisper_free_state(st); whisper_free(ctx);
                const long after = device_mib();
                printf("%s\tstate %d\trc %d\tshared %ld MiB before the frees, %ld after\t%s\n", id.c_str(), hex_npu::state.load(), rc, before, after,
                       before > 0 && after == before ? "kept" : "FREED");
                fflush(stdout);
                _exit(before > 0 && after == before ? 0 : 6);
            }
#else
            const int rc = whisper_full_with_state(ctx, st, p, pcm.data(), count);
#endif
            whisper_timings t{}; hex_whisper_state_timings(st, &t);
            std::string text; int tokens = 0;
            for (int i = 0; i < whisper_full_n_segments_from_state(st); ++i) { text += whisper_full_get_segment_text_from_state(st, i); tokens += whisper_full_n_tokens_from_state(st, i); }
            const std::string heard = whisper_lang_str(whisper_full_lang_id_from_state(st));
            const long dev = device_mib();
            whisper_free_state(st);
            ggml_threadpool_pause(pool);
            const double total = ms() - wall, dec = t.decode_ms + t.batchd_ms + t.prompt_ms;
            for (char &c : text) if (c == '\t' || c == '\n') c = ' ';
            printf("%s\t%.0f\t%.0f\t%.0f\t%.0f\t%.0f\t%d\t%.0f\t%.0f\t%ld\t%ld\t%ld\t%s\t%s>%s\t%s%s\n", id.c_str(), total, init, total - init - t.encode_ms - dec, t.encode_ms, dec, tokens,
                   ms(CLOCK_PROCESS_CPUTIME_ID) - cpu, load, status_kib("VmHWM:") / 1024, status_kib("VmRSS:") / 1024, dev, heard.c_str(), cap.c_str(), caps().c_str(), rc ? "[FAILED]" : "", text.c_str());
            fflush(stdout);
        }
    }
    ggml_threadpool_free(pool); whisper_free(ctx);
}
