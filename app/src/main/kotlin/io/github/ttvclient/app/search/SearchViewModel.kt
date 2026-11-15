package io.github.ttvclient.app.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.ttvclient.api.ChannelHit
import io.github.ttvclient.api.HelixClient
import io.github.ttvclient.api.SignedOutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class SearchUi(
    val query: String = "",
    val loading: Boolean = false,
    /** Null until a search has finished for [query]; empty means "no matches". */
    val results: List<ChannelHit>? = null,
    val error: String? = null,
)

/**
 * Channel search by name. Lives at activity scope so the query, results and focused row survive a
 * trip into the player or a channel page and back. Typing is debounced so each keystroke on the
 * TV keyboard doesn't fire a request.
 */
class SearchViewModel(private val helix: HelixClient) : ViewModel() {

    private val _ui = MutableStateFlow(SearchUi())
    val ui: StateFlow<SearchUi> = _ui.asStateFlow()

    /** Login of the last focused result, to put focus back there after returning. */
    var lastFocused: String? = null

    private var job: Job? = null

    fun onQuery(text: String) {
        _ui.value = SearchUi(query = text)
        job?.cancel()
        val q = text.trim()
        if (q.length < MIN_CHARS) return
        _ui.value = SearchUi(query = text, loading = true)
        job = viewModelScope.launch {
            delay(DEBOUNCE_MS)
            run(text, q)
        }
    }

    fun retry() {
        val text = _ui.value.query
        val q = text.trim()
        if (q.length < MIN_CHARS) return
        job?.cancel()
        _ui.value = SearchUi(query = text, loading = true)
        job = viewModelScope.launch { run(text, q) }
    }

    private suspend fun run(text: String, q: String) {
        try {
            val hits = helix.searchChannels(q)
            _ui.value = SearchUi(query = text, results = hits)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SignedOutException) {
            _ui.value = SearchUi(query = text, error = "Sesión cerrada")
        } catch (e: Exception) {
            _ui.value = SearchUi(query = text, error = e.message ?: e.toString())
        }
    }

    companion object {
        const val MIN_CHARS = 2
        private const val DEBOUNCE_MS = 400L
    }
}
