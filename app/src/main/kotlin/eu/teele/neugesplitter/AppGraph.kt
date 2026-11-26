package eu.teele.neugesplitter

import android.app.Application
import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.work.Configuration
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import eu.teele.neugesplitter.backend.s3.Credentials
import eu.teele.neugesplitter.backend.s3.S3Location
import eu.teele.neugesplitter.backend.s3.S3LogStore
import eu.teele.neugesplitter.domain.category.BuiltInCategory
import eu.teele.neugesplitter.domain.category.CategoryModel
import eu.teele.neugesplitter.domain.value.EntryDate
import eu.teele.neugesplitter.format.crypto.KageCodec
import eu.teele.neugesplitter.storage.Database
import eu.teele.neugesplitter.storage.GroupRepository
import eu.teele.neugesplitter.storage.settings.BackendSettings
import eu.teele.neugesplitter.storage.settings.KeystoreVault
import eu.teele.neugesplitter.storage.settings.Secrets
import eu.teele.neugesplitter.storage.settings.SecretsDatabase
import eu.teele.neugesplitter.sync.AttachmentFiles
import eu.teele.neugesplitter.sync.Keyring
import eu.teele.neugesplitter.sync.LogStore
import eu.teele.neugesplitter.ui.longDate
import eu.teele.neugesplitter.ui.sync.ago
import eu.teele.neugesplitter.work.MORNING
import eu.teele.neugesplitter.work.Mornings
import eu.teele.neugesplitter.work.Notifications
import eu.teele.neugesplitter.work.Syncing
import eu.teele.neugesplitter.work.WorkPolls
import java.io.File
import java.io.FileInputStream
import java.nio.channels.FileChannel
import java.security.SecureRandom
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** The composition root: everything is constructed here, once (architecture.md 2). */
class AppGraph(context: Context) {

    val groups =
        GroupRepository(
            AndroidSqliteDriver(
                Database.Schema,
                context,
                "neugesplitter.db",
                callback =
                    object : AndroidSqliteDriver.Callback(Database.Schema) {
                        // Reads outside a transaction then go on beside one.
                        override fun onConfigure(db: SupportSQLiteDatabase) {
                            db.enableWriteAheadLogging()
                        }
                    },
            )
        )

    val preferences = Preferences(context)

    val lock = Lock({ preferences.appLock.value })

    val languages: Languages = SystemLanguages(context)

    /** Work that outlives any screen. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val codec = KageCodec()

    val keyring = Keyring(codec)

    /** Whether the app is on screen, as [MainActivity] sets it. */
    @Volatile var shown = false

    val notifications = Notifications(context, groups) { shown }

    val mornings = Mornings(context)

    /** The backend at a location, given its secret key. */
    val stores: (BackendSettings, String) -> LogStore = { at, secretKey ->
        S3LogStore(
            S3Location(
                at.endpoint,
                at.bucket,
                at.prefix,
                at.region,
                at.pathStyle,
                Credentials(at.accessKey, secretKey),
            )
        )
    }

    /** Every group's attachments, in the app's own files (format-spec 9). */
    val attachmentFiles = AttachmentFiles(File(context.filesDir, ATTACHMENTS))

    val syncing =
        Syncing(
            groups = groups,
            secrets =
                Secrets(
                    AndroidSqliteDriver(SecretsDatabase.Schema, context, "secrets.db"),
                    KeystoreVault(),
                ),
            keyring = keyring,
            codec = codec,
            scope = scope,
            today = ::today,
            now = ::now,
            stores = stores,
            polls = WorkPolls(context),
            received = {
                notifications.received(it)
                // Another member may have made one due; before the morning, the morning tells it.
                notifications.suggested(it, today(), LocalTime.now() >= MORNING)
            },
            attachments = attachmentFiles,
        )

    val attachments = Attachments(context, attachmentFiles, syncing::attachment)

    private val random = SecureRandom()

    /** Mapped from the apk when first asked, so that it costs no startup time. */
    private val categories by lazy {
        context.assets.openFd("categories.bin").use { fd ->
            FileInputStream(fd.fileDescriptor).channel.use {
                CategoryModel(it.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.length))
            }
        }
    }

    /** The category a new entry's description suggests, if any (EN-13). */
    fun guess(description: String): BuiltInCategory? = categories.guess(description)

    /** The categories the description most likely is of, most likely first, at most [count]. */
    fun rank(description: String, count: Int = 3): List<BuiltInCategory> {
        val probabilities = categories.probabilities(description)
        return categories.labels.indices
            .filter {
                val label = categories.labels[it]
                label != null && label != BuiltInCategory.TRANSFER && probabilities[it] >= 0.05f
            }
            .sortedByDescending { probabilities[it] }
            .take(count)
            .mapNotNull { categories.labels[it] }
    }

    /** A fresh random identifier, as 32 hex characters (TR-24). */
    fun identifier(): String {
        val bytes = ByteArray(16).also(random::nextBytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /** The installation's local date, which decides which occurrences are due (RE-14). */
    fun today(): EntryDate = EntryDate.of(LocalDate.now())

    fun now(): Instant = Instant.now()
}

/** Where in the app's files attachments are held, as the file provider shares them too. */
const val ATTACHMENTS = "attachments"

class Neugesplitter : Application(), Configuration.Provider {

    val graph by lazy { AppGraph(this) }

    // WorkManager starts on demand, when first asked for, with this configuration.
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()
        graph.notifications.channel()
        graph.syncing.start()
        graph.scope.launch { graph.mornings.schedule() }
        val locale = resources.configuration.locales[0]
        // Loading the locale's date data takes the main thread over 100 ms otherwise.
        graph.scope.launch {
            longDate(graph.today(), locale)
            ago(Instant.EPOCH, Instant.EPOCH, locale)
        }
    }
}
