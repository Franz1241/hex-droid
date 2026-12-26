package com.hex.droid.keyboard

import android.content.ClipData
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.media.ThumbnailUtils
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.util.AtomicFile
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import com.hex.droid.typing.TypingPreferences
import org.json.JSONArray
import org.json.JSONObject

/** A copy Settings › Keyboard › Clipboard history keeps: its text, or its [image] (then [text] is empty), when Android says
 * it was copied, and whether it is pinned. */
internal data class CopiedClip(val text: String, val copiedAt: Long, val pinned: Boolean = false, val image: ClipImage? = null,
                               val screenshot: Boolean = false) {
    /** What makes two copies the same one: the same words, or the same image. */
    val key: String get() = image?.let { "image:${it.file}" } ?: "text:$text"
}

/** Settings › Keyboard › Forget unpinned clips after: how long a copy stays unless it is pinned. Never by default, as on
 * Samsung Keyboard, where only a newer copy pushes one out; an hour was the only choice while the history was a lab. */
internal enum class ClipLifetime(val key: String, val millis: Long?) {
    Never("never", null), Hour("hour", 60 * 60 * 1000L), Day("day", 24 * 60 * 60 * 1000L);
    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } ?: Never }
}

/** Clipboard history's rules, without Android: what is kept, in which order and for how long. */
internal object ClipboardRules {
    /** Copies kept, pinned ones among them, as Samsung Keyboard's: one more pushes out the oldest unpinned one. */
    const val TOTAL = 40
    const val PINNED = 20
    const val MAX_LENGTH = 10_000
    /** ClipDescription.EXTRA_IS_SENSITIVE from Android 13; password managers set the same key below it. */
    const val SENSITIVE = "android.content.extra.IS_SENSITIVE"
    /** On Hex's own copies (Home's Copy, the Quick Settings tile, Diagnostics), so a dictation never joins the history. */
    const val OWN = "com.hex.droid.extra.OWN_COPY"

    /** Whether a copied text is kept: never one marked sensitive or Hex's own, none copied while a password field
     * or a field that asks not to be learned from is open, and nothing blank or very long. */
    fun keeps(text: String?, isText: Boolean, sensitive: Boolean, own: Boolean, secureField: Boolean, noLearning: Boolean) =
        isText && allows(sensitive, own, secureField, noLearning) &&
            text != null && text.isNotBlank() && text.length <= MAX_LENGTH

    /** The part of [keeps] that holds for an image as for a text, and is settled before the clip itself is asked for. */
    fun allows(sensitive: Boolean, own: Boolean, secureField: Boolean, noLearning: Boolean) =
        !sensitive && !own && !secureField && !noLearning

    /** Pasting an existing text never reads the destination. Password and PIN fields cannot take images. */
    fun canPaste(clip: CopiedClip, secureField: Boolean) = !secureField || clip.image == null

    /** A clip's description marks it sensitive: the Android 13 constant and the literal key password managers set below
     * it are the same key. [extra] reads one boolean of the description's extras. */
    fun sensitive(extra: (String) -> Boolean) = extra(SENSITIVE)
    /** A clip is one of Hex's own copies ([hexClip]). */
    fun own(extra: (String) -> Boolean) = extra(OWN)

    /** [clip] just copied: one kept already moves to the top and keeps its pin. An image whose reading ends after a later
     * copy of the same one never takes that copy's place back. */
    fun add(items: List<CopiedClip>, clip: CopiedClip): List<CopiedClip> {
        val same = items.firstOrNull { it.key == clip.key } ?: return ordered(items + clip)
        val moved = clip.copy(pinned = same.pinned, copiedAt = maxOf(clip.copiedAt, same.copiedAt),
            screenshot = clip.screenshot || same.screenshot)
        return ordered(listOf(moved) + items.filter { it.key != clip.key })
    }

