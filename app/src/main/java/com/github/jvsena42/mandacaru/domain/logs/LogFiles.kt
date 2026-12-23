package com.github.jvsena42.mandacaru.domain.logs

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * The node's log inside its data dir. The node moves a full [CURRENT] to [PREVIOUS] and starts a
 * new one, so the most recent lines can be spread over both.
 */
object LogFiles {

    const val CURRENT = "debug.log"
    const val PREVIOUS = "debug.log.1"

    /** The log files that exist in [dataDir], oldest first. */
    fun existingIn(dataDir: File): List<File> =
        listOf(PREVIOUS, CURRENT).map { File(dataDir, it) }.filter { it.isFile }

    /**
     * The last [maxLines] lines of [files], given oldest first. Reads at most [maxBytes] from the
     * end of each file, however big it is, and skips a file that is gone: the node may rename its
     * log at any time.
     */
    fun tail(files: List<File>, maxLines: Int, maxBytes: Int = MAX_TAIL_BYTES): List<String> {
        val lines = ArrayDeque<String>()
        for (file in files.asReversed()) {
            if (lines.size >= maxLines) break
            lines.addAll(0, readTail(file, maxBytes).takeLast(maxLines - lines.size))
        }
        return lines
    }

    private fun readTail(file: File, maxBytes: Int): List<String> = runCatching {
        RandomAccessFile(file, "r").use { input ->
            val length = input.length()
            val start = (length - maxBytes).coerceAtLeast(0)
            val bytes = ByteArray((length - start).toInt())
            input.seek(start)
            input.readFully(bytes)
            val lines = String(bytes, Charsets.UTF_8).removeSuffix("\n").lines()
            // Starting mid-file most likely cut the first line
            if (start > 0) lines.drop(1) else lines
        }.filterNot { it.isEmpty() }
    }.onFailure { if (it !is IOException) throw it }.getOrDefault(emptyList())

    private const val MAX_TAIL_BYTES = 512 * 1024
}
