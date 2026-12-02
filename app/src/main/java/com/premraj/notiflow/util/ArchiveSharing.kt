package com.premraj.notiflow.util

import java.io.File
import kotlinx.coroutines.CancellationException

internal class ArchiveShareException(cause: Exception) : Exception(cause)

/** Keep the encrypted file for the recipient only after a successful launch. */
internal suspend fun createAndShareArchive(create: suspend () -> File, share: (File) -> Unit) {
    val file = create()
    try {
        share(file)
    } catch (cancelled: CancellationException) {
        runCatching { file.delete() }
        throw cancelled
    } catch (error: Exception) {
        runCatching { file.delete() }
        throw ArchiveShareException(error)
    }
}