    /** What is still kept at [now]: pinned first, then the newest. An unpinned copy as old as [lifetime] goes, and so does
     * one dated after [now] by a clock set back, rather than staying for longer than that; with no lifetime none does. */
    fun current(items: List<CopiedClip>, now: Long, lifetime: Long?): List<CopiedClip> =
        ordered(items.filter { it.pinned || lifetime == null || now - it.copiedAt in 0 until lifetime })

    /** When the next unpinned copy kept at [now] expires, or null when none will (no [lifetime], nothing kept, or every
     * copy pinned): the keyboard sets its timer for that moment, and none at all when this is null. */
    fun nextExpiry(items: List<CopiedClip>, now: Long, lifetime: Long?): Long? = if (lifetime == null) null
        else current(items, now, lifetime).filter { !it.pinned }.minOfOrNull { it.copiedAt + lifetime }

    private fun ordered(items: List<CopiedClip>): List<CopiedClip> {
        val (pinned, recent) = items.partition { it.pinned }
        val kept = pinned.sortedByDescending { it.copiedAt }.take(PINNED)
        return kept + recent.sortedByDescending { it.copiedAt }.take(TOTAL - kept.size)
    }

    /** Whether one more copy may be pinned; at the limit a pin is refused, never traded for an older one. */
    fun canPin(items: List<CopiedClip>) = items.count { it.pinned } < PINNED
    fun pin(items: List<CopiedClip>, key: String, on: Boolean) =
        if (on && !canPin(items)) items else ordered(items.map { if (it.key == key) it.copy(pinned = on) else it })
    fun delete(items: List<CopiedClip>, key: String) = items.filter { it.key != key }
    /** Clear: every unpinned copy goes, pinned ones stay. */
    fun clear(items: List<CopiedClip>) = items.filter { it.pinned }
    /** The image files [items] still name; every other one goes ([ClipImageStore.sweep]). */
    fun files(items: List<CopiedClip>): Set<String> = items.mapNotNullTo(HashSet()) { it.image?.file }

    /** How a kept text reads in the panel: its own lines, each trimmed, without the blank ones. */
    fun preview(text: String) = text.lines().map(String::trim).filter(String::isNotEmpty).joinToString("\n")
}

/** Whether Hex listens for copies at all: only while Clipboard history is on. Off, the listener is never added and the
 * clipboard is never read; turning it off removes the listener and deletes every text and image. Starting off deletes
 * them again: Android may have stopped Hex after the switch was saved and before they were gone. */
internal class ClipboardKeeper(private val enabled: () -> Boolean, private val listen: (Boolean) -> Unit,
                               private val read: () -> Unit, private val forget: () -> Unit) {
    var listening = false
        private set
    private var synced = false
    /** The setting, as Hex starts or as it changes. */
    fun sync() {
        val on = enabled()
        if (on == listening && synced) return
        synced = true
        if (!on && !listening) return forget()
        listening = on
        listen(on)
        if (!on) forget()
    }
    /** Android announced a copy, or the keyboard opened on one it may have missed. */
    fun copied() { if (listening && enabled()) read() }
    /** The keyboard is going away: the listener goes, what was kept stays. */
    fun stop() { if (listening) { listening = false; listen(false) } }
}

/** A copy Hex makes itself (a dictation, a diagnostics report), marked so Clipboard history never keeps it. */
internal fun hexClip(label: CharSequence, text: CharSequence): ClipData = ClipData.newPlainText(label, text).apply {
    description.extras = PersistableBundle().apply { putBoolean(ClipboardRules.OWN, true) }
}

/** Coalesces clipboard-history snapshots and full-wipe deletes onto one background thread so
 * `AtomicFile.finishWrite` (`fsync`) never blocks the IME main thread, and `deleteAll` always
 * orders after or supersedes any queued write. */
