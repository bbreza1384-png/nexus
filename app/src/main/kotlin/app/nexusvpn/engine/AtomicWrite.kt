package app.nexusvpn.engine

import java.io.File
import java.io.IOException

/** A crash in the middle leaves the old file, not half of the new one. */
internal fun File.writeAtomic(text: String) {
    val tmp = File.createTempFile(name, ".tmp", parentFile)
    tmp.writeText(text)
    if (!tmp.renameTo(this)) {
        tmp.delete()
        throw IOException("Could not save $name")
    }
}
