package com.premraj.notiflow.data

import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

internal data class MediaCopyProgress(val bytes: Long, val stopped: Boolean, val overLimit: Boolean)

/** Copy in bounded chunks, checking opt-out before and after each potentially blocking read. */
internal fun copyMediaStream(
    input: InputStream,
    output: OutputStream,
    digest: MessageDigest,
    maxBytes: Long,
    isEnabled: () -> Boolean
): MediaCopyProgress {
    val buffer = ByteArray(64 * 1024)
    var written = 0L
    while (true) {
        if (!isEnabled()) return MediaCopyProgress(written, stopped = true, overLimit = false)
        val read = input.read(buffer)
        if (!isEnabled()) return MediaCopyProgress(written, stopped = true, overLimit = false)
        if (read <= 0) return MediaCopyProgress(written, stopped = false, overLimit = false)
        if (written + read > maxBytes) return MediaCopyProgress(written, stopped = false, overLimit = true)
        digest.update(buffer, 0, read)
        output.write(buffer, 0, read)
        written += read
    }
}