internal class ClipboardPersistence<T>(
    private val executor: Executor,
    private val write: (File, T) -> Unit,
    private val remove: (File) -> Unit = { AtomicFile(it).delete() },
) {
    private sealed interface Action<out T> {
        val file: File
        data class Write<T>(override val file: File, val snapshot: T) : Action<T>
        data class Delete(override val file: File) : Action<Nothing>
    }

    private val lock = Any()
    private var pending: Action<T>? = null
    private var running = false

    fun save(file: File, snapshot: T) = enqueue(Action.Write(file, snapshot))
    fun delete(file: File) = enqueue(Action.Delete(file))

    private fun enqueue(action: Action<T>) {
        val start: Boolean
        synchronized(lock) {
            pending = action
            start = !running
            if (start) running = true
        }
        if (start) executor.execute(::drain)
    }

    private fun drain() {
        try {
            while (true) {
                val next = synchronized(lock) {
                    val a = pending ?: run { running = false; return }
                    pending = null
                    a
                }
                runCatching {
                    when (next) {
                        is Action.Write -> write(next.file, next.snapshot)
                        is Action.Delete -> remove(next.file)
                    }
                }
            }
        } catch (t: Throwable) {
            synchronized(lock) { running = false }
            throw t
        }
    }
}

/** What Clipboard history's file holds, and the hashes of the texts it must never keep ([ClipboardStore.forget]). [stale]:
 * the file is from before the history was last turned off, so nothing in it counts and it goes. */
internal data class SavedClips(val seen: Long = 0, val items: List<CopiedClip> = emptyList(),
                               val secrets: Set<String> = emptySet(), val stale: Boolean = false,
                               val screenshots: Set<Screenshot> = emptySet(), val clearedAt: Long = 0L)

/** The kept copies in memory, without Android. The file is read once, on [disk]; until then there is nothing to show
 * ([ready] false) and what happens meanwhile (a copy, Clear) waits its turn, so the keyboard never waits for the phone's
 * storage. [write] and [erase] only queue. Every call may come from any thread; [changed] is told on the caller's. */
