package app.zhinengtika.nativeapp.data

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class OfflineBackupManifest(
    val format: String = FORMAT,
    val version: Int = FORMAT_VERSION,
    val appVersion: String,
    val createdAtMillis: Long,
    val themeMode: String,
    val cardCount: Int,
    val directory: List<DirectoryEntry>,
) {
    companion object {
        const val FORMAT = "zhinengtika-offline-backup"
        const val FORMAT_VERSION = 2
        const val LEGACY_FORMAT_VERSION = 1
    }
}

/** Password-encrypted archive. Each 64 KiB record and the end marker are independently authenticated. */
object OfflineBackupArchive {
    private val magic = byteArrayOf(0x5a, 0x4e, 0x54, 0x4b, 0x42, 0x41, 0x4b, 0x50) // ZNTKBAKP
    private val json = Json { ignoreUnknownKeys = false; encodeDefaults = true }
    // Match FileOfflineTemplateStore's card budget; archive framing may include default fields.
    private val cardJson = Json { encodeDefaults = false }
    private val codePattern = Regex("[A-Za-z0-9][A-Za-z0-9_.()\\-]{0,127}")
    private val themeModes = setOf("SYSTEM", "LIGHT", "DARK")

    /** Does not close the caller's stream. An interrupted archive is not a valid backup. */
    fun write(
        output: OutputStream,
        passphrase: CharArray,
        manifest: OfflineBackupManifest,
        entries: Sequence<OfflineTemplateEntry>,
        checkCancelled: () -> Unit = {},
    ) {
        validatePassphrase(passphrase)
        validateManifest(manifest, FORMAT_VERSION)
        val random = SecureRandom()
        val salt = ByteArray(SALT_SIZE).also(random::nextBytes)
        val prefix = ByteArray(NONCE_PREFIX_SIZE).also(random::nextBytes)
        val header = magic + byteArrayOf(manifest.version.toByte()) + salt + prefix
        val key = deriveKey(passphrase, salt)
        try {
            output.write(header)
            val encrypted = RecordOutput(output, key, header)
            val data = DataOutputStream(encrypted)
            val manifestBytes = json.encodeToString(OfflineBackupManifest.serializer(), manifest.copy(directory = emptyList())).toByteArray(Charsets.UTF_8)
            require(manifestBytes.size <= MAX_MANIFEST_BYTES) { "备份目录信息过大" }
            data.writeInt(manifestBytes.size)
            data.write(manifestBytes)
            data.writeInt(manifest.directory.size)
            manifest.directory.forEach { row ->
                checkCancelled()
                val bytes = json.encodeToString(DirectoryEntry.serializer(), row).toByteArray(Charsets.UTF_8)
                require(bytes.size <= MAX_DIRECTORY_FRAME_BYTES) { "备份目录记录过大" }
                data.writeInt(bytes.size)
                data.write(bytes)
            }
            val iterator = entries.iterator()
            val seenIds = hashSetOf<String>()
            val seenCodes = hashSetOf<String>()
            var totalCardBytes = 0L
            repeat(manifest.cardCount) {
                checkCancelled()
                require(iterator.hasNext()) { "备份题卡数量与目录不符" }
                val entry = iterator.next()
                validateEntry(entry, seenIds, seenCodes)
                val cardSize = cardJson.encodeToString(TemplateCard.serializer(), entry.card).toByteArray(Charsets.UTF_8).size
                require(cardSize <= MAX_CARD_BYTES) { "题卡超过备份容量限制" }
                totalCardBytes += cardSize
                require(totalCardBytes <= MAX_TOTAL_CARD_BYTES) { "离线资料库超过备份容量限制" }
                val bytes = json.encodeToString(OfflineTemplateEntry.serializer(), entry).toByteArray(Charsets.UTF_8)
                require(bytes.size in 1..MAX_ENTRY_FRAME_BYTES) { "题卡元数据超过备份容量限制" }
                data.writeInt(bytes.size)
                data.write(bytes)
            }
            require(!iterator.hasNext()) { "备份题卡数量与目录不符" }
            checkCancelled()
            encrypted.finish()
            output.flush()
        } finally {
            key.fill(0)
        }
    }

