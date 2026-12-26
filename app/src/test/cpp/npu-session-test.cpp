// Host test. c++ -std=c++17 -pthread app/src/test/cpp/npu-session-test.cpp -o /tmp/hex-session-test
#include "../../main/cpp/npu/session.h"

#include <cassert>
#include <future>
#include <limits>

struct whisper_context {};

int main() {
    using namespace hex_npu;
    assert(reserved.load() == 0);
    {
        Reservation a(550u * 1024 * 1024);
        assert(reserved.load() == 550u * 1024 * 1024);
        Reservation b(budget - reserved.load());
        for (size_t extra : {size_t(1), std::numeric_limits<size_t>::max()}) {
            try {
                Reservation over(extra);
                assert(false);
            } catch (const std::runtime_error &) {}
            assert(reserved == budget);
        }
    }
    try {
        Reservation a(budget);
        throw std::runtime_error("simulated rpcmem failure");
    } catch (const std::runtime_error &) {}
    assert(reserved.load() == 0);

    whisper_context live;
    std::unique_lock<std::mutex> hold(hex_npu::mutex);
    assert(begin(true));
    opened(&live);
    assert(usable(&live));
    assert(!begin(true));
    auto another = std::async(std::launch::async, [] {
        std::lock_guard<std::mutex> wait(hex_npu::mutex);
        return begin(true);
    });
    // A second load queued behind a failed call must never reuse this process.
    fail();
    end();
    assert(broken() && !usable(&live));
    assert(owner == &live);
    hold.unlock();
    assert(!another.get());
}
