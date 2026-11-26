package eu.teele.neugesplitter.sync

import eu.teele.neugesplitter.domain.Malformed
import eu.teele.neugesplitter.domain.value.AttachmentName
import eu.teele.neugesplitter.sync.ObjectNumber.Companion.ROOT
import eu.teele.neugesplitter.sync.reader.Reader
import eu.teele.neugesplitter.sync.writer.Halt
import eu.teele.neugesplitter.sync.writer.Upload
import eu.teele.neugesplitter.sync.writer.Writer
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * One group's sync against [store], one step at a time however many ask for it: a deferred poll
 * firing during a manual sync waits for it (TR-15). Use one per group. The attachments in [held] go
 * up before the events that name them (format-spec 9).
 */
class GroupSync(
    private val store: LogStore,
    private val local: LocalLog,
    private val sealing: Sealing,
    private val held: HeldAttachments? = null,
) {

    private val reader = Reader(store, local, sealing)
    private val writer = Writer(store, local, sealing)
    private val lock = Mutex()

    /**
     * Lists from the highest object this installation holds, confirming the backend still holds it
     * too (TR-40), applies whatever follows it, and writes what is waiting (sync-design 5). A
     * backend that has gone backwards, or holds an object that cannot be applied, is never written
     * to.
     *
     * @throws StoreException if the backend could not be asked.
     */
    suspend fun pass(): Upload =
        lock.withLock {
            val head = local.head()
            val listed = store.listFrom(head?.number ?: ROOT)
            val halted =
                when {
                    head == null -> reader.read(null, listed)
                    listed.firstOrNull() != head.number ->
                        Upload.Halted(head.number, Halt.TRUNCATED)
                    else -> reader.read(head, listed.drop(1))
                }
            halted
                ?: run {
                    upload()
                    writer.write()
                }
        }

    /** Every attachment not uploaded yet; one somebody stored already is as good. */
    private suspend fun upload() {
        val held = held ?: return
        for (name in held.unsent()) {
            val file = held.file(name) ?: continue
            val sealed = File.createTempFile("outgoing", ".part", held.dir)
            try {
                withContext(Dispatchers.IO) {
                    file.inputStream().use { plain ->
                        sealed.outputStream().buffered().use { sealing.seal(plain, it) }
                    }
                }
                store.putAttachment(name, sealed)
                held.sent(name)
            } finally {
                sealed.delete()
            }
        }
    }

    /**
     * Attachment [name], from the device or else from the backend, where it is no more than [limit]
     * bytes; null if the backend holds none (format-spec 9).
     *
     * @throws Malformed if what the backend holds does not open, is larger, or is not [name].
     * @throws StoreException if the backend could not be asked, or sends far more than [limit].
     */
    suspend fun fetch(name: AttachmentName, limit: Long = Long.MAX_VALUE): File? {
        val held = checkNotNull(held) { "no attachments are held for this group" }
        held.file(name)?.let {
            return it
        }
        val sealed = File.createTempFile("incoming", ".part", held.dir.also { it.mkdirs() })
        try {
            if (!store.getAttachment(name, sealed, sealedLimit(limit))) return null
            return withContext(Dispatchers.IO) {
                held.keep(name, limit) { plain ->
                    sealed.inputStream().buffered().use { sealing.open(it, plain) }
                }
            }
        } finally {
            sealed.delete()
        }
    }

    /** Room for age's header and a tag per 64 KiB chunk around [limit] bytes of plaintext. */
    private fun sealedLimit(limit: Long): Long =
        if (limit == Long.MAX_VALUE) limit else limit + (limit / CHUNK + 1) * TAG + HEADER

    private companion object {
        const val CHUNK = 64 * 1024
        const val TAG = 16
        const val HEADER = 4096
    }

    /**
     * Puts a newly encrypted group's [root] object first in its location and retains it, so that
     * its log follows (format-spec 5.1). Finding the same bytes there means an earlier attempt
     * landed.
     *
     * @return false, retaining nothing, if the location holds another root object (BE-9).
     * @throws StoreException if the backend could not be asked.
     */
    suspend fun publish(root: ByteArray): Boolean =
        lock.withLock {
            val there =
                store.createIfAbsent(ROOT, root) == Write.CREATED ||
                    store.get(ROOT)?.contentEquals(root) == true
            if (there) local.rooted(root)
            there
        }
}
