package app.zhinengtika.nativeapp.data

import kotlinx.serialization.Serializable

@Serializable
enum class OfflineQuestionMark {
    IMPORTANT,
    QUESTION,
    REVIEW,
}

@Serializable
data class OfflineReadingPosition(
    val questionId: String,
    val label: String,
    val tab: Int = 0,
    val readAtMillis: Long,
) {
    init {
        require(tab in 0..3) { "阅读页签无效" }
        require(readAtMillis >= 0L) { "阅读时间无效" }
        require(questionId.isNotBlank() && questionId.length <= 256 && questionId.none(Char::isISOControl)) {
            "阅读题目标识无效"
        }
        require(label.length <= OfflineStudyLimits.MAX_LABEL_LENGTH && label.none(Char::isISOControl)) {
            "阅读题号无效"
        }
    }
}

@Serializable
data class OfflineStudyState(
    val favorite: Boolean = false,
    val position: OfflineReadingPosition? = null,
    val marks: Map<String, Set<OfflineQuestionMark>> = emptyMap(),
)

internal object OfflineStudyLimits {
    const val MAX_LEAVES_PER_CARD = 2_000
    const val MAX_LABEL_LENGTH = 4096
    const val MAX_MARKED_QUESTIONS = MAX_LEAVES_PER_CARD
}

/** Question ids and labels exactly mirror QuestionDetailScreen.buildDisplayQuestions. */
internal fun offlineLeafQuestionLabels(card: TemplateCard): Map<String, String> {
    val result = linkedMapOf<String, String>()
    var leaves = 0
    fun flatten(question: QuestionItem, label: String, depth: Int) {
        require(depth <= TemplateTransfer.MAX_QUESTION_DEPTH) { "题目层级超过状态索引上限" }
        require(question.id.isNotBlank() && question.id.length <= 256 && question.id.none(Char::isISOControl)) {
            "题目标识无效"
        }
        require(label.length <= OfflineStudyLimits.MAX_LABEL_LENGTH && label.none(Char::isISOControl)) { "题号无效" }
        if (question.children.isEmpty()) {
            leaves++
            require(leaves <= OfflineStudyLimits.MAX_LEAVES_PER_CARD) { "题卡叶题数超过状态索引上限" }
            require(result.put(question.id, label) == null) { "题目标识重复" }
        } else {
            question.children.forEachIndexed { index, child -> flatten(child, "$label(${index + 1})", depth + 1) }
        }
    }
    card.questions.forEach { flatten(it, it.order, 1) }
    return result
}

internal fun validateOfflineStudyMetadata(state: OfflineStudyState): OfflineStudyState {
    require(state.marks.size <= OfflineStudyLimits.MAX_MARKED_QUESTIONS) { "单题标记数量超过上限" }
    state.marks.forEach { (questionId, marks) ->
        require(questionId.isNotBlank() && questionId.length <= 256 && questionId.none(Char::isISOControl)) {
            "单题标记标识无效"
        }
        require(marks.isNotEmpty() && marks.size <= OfflineQuestionMark.entries.size) { "单题标记类型无效" }
    }
    state.position?.let { position ->
        require(position.questionId.isNotBlank() && position.questionId.length <= 256 && position.questionId.none(Char::isISOControl)) {
            "阅读题目标识无效"
        }
        require(position.label.length <= OfflineStudyLimits.MAX_LABEL_LENGTH && position.label.none(Char::isISOControl)) {
            "阅读题号无效"
        }
        require(position.tab in 0..3 && position.readAtMillis >= 0L) { "阅读位置无效" }
    }
    return state
}

internal fun validateOfflineStudyState(state: OfflineStudyState, card: TemplateCard): OfflineStudyState {
    validateOfflineStudyMetadata(state)
    val labels = offlineLeafQuestionLabels(card)
    state.marks.forEach { (questionId, _) ->
        require(questionId in labels) { "单题标记引用了不存在或非叶子题目" }
    }
    state.position?.let { position ->
        require(position.questionId in labels) { "阅读位置引用了不存在或非叶子题目" }
        require(position.label == labels.getValue(position.questionId)) { "阅读位置题号与题卡不匹配" }
    }
    return state
}

internal fun canonicalOfflineStudyState(state: OfflineStudyState, card: TemplateCard): OfflineStudyState {
    val labels = offlineLeafQuestionLabels(card)
    val retainedMarks = state.marks.filterKeys { it in labels }
    val position = state.position?.takeIf { it.questionId in labels }?.let { it.copy(label = labels.getValue(it.questionId)) }
    val normalized = state.copy(position = position, marks = retainedMarks)
    return validateOfflineStudyState(normalized, card)
}
