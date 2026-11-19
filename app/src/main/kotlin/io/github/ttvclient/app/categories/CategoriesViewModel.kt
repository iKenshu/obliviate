package io.github.ttvclient.app.categories

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.ttvclient.api.Category
import io.github.ttvclient.api.HelixClient
import io.github.ttvclient.api.LiveChannel
import io.github.ttvclient.api.SignedOutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CategoriesUi(
    val query: String = "",
    val loading: Boolean = true,
    val categories: List<Category> = emptyList(),
    val error: String? = null,
)

/** Top categories, or the ones matching a typed name. Activity scope: query, list and focus survive a trip into a category. */
class CategoriesViewModel(private val helix: HelixClient) : ViewModel() {
    private val _ui = MutableStateFlow(CategoriesUi())
    val ui: StateFlow<CategoriesUi> = _ui.asStateFlow()

    /** Id of the last focused category, to put focus back after returning. */
    var lastFocused: String? = null
    private var job: Job? = null

    init { load("") }

    fun onQuery(text: String) {
        _ui.update { it.copy(query = text) }
        job?.cancel()
        val q = text.trim()
        if (q.isNotEmpty() && q.length < MIN_CHARS) return
        job = viewModelScope.launch {
            if (q.isNotEmpty()) delay(DEBOUNCE_MS)
            run(q)
        }
    }

    fun retry() = load(_ui.value.query.trim())

    private fun load(q: String) {
        job?.cancel()
        job = viewModelScope.launch { run(q) }
    }

    private suspend fun run(q: String) {
        _ui.update { it.copy(loading = true, error = null) }
        try {
            val list = if (q.isEmpty()) helix.topCategories() else helix.searchCategories(q)
            _ui.update { it.copy(loading = false, categories = list) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SignedOutException) {
            _ui.update { it.copy(loading = false, error = "Sesión cerrada") }
        } catch (e: Exception) {
            _ui.update { it.copy(loading = false, error = e.message ?: e.toString()) }
        }
    }

    companion object {
        const val MIN_CHARS = 2
        private const val DEBOUNCE_MS = 400L
    }
}

data class CategoryUi(
    val loading: Boolean = true,
    val streams: List<LiveChannel> = emptyList(),
    val error: String? = null,
    val loadedAt: Long = 0,
)

/** Live streams of one category, refreshed every minute while the screen is visible. */
class CategoryViewModel(private val helix: HelixClient, private val category: Category) : ViewModel() {
    private val _ui = MutableStateFlow(CategoryUi())
    val ui: StateFlow<CategoryUi> = _ui.asStateFlow()

    var lastFocused: String? = null
    private var job: Job? = null

    fun start() {
        job?.cancel()
        job = viewModelScope.launch {
            while (true) {
                load()
                delay(REFRESH_MS)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    private suspend fun load() {
        _ui.update { it.copy(loading = true, error = null) }
        try {
            val list = helix.categoryStreams(category.id)
            _ui.value = CategoryUi(loading = false, streams = list, loadedAt = System.currentTimeMillis())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _ui.update { it.copy(loading = false, error = e.message ?: e.toString()) }
        }
    }

    private companion object { const val REFRESH_MS = 60_000L }
}
