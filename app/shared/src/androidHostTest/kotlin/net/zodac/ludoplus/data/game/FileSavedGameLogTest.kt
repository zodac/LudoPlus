package net.zodac.ludoplus.data.game

import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import okio.FileSystem
import okio.IOException

/** [FileSavedGameLog] on a real file system: in androidHostTest for [FileSystem.SYSTEM]. */
class FileSavedGameLogTest {

    private val fileSystem = FileSystem.SYSTEM
    private val folder = FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "saved-game-log-${Random.nextLong().toULong()}"
    private val path = folder / SAVED_GAME_LOG_FILE_NAME

    @AfterTest
    fun removeFolder() {
        fileSystem.deleteRecursively(folder)
    }

    @Test
    fun `lines are written whole - added to - and read back - with no file none`() {
        val log = FileSavedGameLog(fileSystem, path)
        assertEquals(emptyList(), log.read())
        // Nothing to add to.
        assertFailsWith<IOException> { log.append(listOf("x")) }

        log.write(listOf("header", "one"))
        log.append(listOf("two", "three"))
        assertEquals(listOf("header", "one", "two", "three"), log.read())
        log.write(listOf("again"))
        assertEquals(listOf("again"), log.read())
        // The whole write's own file has taken the log's place.
        assertFalse(fileSystem.exists(folder / "$SAVED_GAME_LOG_FILE_NAME.tmp"))

        log.delete()
        assertEquals(emptyList(), log.read())
        log.delete()
    }

    @Test
    fun `a last line the app stopped part-way through isn't read`() {
        val log = FileSavedGameLog(fileSystem, path)
        log.write(listOf("header", "one"))
        fileSystem.appendingSink(path).use { sink -> okio.Buffer().writeUtf8("{\"ev").let { sink.write(it, it.size) } }
        assertEquals(listOf("header", "one"), log.read())
    }
}
