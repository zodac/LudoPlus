package net.zodac.ludoplus.data.game

import okio.FileSystem
import okio.Path
import okio.buffer
import okio.use

/** The saved game's log file ([FileSavedGameLog]): in the same folder as the preferences files. */
const val SAVED_GAME_LOG_FILE_NAME = "in_progress_game.log"

/**
 * Where the saved game's move log is kept ([InProgressGameRepository]): lines of text, written whole or added to at the
 * end, so a move adds its own line rather than the whole log being written again.
 */
interface SavedGameLog {

    /** Every whole line, first first: none with nothing kept. A last line the app stopped part-way through isn't one. */
    fun read(): List<String>

    /** [lines] in place of every line there was: all of them, or, where the write fails, none. */
    fun write(lines: List<String>)

    /** [lines] added at the end. Throws with nothing kept to add to. */
    fun append(lines: List<String>)

    /** Forgets every line. */
    fun delete()

    /** Kept in memory alone, for as long as this lives: for a test. */
    class InMemory : SavedGameLog {
        private var lines: List<String>? = null

        override fun read(): List<String> = lines.orEmpty()

        override fun write(lines: List<String>) {
            this.lines = lines.toList()
        }

        override fun append(lines: List<String>) {
            this.lines = checkNotNull(this.lines) { "No log to add to" } + lines
        }

        override fun delete() {
            lines = null
        }
    }
}

/**
 * A [SavedGameLog] in the file at [path] on [fileSystem], each line ended by a line feed. A whole write goes to [path]
 * with ".tmp" added, which then takes its place.
 */
class FileSavedGameLog(private val fileSystem: FileSystem, private val path: Path) : SavedGameLog {

    private val temporary: Path = requireNotNull(path.parent) { "No folder for $path" } / "${path.name}.tmp"

    override fun read(): List<String> {
        if (!fileSystem.exists(path)) return emptyList()
        // What follows the last line feed is a line cut short, or nothing.
        return fileSystem.read(path) { readUtf8() }.split('\n').dropLast(1)
    }

    override fun write(lines: List<String>) {
        fileSystem.createDirectories(temporary.parent!!)
        fileSystem.write(temporary) { lines.forEach { writeUtf8(it).writeUtf8("\n") } }
        fileSystem.atomicMove(temporary, path)
    }

    override fun append(lines: List<String>) {
        fileSystem.appendingSink(path, mustExist = true).buffer().use { sink -> lines.forEach { sink.writeUtf8(it).writeUtf8("\n") } }
    }

    override fun delete() {
        fileSystem.delete(path, mustExist = false)
    }
}
