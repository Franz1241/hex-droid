// The rules of the NPU's one session per process (app/src/main/cpp/npu/session.h), on the host:
//   c++ -std=c++17 -Wall -Wextra -Iapp/src/main/cpp/npu benchmark/npu-session-test.cpp -o /tmp/npu-session-test && /tmp/npu-session-test
// Each case runs in a process of its own, as the rules are per process. benchmark/accel.cpp acts the same failures out
// on a phone's DSP.
#include "session.h"

#include <sys/wait.h>
#include <unistd.h>

#include <cstdio>
#include <cstdlib>

using namespace hex_npu;

#define CHECK(what) do { if (!(what)) { fprintf(stderr, "%s:%d: %s\n", __FILE__, __LINE__, #what); _exit(1); } } while (0)

static whisper_context *model() { static char some; return reinterpret_cast<whisper_context *>(&some); }

static void loads_once() {
    CHECK(state.load() == FRESH && !usable(model()));
    CHECK(begin(true));
    CHECK(!usable(model())); // not before the load gave a context
    opened(model());
    CHECK(state.load() == LOADED && usable(model()) && !usable(nullptr) && !broken());
    CHECK(!begin(true)); // a second model, or the same one again
    CHECK(state.load() == LOADED && usable(model()));
}

static void free_ends_it_for_good() {
    CHECK(begin(true));
    opened(model());
    end();
    CHECK(state.load() == ENDED && !usable(model()) && !broken());
    CHECK(!begin(true)); // no reopening
    end();
    CHECK(state.load() == ENDED);
}

static void failed_load_is_not_tried_again() {
    CHECK(begin(true));
    opened(nullptr);
    CHECK(state.load() == FAILED && broken() && !usable(model()));
    CHECK(!begin(true));
}

static void only_the_worker_loads() {
    CHECK(!begin(false));
    CHECK(state.load() == NOT_WORKER && !broken());
    CHECK(!begin(true)); // nor later
}

static void failure_keeps_what_is_shared() {
    CHECK(begin(true));
    opened(model());
    fail();
    CHECK(state.load() == FAILED && broken() && !usable(model()));
    end(); // free after a failure changes nothing
    CHECK(state.load() == FAILED && !begin(true));
}

static void lost_stays_lost() {
    CHECK(begin(true));
    opened(model());
    lose();
    CHECK(state.load() == LOST && broken() && !usable(model()));
    fail(); // ggml's abort follows the lost wait
    end();
    CHECK(state.load() == LOST && !begin(true));
}

static void abort_during_load() {
    CHECK(begin(true));
    fail(); // the session failed to open under ggml
    opened(nullptr);
    CHECK(state.load() == FAILED);
}

static void waits_a_minute_of_silence() {
    Waits waits;
    for (int i = 1; i < wait_limit; ++i) CHECK(!waits.over(true));
    CHECK(!waits.over(false)); // an answer, or an error, starts the count again
    for (int i = 1; i < wait_limit; ++i) CHECK(!waits.over(true));
    CHECK(waits.over(true));
    CHECK(waits.over(true)); // and stays over while the silence lasts
    CHECK(wait_limit >= 30 && wait_limit <= 70); // past the DSP's own 10 s wait, under NpuService's 75 s watchdog
}

static void memory_is_bounded() {
    CHECK(reserved.load() == 0);
    {
        Reservation model(611u * 1024 * 1024); // large-v3's peak
        CHECK(reserved.load() == 611u * 1024 * 1024);
        bool refused = false;
        try { Reservation more(200u * 1024 * 1024); } catch (const std::runtime_error &) { refused = true; }
        CHECK(refused && reserved.load() == 611u * 1024 * 1024);
        Reservation state(100u * 1024 * 1024);
    }
    CHECK(reserved.load() == 0);
}

int main() {
    void (*cases[])() = {loads_once, free_ends_it_for_good, failed_load_is_not_tried_again, only_the_worker_loads,
                         failure_keeps_what_is_shared, lost_stays_lost, abort_during_load, waits_a_minute_of_silence,
                         memory_is_bounded};
    int failed = 0;
    for (auto run : cases) {
        const pid_t child = fork();
        if (child == 0) { run(); _exit(0); }
        int status = 0;
        waitpid(child, &status, 0);
        if (!WIFEXITED(status) || WEXITSTATUS(status) != 0) ++failed;
    }
    printf("%d of %zu failed\n", failed, sizeof(cases) / sizeof(*cases));
    return failed != 0;
}
