package com.hex.droid.speech

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpRetryException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** One request to a provider, in progress. */
internal interface CloudCalling {
    /** Waits for the answer, on the transcription thread. */
    fun answer(): CloudAnswer
    /** Stops it, from any thread: [answer] returns at once and the connection closes. */
    fun cancel()
}

/** Sends [request] with [key] over HttpURLConnection, once: a failure goes to the phone's model rather than a retry the
 * person would wait for. The request has a thread of its own, so ✕ frees the transcription thread at once even while a name
 * is being looked up, and a server that trickles can't hold a dictation past [deadlineMs]. Nothing is logged, and redirects
 * aren't followed, so the key goes only to the address in Settings. */
internal class CloudCall(private val request: CloudRequest, private val key: String,
                         private val connectMs: Int = 10_000, private val readMs: Int = 30_000, private val deadlineMs: Long = 45_000,
                         private val open: (URL) -> HttpURLConnection = ::https) : CloudCalling {
    /** The first outcome wins: the server's, the deadline's or [cancel]'s. */
    private val outcome = CompletableFuture<CloudAnswer>()
    private val lock = Any()
    private var connection: HttpURLConnection? = null

    override fun answer(): CloudAnswer {
        Thread({ outcome.complete(post()) }, "Hex cloud dictation").apply { isDaemon = true }.start()
        try {
            return outcome.get(deadlineMs, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            stop(CloudAnswer.Failed(CloudFailure.Timeout))
        } catch (_: InterruptedException) {
            // MicCapture.close(): the screen or keyboard is going away.
            stop(CloudAnswer.Abandoned)
            Thread.currentThread().interrupt()
        } catch (_: ExecutionException) {
            return CloudAnswer.Failed(CloudFailure.NoConnection)
        }
        return outcome.getNow(CloudAnswer.Abandoned)
    }

    override fun cancel() = stop(CloudAnswer.Abandoned)

    private fun stop(with: CloudAnswer) {
        if (!outcome.complete(with)) return
        val open = synchronized(lock) { connection } ?: return
        // Off the caller's thread: ✕ is a tap on the main one, where Android refuses to touch a socket.
        Thread({ runCatching { open.disconnect() } }, "Hex cloud cancel").apply { isDaemon = true }.start()
    }

    private fun post(): CloudAnswer {
        val http = try { open(URL(request.url)) } catch (_: Exception) { return CloudAnswer.Failed(CloudFailure.BadAddress) }
        synchronized(lock) { connection = http }
        var finished = false
        try {
            http.requestMethod = "POST"
            http.connectTimeout = connectMs
            http.readTimeout = readMs
            http.doOutput = true
            http.useCaches = false
            http.instanceFollowRedirects = false
            http.setRequestProperty("Authorization", "Bearer $key")
            http.setRequestProperty("Content-Type", request.contentType)
            http.setRequestProperty("Accept", "application/json")
            // Not Android's own, which names the phone's model and build.
            http.setRequestProperty("User-Agent", "Hex/1")
            http.setFixedLengthStreamingMode(request.body.size)
            // Discarded before it connected: no audio goes out.
            if (outcome.isDone) return CloudAnswer.Abandoned
            http.connect()
            if (outcome.isDone) return CloudAnswer.Abandoned
            http.outputStream.use { it.write(request.body) }
            // A streamed body can't be sent again for authentication, so some HttpURLConnections report a 401 this way.
            val status = try { http.responseCode } catch (e: HttpRetryException) { return cloudAnswer(e.responseCode(), "", key) }
            val body = (if (status >= 400) http.errorStream else http.inputStream)?.use { input ->
                val read = ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    read.write(buffer, 0, n)
                    if (read.size() > LARGEST_ANSWER) return CloudAnswer.Failed(CloudFailure.Unreadable, status)
                }
                read.toByteArray().decodeToString()
            }.orEmpty()
            finished = true
            return cloudAnswer(status, body, key)
        } catch (_: SocketTimeoutException) {
            return CloudAnswer.Failed(CloudFailure.Timeout)
        } catch (_: IOException) {
            return CloudAnswer.Failed(CloudFailure.NoConnection)
        } catch (_: Exception) {
            // A phone that lets the person refuse an app the network throws SecurityException.
            return CloudAnswer.Failed(CloudFailure.NoConnection)
        } finally {
            // An answer read to its end leaves the connection open for the next dictation, which then skips the handshake.
            if (!finished) http.disconnect()
        }
    }

    companion object {
        /** Far more than a minute of speech: a larger answer isn't a transcript. */
        const val LARGEST_ANSWER = 1 shl 20
        /** HTTPS or nothing, whatever the address in Settings was checked for. */
        fun https(url: URL): HttpURLConnection {
            require(url.protocol == "https")
            return url.openConnection() as HttpURLConnection
        }
    }
}