    fun inspect(input: InputStream, passphrase: CharArray, checkCancelled: () -> Unit = {}): OfflineBackupManifest =
        read(input, passphrase, checkCancelled) { manifest, entries ->
            entries.forEach { }
            manifest
        }

    /** Block must fully consume the single-use sequence; EOF is authenticated before forEach returns. */
    fun <T> read(
        input: InputStream,
        passphrase: CharArray,
        checkCancelled: () -> Unit = {},
        block: (OfflineBackupManifest, Sequence<OfflineTemplateEntry>) -> T,
    ): T {
        validatePassphrase(passphrase)
        val header = ByteArray(HEADER_SIZE).also { DataInputStream(input).readFully(it) }
        require(header.copyOfRange(0, MAGIC_SIZE).contentEquals(magic)) { "不是智能题卡备份文件" }
        val archiveVersion = header[MAGIC_SIZE].toInt() and 0xff
        require(archiveVersion in LEGACY_FORMAT_VERSION..FORMAT_VERSION) { "备份文件版本不受支持" }
        val key = deriveKey(passphrase, header.copyOfRange(MAGIC_SIZE + 1, MAGIC_SIZE + 1 + SALT_SIZE))
        try {
            val data = DataInputStream(RecordInput(input, key, header))
            val manifestSize = data.readInt()
            require(manifestSize in 1..MAX_MANIFEST_BYTES) { "备份目录信息大小无效" }
            val metadata = json.decodeFromString(OfflineBackupManifest.serializer(),
                decodeJson(ByteArray(manifestSize).also(data::readFully)))
            require(metadata.version == archiveVersion) { "备份头与清单版本不一致" }
            validateManifest(metadata, archiveVersion)
            require(metadata.directory.isEmpty()) { "备份清单格式无效" }
            val directoryCount = data.readInt()
            require(directoryCount in 0..MAX_CARDS) { "备份目录数量超过上限" }
            val directoryIds = hashSetOf<String>()
            val directoryCodes = hashSetOf<String>()
            val directory = List(directoryCount) {
                checkCancelled()
                val size = data.readInt()
                require(size in 1..MAX_DIRECTORY_FRAME_BYTES) { "备份目录记录大小无效" }
                json.decodeFromString(DirectoryEntry.serializer(), decodeJson(ByteArray(size).also(data::readFully))).also { row ->
                    validateDirectoryEntry(row)
                    require(directoryIds.add(row.id) && directoryCodes.add(row.code)) { "备份目录包含重复记录" }
                }
            }
            val manifest = metadata.copy(directory = directory)
            validateManifest(manifest, archiveVersion)
            val seenIds = hashSetOf<String>()
            val seenCodes = hashSetOf<String>()
            var totalCardBytes = 0L
            var index = 0
            var ended = false
            val iterator = object : Iterator<OfflineTemplateEntry> {
                override fun hasNext(): Boolean {
                    checkCancelled()
                    if (index < manifest.cardCount) return true
                    if (!ended) {
                        require(data.read() == -1) { "备份文件包含多余数据" }
                        ended = true
                    }
                    return false
                }

                override fun next(): OfflineTemplateEntry {
                    if (!hasNext()) throw NoSuchElementException()
                    val size = data.readInt()
                    require(size in 1..MAX_ENTRY_FRAME_BYTES) { "备份题卡大小无效" }
                    val bytes = ByteArray(size).also(data::readFully)
                    val entryJson = decodeJson(bytes)
                    val fields = json.parseToJsonElement(entryJson) as? kotlinx.serialization.json.JsonObject
                        ?: throw IllegalArgumentException("备份题卡记录格式无效")
                    if (archiveVersion == LEGACY_FORMAT_VERSION) {
                        require("study" !in fields) { "v1 备份不应包含学习状态字段" }
                    } else {
                        require("study" in fields) { "v2 备份缺少学习状态字段" }
                    }
                    val decoded = json.decodeFromString(OfflineTemplateEntry.serializer(), entryJson)
                    val entry = if (archiveVersion == LEGACY_FORMAT_VERSION) decoded.copy(study = OfflineStudyState()) else decoded
                    validateEntry(entry, seenIds, seenCodes)
                    val cardSize = cardJson.encodeToString(TemplateCard.serializer(), entry.card).toByteArray(Charsets.UTF_8).size
                    require(cardSize <= MAX_CARD_BYTES) { "题卡超过备份容量限制" }
                    totalCardBytes += cardSize
                    require(totalCardBytes <= MAX_TOTAL_CARD_BYTES) { "离线资料库超过备份容量限制" }
                    index++
                    return entry
                }
            }
            var claimed = false
            val sequence = Sequence {
                check(!claimed) { "备份题卡流只能读取一次" }
                claimed = true
                iterator
            }
            val result = block(manifest, sequence)
            check(claimed && ended) { "恢复程序未完整读取备份题卡" }
            return result
        } finally {
            key.fill(0)
        }
    }

