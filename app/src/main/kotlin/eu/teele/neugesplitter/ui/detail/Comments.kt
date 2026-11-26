package eu.teele.neugesplitter.ui.detail

import android.content.ActivityNotFoundException
import android.content.Intent
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.teele.neugesplitter.R
import eu.teele.neugesplitter.domain.comment.Attachment
import eu.teele.neugesplitter.domain.value.CommentId
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** The comments on an entry, oldest first, and a way to add one (EN-11). */
@Composable
internal fun Comments(
    viewModel: EntryDetailViewModel,
    comments: List<ShownComment>,
    locale: Locale,
) {
    var deleting by remember { mutableStateOf<CommentId?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (comments.isNotEmpty()) {
            Text(
                stringResource(R.string.comments),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { heading() },
            )
        }
        for (comment in comments) {
            CommentItem(
                comment,
                locale,
                viewModel,
                onEdit = { viewModel.edit(comment) },
                onDelete = { deleting = comment.id },
            )
        }
        TextButton(onClick = viewModel::write) {
            Icon(
                painterResource(R.drawable.ic_comment),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Text(stringResource(R.string.comment_add), Modifier.padding(start = 8.dp))
        }
    }
    deleting?.let { target ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.comment_delete_title)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.delete(target)
                        deleting = null
                    }
                ) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun CommentItem(
    comment: ShownComment,
    locale: Locale,
    viewModel: EntryDetailViewModel,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    comment.author ?: "",
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOfNotNull(
                            DateTimeFormatter.ofLocalizedDateTime(
                                    FormatStyle.MEDIUM,
                                    FormatStyle.SHORT,
                                )
                                .withLocale(locale)
                                .withZone(ZoneId.systemDefault())
                                .format(comment.at),
                            stringResource(R.string.entry_edited).takeIf { comment.edited },
                        )
                        .joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(
                        painterResource(R.drawable.ic_more_vert),
                        stringResource(R.string.more_options),
                    )
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.edit)) },
                        onClick = {
                            menu = false
                            onEdit()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.delete)) },
                        onClick = {
                            menu = false
                            onDelete()
                        },
                    )
                }
            }
        }
        if (comment.text.isNotEmpty()) {
            Text(comment.text, style = MaterialTheme.typography.bodyLarge)
        }
        if (comment.attachments.isNotEmpty()) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()),
            ) {
                for (attachment in comment.attachments) AttachmentTile(attachment, viewModel)
            }
        }
    }
}

