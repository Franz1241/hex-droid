package com.hex.droid.speech;

import android.os.SharedMemory;
import android.os.Bundle;

// Only the IME process binds. Never marshal the native handle or PCM in a transaction.
interface INpuWorker {
    Bundle open(IBinder owner, int model, int threads, boolean validate, boolean loadOnly);
    Bundle decode(in SharedMemory audio, int count, int threads, int pool, long mask,
                  String languages, String last, boolean translate, in String[] prompts, long job,
                  boolean testDeath);
    oneway void abort(long job);
    oneway void retire();
}
