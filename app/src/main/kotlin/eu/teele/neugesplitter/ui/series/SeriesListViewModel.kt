package eu.teele.neugesplitter.ui.series

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import eu.teele.neugesplitter.domain.value.EntryDate
import eu.teele.neugesplitter.domain.value.GroupId
import eu.teele.neugesplitter.storage.GroupRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** @property series null once loaded only if the group is gone. */
data class SeriesListState(val loaded: Boolean = false, val series: List<SeriesDetail>? = null)

/**
 * A group's recurring series, those that run soonest first and those stopped for good last (RE-16).
 */
class SeriesListViewModel(
    repository: GroupRepository,
    group: GroupId,
    private val today: () -> EntryDate,
) : ViewModel() {

    val state: StateFlow<SeriesListState> =
        repository
            .group(group)
            .map { found ->
                val today = today()
                SeriesListState(
                    loaded = true,
                    series =
                        found?.let { group ->
                            group.series.values
                                .filterNot { it.deleted }
                                .map { group.detail(it, today) }
                                .sortedWith(
                                    compareBy<SeriesDetail>(
                                            { it.ended },
                                            { it.next == null },
                                            { it.next },
                                        )
                                        .thenBy(String.CASE_INSENSITIVE_ORDER) {
                                            it.segment.template.description
                                        }
                                )
                        },
                )
            }
            .flowOn(Dispatchers.IO)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SeriesListState())
}
