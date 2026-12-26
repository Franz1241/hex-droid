#pragma once

#include <atomic>
#include <cstddef>
#include <mutex>
#include <stdexcept>

struct whisper_context;

// The one DSP session a process may have, in libhexnpu.so. It is opened once, by the first load, and never closed: the
// process ends instead (Process.killProcess, or Android's own kill), and the kernel ends the DSP's side before it takes the
// shared memory back. That is the only way ggml-hexagon's sessions end upstream (its registry is never deleted), the way
// every FastRPC client ends when its app is killed, and on Hexagon v75 the only thing that withdraws the DSP's power votes
// (htp_iface_stop does so from v79). Closing and opening again in one process is what both phone resets followed
// (benchmark/power.md), so nothing here can do it: there is no close, a second load is refused, and free frees nothing.
//
// No Android or ggml headers here: benchmark/npu-session-test.cpp runs these rules on the host.
namespace hex_npu {
// What WhisperNpu.state() returns. Only FRESH loads, only LOADED checks and decodes.
enum : int {
    FRESH = 0,      // nothing asked of the DSP yet
    LOADED = 1,     // the model is loaded and the session is open
    ENDED = 2,      // free was called: nothing more runs here
    FAILED = 3,     // a load, a check or a decode failed under ggml; the DSP answered, or is gone
    LOST = 4,       // the DSP stopped answering with work in its hands (driver.cpp): it may still be using the buffers
    NOT_WORKER = 5, // a load in a process that isn't the NPU's own (hexnpu.cpp)
};

// SpeechModel serializes whole dictations; this also holds at the JNI boundary. Cancellation and state() never wait on it.
inline std::mutex mutex;
inline whisper_context *owner = nullptr;
inline std::atomic<int> state{FRESH};

// With the lock held. Whether a load may start: once per process, whatever comes of it.
inline bool begin(bool worker) {
    int fresh = FRESH;
    return state.compare_exchange_strong(fresh, worker ? LOADED : NOT_WORKER) && worker;
}
// The load begun gave [ctx], or nothing.
inline void opened(whisper_context *ctx) {
    owner = ctx;
    if (!ctx) { int loaded = LOADED; state.compare_exchange_strong(loaded, FAILED); }
}
inline bool usable(const whisper_context *ctx) { return ctx && ctx == owner && state.load() == LOADED; }
// ggml gave up on something (the abort callback), from any thread. LOST stays LOST.
inline void fail() {
    int now = state.load();
    while (now != LOST && now != FAILED && !state.compare_exchange_weak(now, FAILED)) {}
}
inline void lose() { state.store(LOST); }
inline void end() { int loaded = LOADED; state.compare_exchange_strong(loaded, ENDED); }
// After either, the DSP may hold a batch, so nothing shared with it is unmapped or freed in this process: a decoding
// state that an exception is unwinding past is left as it is.
inline bool broken() { const int now = state.load(); return now == FAILED || now == LOST; }

// How long ggml-hexagon's wait for a batch may go unanswered, in waits of a second (htp-drv.h: DSPQUEUE_TIMEOUT). A DSP
// that died answers with an error at once. One that is only late is still computing on the shared buffers: its own wait
// for the NPU's memory is 10 s (htp/main.c, vtcm_acquire) and a throttled encode of large-v3 takes seconds, so the limit
// is well past both. The process that asked may be ended at any time before it; that is always safe.
inline constexpr int wait_limit = 60;
struct Waits {
    int expired = 0;
    // After each wait: whether to stop waiting for good.
    bool over(bool timed_out) {
        expired = timed_out ? expired + 1 : 0;
        return expired >= wait_limit;
    }
};

// Process guardrail, not a hardware limit. large-v3 peaked at 611 MiB of shared buffers, turbo at 550
// (benchmark/power.md). Count the actual rounded sizes once per rpcmem block, including the queue. A new
// block must fit before rpcmem_alloc2 or any DSP mapping, even on an exception path.
inline constexpr size_t budget = 768u * 1024 * 1024;
inline std::atomic<size_t> reserved{0};

class Reservation {
    const size_t bytes;
public:
    explicit Reservation(size_t size) : bytes(size) {
        size_t used = reserved.load();
        do {
            if (bytes > budget - used) throw std::runtime_error("Hex NPU buffer budget exceeded");
        } while (!reserved.compare_exchange_weak(used, used + bytes));
    }
    Reservation(const Reservation &) = delete;
    ~Reservation() { reserved.fetch_sub(bytes); }
};
}