internal class ClipboardStore(private val read: () -> SavedClips, private val write: (SavedClips) -> Unit, private val erase: () -> Unit,
                              private val saveSecret: (String) -> Unit, private val disk: Executor, private val lifetime: () -> Long?,
                              private val changed: () -> Unit, private val now: () -> Long = System::currentTimeMillis) {
    private var loaded: List<CopiedClip>? = null
    private var loading = false
    private val waiting = ArrayList<() -> Unit>()
    /** The newest copy already looked at, and the one the file had: the same copy announced again, or a deleted text's,
     * is not taken twice. */
    private var seen = 0L
    private var seenBefore = 0L
    // Independent of clipboard timestamps. Remember recently imported IDs even across Delete and
    // restart, so an opening catch-up cannot resurrect a tile or offer a dismissed chip again.
    private val screenshots = mutableSetOf<Screenshot>()
    private var clearedAt = 0L
    private val secrets = HashSet<String>()
    /** Images being read hold a ticket. Clear and turning the history off end every earlier one, and deleting an image
     * its own, so none comes back when its reading ends. */
    private var tickets = 0L
    private var ended = 0L
    private val deleted = HashMap<String, Long>()
    /** Labs › Keyboard › Offer what I just copied: the newest copy already tapped, dismissed or typed past, in memory
     * only (a copy is offered for 2 minutes, so a restarted process at most offers it once more). */
    private var offered = 0L

    val ready: Boolean @Synchronized get() = loaded != null

    private fun load() {
        if (loading) return
        loading = true
        disk.execute {
            val saved = runCatching(read).getOrDefault(SavedClips())
            synchronized(this) {
                secrets += saved.secrets
                // Turned off or on meanwhile: the history is empty, whatever the file said.
                if (loaded == null) {
                    val items = if (saved.stale) emptyList() else saved.items
                    val current = ClipboardRules.current(items, now(), lifetime())
                    loaded = current
                    if (!saved.stale) {
                        seenBefore = saved.seen; seen = maxOf(seen, saved.seen)
                        screenshots += saved.screenshots
                        clearedAt = saved.clearedAt
                    }
                    if (saved.stale) erase() else if (current != saved.items) save()
                    waiting.forEach { it() }
                    waiting.clear()
                }
            }
            changed()
        }
    }
    private fun whenLoaded(act: () -> Unit) { if (loaded != null) act() else { waiting += act; load() } }
    private fun save() {
        val cutoff = now() - JustCopied.FRESH_MS
        screenshots.removeAll { it.addedAt <= cutoff }
        write(SavedClips(seen, loaded.orEmpty(), screenshots = screenshots.toSet(), clearedAt = clearedAt))
    }
    private fun update(items: List<CopiedClip>) {
        val next = ClipboardRules.current(items, now(), lifetime())
        if (next == loaded) return save()
        loaded = next; save(); changed()
    }

    @Synchronized fun items(): List<CopiedClip> {
        val all = loaded ?: return emptyList<CopiedClip>().also { load() }
        val current = ClipboardRules.current(all, now(), lifetime())
        if (current != all) { loaded = current; save() }
        return current
    }
    /** Expired copies leave the file now, not when someone next looks; returns when the next one expires, if any. */
    @Synchronized fun purge(): Long? = ClipboardRules.nextExpiry(items(), now(), lifetime())

    private fun empty() {
        loaded = emptyList(); waiting.clear(); ended = tickets; deleted.clear(); offered = 0; seenBefore = 0
        screenshots.clear(); clearedAt = 0
    }
    /** The history turned on: it starts empty, whatever an earlier one failed to delete, and only copies made from now on
     * are kept. */
    @Synchronized fun begin() { empty(); seen = maxOf(seen, now()); save(); changed() }
    /** The history turned off: every text and image goes, from memory and from the phone, and so does an image still being
     * read. */
    @Synchronized fun deleteAll() { empty(); seen = 0; erase(); changed() }

    /** Whether the copy made [at] is a new one; it is looked at once. */
    @Synchronized fun saw(at: Long): Boolean { if (at <= seen) return false; seen = at; return true }
    /** The copy last seen is not kept: only that it was seen is. */
    @Synchronized fun skip() = whenLoaded(::save)
    @Synchronized fun keepText(text: String, at: Long) = whenLoaded {
        if (at > seenBefore && secret(text) !in secrets) update(ClipboardRules.add(loaded.orEmpty(), CopiedClip(text, at))) else save()
    }
    /** An image starts to be read: its ticket for [keepImage]. */
    @Synchronized fun ticket(): Long = ++tickets
    /** Whether the image read under [ticket] is still wanted. */
    @Synchronized fun wants(ticket: Long, key: String) = ticket > ended && ticket > (deleted[key] ?: 0)
    @Synchronized fun wantsScreenshot(shot: Screenshot) =
        shot.addedAt > clearedAt && screenshots.none { it.id == shot.id }

    @Synchronized fun keepImage(clip: CopiedClip, ticket: Long, shot: Screenshot? = null) = whenLoaded {
        if (!wants(ticket, clip.key)) return@whenLoaded
        if (shot == null) {
            if (clip.copiedAt <= seenBefore) return@whenLoaded
        } else {
            if (!wantsScreenshot(shot)) return@whenLoaded
            screenshots += shot
        }
        update(ClipboardRules.add(loaded.orEmpty(), clip))
    }

    /** False when [ClipboardRules.PINNED] copies are pinned already. */
    @Synchronized fun pin(key: String, on: Boolean): Boolean {
        val items = items()
        if (on && !ClipboardRules.canPin(items)) return false
        update(ClipboardRules.pin(items, key, on))
        return true
    }
    @Synchronized fun delete(key: String) {
        if (key.startsWith("image:")) deleted[key] = tickets
        whenLoaded { update(ClipboardRules.delete(loaded.orEmpty(), key)) }
    }
    @Synchronized fun clearUnpinned() {
        ended = tickets
        val at = now()
        whenLoaded { clearedAt = at; update(ClipboardRules.clear(loaded.orEmpty())) }
    }
    /** [text] turned out to be a secret: every kept text equal to it goes, pinned or not, and it is never kept again.
     * Spaces around either don't count. Only its hash is remembered. */
    @Synchronized fun forget(text: String) {
        if (text.isBlank()) return
        val hash = secret(text)
        if (secrets.add(hash)) saveSecret(hash)
        whenLoaded {
            val left = loaded.orEmpty().filter { it.image != null || secret(it.text) != hash }
            if (left != loaded) update(left)
        }
    }
    private fun secret(text: String) = ClipImages.hash(text.trim().toByteArray())

    /** The copy the strip may offer now ([JustCopied.fresh]). */
    @Synchronized fun fresh(): CopiedClip? = JustCopied.fresh(items(), now(), offered)
    /** The copy made at [copiedAt] was tapped, dismissed or typed past: it is never offered again. */
    @Synchronized fun offered(copiedAt: Long) { offered = maxOf(offered, copiedAt) }
    /** The image files the kept copies name, or null while they aren't known. */
    @Synchronized fun files(): Set<String>? = loaded?.let(ClipboardRules::files)
}

