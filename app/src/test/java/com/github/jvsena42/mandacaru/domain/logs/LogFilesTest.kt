package com.github.jvsena42.mandacaru.domain.logs

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LogFilesTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun write(name: String, vararg lines: String): File =
        folder.newFile(name).apply { writeText(lines.joinToString("") { "$it\n" }) }

    @Test
    fun `lists the files that exist, oldest first`() {
        assertEquals(emptyList<File>(), LogFiles.existingIn(folder.root))

        val current = write(LogFiles.CURRENT, "new")
        assertEquals(listOf(current), LogFiles.existingIn(folder.root))

        val previous = write(LogFiles.PREVIOUS, "old")
        assertEquals(listOf(previous, current), LogFiles.existingIn(folder.root))
    }

    @Test
    fun `tail continues into the previous file when the current one is short`() {
        val files = listOf(write(LogFiles.PREVIOUS, "1", "2", "3"), write(LogFiles.CURRENT, "4", "5"))

        assertEquals(listOf("2", "3", "4", "5"), LogFiles.tail(files, maxLines = 4))
        assertEquals(listOf("5"), LogFiles.tail(files, maxLines = 1))
        assertEquals(listOf("1", "2", "3", "4", "5"), LogFiles.tail(files, maxLines = 10))
    }

    @Test
    fun `tail reads only the end of a big file and drops the line it cuts`() {
        val file = write(LogFiles.CURRENT, "first line", "second", "third")

        assertEquals(listOf("second", "third"), LogFiles.tail(listOf(file), maxLines = 10, maxBytes = 15))
    }

    @Test
    fun `tail of an empty log is empty`() {
        assertEquals(emptyList<String>(), LogFiles.tail(listOf(write(LogFiles.CURRENT)), maxLines = 10))
        assertEquals(emptyList<String>(), LogFiles.tail(emptyList(), maxLines = 10))
    }

    @Test
    fun `a file renamed after it was listed is skipped`() {
        val files = listOf(write(LogFiles.PREVIOUS, "old"), File(folder.root, LogFiles.CURRENT))
        val target = folder.newFile("export.log")

        assertEquals(listOf("old"), LogFiles.tail(files, maxLines = 10))
        LogRedactor.copyRedacted(files, target)
        assertEquals("old\n", target.readText())
    }

    @Test
    fun `export joins the redacted files in order`() {
        val files = listOf(
            write(LogFiles.PREVIOUS, "Descriptor pushed: wpkh(secret)"),
            write(LogFiles.CURRENT, "new"),
        )
        val target = folder.newFile("export.log")

        LogRedactor.copyRedacted(files, target)

        assertEquals("Descriptor pushed: [redacted]\nnew\n", target.readText())
    }
}
