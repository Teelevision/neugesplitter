package eu.teele.neugesplitter.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import eu.teele.neugesplitter.R

/**
 * Shows [content], or while [locked] hides it behind a screen of its own that also covers any
 * dialog it has open, and calls [onUnlock] once the activity is resumed (PR-13). The content stays
 * composed, so nothing typed or opened is lost. Back calls [onLeave].
 */
@Composable
fun LockGate(
    locked: Boolean,
    onUnlock: () -> Unit,
    onLeave: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(if (locked) Modifier.alpha(0f).clearAndSetSemantics {} else Modifier) { content() }
    if (!locked) return
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(Unit) { lifecycle.withResumed { onUnlock() } }
    // A window of its own, added after the content's, is the only thing above its dialogs.
    Dialog(
        onDismissRequest = onLeave,
        properties =
            DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    painterResource(R.drawable.ic_lock),
                    contentDescription = null,
                    modifier = Modifier.size(48.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    stringResource(R.string.app_locked),
                    style = MaterialTheme.typography.titleLarge,
                )
                Button(onClick = onUnlock) { Text(stringResource(R.string.unlock)) }
            }
        }
    }
}