/** Reads copied images from the apps that hold them: [RUNNING] at once and one waiting, the newest (Android takes an
 * address back at the next copy, so an older one waiting would only be refused). A read not done in [deadline] ms is
 * stopped as far as Android can ([Read.stopWith]) and its place given up whether or not the other app lets go of it; at
 * most [THREADS] such threads are ever left waiting, and until one returns no more images are read. */
internal class ClipReads(private val deadline: Long, private val timer: ScheduledExecutorService) {
    class Read {
        private val stops = ArrayList<() -> Unit>()
        @Volatile var late = false
            private set
        /** [stop] runs when the read's time is up, at once if it already is. */
        fun stopWith(stop: () -> Unit) {
            if (synchronized(this) { if (!late) stops += stop; late }) runCatching(stop)
        }
        internal fun stop() {
            synchronized(this) { late = true; stops.toList() }.forEach { runCatching(it) }
        }
        internal var over = false
    }
    private var running = 0
    private var threads = 0
    private var next: ((Read) -> Unit)? = null

    @Synchronized fun submit(job: (Read) -> Unit) { next = job; start() }
    @Synchronized private fun start() {
        val job = next ?: return
        if (running >= RUNNING || threads >= THREADS) return
        next = null; running++; threads++
        val read = Read()
        val alarm = timer.schedule({ if (leave(read)) read.stop() }, deadline, TimeUnit.MILLISECONDS)
        thread(isDaemon = true, name = "Hex clipboard image") {
            try { runCatching { job(read) } } finally {
                alarm.cancel(false); leave(read)
                synchronized(this) { threads--; start() }
            }
        }
    }
    /** [read] gives up its place, once: true for whichever came first, its end or its deadline. */
    @Synchronized private fun leave(read: Read): Boolean {
        if (read.over) return false
        read.over = true; running--; start()
        return true
    }
    companion object {
        const val RUNNING = 2
        const val THREADS = 8
    }
}

/** The kept copies on this phone: one small file in noBackupFilesDir, which no backup and no transfer to a new phone
 * copies, read once per process and written asynchronously on each change, with the images' files beside it
 * ([ClipImageStore]). Nothing leaves the phone. What is kept is [ClipboardStore]'s to say. */