    private class RecordOutput(output: OutputStream, val key: ByteArray, val header: ByteArray) : OutputStream() {
        val data = DataOutputStream(output)
        val buffer = ByteArray(RECORD_BYTES)
        var size = 0
        var counter = 0
        var totalBytes = 0L

        override fun write(value: Int) {
            buffer[size++] = value.toByte()
            if (size == buffer.size) flushRecord()
        }

        override fun write(bytes: ByteArray, offset: Int, length: Int) {
            var position = offset
            var left = length
            while (left > 0) {
                val count = minOf(left, buffer.size - size)
                bytes.copyInto(buffer, size, position, position + count)
                size += count
                position += count
                left -= count
                if (size == buffer.size) flushRecord()
            }
        }

        private fun flushRecord() {
            totalBytes += size
            require(totalBytes <= MAX_ARCHIVE_BYTES) { "备份文件超过容量上限" }
            val encrypted = recordCipher(Cipher.ENCRYPT_MODE, key, header, counter++, size).doFinal(buffer, 0, size)
            data.writeInt(size)
            data.write(encrypted)
            size = 0
        }

        fun finish() {
            if (size > 0) flushRecord()
            flushRecord() // Authenticated zero-length terminator prevents truncation.
            buffer.fill(0)
        }
    }

    private class RecordInput(input: InputStream, val key: ByteArray, val header: ByteArray) : InputStream() {
        val data = DataInputStream(input)
        var buffer = ByteArray(0)
        var position = 0
        var counter = 0
        var totalBytes = 0L
        var ended = false

        private fun ready(): Boolean {
            if (position < buffer.size) return true
            if (ended) return false
            val size = data.readInt()
            require(size in 0..RECORD_BYTES) { "备份加密块大小无效" }
            totalBytes += size
            require(totalBytes <= MAX_ARCHIVE_BYTES) { "备份文件超过容量上限" }
            val encrypted = ByteArray(size + TAG_SIZE_BYTES).also(data::readFully)
            buffer = recordCipher(Cipher.DECRYPT_MODE, key, header, counter++, size).doFinal(encrypted)
            position = 0
            if (size == 0) {
                require(data.read() == -1) { "备份文件包含多余加密数据" }
                ended = true
                return false
            }
            return true
        }

        override fun read(): Int = if (ready()) buffer[position++].toInt() and 0xff else -1

