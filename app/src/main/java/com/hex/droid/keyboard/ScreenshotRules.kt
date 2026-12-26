package com.hex.droid.keyboard

/** MediaStore dates are seconds, except DATE_TAKEN which can distinguish two shots within a second. */
internal data class Screenshot(val id: Long, val addedAt: Long)

internal object ScreenshotRules {
    fun folder(path: String?, bucket: String?): Boolean {
        val relative = path?.trim('/')?.lowercase().orEmpty()
        return if (relative.isEmpty()) bucket.equals("Screenshots", ignoreCase = true)
            else relative == "dcim/screenshots" || relative == "pictures/screenshots"
    }

    fun candidate(id: Long, addedSeconds: Long, taken: Long, path: String?, bucket: String?, pending: Boolean,
                  since: Long, now: Long): Screenshot? {
        if (since <= 0 || pending || !folder(path, bucket)) return null
        val added = addedSeconds * 1000L
        val at = if (taken in added until added + 1000L && taken <= now) taken else added
        if (at < since || now - at !in 0 until JustCopied.FRESH_MS) return null
        return Screenshot(id, at)
    }
}
