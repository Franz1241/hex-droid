package com.hex.droid.keyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlin.math.roundToInt

/** A copied image Clipboard history keeps: its file's name in [ClipImageStore] (its content's hash, so the same image
 * copied twice is one file), the type its bytes really are, and its size. */
internal data class ClipImage(val file: String, val mime: String, val bytes: Long)

/** Clipboard history's rules for images, without Android. */
internal object ClipImages {
    /** A larger image is not kept: the original bytes are stored as they came, up to 40 of them. */
    const val MAX_BYTES = 10 * 1024 * 1024
    /** A thumbnail's shorter side fills a tile's width on a sharp screen; its longer side is cut at three times that. */
    const val THUMB_SIDE = 320

    /** The types Hex keeps (those Android's own decoder reads) and the file ending each is stored under. */
    private val endings = mapOf("image/png" to "png", "image/jpeg" to "jpg", "image/gif" to "gif", "image/webp" to "webp",
        "image/heic" to "heic", "image/heif" to "heif", "image/avif" to "avif", "image/bmp" to "bmp")

    /** [mime] as it is compared and stored: lower case, without parameters, and with the usual misspelling of JPEG set right. */
    fun plain(mime: String) = mime.substringBefore(';').trim().lowercase().let { if (it == "image/jpg") "image/jpeg" else it }
    fun isImage(mime: String?) = mime != null && plain(mime).startsWith("image/")
    /** The stored name of an image whose bytes hash to [hash], or null for a type Hex doesn't keep. */
    fun name(hash: String, mime: String): String? = endings[plain(mime)]?.let { "$hash.$it" }
    /** The type of the stored file [name], which the app an image goes to is told. */
    fun mime(name: String?): String? = endings.entries.firstOrNull { it.value == name?.substringAfterLast('.', "") }?.key

    /** Whether an editor that lists [accepted] (`EditorInfo.contentMimeTypes`) takes an image of type [mime]: it names the
     * type itself, `image/…` as a whole, or anything. None listed is an editor for text alone. */
    fun accepted(accepted: Array<out String?>?, mime: String): Boolean = accepted.orEmpty().filterNotNull().map(::plain).any {
        it == "*/*" || it == "*" || it == "image/*" || it == plain(mime)
    }

    /** Whether a clip is read as an image: it holds a `content:` address, and says it is an image or has no text of its
     * own (Gallery apps often announce only a list of addresses, so the address's own type decides then). A clip whose
     * words come with an address stays a text, as before. */
    fun reads(saysImage: Boolean, hasAddress: Boolean, hasText: Boolean) = hasAddress && (saysImage || !hasText)

    /** All of [input], or null once it is over [max] bytes (no more is read then) or empty. */
    fun read(input: InputStream, max: Int = MAX_BYTES): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return out.toByteArray().takeIf { it.isNotEmpty() }
            if (out.size() + n > max) return null
            out.write(buffer, 0, n)
        }
    }

    fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /** The size a [width] × [height] image's thumbnail is decoded at: its shorter side at most [THUMB_SIDE], its longer
     * one at most three times that, never larger than the image and never nothing. */
    fun thumb(width: Int, height: Int): Pair<Int, Int> {
        val scale = minOf(1.0, THUMB_SIDE.toDouble() / minOf(width, height), 3.0 * THUMB_SIDE / maxOf(width, height))
        return (width * scale).roundToInt().coerceAtLeast(1) to (height * scale).roundToInt().coerceAtLeast(1)
    }
}

/** The kept images' files under [root] (noBackupFilesDir): the original bytes in one folder, the only one another app
 * is ever given a file from, and their thumbnails in another. A file lives as long as an entry names it: [sweep]
 * removes the rest after every change, so a deleted, evicted or expired image never stays behind. */
internal class ClipImageStore(root: File) {
    val images = File(root, "clipboard-images")
    val thumbs = File(root, "clipboard-thumbs")
    fun image(name: String) = File(images, name)
    fun thumb(name: String) = File(thumbs, name)

    fun save(name: String, bytes: ByteArray, thumbnail: ByteArray) {
        images.mkdirs(); thumbs.mkdirs()
        // The name is the content's hash: a whole file is the same file, which an app may be reading now. One cut short
        // (Hex stopped while writing it) is written again.
        if (image(name).length() != bytes.size.toLong()) image(name).writeBytes(bytes)
        thumb(name).writeBytes(thumbnail)
    }

    /** Every file not named in [keep] goes. */
    fun sweep(keep: Set<String>) {
        for (dir in listOf(images, thumbs)) dir.listFiles().orEmpty().filter { it.name !in keep }.forEach(File::delete)
    }
}

/** Hands a kept image to the one app it is inserted into or pasted in, by a read-only grant for that image; not
 * exported, and only the originals' folder is reachable (res/xml/clipboard_images.xml). */
internal class ClipboardImages : FileProvider() {
    // Android's own table of file endings lacks some of these types on older versions.
    override fun getType(uri: Uri): String? = ClipImages.mime(uri.lastPathSegment) ?: super.getType(uri)

    companion object {
        /** The address an app reads [image] at, or null when its file is gone. */
        fun address(context: Context, image: ClipImage): Uri? {
            val file = ClipImageStore(context.noBackupFilesDir).image(image.file)
            if (!file.isFile) return null
            return runCatching { getUriForFile(context, context.packageName + ".clipboard", file) }.getOrNull()
        }

        /** What Android's decoder says [bytes] are, and their thumbnail (WebP, so transparency stays), or null when they
         * aren't an image it reads, whatever the clip said. */
        fun decode(bytes: ByteArray): Pair<String, ByteArray>? {
            var mime: String? = null
            val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                mime = info.mimeType
                val (width, height) = ClipImages.thumb(info.size.width, info.size.height)
                decoder.setTargetSize(width, height)
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, 80, out)
            bitmap.recycle()
            return mime?.let { it to out.toByteArray() }
        }

        fun thumbnail(context: Context, image: ClipImage): Bitmap? =
            BitmapFactory.decodeFile(ClipImageStore(context.noBackupFilesDir).thumb(image.file).path)
    }
}
