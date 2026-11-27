package eu.teele.neugesplitter.ui.series

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.teele.neugesplitter.R
import eu.teele.neugesplitter.domain.entry.Kind
import eu.teele.neugesplitter.domain.value.SeriesId
import eu.teele.neugesplitter.ui.UNCATEGORIZED_ENTRY_EMOJI
import eu.teele.neugesplitter.ui.editor.recurrenceText
import eu.teele.neugesplitter.ui.formatted
import eu.teele.neugesplitter.ui.longDate
import java.util.Locale

private val TABULAR = TextStyle(fontFeatureSettings = "tnum")

/**
 * Every recurring series of a group, each with how it repeats and when it is next due or how it is
 * held (RE-16).
 *
 * @param onOpen opens one of them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeriesListScreen(
    viewModel: SeriesListViewModel,
    onBack: () -> Unit,
    onOpen: (SeriesId) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val series = state.series
    val locale = LocalConfiguration.current.locales[0]

    LaunchedEffect(state) { if (state.loaded && series == null) onBack() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.series_list)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painterResource(R.drawable.ic_arrow_back),
                            stringResource(R.string.back),
                        )
                    }
                },
            )
        }
    ) { padding ->
        if (series == null) return@Scaffold
        if (series.isEmpty()) {
            Box(
                Modifier.fillMaxSize().padding(padding).padding(horizontal = 32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(R.string.series_list_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 16.dp),
        ) {
            items(series, key = { it.series.id.hex }) { detail ->
                SeriesRow(detail, locale, Modifier.clickable { onOpen(detail.series.id) })
            }
        }
    }
}

@Composable
private fun SeriesRow(detail: SeriesDetail, locale: Locale, modifier: Modifier = Modifier) {
    val template = detail.segment.template
    val amount = formatted(template.amount, detail.scale, locale)
    val colours = MaterialTheme.colorScheme
    val next = detail.next
    // While it runs, when it is next due tells more than that it runs.
    val timing =
        if (next != null && !detail.stopped && detail.starts == null) {
            stringResource(R.string.series_next, longDate(next, locale))
        } else {
            status(detail, locale)
        }
    ListItem(
        headlineContent = {
            Text(template.description, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        supportingContent = {
            Text(
                LocalResources.current.recurrenceText(detail.segment.interval, locale) +
                    "\n" +
                    timing,
                color = if (detail.ended) colours.error else colours.onSurfaceVariant,
            )
        },
        leadingContent = {
            Box(
                modifier =
                    Modifier.size(40.dp).clip(CircleShape).background(colours.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                Text(detail.categoryEmoji ?: UNCATEGORIZED_ENTRY_EMOJI)
            }
        },
        trailingContent = {
            Text(
                if (template.kind == Kind.INCOME) "+$amount" else amount,
                style = MaterialTheme.typography.bodyLarge.merge(TABULAR),
            )
        },
        modifier = modifier,
    )
}
