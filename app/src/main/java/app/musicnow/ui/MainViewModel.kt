package app.musicnow.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.musicnow.MusicNowApp
import app.musicnow.download.DownloadState
import app.musicnow.engine.Choice
import app.musicnow.engine.EngineError
import app.musicnow.engine.EngineException
import app.musicnow.engine.SignInCode
import app.musicnow.engine.Video
import app.musicnow.engine.VideoInfo
import app.musicnow.engine.YoutubeLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
    data class Error(val error: EngineError) : Load<Nothing>
}

/** The video whose download options are open. Title and channel are null for a pasted link. */
data class Selection(val videoId: String, val title: String?, val channel: String?, val info: Load<VideoInfo>)

sealed interface SignIn {
    data object Waiting : SignIn
    data class Code(val code: SignInCode) : SignIn
    data class Failed(val error: EngineError) : SignIn
}

enum class Tab { SEARCH, DOWNLOADS }

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MusicNowApp
    private val engine = app.engine
    private val repository = app.downloads
    private val updater = app.updater

    val downloads = repository.items
    val signedIn = engine.signedIn
    val update = updater.state

    private val _tab = MutableStateFlow(Tab.SEARCH)
    val tab = _tab.asStateFlow()
    private val _query = MutableStateFlow("")
    val query = _query.asStateFlow()
    private val _results = MutableStateFlow<Load<List<Video>>?>(null)
    val results = _results.asStateFlow()
    private val _selection = MutableStateFlow<Selection?>(null)
    val selection = _selection.asStateFlow()
    private val _signIn = MutableStateFlow<SignIn?>(null)
    val signIn = _signIn.asStateFlow()

    private var searchJob: Job? = null
    private var infoJob: Job? = null
    private var signInJob: Job? = null

    fun showTab(tab: Tab) {
        _tab.value = tab
    }

    fun setQuery(text: String) {
        _query.value = text
    }

    /** A YouTube link opens its download options, anything else is a search. */
    fun submit(text: String = _query.value) {
        val input = text.trim()
        if (input.isEmpty()) return
        _query.value = input
        _tab.value = Tab.SEARCH
        val videoId = YoutubeLink.videoId(input)
        if (videoId != null) {
            select(videoId, null, null)
            return
        }
        searchJob?.cancel()
        _results.value = Load.Loading
        searchJob = viewModelScope.launch { _results.value = load { engine.search(input) } }
    }

    fun select(video: Video) = select(video.id, video.title, video.channel)

    fun retrySelection() = _selection.value?.let { select(it.videoId, it.title, it.channel) }

    private fun select(videoId: String, title: String?, channel: String?) {
        infoJob?.cancel()
        _selection.value = Selection(videoId, title, channel, Load.Loading)
        infoJob = viewModelScope.launch {
            val info = load {
                engine.info(videoId).also { if (it.isLive) throw EngineException(EngineError.LIVE, "live stream") }
            }
            _selection.update { current -> if (current?.videoId == videoId) current.copy(info = info) else current }
        }
    }

    fun closeSelection() {
        infoJob?.cancel()
        _selection.value = null
    }

    fun download(info: VideoInfo, choice: Choice) = repository.enqueue(info.id, info.title, info.author, choice)

    fun download(video: Video, choice: Choice) = repository.enqueue(video.id, video.title, video.channel, choice)

    fun cancel(id: String) = repository.cancel(id)
    fun retry(id: String) = repository.retry(id)
    fun remove(id: String) = repository.remove(id)
    fun deleteFile(id: String) = repository.deleteFile(id)

    fun startSignIn() {
        signInJob?.cancel()
        _signIn.value = SignIn.Waiting
        signInJob = viewModelScope.launch {
            try {
                engine.signIn { _signIn.value = SignIn.Code(it) }
                _signIn.value = null
                if (_selection.value?.info is Load.Error) retrySelection()
                // carry on with whatever was waiting for the sign-in
                downloads.value
                    .filter { (it.state as? DownloadState.Failed)?.error?.needsSignIn == true }
                    .forEach { repository.retry(it.id) }
            } catch (e: EngineException) {
                _signIn.value = SignIn.Failed(e.error)
            }
        }
    }

    fun closeSignIn() {
        signInJob?.cancel()
        _signIn.value = null
    }

    fun signOut() {
        viewModelScope.launch { load { engine.signOut() } }
    }

    suspend fun checkForUpdate() = updater.check()
    fun installUpdate() = updater.install()
    fun dismissUpdate() = updater.dismiss()

    private suspend fun <T> load(block: suspend () -> T): Load<T> = try {
        Load.Ready(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: EngineException) {
        val offline = e.error == EngineError.FAILED && e.message.orEmpty().contains("network:")
        Load.Error(if (offline) EngineError.NETWORK else e.error)
    }
}