/** An attachment's preview if it has one, else its name; opens it when tapped. */
@Composable
private fun AttachmentTile(attachment: Attachment, viewModel: EntryDetailViewModel) {
    val context = LocalContext.current
    val side = screenSide()
    val preview by
        produceState<android.graphics.Bitmap?>(null, attachment) {
            value = viewModel.preview(attachment)
        }
    Column(
        modifier =
            Modifier.width(TILE).clip(RoundedCornerShape(8.dp)).clickable {
                viewModel.open(attachment, side)
            }
    ) {
        Box(
            modifier =
                Modifier.size(TILE).background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            val bitmap = preview
            if (bitmap != null) {
                Image(
                    remember(bitmap) { bitmap.asImageBitmap() },
                    contentDescription = attachment.file,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    painterResource(R.drawable.ic_file),
                    contentDescription = attachment.file,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            attachment.file,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            Formatter.formatShortFileSize(context, attachment.size),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The comment being written, and the attachment being opened, over the entry (EN-11). */
@Composable
internal fun CommentDialogs(viewModel: EntryDetailViewModel) {
    val draft by viewModel.draft.collectAsStateWithLifecycle()
    val opening by viewModel.opening.collectAsStateWithLifecycle()
    draft?.let { CommentEditor(it, viewModel) }
    when (val shown = opening) {
        null -> {}
        Opening.Loading ->
            AlertDialog(
                onDismissRequest = viewModel::close,
                text = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(24.dp))
                        Text(
                            stringResource(R.string.attachment_loading),
                            Modifier.padding(start = 16.dp),
                        )
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = viewModel::close) { Text(stringResource(R.string.cancel)) }
                },
            )
        is Opening.Image -> ImageViewer(shown, viewModel::close)
        is Opening.Elsewhere -> Elsewhere(shown, viewModel::close)
        Opening.Unavailable -> {
            val message = stringResource(R.string.attachment_unavailable)
            val context = LocalContext.current
            LaunchedEffect(shown) {
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                viewModel.close()
            }
        }
    }
}

@Composable
private fun CommentEditor(draft: Draft, viewModel: EntryDetailViewModel) {
    val pick =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
            viewModel.attach(it)
        }
    val field = rememberTextFieldState(draft.text)
    LaunchedEffect(field) { snapshotFlow { field.text.toString() }.collect(viewModel::type) }
    AlertDialog(
        onDismissRequest = viewModel::discard,
        title = {
            Text(
                stringResource(
                    if (draft.editing == null) R.string.comment_new else R.string.comment_edit
                )
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    field,
                    label = { Text(stringResource(R.string.comment_text)) },
                    inputTransformation = InputTransformation.maxLength(EntryDetailViewModel.TEXT),
                    lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 3),
                    modifier = Modifier.fillMaxWidth(),
                )
                for (attachment in draft.attachments) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            painterResource(R.drawable.ic_file),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            attachment.file,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(start = 8.dp),
                        )
                        IconButton(onClick = { viewModel.detach(attachment) }) {
                            Icon(
                                painterResource(R.drawable.ic_close),
                                stringResource(R.string.attachment_remove, attachment.file),
                            )
                        }
                    }
                }
                if (draft.attaching > 0) CircularProgressIndicator(Modifier.size(24.dp))
                if (draft.failed) {
                    Text(
                        stringResource(R.string.comment_attach_failed),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                TextButton(onClick = { pick.launch(arrayOf("*/*")) }) {
                    Icon(
                        painterResource(R.drawable.ic_attach_file),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(stringResource(R.string.comment_attach), Modifier.padding(start = 8.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = viewModel::save, enabled = draft.savable) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = viewModel::discard) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/** An image attachment over the whole screen, which may be opened in another app instead. */
@Composable
private fun ImageViewer(image: Opening.Image, onClose: () -> Unit) {
    val context = LocalContext.current
    val noApp = stringResource(R.string.attachment_no_app)
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            Image(
                remember(image) { image.bitmap.asImageBitmap() },
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().clickable(onClick = onClose),
            )
            Row(Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                TextButton(
                    onClick = {
                        if (!view(context, image.elsewhere)) {
                            Toast.makeText(context, noApp, Toast.LENGTH_LONG).show()
                        }
                    }
                ) {
                    Text(stringResource(R.string.attachment_open_elsewhere), color = Color.White)
                }
                IconButton(onClick = onClose) {
                    Icon(
                        painterResource(R.drawable.ic_close),
                        stringResource(R.string.close),
                        tint = Color.White,
                    )
                }
            }
        }
    }
}

@Composable
private fun Elsewhere(elsewhere: Opening.Elsewhere, onDone: () -> Unit) {
    val context = LocalContext.current
    val noApp = stringResource(R.string.attachment_no_app)
    LaunchedEffect(elsewhere) {
        if (!view(context, elsewhere)) Toast.makeText(context, noApp, Toast.LENGTH_LONG).show()
        onDone()
    }
}

/** Has another app show [elsewhere], read only; false if none can. */
private fun view(context: android.content.Context, elsewhere: Opening.Elsewhere): Boolean =
    try {
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(elsewhere.uri, elsewhere.type)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        )
        true
    } catch (_: ActivityNotFoundException) {
        false
    }

/** The screen's longer side in pixels, which an image is shown no larger than. */
@Composable
private fun screenSide(): Int {
    val configuration = LocalConfiguration.current
    return with(LocalDensity.current) {
        maxOf(configuration.screenWidthDp, configuration.screenHeightDp).dp.roundToPx()
    }
}

private val TILE = 96.dp
