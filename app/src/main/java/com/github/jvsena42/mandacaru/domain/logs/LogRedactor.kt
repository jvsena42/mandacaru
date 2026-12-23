package com.github.jvsena42.mandacaru.domain.logs

import java.io.BufferedReader
import java.io.File
import java.io.IOException

object LogRedactor {

    const val REDACTED = "[redacted]"

    private val descriptorLine = Regex("([Dd]escriptor[^:]*: ).*")
    private val broadcastTxid = Regex("(broadcast transaction )\\p{XDigit}{64}", RegexOption.IGNORE_CASE)
    // A full disk can cut the line before the closing bracket
    private val scriptDebug = Regex("Script\\([^)]*\\)?")
    private val extendedKey = Regex("\\b[xtyzuvYZUV]p(?:ub|rv)[1-9A-HJ-NP-Za-km-z]{100,}")
    private val segwitAddress = Regex(
        "\\b(?:bc|tb|bcrt)1[02-9ac-hj-np-z]{8,87}\\b",
        RegexOption.IGNORE_CASE,
    )

    fun redact(line: String): String = line
        .replace(descriptorLine) { it.groupValues[1] + REDACTED }
        .replace(broadcastTxid) { it.groupValues[1] + REDACTED }
        .replace(scriptDebug, "Script($REDACTED)")
        .replace(extendedKey, REDACTED)
        .replace(segwitAddress, REDACTED)

    /**
     * Writes the redacted lines of [sources], given oldest first, to [target].
     *
     * The node may move its log to the previous file at any time. A source that is gone is
     * skipped, and the newest is opened first: a move in between repeats lines instead of
     * losing them.
     */
    fun copyRedacted(sources: List<File>, target: File) {
        val readers = sources.asReversed().mapNotNull { it.readerOrNull() }.asReversed()
        try {
            target.bufferedWriter().use { writer ->
                readers.asSequence().flatMap { it.lineSequence() }.forEach { line ->
                    writer.write(redact(line))
                    writer.newLine()
                }
            }
        } finally {
            readers.forEach { it.close() }
        }
    }

    private fun File.readerOrNull(): BufferedReader? =
        runCatching { bufferedReader() }.onFailure { if (it !is IOException) throw it }.getOrNull()
}
