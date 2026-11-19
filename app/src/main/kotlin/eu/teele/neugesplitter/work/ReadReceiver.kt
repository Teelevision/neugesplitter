package eu.teele.neugesplitter.work

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import eu.teele.neugesplitter.Neugesplitter
import eu.teele.neugesplitter.domain.value.GroupId
import kotlinx.coroutines.launch

/** Marks what a notification told about as read, from its action (HI-7, SY-10). */
class ReadReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(GROUP)?.let(GroupId::parse) ?: return
        val until = intent.getIntExtra(UNTIL, -1)
        val graph = (context.applicationContext as Neugesplitter).graph
        val pending = goAsync()
        graph.scope.launch {
            try {
                graph.notifications.read(id, until)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        /** The group's hex id. */
        const val GROUP = "group"
        /** The newest log position the notification told about. */
        const val UNTIL = "until"
    }
}
