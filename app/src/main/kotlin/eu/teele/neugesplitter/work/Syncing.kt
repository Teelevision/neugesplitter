package eu.teele.neugesplitter.work

import eu.teele.neugesplitter.domain.Malformed
import eu.teele.neugesplitter.domain.event.Event
import eu.teele.neugesplitter.domain.value.AttachmentName
import eu.teele.neugesplitter.domain.value.EntryDate
import eu.teele.neugesplitter.domain.value.GroupId
import eu.teele.neugesplitter.domain.value.MemberId
import eu.teele.neugesplitter.format.Unsupported
import eu.teele.neugesplitter.format.crypto.AgeCodec
import eu.teele.neugesplitter.format.crypto.GroupKey
import eu.teele.neugesplitter.format.crypto.TooLittleMemory
import eu.teele.neugesplitter.format.crypto.WrongPassphrase
import eu.teele.neugesplitter.storage.GroupRepository
import eu.teele.neugesplitter.storage.settings.BackendSettings
import eu.teele.neugesplitter.storage.settings.Backends
import eu.teele.neugesplitter.storage.settings.Failure
import eu.teele.neugesplitter.storage.settings.Secrets
import eu.teele.neugesplitter.sync.AttachmentFiles
import eu.teele.neugesplitter.sync.GroupSync
import eu.teele.neugesplitter.sync.Keyring
import eu.teele.neugesplitter.sync.LogStore
import eu.teele.neugesplitter.sync.Sealing
import eu.teele.neugesplitter.sync.StoreException
import eu.teele.neugesplitter.sync.probe.locked
import eu.teele.neugesplitter.sync.writer.Debounce
import eu.teele.neugesplitter.sync.writer.Upload
import java.io.File
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Every shared group's sync while the app runs: a pass once local changes have stopped for as long
 * as the group asks (TR-14, SY-14), at once when asked (TR-13), and in the background at most as
 * often as the group asks (TR-9, SY-13). How each pass ended is recorded for SY-6, and one that
 * could not reach the backend goes again after a while.
 */
