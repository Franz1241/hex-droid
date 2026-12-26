// The phone's side of htp_iface.h: every call is one FastRPC invoke whose arguments travel as one struct. The layouts are
// what the IDL compiler gives (the arguments in order, naturally aligned) and what the prebuilt libggml-htp-v75.so reads;
// a method is numbered from 2 in the IDL's order.
#include "htp_iface.h"
#include <string.h>

#define IN(method) REMOTE_SCALARS_MAKEX(0, method, 1, 0, 0, 0)
#define OUT(method) REMOTE_SCALARS_MAKEX(0, method, 0, 1, 0, 0)

static AEEResult call(remote_handle64 h, uint32_t scalars, void *args, size_t size) {
    remote_arg arg;
    memset(&arg, 0, sizeof(arg));
    arg.buf.pv = args;
    arg.buf.nLen = size;
    return remote_handle64_invoke(h, scalars, &arg);
}

AEEResult htp_iface_open(const char *uri, remote_handle64 *h) { return remote_handle64_open(uri, h); }
AEEResult htp_iface_close(remote_handle64 h) { return remote_handle64_close(h); }

AEEResult htp_iface_start(remote_handle64 h, uint32_t sess_id, uint64_t dsp_queue_id, uint32_t n_hvx, uint32_t n_hmx,
                          uint64_t vtcm_size, uint64_t max_vmem, uint32_t power_mode) {
    struct { uint32_t sess_id, pad; uint64_t queue; uint32_t n_hvx, n_hmx; uint64_t vtcm, vmem; uint32_t power, end; } in =
        {sess_id, 0, dsp_queue_id, n_hvx, n_hmx, vtcm_size, max_vmem, power_mode, 0};
    _Static_assert(sizeof(in) == 48, "start");
    return call(h, IN(2), &in, sizeof(in));
}

AEEResult htp_iface_stop(remote_handle64 h) { return remote_handle64_invoke(h, REMOTE_SCALARS_MAKEX(0, 3, 0, 0, 0, 0), NULL); }

AEEResult htp_iface_mmap(remote_handle64 h, uint32_t fd, uint64_t size) {
    struct { uint32_t fd, pad; uint64_t size; } in = {fd, 0, size};
    return call(h, IN(4), &in, sizeof(in));
}

AEEResult htp_iface_munmap(remote_handle64 h, uint32_t fd) { return call(h, IN(5), &fd, sizeof(fd)); }

AEEResult htp_iface_profiler(remote_handle64 h, uint32_t mode, const struct htp_iface_pmu_conf *pmu) {
    struct { uint32_t mode; struct htp_iface_pmu_conf pmu; } in = {mode, *pmu};
    return call(h, IN(6), &in, sizeof(in));
}

AEEResult htp_iface_etm(remote_handle64 h, uint32_t enable) { return call(h, IN(7), &enable, sizeof(enable)); }

AEEResult htp_iface_hwinfo(remote_handle64 h, unsigned int *n_threads, unsigned int *n_hvx, unsigned int *n_hmx,
                           unsigned long long *vtcm_size) {
    struct { uint32_t threads, hvx, hmx, pad; uint64_t vtcm; } out;
    memset(&out, 0, sizeof(out));
    const AEEResult err = call(h, OUT(8), &out, sizeof(out));
    if (err != AEE_SUCCESS) return err;
    *n_threads = out.threads;
    *n_hvx = out.hvx;
    *n_hmx = out.hmx;
    *vtcm_size = out.vtcm;
    return err;
}