        override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (!ready()) return -1
            val count = minOf(length, buffer.size - position)
            buffer.copyInto(bytes, offset, position, position + count)
            position += count
            return count
        }
    }

    private fun decodeJson(bytes: ByteArray): String {
        val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
        TemplateTransfer.checkJsonNesting(text)
        return text
    }

    private fun validateManifest(manifest: OfflineBackupManifest, expectedVersion: Int) {
        require(manifest.format == OfflineBackupManifest.FORMAT &&
            manifest.version == expectedVersion &&
            expectedVersion in LEGACY_FORMAT_VERSION..FORMAT_VERSION) { "备份格式或版本不受支持" }
        require(manifest.appVersion.isNotBlank() && manifest.appVersion.length <= 80) { "备份应用版本无效" }
        require(manifest.createdAtMillis >= 0L) { "备份时间无效" }
        require(manifest.themeMode in themeModes) { "备份主题设置无效" }
        require(manifest.cardCount in 0..MAX_CARDS && manifest.directory.size <= MAX_CARDS) { "备份条目数量超过上限" }
        require(manifest.directory.map { it.code }.distinct().size == manifest.directory.size &&
            manifest.directory.map { it.id }.distinct().size == manifest.directory.size) { "备份目录包含重复记录" }
        manifest.directory.forEach(::validateDirectoryEntry)
    }

    private fun validateDirectoryEntry(row: DirectoryEntry) {
        validateIdentity(row.id, row.code)
        require(row.title.length <= 4096 && row.sourceLabel.length <= 4096 && row.subject.length <= 256) { "备份目录元数据过长" }
    }

    private fun validateEntry(entry: OfflineTemplateEntry, seenIds: MutableSet<String>, seenCodes: MutableSet<String>) {
        validateIdentity(entry.id, entry.card.code)
        require(seenIds.add(entry.id) && seenCodes.add(entry.card.code)) { "备份包含重复题卡" }
        require(entry.card.title.length <= 4096 && entry.sourceLabel.length <= 4096 && entry.subject.length <= 256) { "备份题卡元数据过长" }
        require(entry.warnings.size <= 64 && entry.warnings.all { it.length <= 4096 }) { "备份题卡说明过长" }
        require(entry.card.questions.isNotEmpty()) { "备份题卡不包含题目" }
        val questionIds = hashSetOf<String>()
        var count = 0
        fun checkQuestions(questions: List<QuestionItem>, depth: Int) {
            require(depth <= TemplateTransfer.MAX_QUESTION_DEPTH) { "备份题目层级过深" }
            questions.forEach { question ->
                count++
                require(count <= TemplateTransfer.MAX_QUESTIONS) { "备份题目数量过多" }
                require(question.id.isNotBlank() && question.id.length <= 256 && question.id.none(Char::isISOControl) &&
                    questionIds.add(question.id)) { "备份题目标识无效或重复" }
                require(question.options.size <= 7 && question.options.map { it.label }.distinct().size == question.options.size &&
                    question.options.all { it.label.length == 1 && it.label[0] in 'A'..'G' }) { "备份题目选项无效" }
                require(question.previousAnswer.isEmpty() && question.previousRawScan.isEmpty()) { "离线备份不得包含在线历史答卷" }
                if (question.children.isNotEmpty()) checkQuestions(question.children, depth + 1)
            }
        }
        checkQuestions(entry.card.questions, 1)
        validateOfflineStudyState(entry.study, entry.card)
    }

    private fun validateIdentity(id: String, code: String) {
        require(codePattern.matches(code) && !code.contains("..")) { "备份题卡编号无效" }
        require(id.isNotBlank() && id.length <= 256 && id.none(Char::isISOControl)) { "备份条目标识无效" }
    }

    private fun validatePassphrase(passphrase: CharArray) {
        require(passphrase.size in 12..128) { "备份口令长度需为 12–128 个字符" }
    }

    private fun deriveKey(passphrase: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(passphrase, salt, 310_000, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun recordCipher(mode: Int, key: ByteArray, header: ByteArray, counter: Int, size: Int): Cipher {
        val prefix = header.copyOfRange(HEADER_SIZE - NONCE_PREFIX_SIZE, HEADER_SIZE)
        val nonce = ByteBuffer.allocate(12).put(prefix).putInt(counter).array()
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            updateAAD(header)
            updateAAD(ByteBuffer.allocate(8).putInt(counter).putInt(size).array())
        }
    }

    private const val MAGIC_SIZE = 8
    private const val SALT_SIZE = 16
    private const val NONCE_PREFIX_SIZE = 8
    private const val HEADER_SIZE = MAGIC_SIZE + 1 + SALT_SIZE + NONCE_PREFIX_SIZE
    private const val FORMAT_VERSION = OfflineBackupManifest.FORMAT_VERSION
    private const val LEGACY_FORMAT_VERSION = OfflineBackupManifest.LEGACY_FORMAT_VERSION
    private const val TAG_SIZE_BYTES = 16
    private const val RECORD_BYTES = 64 * 1024
    private const val MAX_CARDS = 10_000
    private const val MAX_CARD_BYTES = 8 * 1024 * 1024
    private const val MAX_TOTAL_CARD_BYTES = 512L * 1024 * 1024
    private const val MAX_ARCHIVE_BYTES = 768L * 1024 * 1024
    private const val MAX_ENTRY_FRAME_BYTES = 10 * 1024 * 1024
    private const val MAX_MANIFEST_BYTES = 64 * 1024
    private const val MAX_DIRECTORY_FRAME_BYTES = 64 * 1024
}
