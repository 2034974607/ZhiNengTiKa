package app.zhinengtika.nativeapp.data

import android.content.Context
import android.net.Uri
import javax.crypto.AEADBadTagException
import kotlinx.coroutines.CancellationException

/** SAF adapter. No device key or account state is ever exported. Call off the main thread. */
class OfflineDataBackup(
    context: Context,
    private val offlineStore: OfflineTemplateStore,
    private val preferences: UiPreferences,
) {
    private val resolver = context.applicationContext.contentResolver

    fun create(uri: Uri, passphrase: CharArray, appVersion: String, checkCancelled: () -> Unit): Int =
        offlineStore.withBackupSnapshot { directory, count, entries ->
            val manifest = OfflineBackupManifest(
                appVersion = appVersion,
                createdAtMillis = System.currentTimeMillis(),
                themeMode = preferences.themeMode().name,
                cardCount = count,
                directory = directory,
            )
            val output = resolver.openOutputStream(uri, "wt") ?: error("无法创建备份文件")
            output.buffered().use { stream ->
                OfflineBackupArchive.write(stream, passphrase, manifest, entries, checkCancelled)
            }
            count
        }

    fun restore(uri: Uri, passphrase: CharArray, checkCancelled: () -> Unit): UiPreferences.ThemeMode {
        val checked = try {
            resolver.openInputStream(uri)?.buffered()?.use { OfflineBackupArchive.inspect(it, passphrase, checkCancelled) }
                ?: error("无法读取所选备份文件")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            throw IllegalArgumentException("口令错误、文件损坏或备份格式不受支持；当前资料库未更改", error)
        }
        try {
            resolver.openInputStream(uri)?.buffered()?.use { input ->
                OfflineBackupArchive.read(input, passphrase, checkCancelled) { manifest, entries ->
                    require(manifest == checked) { "备份文件在校验期间发生变化" }
                    offlineStore.replaceAll(entries, manifest.directory, checkCancelled)
                }
            } ?: error("无法重新读取所选备份文件")
        } catch (error: AEADBadTagException) {
            throw IllegalArgumentException("备份文件在读取期间发生变化或损坏；当前资料库未更改", error)
        }
        val mode = UiPreferences.ThemeMode.valueOf(checked.themeMode)
        preferences.setThemeMode(mode)
        return mode
    }
}
