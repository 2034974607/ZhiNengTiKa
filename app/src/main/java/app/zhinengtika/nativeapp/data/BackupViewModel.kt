package app.zhinengtika.nativeapp.data

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.zhinengtika.nativeapp.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Retains an in-progress operation across configuration changes. Secrets are never saved to a Bundle. */
class BackupViewModel(application: Application) : AndroidViewModel(application) {
    data class State(
        val busy: Boolean = false,
        val restoring: Boolean = false,
        val message: String? = null,
        val restoredTheme: UiPreferences.ThemeMode? = null,
    )

    private val preferences = UiPreferences(application)
    private val service = OfflineDataBackup(application, OfflineTemplateStore(application), preferences)
    private val mutableState = MutableStateFlow(State())
    val state = mutableState.asStateFlow()

    fun create(uri: Uri, passphrase: CharArray, before: suspend () -> Unit = {}) = run(uri, passphrase, restoring = false, before)
    fun restore(uri: Uri, passphrase: CharArray, before: suspend () -> Unit = {}) = run(uri, passphrase, restoring = true, before)

    fun consumeMessage() {
        if (!mutableState.value.busy) mutableState.value = State()
    }

    private fun run(uri: Uri, passphrase: CharArray, restoring: Boolean, before: suspend () -> Unit) {
        if (mutableState.value.busy) {
            passphrase.fill(0.toChar())
            return
        }
        mutableState.value = State(busy = true, restoring = restoring)
        viewModelScope.launch {
            var result = State()
            try {
                before()
                result = withContext(Dispatchers.IO) {
                    val operation = currentCoroutineContext()
                    if (restoring) {
                        val mode = service.restore(uri, passphrase) { operation.ensureActive() }
                        State(message = "离线资料库、学习记录与主题已恢复；账号和在线数据保持不变", restoredTheme = mode)
                    } else {
                        val count = service.create(uri, passphrase, BuildConfig.VERSION_NAME) { operation.ensureActive() }
                        State(message = "已创建 $count 张离线题卡的加密备份，请妥善保存文件和口令")
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                result = State(message = if (restoring) {
                    "恢复失败：${error.message?.take(100) ?: "请检查口令、备份文件和可用空间"}"
                } else {
                    "备份失败；所选位置可能留下不完整文件，请重新备份，勿使用该文件恢复"
                })
            } finally {
                passphrase.fill(0.toChar())
                mutableState.value = result
            }
        }
    }
}
