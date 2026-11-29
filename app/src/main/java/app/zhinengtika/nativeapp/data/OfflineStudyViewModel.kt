package app.zhinengtika.nativeapp.data

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One ordered writer survives rotation and finishes accepted edits after leaving a card. */
class OfflineStudyViewModel(application: Application) : AndroidViewModel(application) {
    data class State(
        val id: String? = null,
        val study: OfflineStudyState? = null,
        val loading: Boolean = false,
        val saving: Boolean = false,
        val message: String? = null,
    )

    private sealed interface Command {
        val id: String
        data class Load(override val id: String) : Command
        data class Favorite(override val id: String, val favorite: Boolean) : Command
        data class Mark(override val id: String, val questionId: String, val mark: OfflineQuestionMark, val marked: Boolean) : Command
        data class Reading(override val id: String, val questionId: String, val tab: Int, val at: Long) : Command
        data class Barrier(val completed: CompletableDeferred<Unit>, override val id: String = "") : Command
    }

    private data class Queued(val command: Command, val generation: Long)
    private var generation = 0L
    private val store = OfflineTemplateStore(application)
    private val commands = Channel<Queued>(Channel.UNLIMITED)
    private val mutableState = MutableStateFlow(State())
    val state = mutableState.asStateFlow()
    private val mutableRevision = MutableStateFlow(0L)
    val revision = mutableRevision.asStateFlow()
    private val mutableFavoriteSaving = MutableStateFlow<Set<String>>(emptySet())
    val favoriteSaving = mutableFavoriteSaving.asStateFlow()

    init {
        viewModelScope.launch {
            for (queued in commands) {
                val command = queued.command
                if (command is Command.Barrier) {
                    command.completed.complete(Unit)
                    continue
                }
                try {
                    val result = withContext(Dispatchers.IO) {
                        when (command) {
                            is Command.Load -> requireNotNull(store.studyState(command.id)) { "题卡已被删除" }
                            is Command.Favorite -> store.setFavorite(command.id, command.favorite)
                            is Command.Mark -> store.setQuestionMark(command.id, command.questionId, command.mark, command.marked)
                            is Command.Reading -> store.recordReading(command.id, command.questionId, command.tab, command.at)
                            is Command.Barrier -> error("Barrier handled before IO")
                        }
                    }
                    if (command !is Command.Load) mutableRevision.value++
                    if (mutableState.value.id == command.id && generation == queued.generation) {
                        val previous = mutableState.value
                        mutableState.value = previous.copy(
                            study = result,
                            loading = false,
                            saving = if (command is Command.Favorite || command is Command.Mark) false else previous.saving,
                        )
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    if (mutableState.value.id == command.id && generation == queued.generation) {
                        mutableState.value = mutableState.value.copy(
                            loading = false,
                            saving = if (command is Command.Favorite || command is Command.Mark) false else mutableState.value.saving,
                            message = if (command is Command.Load) {
                                "学习记录读取失败，请返回资料库后重试"
                            } else {
                                "学习记录保存失败，请检查本机存储后重试"
                            },
                        )
                    } else if (command is Command.Favorite) {
                        mutableState.value = mutableState.value.copy(message = "收藏保存失败，请重试")
                    }
                } finally {
                    if (command is Command.Favorite) mutableFavoriteSaving.value = mutableFavoriteSaving.value - command.id
                }
            }
        }
    }

    fun open(id: String) {
        generation++
        mutableState.value = State(id = id, loading = true)
        commands.trySend(Queued(Command.Load(id), generation))
    }

    fun setFavorite(id: String, favorite: Boolean) {
        if (!canEdit(id)) return
        setLibraryFavorite(id, favorite)
    }

    fun setLibraryFavorite(id: String, favorite: Boolean) {
        if (id in mutableFavoriteSaving.value) return
        mutableFavoriteSaving.value = mutableFavoriteSaving.value + id
        if (mutableState.value.id == id) mutableState.value = mutableState.value.copy(saving = true)
        commands.trySend(Queued(Command.Favorite(id, favorite), generation))
    }

    fun setQuestionMark(id: String, questionId: String, mark: OfflineQuestionMark, marked: Boolean) {
        if (!canEdit(id)) return
        mutableState.value = mutableState.value.copy(saving = true)
        commands.trySend(Queued(Command.Mark(id, questionId, mark, marked), generation))
    }

    fun recordReading(id: String, questionId: String, tab: Int) {
        if (mutableState.value.id != id || mutableState.value.study == null) return
        commands.trySend(Queued(Command.Reading(id, questionId, tab, System.currentTimeMillis().coerceAtLeast(0L)), generation))
    }

    /** Backup/restore/clear must begin after every already accepted study edit. */
    suspend fun awaitIdle() {
        val completed = CompletableDeferred<Unit>()
        commands.send(Queued(Command.Barrier(completed), generation))
        completed.await()
    }

    fun consumeMessage() {
        mutableState.value = mutableState.value.copy(message = null)
    }

    private fun canEdit(id: String): Boolean = mutableState.value.let {
        it.id == id && it.study != null && !it.loading && !it.saving
    }
}