internal object ClipboardHistory {
    private const val FILE = "clipboard-history.json"
    /** The file's shape: 2 since images and [ClipLifetime]. Before it, every unpinned text was kept for an hour. */
    private const val VERSION = 2
    /** The hashes of texts never to keep ([forget]), apart from the history: turning it off doesn't bring them back. */
    private const val SECRETS = "clipboard"
    private const val HASHES = "secrets"
    /** An app has this long to hand over an image. */
    private const val READ_MS = 15_000L
    private class Snapshot(val era: Int, val saved: SavedClips)

    @Volatile private var store: ClipboardStore? = null
    /** The files of images being written whose entries come next: [sweep] leaves them. Guarded by the store. */
    private val incoming = ArrayList<String>()
    // The file is read here, then written: never on the main thread.
    private val disk = Executors.newSingleThreadExecutor { Thread(it, "Hex clipboard history").apply { isDaemon = true } }
    private val persistence = ClipboardPersistence<Snapshot>(disk, write = ::writeSnapshot, remove = { AtomicFile(it).delete(); sweep(it) })
    private val timer = Executors.newSingleThreadScheduledExecutor { Thread(it, "Hex clipboard timer").apply { isDaemon = true } }
    private val reads = ClipReads(READ_MS, timer)
    // Thumbnails for the Clipboard page, never waiting on another app.
    private val thumbnails = Executors.newSingleThreadExecutor { Thread(it, "Hex clipboard thumbnails").apply { isDaemon = true } }
    private val main by lazy { Handler(Looper.getMainLooper()) }

    /** Told after each change and once the file is read, on any thread, so the keyboard sets its timer for the next expiry
     * again and an open Clipboard page shows it. */
    @Volatile var changed: (() -> Unit)? = null

    private fun targetFile(context: Context) = File(context.noBackupFilesDir, FILE)
    private fun store(context: Context): ClipboardStore = store ?: synchronized(this) {
        store ?: context.applicationContext.let { app ->
            val typing = TypingPreferences(app)
            ClipboardStore(read = { read(app) }, write = { persistence.save(targetFile(app), Snapshot(typing.clipEra, it)) },
                erase = { persistence.delete(targetFile(app)) }, saveSecret = { saveSecret(app, it) }, disk = disk,
                lifetime = { typing.clipLifetime.millis }, changed = { changed?.invoke() })
        }.also { store = it }
    }

    /** The kept copies, none until [ready]: asking starts the reading. */
    fun items(context: Context): List<CopiedClip> = store(context).items()
    fun ready(context: Context) = store(context).ready
    fun purge(context: Context): Long? = store(context).purge()
    fun begin(context: Context) = store(context).begin()
    fun deleteAll(context: Context) = store(context).deleteAll()
    fun fresh(context: Context): CopiedClip? = store(context).fresh()
    fun offered(copiedAt: Long) { store?.offered(copiedAt) }
    fun pin(context: Context, key: String, on: Boolean) = store(context).pin(key, on)
    fun delete(context: Context, key: String) = store(context).delete(key)
    fun clearUnpinned(context: Context) = store(context).clearUnpinned()

    /** [text] is a secret (an API key saved in Hex's own settings): it leaves the history at once, pinned or not, and is
     * never kept again, in this process or a later one, with the history on or off now. */
    fun forget(context: Context, text: String) = store(context).forget(text)

    /** The primary clip changed. [clip] is read once, and judged by its own description: asked for apart, the description
     * could be the one before, and a password would pass under its flags. */
    fun copied(context: Context, clip: ClipData?, secureField: Boolean, noLearning: Boolean) {
        val description = clip?.description ?: return
        val store = store(context)
        val at = description.timestamp.takeIf { it > 0 } ?: System.currentTimeMillis()
        if (!store.saw(at)) return
        val extras = description.extras
        val isText = description.hasMimeType("text/*")
        val isImage = description.hasMimeType("image/*")
        val sensitive = ClipboardRules.sensitive { extras?.getBoolean(it) == true }
        val own = ClipboardRules.own { extras?.getBoolean(it) == true }
        if (!(isText || isImage) || !ClipboardRules.allows(sensitive, own, secureField, noLearning)) return store.skip()
        // The first item's own text only: coerceToText would open a content: address.
        val text = clip.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
        val address = (0 until clip.itemCount).firstNotNullOfOrNull { i -> clip.getItemAt(i).uri?.takeIf { foreign(context, it) } }
        if (address != null && ClipImages.reads(isImage, hasAddress = true, hasText = !text.isNullOrBlank())) {
            store.skip()
            return keepImage(context.applicationContext, store, address, isImage, at)
        }
        if (!ClipboardRules.keeps(text, isText, sensitive, own, secureField, noLearning)) return store.skip()
        store.keepText(text!!, at)
    }

