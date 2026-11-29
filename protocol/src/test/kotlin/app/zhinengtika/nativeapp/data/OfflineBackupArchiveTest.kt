package app.zhinengtika.nativeapp.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineBackupArchiveTest {
    @Test
    fun encryptedArchiveRoundTripsManifestAndCardsWithoutPlaintext() {
        val first = entry("card-a")
        val second = entry("card-b")
        val manifest = manifest(2)
        val output = ByteArrayOutputStream()

        OfflineBackupArchive.write(output, PASSWORD.toCharArray(), manifest, sequenceOf(first, second))

        val archive = output.toByteArray()
        assertFalse(archive.toString(Charsets.ISO_8859_1).contains("PRIVATE_BACKUP_CONTENT"))
        assertEquals(manifest, OfflineBackupArchive.inspect(ByteArrayInputStream(archive), PASSWORD.toCharArray()))
        val restored = OfflineBackupArchive.read(ByteArrayInputStream(archive), PASSWORD.toCharArray()) { _, cards -> cards.toList() }
        assertEquals(listOf(first, second), restored)
    }

    @Test
    fun wrongPassphraseAndTamperedOrTruncatedArchivesAreRejected() {
        val output = ByteArrayOutputStream()
        OfflineBackupArchive.write(output, PASSWORD.toCharArray(), manifest(1), sequenceOf(entry("card-a")))
        val archive = output.toByteArray()

        assertThrows(Exception::class.java) {
            OfflineBackupArchive.inspect(ByteArrayInputStream(archive), "wrong-passphrase".toCharArray())
        }
        val tampered = archive.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        assertThrows(Exception::class.java) {
            OfflineBackupArchive.inspect(ByteArrayInputStream(tampered), PASSWORD.toCharArray())
        }
        assertThrows(Exception::class.java) {
            OfflineBackupArchive.inspect(ByteArrayInputStream(archive.copyOf(archive.size - 3)), PASSWORD.toCharArray())
        }
    }

    @Test
    fun rejectsCardCountMismatchBeforeProducingAValidBackup() {
        val output = ByteArrayOutputStream()
        assertThrows(IllegalArgumentException::class.java) {
            OfflineBackupArchive.write(output, PASSWORD.toCharArray(), manifest(2), sequenceOf(entry("card-a")))
        }
    }

    @Test
    fun rejectsInvalidOrDuplicateDirectoryRowsBeforeReadingTheRest() {
        val row = DirectoryEntry("dir-a", "card-a", "合成目录", "物理", "synthetic.json")
        val tooLong = partialDirectoryArchive(listOf(row.copy(sourceLabel = "x".repeat(4097))))
        assertTrue(assertThrows(IllegalArgumentException::class.java) {
            OfflineBackupArchive.inspect(ByteArrayInputStream(tooLong), PASSWORD.toCharArray())
        }.message!!.contains("元数据过长"))
        val duplicate = partialDirectoryArchive(listOf(row, row))
        assertTrue(assertThrows(IllegalArgumentException::class.java) {
            OfflineBackupArchive.inspect(ByteArrayInputStream(duplicate), PASSWORD.toCharArray())
        }.message!!.contains("重复记录"))
    }

    /** Independent authenticated fixture: the unread remaining rows/end marker are deliberately absent. */
    private fun partialDirectoryArchive(rows: List<DirectoryEntry>): ByteArray {
        val json = kotlinx.serialization.json.Json { encodeDefaults = true }
        val plain = ByteArrayOutputStream().also { output ->
            java.io.DataOutputStream(output).apply {
                val metadata = json.encodeToString(OfflineBackupManifest.serializer(), manifest(0)).toByteArray(Charsets.UTF_8)
                writeInt(metadata.size)
                write(metadata)
                writeInt(10_000)
                rows.forEach { row ->
                    val bytes = json.encodeToString(DirectoryEntry.serializer(), row).toByteArray(Charsets.UTF_8)
                    writeInt(bytes.size)
                    write(bytes)
                }
            }
        }.toByteArray()
        val salt = ByteArray(16) { it.toByte() }
        val prefix = ByteArray(8) { (it + 16).toByte() }
        val header = "ZNTKBAKP".toByteArray(Charsets.US_ASCII) + byteArrayOf(1) + salt + prefix
        val spec = javax.crypto.spec.PBEKeySpec(PASSWORD.toCharArray(), salt, 310_000, 256)
        val key = try { javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
            finally { spec.clearPassword() }
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(javax.crypto.Cipher.ENCRYPT_MODE, javax.crypto.spec.SecretKeySpec(key, "AES"),
                javax.crypto.spec.GCMParameterSpec(128, java.nio.ByteBuffer.allocate(12).put(prefix).putInt(0).array()))
            updateAAD(header)
            updateAAD(java.nio.ByteBuffer.allocate(8).putInt(0).putInt(plain.size).array())
        }
        val encrypted = cipher.doFinal(plain)
        key.fill(0)
        return header + java.nio.ByteBuffer.allocate(4).putInt(plain.size).array() + encrypted
    }

    private fun manifest(count: Int) = OfflineBackupManifest(
        appVersion = "1.0.3",
        createdAtMillis = 1_700_000_000_000L,
        themeMode = "DARK",
        cardCount = count,
        directory = (1..count).map { number ->
            DirectoryEntry("dir-$number", "card-${('a'.code + number - 1).toChar()}", "目录 $number", "物理", "source.json")
        },
    )

    private fun entry(code: String) = OfflineTemplateEntry(
        id = "id-$code",
        card = TemplateCard(
            code = code,
            title = "合成题卡 $code",
            questions = listOf(QuestionItem("q-$code", "1", "PRIVATE_BACKUP_CONTENT", emptyList(), "A", "解析")),
        ),
        subject = "物理",
        sourceLabel = "synthetic.json",
    )

    private companion object {
        const val PASSWORD = "synthetic-passphrase"
    }
}
