package com.hex.droid.speech

private const val MIB = 1_048_576L

/** The three downloads, smallest first. The bundled tiny model has no download or preference of its own. */
internal enum class WhisperModel(val id: String, val quant: String, val bytes: Long, val sha256: String,
                                 private val totalMiB: Int, private val workingMiB: Int) {
    Standard("small", "q5_1", 190_085_487, "ae85e4a935d7a567bd102fe55afc16bb595bdb618e11b2fc7591bc08120411bb", 0, 0),
    High("large-v3-turbo", "q5_0", 574_041_195, "394221709cd5ad1f40c46e6031ca61bce88931e6e088c188294c6d5a55ffa7e2", 3072, 1280),
    Maximum("large-v3", "q5_0", 1_081_140_203, "d75795ecff3f83b5faa89d1900604ad8c780abd5739fae406de19f23ecd98ad1", 6144, 2304);

    val url get() = "https://huggingface.co/ggerganov/whisper.cpp/resolve/5359861c739e955e79d9a303bcbc70fb988958b1/ggml-$id-$quant.bin"

    fun offered(total: Long) = total >= totalMiB * MIB

    /** Budget for weights and a fresh decode state above Android's low-memory threshold. Already loaded weights
     * are paid for, but a warm model still needs its scratch space. Standard keeps its existing behaviour. */
    fun fits(total: Long, available: Long, threshold: Long, low: Boolean, loaded: Boolean): Boolean =
        this == Standard || (offered(total) && !low &&
            available - threshold >= workingMiB * MIB - (if (loaded) bytes else 0L))

    /** NPU allocations also use system RAM. Standard's observed peak was about 414 MiB including
     * the app. Reserve room for that and transient buffers without changing its CPU fallback. */
    fun fitsNpu(total: Long, available: Long, threshold: Long, low: Boolean, loaded: Boolean, validate: Boolean = false): Boolean =
        allowsNpu(validate) && !low && offered(total) &&
            available - threshold >= maxOf(512, workingMiB) * MIB - (if (loaded) bytes else 0L)

    /** Large models load weights alone and allocate state at decode time. */
    val weightsOnly get() = this != Standard

    /** Only small passed the reduced-window check. All use Hex's greedy decode and single 0.2 retry. */
    val shortWindow get() = this == Standard

    /** Turbo wasn't trained to translate. Skip it even as a fallback for a possible Spanish-to-English request. */
    fun candidates(translate: Boolean) = entries.take(ordinal + 1).asReversed().filterNot { translate && it == High }

    /** Both preparation and decode walk this order. A miss can be a missing file, low memory, a failed load or a
     * failed decode. The same recording is available to each attempt, including bundled tiny (null). */
    fun <T : Any> firstUsable(translate: Boolean, cancelled: () -> Boolean = { false }, attempt: (WhisperModel?) -> T?): T? {
        for (model in candidates(translate)) {
            if (cancelled()) return null
            attempt(model)?.let { return it }
        }
        return if (cancelled()) null else attempt(null)
    }

    companion object {
        fun selected(id: String?) = entries.firstOrNull { it.id == id } ?: Standard
    }
}
