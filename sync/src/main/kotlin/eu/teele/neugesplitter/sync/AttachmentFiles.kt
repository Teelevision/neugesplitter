package eu.teele.neugesplitter.sync

import eu.teele.neugesplitter.domain.Malformed
import eu.teele.neugesplitter.domain.value.AttachmentName
import eu.teele.neugesplitter.domain.value.GroupId
import java.io.File
import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream
import java.security.DigestOutputStream
import java.security.MessageDigest

/** Every group's attachments this installation holds, a directory each under [root]. */
class AttachmentFiles(private val root: File) {

    fun of(group: GroupId): HeldAttachments = HeldAttachments(File(root, group.hex))

    /** Removes all of group [group]'s, as removing the group from the device does. */
    fun forget(group: GroupId) {
        File(root, group.hex).deleteRecursively()
    }

    fun forgetAll() {
        root.deleteRecursively()
    }
}

/**
 * One group's attachments as this installation holds them, in plaintext and named by the SHA-256 of
 * their content (format-spec 9). Those still to be uploaded are marked so, which outlasts a restart
 * and waits, in a group not shared, until it is.
 */
class HeldAttachments(val dir: File) {

    /** What is held as [name], or null. */
    fun file(name: AttachmentName): File? = File(dir, name.hex).takeIf { it.isFile }

    fun unsent(): List<AttachmentName> =
        dir.listFiles()
            .orEmpty()
            .filter { it.name.endsWith(UNSENT) }
            .mapNotNull {
                runCatching { AttachmentName.parse(it.name.removeSuffix(UNSENT)) }.getOrNull()
            }
            .filter { file(it) != null }
            .sorted()

    fun sent(name: AttachmentName) {
        File(dir, name.hex + UNSENT).delete()
    }

    /** Marks [name] to be uploaded, before an event names it. */
    fun unsend(name: AttachmentName) {
        dir.mkdirs()
        File(dir, name.hex + UNSENT).createNewFile()
    }

    /**
     * Keeps what [write] writes, named by its hash, and marks it to be uploaded if [unsend].
     *
     * @throws IOException if the file could not be written.
     */
    fun keep(unsend: Boolean, write: (OutputStream) -> Unit): Kept =
        kept(null, Long.MAX_VALUE, unsend, write)

    /**
     * Keeps what [write] writes as [name], which it must hash to and be no more than [limit] bytes.
     *
     * @throws Malformed if it does not, and nothing is kept.
     */
    fun keep(name: AttachmentName, limit: Long, write: (OutputStream) -> Unit): File {
        kept(name, limit, false, write)
        return File(dir, name.hex)
    }

    private fun kept(
        expected: AttachmentName?,
        limit: Long,
        unsend: Boolean,
        write: (OutputStream) -> Unit,
    ): Kept {
        dir.mkdirs()
        val temp = File.createTempFile("keeping", ".part", dir)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var size = 0L
            DigestOutputStream(temp.outputStream().buffered(), digest).use { hashed ->
                val counted =
                    object : FilterOutputStream(hashed) {
                        override fun write(b: Int) {
                            if (++size > limit) throw TooLarge()
                            out.write(b)
                        }

                        override fun write(b: ByteArray, off: Int, len: Int) {
                            size += len
                            if (size > limit) throw TooLarge()
                            out.write(b, off, len)
                        }
                    }
                try {
                    write(counted)
                } catch (_: TooLarge) {
                    throw Malformed("an attachment is larger than $limit bytes")
                }
            }
            val name = AttachmentName.parse(digest.digest().toHex())
            if (expected != null && name != expected) {
                throw Malformed("an attachment does not hash to its name")
            }
            if (unsend) File(dir, name.hex + UNSENT).createNewFile()
            val target = File(dir, name.hex)
            if (!target.isFile && !temp.renameTo(target)) {
                throw IOException("could not keep attachment $name")
            }
            return Kept(name, size)
        } finally {
            temp.delete()
        }
    }

    private class TooLarge : IOException()

    private companion object {
        const val UNSENT = ".unsent"

        fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
    }
}

/** An attachment as kept: its name, and how many bytes it is. */
data class Kept(val name: AttachmentName, val size: Long)
