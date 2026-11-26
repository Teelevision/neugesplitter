package eu.teele.neugesplitter.work

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import eu.teele.neugesplitter.MainActivity
import eu.teele.neugesplitter.R
import eu.teele.neugesplitter.domain.history.history
import eu.teele.neugesplitter.domain.history.steps
import eu.teele.neugesplitter.domain.value.EntryDate
import eu.teele.neugesplitter.domain.value.GroupId
import eu.teele.neugesplitter.storage.GroupRepository
import eu.teele.neugesplitter.ui.formatted
import eu.teele.neugesplitter.ui.history.mediumDate
import eu.teele.neugesplitter.ui.history.told
import kotlinx.coroutines.flow.first

/**
 * Tells about changes others made to a shared group once a pass in the background has received them
 * (SY-10): one notification per group, listing what is not seen yet and was not on one swiped away,
 * newest first, which opening the app clears. Each change is told about once; while the app is on
 * screen, Activity shows them instead (HI-5). Suggestions waiting are told about apart (RE-12).
 * Nothing is told about a group archived (GR-13).
 */
class Notifications(
    private val context: Context,
    private val groups: GroupRepository,
    /** Whether the app is on screen. */
    private val shown: () -> Boolean,
) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    /**
     * Each group's newest log position told about or received on screen, by hex id, the newest on a
     * notification swiped away, by hex id and `.dismissed`, and the suggestions told about, as
     * series and due date, by hex id and `.suggested`.
     */
    private val told = context.getSharedPreferences("notified", Context.MODE_PRIVATE)

    /** Creates the channels, or renames them after a change of language. */
    fun channel() {
        val channel =
            NotificationChannel(
                CHANNEL,
                context.getString(R.string.notification_channel),
                NotificationManager.IMPORTANCE_DEFAULT,
            )
        channel.description = context.getString(R.string.notification_channel_description)
        val suggestions =
            NotificationChannel(
                SUGGESTIONS,
                context.getString(R.string.suggestions_channel),
                NotificationManager.IMPORTANCE_DEFAULT,
            )
        suggestions.description = context.getString(R.string.suggestions_channel_description)
        manager.createNotificationChannels(listOf(channel, suggestions))
    }

    /** Tells about what a pass over group [id] received that is newer than anything told yet. */
    suspend fun received(id: GroupId) {
        val after = told.getInt(dismissedKey(id), -1)
        val unseen = groups.unseen(id).first().filterTo(mutableSetOf()) { it > after }
        val newest = unseen.maxOrNull() ?: return
        if (newest <= told.getInt(id.hex, -1)) return
        told.edit().putInt(id.hex, newest).apply()
        if (shown() || groups.archived(id) || !manager.areNotificationsEnabled()) return
        val group = groups.load(id) ?: return
        val events = groups.events(id)
        val fresh = unseen.mapNotNullTo(mutableSetOf()) { events.getOrNull(it)?.id }
        val news =
            steps(history(events)).asReversed().filter { step ->
                step.parts.any { it.event in fresh }
            }
        if (news.isEmpty()) return
        val resources = context.resources
        val locale = resources.configuration.locales[0]
        val names = group.members.mapValues { it.value.name }
        val categories = group.categories
        val headlines =
            news.map {
                resources.told(it.happening, names, categories, group.scale, locale).headline
            }
        val lines = Notification.InboxStyle()
        headlines.take(LINES).forEach(lines::addLine)
        val more = headlines.size - LINES
        if (more > 0) {
            lines.setSummaryText(
                resources.getQuantityString(R.plurals.notification_more, more, more)
            )
        }
        fun broadcast(action: String) =
            PendingIntent.getBroadcast(
                context,
                0,
                Intent(context, NotificationReceiver::class.java)
                    .setAction(action)
                    .setIdentifier(id.hex)
                    .putExtra(NotificationReceiver.GROUP, id.hex)
                    .putExtra(NotificationReceiver.UNTIL, newest),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val notification =
            Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_activity)
                .setContentTitle(listOfNotNull(group.emoji, group.name).joinToString(" "))
                .setContentText(headlines.first())
                .setStyle(lines)
                .setNumber(headlines.size)
                .setWhen(news.first().happening.at.toEpochMilli())
                .setShowWhen(true)
                .setContentIntent(open(id))
                .addAction(
                    Notification.Action.Builder(
                            Icon.createWithResource(context, R.drawable.ic_activity),
                            context.getString(R.string.mark_all_read),
                            broadcast(NotificationReceiver.READ),
                        )
                        .build()
                )
                .setDeleteIntent(broadcast(NotificationReceiver.DISMISSED))
                .setAutoCancel(true)
                .build()
        manager.notify(id.hex, NOTIFICATION, notification)
    }

    /**
     * Tells about the suggestions waiting in group [id] on [today] (RE-12): one notification per
     * group, apart from its changes, newest due first. It goes off for suggestions not told about
     * yet, and only where [alert] says it is late enough in the day; else it only follows what was
     * decided meanwhile, and goes once none are left. Swiped away, it stays away until a new one.
     */
    fun suggested(id: GroupId, today: EntryDate, alert: Boolean) {
        if (groups.archived(id)) return manager.cancel(id.hex, SUGGESTED)
        val group = groups.load(id) ?: return
        val waiting = group.occurrences(today).filter { it.pending }.sortedByDescending { it.due }
        val keys = waiting.mapTo(mutableSetOf()) { "${it.series.hex}:${it.due}" }
        val before = told.getStringSet(suggestedKey(id), null).orEmpty()
        val fresh = keys - before
        val showing = manager.activeNotifications.any { it.tag == id.hex && it.id == SUGGESTED }
        val telling = alert && fresh.isNotEmpty() && !shown()
        // On screen, Activity shows them.
        told
            .edit()
            .putStringSet(suggestedKey(id), if (telling || shown()) keys else keys - fresh)
            .apply()
        if (waiting.isEmpty()) {
            manager.cancel(id.hex, SUGGESTED)
            return
        }
        if (shown() || !telling && !showing || !manager.areNotificationsEnabled()) return
        val resources = context.resources
        val locale = resources.configuration.locales[0]
        val lines =
            waiting.map {
                resources.getString(
                    R.string.suggestion_line,
                    it.entry.description,
                    formatted(it.entry.amount, group.scale, locale),
                    mediumDate(it.due, locale),
                )
            }
        val style = Notification.InboxStyle()
        lines.take(LINES).forEach(style::addLine)
        val more = lines.size - LINES
        if (more > 0) {
            style.setSummaryText(
                resources.getQuantityString(R.plurals.notification_more, more, more)
            )
        }
        val notification =
            Notification.Builder(context, SUGGESTIONS)
                .setSmallIcon(R.drawable.ic_repeat)
                .setContentTitle(listOfNotNull(group.emoji, group.name).joinToString(" "))
                .setContentText(
                    lines.singleOrNull()
                        ?: resources.getQuantityString(
                            R.plurals.suggestions_waiting,
                            lines.size,
                            lines.size,
                        )
                )
                .setStyle(style)
                .setNumber(lines.size)
                .setOnlyAlertOnce(!telling)
                .setContentIntent(open(id))
                .setAutoCancel(true)
                .build()
        manager.notify(id.hex, SUGGESTED, notification)
    }

    /** Opens group [id] on Activity. */
    private fun open(id: GroupId): PendingIntent =
        PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java)
                .setIdentifier(id.hex)
                .putExtra(MainActivity.GROUP, id.hex),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /**
     * Marks what group [id]'s notification told about, up to [until] in its log, as seen and takes
     * it back, as its action does (HI-7).
     */
    fun read(id: GroupId, until: Int) {
        groups.seenBetween(id, told.getInt(dismissedKey(id), -1) + 1, until)
        manager.cancel(id.hex, NOTIFICATION)
    }

    /**
     * Leaves what group [id]'s notification told about, up to [until] in its log, out of the next,
     * as swiping it away does.
     */
    fun dismissed(id: GroupId, until: Int) {
        if (until > told.getInt(dismissedKey(id), -1))
            told.edit().putInt(dismissedKey(id), until).apply()
    }

    private fun dismissedKey(id: GroupId) = "${id.hex}.dismissed"

    private fun suggestedKey(id: GroupId) = "${id.hex}.suggested"

    /** Takes back every notification, as the app coming on screen does. */
    fun clear() {
        manager.cancelAll()
    }

    /** Forgets group [id], as deleting it does. */
    fun forget(id: GroupId) {
        manager.cancel(id.hex, NOTIFICATION)
        manager.cancel(id.hex, SUGGESTED)
        told.edit().remove(id.hex).remove(dismissedKey(id)).remove(suggestedKey(id)).apply()
    }

    /** Forgets every group (PR-9). */
    fun forgetAll() {
        manager.cancelAll()
        told.edit().clear().apply()
    }

    private companion object {
        const val CHANNEL = "changes"
        const val SUGGESTIONS = "suggestions"
        const val NOTIFICATION = 1
        const val SUGGESTED = 2
        /** How many changes a notification lists before counting the rest. */
        const val LINES = 5
    }
}