    /** An address of another app's: never a file's path, nor one of Hex's own providers, which would answer Hex itself. */
    private fun foreign(context: Context, address: Uri) =
        address.scheme == "content" && address.authority?.substringAfter('@')?.startsWith(context.packageName + ".") == false

    /** Reads the image at [address] off the main thread, at once: Android lets Hex open it only until the next copy. It
     * joins the history once its bytes and thumbnail are on the phone; one too large, too slow, unreadable or no image at
     * all is dropped. [saysImage] false (a bare list of addresses): only if the address itself says it is an image. */
    private fun keepImage(context: Context, store: ClipboardStore, address: Uri, saysImage: Boolean, at: Long) {
        val ticket = store.ticket()
        reads.submit { read ->
            if (!saysImage && !ClipImages.isImage(context.contentResolver.getType(address))) return@submit
            readImage(context, store, address, at, ticket, read)
        }
    }

    /** Called on the serial MediaStore worker. Unlike a clipboard URI, a screenshot remains readable
     * after the next one arrives, so a burst can be processed in full without dropping queued reads. */
    fun screenshot(context: Context, shot: Screenshot, address: Uri, active: () -> Boolean) {
        val store = store(context)
        if (!store.wantsScreenshot(shot)) return
        val read = ClipReads.Read()
        val alarm = timer.schedule({ read.stop() }, READ_MS, TimeUnit.MILLISECONDS)
        try {
            readImage(context, store, address, shot.addedAt, store.ticket(), read, shot, active)
        } finally { alarm.cancel(false) }
    }

    private fun readImage(context: Context, store: ClipboardStore, address: Uri, at: Long, ticket: Long,
                          read: ClipReads.Read, shot: Screenshot? = null, active: () -> Boolean = { true }) {
        val signal = CancellationSignal()
        read.stopWith(signal::cancel)
        val bytes = context.contentResolver.openAssetFileDescriptor(address, "r", signal)?.use { descriptor ->
            descriptor.createInputStream().use { input ->
                read.stopWith { input.close(); descriptor.close() }
                ClipImages.read(input)
            }
        } ?: return
        val (mime, thumbnail) = ClipboardImages.decode(bytes) ?: return
        val file = ClipImages.name(ClipImages.hash(bytes), mime) ?: return
        val clip = CopiedClip("", at, image = ClipImage(file, ClipImages.plain(mime), bytes.size.toLong()), screenshot = shot != null)
        if (!active()) return
        synchronized(store) {
            if (read.late || !store.wants(ticket, clip.key)) return
            incoming += file
        }
        try {
            ClipImageStore(context.noBackupFilesDir).save(file, bytes, thumbnail)
            if (!read.late && active()) store.keepImage(clip, ticket, shot)
        } finally {
            synchronized(store) { incoming -= file }
            // Nothing left behind by a write that failed, or that Clear or the history's deletion overtook.
            sweep(targetFile(context))
        }
    }

    /** The image files no kept copy names go. Under the lock, so none goes between its writing and its entry. */
    private fun sweep(target: File) {
        val store = store ?: return
        synchronized(store) { ClipImageStore(target.parentFile ?: return).sweep((store.files() ?: return) + incoming) }
    }