class Syncing(
    private val groups: GroupRepository,
    private val secrets: Secrets,
    private val keyring: Keyring,
    private val codec: AgeCodec,
    private val scope: CoroutineScope,
    private val today: () -> EntryDate,
    private val now: () -> Instant,
    /** The backend at a location, given its secret key. */
    private val stores: (BackendSettings, String) -> LogStore,
    private val polls: Polls,
    /** How long a group's changes have to stop before they go up. */
    private val quiet: suspend (GroupId) -> Duration = {
        groups.backends.delay(it).first() ?: Backends.DEFAULT_DELAY
    },
    /** The first wait before a pass that could not reach the backend goes again; it doubles. */
    private val retry: Duration = 30.seconds,
    private val context: CoroutineContext = Dispatchers.IO,
    /** Told about each group a pass succeeded over, which may have received changes (SY-10). */
    private val received: suspend (GroupId) -> Unit = {},
    /** Every group's attachments, which go up with its log (format-spec 9). */
    private val attachments: AttachmentFiles? = null,
) {
    private val running = ConcurrentHashMap<GroupId, Runner>()
    private val opened = AtomicBoolean()
    /** Fetching for a join and giving up on one take turns, so nothing fetched outlives either. */
    private val joining = Mutex()

    /**
     * Starts every group shared already: what is recorded goes up, and each not archived is polled
     * in the background (GR-13). A process started only to poll makes no request beyond the poll's
     * own. What a join left before anybody was chosen is removed first (BE-6).
     */
    fun start() {
        scope.launch(context) {
            joining.withLock { groups.unclaimed().forEach(::discard) }
            groups.backends.connected().forEach {
                runner(it)
                schedule(it)
            }
        }
    }

    /**
     * Fetches what others wrote meanwhile into every shared group not archived, once per process
     * (SY-2, GR-13).
     */
    fun opened() {
        if (opened.getAndSet(true)) return
        scope.launch(context) {
            groups.backends.connected().filterNot(groups::archived).forEach {
                runner(it).debounce.now()
            }
        }
    }

    /**
     * Runs a pass over group [id] and returns once it has ended, as a background poll does (TR-9).
     * A group no longer shared, or archived, is polled no more.
     */
    suspend fun poll(id: GroupId) =
        withContext(context) {
            if (groups.backends.settings(id) == null || groups.archived(id)) {
                return@withContext polls.cancel(id)
            }
            runner(id).pass()
        }

    /** Has group [id] polled at most every [interval] from now on (SY-13). */
    fun interval(id: GroupId, interval: Duration) {
        groups.backends.setInterval(id, interval)
        if (!groups.archived(id)) polls.schedule(id, interval)
    }

    /**
     * Archives group [id] on this installation, or takes it out (GR-13). An archived group is not
     * polled in the background; what is changed in it still goes up.
     */
    suspend fun archive(id: GroupId, archived: Boolean) =
        withContext(context) {
            groups.archive(id, archived)
            schedule(id)
        }

    /**
     * A new encrypted group's key and root object, locked with [passphrase] (format-spec 5.1). It
     * is made once and handed to every [connect] attempt, so that a retry publishes the same bytes.
     * Unlike [Keyring.unlock], [passphrase] is kept, for [connect] to seal; [NewKey.wipe] wipes it.
     */
    suspend fun newKey(passphrase: CharArray): NewKey =
        withContext(Dispatchers.Default) {
            val key = codec.generate()
            NewKey(key, codec.lock(key, passphrase.copyOf()), passphrase)
        }

    /**
     * Shares group [id] through the backend at [settings] and syncs it at once. An encrypted group
     * publishes its [newKey]'s root object first, and its log follows it. One that stopped being
     * shared keeps [passphrase], which [unlockKept] took (BE-17); it stays the caller's.
     *
     * @return false, keeping nothing, if the location already holds another root object (BE-9).
     * @throws StoreException if the backend could not be asked; nothing is kept then either.
     */
    suspend fun connect(
        id: GroupId,
        settings: BackendSettings,
        secretKey: String,
        newKey: NewKey? = null,
        passphrase: CharArray? = null,
    ): Boolean =
        withContext(context) {
            running.remove(id)?.scope?.cancel()
            val store = stores(settings, secretKey)
            if (newKey != null) {
                val sealing = Sealing.Encrypted(codec, newKey.key)
                val published =
                    GroupSync(store, groups.local(id, today), sealing).publish(newKey.root)
                if (!published) return@withContext false
                secrets.keepPassphrase(id, newKey.passphrase)
                secrets.keepGroupKey(id, newKey.key.encoded())
                keyring.hold(id, newKey.key)
            }
            if (passphrase != null) {
                secrets.keepPassphrase(id, passphrase)
                keyring[id]?.let { secrets.keepGroupKey(id, it.encoded()) }
            }
            secrets.keepSecretKey(id, secretKey)
            groups.backends.connect(id, settings)
            runner(id).debounce.now()
            schedule(id)
            true
        }

    /** Runs a pass over group [id] without waiting (SY-9). */
    fun now(id: GroupId) {
        running[id]?.debounce?.now()
    }

    /**
     * Has group [id] neither send nor fetch anything while [paused], and sync again after (SY-16).
     */
    fun pause(id: GroupId, paused: Boolean) {
        scope.launch(context) {
            groups.backends.setPaused(id, paused)
            if (!paused) runner(id).debounce.now()
        }
    }

    /** Drops what group [id]'s backend does not hold yet, while it is paused (SY-17). */
    suspend fun discardUnsynced(id: GroupId) = withContext(context) { runner(id).discard() }

    /**
     * The group whose log follows the encrypted [root] in [store], once [passphrase] opens it; its
     * key is held for [fetch]. Null if no group's log follows it. [passphrase] stays the caller's.
     *
     * @throws WrongPassphrase if [passphrase] does not open [root].
     * @throws eu.teele.neugesplitter.format.crypto.TooLittleMemory if scrypt does not fit.
     * @throws StoreException if the backend could not be asked.
     */
    suspend fun unlock(store: LogStore, root: ByteArray, passphrase: CharArray): GroupId? =
        withContext(context) {
            val key =
                try {
                    withContext(Dispatchers.Default) { codec.unlock(root, passphrase) }
                } catch (_: Malformed) {
                    return@withContext null
                } catch (_: Unsupported) {
                    return@withContext null
                }
            locked(store, root, Sealing.Encrypted(codec, key))?.also { keyring.hold(it, key) }
        }

    /**
     * Unlocks the root object encrypted group [id] kept when it stopped being shared, holding its
     * key for [connect] (BE-17). [passphrase] stays the caller's.
     *
     * @throws WrongPassphrase if [passphrase] does not open it.
     * @throws TooLittleMemory if scrypt does not fit.
     */
    suspend fun unlockKept(id: GroupId, passphrase: CharArray) {
        val root = withContext(context) { checkNotNull(groups.backends.root(id)) }
        val key = withContext(Dispatchers.Default) { codec.unlock(root, passphrase) }
        keyring.hold(id, key)
    }

    /**
     * Fetches group [id]'s history from [store] for a join, before anybody is chosen to act as in
     * it (SY-7, BE-6); [root] is an encrypted group's, [unlock]ed already. Until [join], it is
     * [abandon]ed or removed at the next start.
     *
     * @return where the history stops being one that can be applied, keeping none of it; null once
     *   all of it is held.
     * @throws StoreException if the backend could not be asked; what was fetched stays for a retry.
     */
    suspend fun fetch(id: GroupId, store: LogStore, root: ByteArray?): Upload.Halted? =
        withContext(context) {
            joining.withLock {
                val local = groups.local(id, today, context)
                val sealing =
                    if (root == null) Sealing.Plain
                    else Sealing.Encrypted(codec, checkNotNull(keyring[id]) { "not unlocked" })
                if (root != null && local.head() == null) local.rooted(root)
                val halted = GroupSync(store, local, sealing).pass() as? Upload.Halted
                if (halted != null) discard(id)
                halted
            }
        }

    /**
     * Joins group [id], [fetch]ed already or held since it stopped being shared (BE-17), acting as
     * [me] after appending [events] (BE-6), and shares it through [settings] from then on.
     * [passphrase], an encrypted group's, stays the caller's.
     */
    suspend fun join(
        id: GroupId,
        settings: BackendSettings,
        secretKey: String,
        passphrase: CharArray?,
        me: MemberId,
        events: List<Event>,
    ) {
        withContext(context) {
            joining.withLock {
                secrets.keepSecretKey(id, secretKey)
                passphrase?.let { secrets.keepPassphrase(id, it) }
                keyring[id]?.let { secrets.keepGroupKey(id, it.encoded()) }
                groups.backends.connect(id, settings)
                if (events.isNotEmpty()) groups.append(id, events, today())
                // Acting as somebody is what makes the group this installation's to keep.
                groups.actAs(id, me)
            }
            runner(id).debounce.now()
            schedule(id)
        }
    }

    /** Removes what joining group [id] fetched, unless it was joined after all. */
    fun abandon(id: GroupId) {
        scope.launch(context) { joining.withLock { if (groups.actingAs(id) == null) discard(id) } }
    }

    /** Group [id]'s secret key, to invite somebody with (BE-18); null if it no longer opens. */
    suspend fun secretKey(id: GroupId): String? = withContext(context) { secrets.secretKey(id) }

    /** Encrypted group [id]'s passphrase, to invite with (BE-18); null if it no longer opens. */
    suspend fun passphrase(id: GroupId): String? =
        withContext(context) {
            secrets.passphrase(id)?.let { String(it).also { _ -> it.fill('\u0000') } }
        }

    /**
     * Attachment [name] of group [id], held or else fetched from its backend, where it is no more
     * than [limit] bytes (EN-11); null if neither has it, or the group is paused (SY-16).
     *
     * @throws Malformed if what the backend holds is not [name], or is larger.
     * @throws StoreException if the backend could not be asked.
     */
    suspend fun attachment(id: GroupId, name: AttachmentName, limit: Long): File? =
        withContext(context) {
            val held = attachments?.of(id) ?: return@withContext null
            held.file(name)
                ?: if (groups.backends.settings(id) == null || groups.backends.paused(id)) null
                else runner(id).fetch(name, limit)
        }

    /** Stops syncing group [id] and forgets its secrets and files, as deleting it does (GR-11). */
    fun forget(id: GroupId) {
        running.remove(id)?.scope?.cancel()
        polls.cancel(id)
        secrets.forget(id)
        attachments?.forget(id)
    }

    /**
     * Stops sharing group [id] and forgets where its backend is and every secret of it. Its history
     * stays, so that it can be connected again where it is kept (BE-17).
     */
    fun unshare(id: GroupId) {
        running.remove(id)?.scope?.cancel()
        polls.cancel(id)
        secrets.forget(id)
        keyring.forget(id)
        groups.backends.disconnect(id)
    }

    /** [forget]s every group (PR-9). */
    fun forgetAll() {
        running.keys.toList().forEach { running.remove(it)?.scope?.cancel() }
        polls.cancelAll()
        secrets.forgetAll()
        attachments?.forgetAll()
    }

    private fun runner(id: GroupId): Runner = running.computeIfAbsent(id, ::Runner)

    private fun discard(id: GroupId) {
        groups.delete(id)
        secrets.forget(id)
        attachments?.forget(id)
    }

    private suspend fun schedule(id: GroupId) {
        if (groups.archived(id)) return polls.cancel(id)
        polls.schedule(id, groups.backends.interval(id, context).first() ?: return)
    }

    private inner class Runner(private val id: GroupId) {

        val scope =
            CoroutineScope(
                this@Syncing.scope.coroutineContext +
                    SupervisorJob(this@Syncing.scope.coroutineContext[Job]) +
                    context
            )
        val debounce =
            Debounce(scope, { quiet(id) }) {
                pass()
                if (groups.backends.state(id, context).first()?.waiting == 0L) polls.settled(id)
            }
        private val lock = Mutex()
        private var sync: GroupSync? = null
        private var again: Job? = null
        private var failures = 0

        init {
            scope.launch {
                groups.backends
                    .state(id, context)
                    .map { it?.waiting ?: 0 }
                    .distinctUntilChanged()
                    .filter { it > 0 }
                    .collect {
                        debounce.changed()
                        // A process frozen or ended meanwhile would leave them to the next poll.
                        val wait = quiet(id)
                        if (wait.isPositive()) polls.pending(id, wait + BACKSTOP)
                    }
            }
        }

        /** One at a time, so that a poll and a manual sync share one [GroupSync] (TR-15). */
        suspend fun pass() = lock.withLock { attempt() }

        suspend fun fetch(name: AttachmentName, limit: Long): File? {
            val sync = lock.withLock { sync ?: built()?.also { sync = it } } ?: return null
            return sync.fetch(name, limit)
        }

        /** Between passes, so that none sends what is being dropped; its sync starts afresh. */
        suspend fun discard() =
            lock.withLock {
                if (!groups.backends.paused(id)) return@withLock
                groups.discardUnsynced(id, today())
                sync = null
            }

        private suspend fun attempt() {
            if (groups.backends.paused(id)) return
            again?.cancel()
            val sync = sync ?: built() ?: return groups.backends.failed(id, Failure.LOCKED)
            this.sync = sync
            try {
                when (val upload = sync.pass()) {
                    is Upload.Halted -> groups.backends.halted(id, upload)
                    else -> groups.backends.succeeded(id, now())
                }
                failures = 0
                received(id)
            } catch (e: StoreException) {
                val failure = Failure.of(e)
                groups.backends.failed(id, failure)
                // Denied and missing wait for a person; the others may pass on their own.
                if (failure == Failure.UNREACHABLE || failure == Failure.FAILED) {
                    val wait = retry * (1 shl minOf(failures++, 4))
                    again =
                        scope.launch {
                            delay(wait)
                            debounce.now()
                        }
                }
            }
        }

        /** The group's sync, or null while a secret it needs is missing or no longer opens. */
        private suspend fun built(): GroupSync? {
            val settings = groups.backends.settings(id) ?: return null
            val secretKey = secrets.secretKey(id) ?: return null
            val root = groups.backends.root(id)
            val sealing =
                if (root == null) Sealing.Plain
                else Sealing.Encrypted(codec, key(root) ?: return null)
            return GroupSync(
                stores(settings, secretKey),
                groups.local(id, today, context),
                sealing,
                attachments?.of(id),
            )
        }

        /** Held, else kept, else unlocked with the kept passphrase and kept from then on. */
        private suspend fun key(root: ByteArray): GroupKey? =
            keyring[id] ?: kept() ?: unlocked(root)?.also { secrets.keepGroupKey(id, it.encoded()) }

        private fun kept(): GroupKey? =
            secrets
                .groupKey(id)
                ?.let {
                    try {
                        codec.key(it)
                    } catch (_: Malformed) {
                        null
                    }
                }
                ?.also { keyring.hold(id, it) }

        private suspend fun unlocked(root: ByteArray): GroupKey? =
            secrets.passphrase(id)?.let {
                try {
                    keyring.unlock(id, root, it)
                } catch (_: WrongPassphrase) {
                    null
                } catch (_: TooLittleMemory) {
                    null
                }
            }
    }
}

/** How much later than its own wait a group's changes go up from the background. */
private val BACKSTOP = 10.seconds

/** What [Syncing.newKey] made: the key, its root object and the passphrase that locks it. */
class NewKey
internal constructor(
    internal val key: GroupKey,
    internal val root: ByteArray,
    internal val passphrase: CharArray,
) {
    fun wipe() {
        passphrase.fill('\u0000')
    }
}
