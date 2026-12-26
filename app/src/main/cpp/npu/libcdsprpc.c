// Names only, to link libhexnpu.so against: the phone's own libcdsprpc.so answers at run time, and this one never ships.
#define NAME(name) void name(void) {}
NAME(rpcmem_alloc) NAME(rpcmem_alloc2) NAME(rpcmem_free) NAME(rpcmem_to_fd) NAME(fastrpc_mmap) NAME(fastrpc_munmap)
NAME(dspqueue_create) NAME(dspqueue_close) NAME(dspqueue_export) NAME(dspqueue_write) NAME(dspqueue_read)
NAME(dspqueue_read_noblock) NAME(remote_handle64_open) NAME(remote_handle64_invoke) NAME(remote_handle64_close)
NAME(remote_handle_control) NAME(remote_handle64_control) NAME(remote_session_control) NAME(remote_system_request)
