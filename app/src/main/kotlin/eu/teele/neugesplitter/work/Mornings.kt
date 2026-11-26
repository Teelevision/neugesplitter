package eu.teele.neugesplitter.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import eu.teele.neugesplitter.Neugesplitter
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlinx.coroutines.flow.first

/** The time from which suggestions falling due that day are told about (RE-12). */
val MORNING: LocalTime = LocalTime.of(8, 0)

/** How long from [now] until the next [MORNING] after it. */
internal fun untilMorning(now: ZonedDateTime): Duration {
    val today = now.with(MORNING)
    return Duration.between(now, if (now < today) today else today.plusDays(1))
}

/** A check of every group's suggestions each morning, offline groups too (RE-12). */
class Mornings(private val context: Context) {

    /** Schedules the next morning's check, unless one is scheduled already. */
    fun schedule() = enqueue(ExistingWorkPolicy.KEEP)

    /** Schedules the next morning's check after the one running now. */
    internal fun next() = enqueue(ExistingWorkPolicy.APPEND_OR_REPLACE)

    private fun enqueue(policy: ExistingWorkPolicy) {
        val request =
            OneTimeWorkRequestBuilder<MorningWorker>()
                .setInitialDelay(untilMorning(ZonedDateTime.now()))
                .build()
        WorkManager.getInstance(context).enqueueUniqueWork(NAME, policy, request)
    }

    internal companion object {
        const val NAME = "morning"
    }
}

/** One morning's check, which schedules the next. */
class MorningWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {

    override suspend fun doWork(): Result {
        val graph = (applicationContext as Neugesplitter).graph
        val today = graph.today()
        for (group in graph.groups.list({ today }).first()) {
            graph.notifications.suggested(group.id, today, alert = true)
        }
        graph.mornings.next()
        return Result.success()
    }
}
