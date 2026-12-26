// Stands in for ggml-hexagon's htp-drv.cpp, which loads libcdsprpc.so (Qualcomm's FastRPC library, part of the phone) with
// dlopen: libhexnpu.so is linked to it instead, so a phone without it simply can't load libhexnpu.so and nothing in the app
// opens a library from a path. Everything the phone's library exports is called as it is; only the calls below differ.
#include <cstdint>
#include <cstdlib>

#include "htp-drv.h"

#include <domain.h>

#include "session.h"

extern "C" {
#pragma weak dspqueue_read_noblock

// Calls ggml-hexagon.cpp makes under these names (CMakeLists.txt renames them there).
void *hex_rpcmem_alloc2(int heap, uint32_t flags, size_t size) {
    return rpcmem_alloc2 ? rpcmem_alloc2(heap, flags, size) : rpcmem_alloc(heap, flags, static_cast<int>(size));
}

int hex_remote_system_request(system_req_payload *request) {
    return remote_system_request ? remote_system_request(request) : AEE_EUNSUPPORTEDAPI;
}

// ggml-hexagon waits for the DSP without end. After session.h's limit of waits without an answer the session is LOST and
// the wait is reported as a failure, which ends the load's check or the dictation's NPU run. The DSP may still be at work
// then, so from here on this process unmaps and frees nothing it shares with it, and is ended by whoever asked.
AEEResult hex_dspqueue_read(dspqueue_t queue, uint32_t *flags, uint32_t max_buffers, uint32_t *buffers_read,
                            struct dspqueue_buffer *buffers, uint32_t max_length, uint32_t *length, uint8_t *message,
                            uint32_t timeout_us) {
    static thread_local hex_npu::Waits waits;
#ifdef HEX_NPU_FAULTS
    // benchmark/ builds only. HEX_NPU_FAIL_AFTER acts out a DSP that is gone after so many reads; HEX_NPU_SILENT_AFTER one
    // that is alive and never answers again: its waits end at once here, where the phone's take a second each.
    static int left = getenv("HEX_NPU_FAIL_AFTER") ? atoi(getenv("HEX_NPU_FAIL_AFTER")) : -1;
    if (left == 0) return AEE_ECONNRESET;
    if (left > 0) --left;
    static int heard = getenv("HEX_NPU_SILENT_AFTER") ? atoi(getenv("HEX_NPU_SILENT_AFTER")) : -1;
    if (heard == 0) {
        if (timeout_us == 0) return AEE_EWOULDBLOCK;
        if (!waits.over(true)) return AEE_EEXPIRED;
        hex_npu::lose();
        return AEE_EFAILED;
    }
    if (heard > 0) --heard;
#endif
    const AEEResult err = timeout_us == 0 && dspqueue_read_noblock
        ? dspqueue_read_noblock(queue, flags, max_buffers, buffers_read, buffers, max_length, length, message)
        : dspqueue_read(queue, flags, max_buffers, buffers_read, buffers, max_length, length, message, timeout_us);
    if (timeout_us == 0) return err;
    if (!waits.over(err == AEE_EEXPIRED)) return err;
    hex_npu::lose();
    return AEE_EFAILED;
}

int htpdrv_init(void) { return AEE_SUCCESS; }

bool htpdrv_has_read_noblock(void) { return dspqueue_read_noblock != nullptr; }

domain *htpdrv_get_domain(int id) {
    for (auto &known : supported_domains) if (known.id == id) return &known;
    return nullptr;
}

// The Hexagon version of the phone's compute DSP: 75 for a Snapdragon 8 Gen 3.
int htpdrv_get_arch(int domain, int *arch) {
    if (!remote_handle_control) return AEE_EUNSUPPORTEDAPI;
    remote_dsp_capability asked{};
    asked.domain = static_cast<uint32_t>(domain);
    asked.attribute_ID = ARCH_VER;
    const int err = remote_handle_control(DSPRPC_GET_DSP_INFO, &asked, sizeof(asked));
    if (err != AEE_SUCCESS) return err;
    const uint32_t version = asked.capability & 0xff;
    *arch = static_cast<int>((version >> 4) * 10 + (version & 0x0f));
    return AEE_SUCCESS;
}
}

// The folder with libggml-htp-v75.so, which WhisperNpu.prepare names.
std::string htp_lib_dir() {
    const char *folder = getenv("GGML_HEXAGON_LIBHTP_DIR");
    if (!folder || !*folder) return {};
    std::string path = folder;
    if (path.back() != '/') path += '/';
    return path;
}

// Qualcomm's published headers lack this request. The path in the library's URI, then ADSP_LIBRARY_PATH, do without it.
int htpdrv_set_dsp_search_path(int, const std::string &, const char *) { return AEE_EUNSUPPORTEDAPI; }

void htpdrv_set_dsp_env_path(const std::string &path, const char *) {
    for (const char *name : {"ADSP_LIBRARY_PATH", "CDSP_LIBRARY_PATH"}) setenv(name, path.c_str(), 1);
}