    /** [image]'s thumbnail for the Clipboard page, read off the main thread and handed back on it; null if it is gone. */
    fun thumbnail(context: Context, image: ClipImage, size: Int? = null, show: (Bitmap?) -> Unit) = thumbnails.execute {
        val bitmap = runCatching {
            val thumb = ClipboardImages.thumbnail(context, image)
            if (thumb == null || size == null) thumb else ThumbnailUtils.extractThumbnail(thumb, size, size)
        }.getOrNull()
        main.post { show(bitmap) }
    }

    private fun secrets(context: Context) = context.getSharedPreferences(SECRETS, Context.MODE_PRIVATE)
    private fun saveSecret(context: Context, hash: String) {
        // On the disk thread, after the load read them; a set Android handed out is never changed in place.
        disk.execute { secrets(context).run { edit().putStringSet(HASHES, getStringSet(HASHES, null).orEmpty() + hash).commit() } }
    }

    private fun read(context: Context): SavedClips {
        val secrets = secrets(context).getStringSet(HASHES, null).orEmpty().toSet()
        val target = targetFile(context)
        val json = runCatching { JSONObject(String(AtomicFile(target).readFully())) }.getOrNull() ?: return SavedClips(secrets = secrets)
        // From before the history was last turned off or on: Android stopped Hex before the file was deleted.
        if (json.optInt("era") != TypingPreferences(context).clipEra) return SavedClips(secrets = secrets, stale = true)
        return runCatching {
            val list = json.getJSONArray("items")
            val images = ClipImageStore(context.noBackupFilesDir)
            val items = List(list.length()) { i -> list.getJSONObject(i).let { item ->
                CopiedClip(item.getString("text"), item.getLong("at"), item.optBoolean("pinned"), item.optJSONObject("image")?.let {
                    ClipImage(it.getString("file"), it.getString("mime"), it.getLong("bytes"))
                }, screenshot = item.optBoolean("screenshot"))
            } }.filter { it.image == null || images.image(it.image.file).isFile }
            val shots = json.optJSONArray("screenshots") ?: JSONArray()
            val imported = List(shots.length()) { i ->
                shots.getJSONObject(i).let { Screenshot(it.getLong("id"), it.getLong("at")) }
            }.toSet()
            // A text the lab had promised to forget after an hour doesn't come back because the history now keeps texts longer.
            SavedClips(json.optLong("seen"), if (json.optInt("version") >= VERSION) items
                else ClipboardRules.current(items, System.currentTimeMillis(), ClipLifetime.Hour.millis), secrets,
                screenshots = imported, clearedAt = json.optLong("clearedAt"))
        }.getOrDefault(SavedClips(secrets = secrets))
    }

    private fun writeSnapshot(target: File, snapshot: Snapshot) {
        val json = JSONObject().put("version", VERSION).put("era", snapshot.era).put("seen", snapshot.saved.seen).put("items", JSONArray().apply {
            snapshot.saved.items.forEach { clip ->
                put(JSONObject().put("text", clip.text).put("at", clip.copiedAt).put("pinned", clip.pinned).apply {
                    if (clip.screenshot) put("screenshot", true)
                    clip.image?.let { put("image", JSONObject().put("file", it.file).put("mime", it.mime).put("bytes", it.bytes)) }
                })
            }
        })
        json.put("clearedAt", snapshot.saved.clearedAt)
        json.put("screenshots", JSONArray().apply {
            snapshot.saved.screenshots.forEach { put(JSONObject().put("id", it.id).put("at", it.addedAt)) }
        })
        val bytes = json.toString().toByteArray()
        val f = AtomicFile(target)
        runCatching {
            val out = f.startWrite()
            try {
                out.write(bytes)
                f.finishWrite(out)
            } catch (t: Throwable) {
                f.failWrite(out)
                throw t
            }
        }
        sweep(target)
    }
}
