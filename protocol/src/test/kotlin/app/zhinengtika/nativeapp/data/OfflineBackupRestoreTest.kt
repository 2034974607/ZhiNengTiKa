package app.zhinengtika.nativeapp.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OfflineBackupRestoreTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun crossDeviceRestorePreservesCustomAndMissingDirectoryRowsAndReplacesOldCards() {
        val source = store(temporary.newFolder(), 1)
        val first = entry("backup-a", content = "multi-record content ".repeat(10_000))
        val second = entry("backup-b")
        source.saveCards(sequenceOf(first, second))
        source.saveDirectory(source.directory().filter { it.code == first.card.code }.map {
            it.copy(title = "自定义目录标题", sourceLabel = "custom-source")
        })
        source.deleteDirectory(source.directory().first { it.code == second.card.code }.id)
        val archive = archive(source)

        val target = store(temporary.newFolder(), 99) // A different synthetic device key.
        target.saveCard(entry("must-be-replaced"))
        OfflineBackupArchive.read(ByteArrayInputStream(archive), PASSWORD.toCharArray()) { manifest, cards ->
            target.replaceAll(cards, manifest.directory)
        }
        assertEquals(listOf(first, second), target.cards())
        assertEquals(source.directory(), target.directory())
        assertEquals("自定义目录标题", target.directory().single().title)
    }

    @Test
    fun damagedTerminalOrCancelledStreamNeverPublishesStagedReplacement() {
        val source = store(temporary.newFolder(), 1)
        source.saveCard(entry("incoming-card"))
        val archive = archive(source).also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        val targetRoot = temporary.newFolder()
        val target = store(targetRoot, 2)
        val original = entry("original-card")
        target.saveCard(original)
        val previousIndex = File(targetRoot, "index.enc").readBytes()

        assertThrows(Exception::class.java) {
            OfflineBackupArchive.read(ByteArrayInputStream(archive), PASSWORD.toCharArray()) { manifest, cards ->
                target.replaceAll(cards, manifest.directory)
            }
        }
        assertArrayEquals(previousIndex, File(targetRoot, "index.enc").readBytes())
        assertEquals(listOf(original), target.cards())
        assertEquals(1, File(targetRoot, "cards").listFiles()!!.count { it.name.endsWith(".enc") })
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            target.replaceAll(sequenceOf(entry("cancelled")), emptyList()) {
                throw java.util.concurrent.CancellationException("Synthetic cancellation")
            }
        }
        assertArrayEquals(previousIndex, File(targetRoot, "index.enc").readBytes())
    }

    @Test
    fun validBackupCanReplaceAnUnreadableExistingIndex() {
        val root = temporary.newFolder()
        val target = store(root, 7)
        target.saveCard(entry("old"))
        File(root, "index.enc").writeText("corrupt synthetic index")
        val restored = entry("restored")
        target.replaceAll(sequenceOf(restored), emptyList())
        assertEquals(listOf(restored), store(root, 7).cards())
        assertTrue(store(root, 7).directory().isEmpty())
    }

    @Test
    fun emptyBackupRestoresEmptyLibrary() {
        val source = store(temporary.newFolder(), 1)
        val archive = archive(source)
        val target = store(temporary.newFolder(), 2)
        target.saveCard(entry("old"))
        OfflineBackupArchive.read(ByteArrayInputStream(archive), PASSWORD.toCharArray()) { manifest, cards ->
            target.replaceAll(cards, manifest.directory)
        }
        assertTrue(target.summaries().isEmpty())
        assertTrue(target.directory().isEmpty())
    }

    @Test
    fun cardAtStorageByteLimitCanBeBackedUpAndRestored() {
        val source = store(temporary.newFolder(), 1)
        val empty = entry("limit", content = "")
        val json = kotlinx.serialization.json.Json { encodeDefaults = false }
        val maxBytes = 8 * 1024 * 1024
        val overhead = json.encodeToString(TemplateCard.serializer(), empty.card).toByteArray(Charsets.UTF_8).size
        val boundary = empty.copy(card = empty.card.copy(questions = listOf(
            empty.card.questions.single().copy(contentHtml = "x".repeat(maxBytes - overhead)),
        )))
        assertEquals(maxBytes, json.encodeToString(TemplateCard.serializer(), boundary.card).toByteArray(Charsets.UTF_8).size)
        source.saveCard(boundary)
        val archive = archive(source)
        val target = store(temporary.newFolder(), 2)
        OfflineBackupArchive.read(ByteArrayInputStream(archive), PASSWORD.toCharArray()) { manifest, cards ->
            target.replaceAll(cards, manifest.directory)
        }
        assertEquals(boundary, target.card(boundary.id))
    }

    private fun archive(store: FileOfflineTemplateStore): ByteArray = store.withBackupSnapshot { directory, count, cards ->
        val output = ByteArrayOutputStream()
        OfflineBackupArchive.write(output, PASSWORD.toCharArray(),
            OfflineBackupManifest(appVersion = "1.0.4", createdAtMillis = 0L, themeMode = "SYSTEM", cardCount = count, directory = directory), cards)
        output.toByteArray()
    }

    private fun store(root: File, seed: Int): FileOfflineTemplateStore {
        val key = SecretKeySpec(ByteArray(16) { (seed + it).toByte() }, "AES")
        return FileOfflineTemplateStore(root, encrypt = { plain ->
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
            Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8)))
        }, decrypt = { encoded ->
            val payload = Base64.getDecoder().decode(encoded)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, payload.copyOfRange(0, 12)))
            }
            cipher.doFinal(payload.copyOfRange(12, payload.size)).toString(Charsets.UTF_8)
        })
    }

    private fun entry(code: String, content: String = "合成题干") = OfflineTemplateEntry(
        id = "id-$code",
        card = TemplateCard(code, "合成标题 $code", listOf(QuestionItem("q-$code", "1", content, emptyList(), "A", "解析"))),
        subject = "物理", sourceLabel = "synthetic.json",
    )
    private companion object { const val PASSWORD = "synthetic-backup-passphrase" }
}
