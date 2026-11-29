package app.zhinengtika.nativeapp

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import app.zhinengtika.nativeapp.data.OfflineQuestionMark
import app.zhinengtika.nativeapp.data.OfflineReadingPosition
import app.zhinengtika.nativeapp.data.OfflineStudyState
import app.zhinengtika.nativeapp.data.QuestionItem
import app.zhinengtika.nativeapp.data.StudentApi
import app.zhinengtika.nativeapp.data.TemplateCard
import app.zhinengtika.nativeapp.ui.QuestionDetailScreen
import app.zhinengtika.nativeapp.ui.ZhiNengTiKaTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Synthetic offline UI only: no account, network request, import, or real library modification. */
class OfflineStudyScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val card = TemplateCard("study-ui-synthetic", "合成阅读测试", (1..30).map { number ->
        QuestionItem("q$number", "$number", "<p>合成题目 $number</p>" + "<p>合成阅读段落。</p>".repeat(12),
            emptyList(), "合成答案 $number", "合成解析 $number")
    })

    private fun screen(initial: OfflineStudyState = OfflineStudyState(), onPosition: (String, Int) -> Unit = { _, _ -> }) {
        compose.setContent {
            var study by androidx.compose.runtime.remember { mutableStateOf(initial) }
            ZhiNengTiKaTheme {
                QuestionDetailScreen(
                    card = card,
                    account = null,
                    api = androidx.compose.runtime.remember { StudentApi() },
                    fromCache = false,
                    loading = false,
                    error = null,
                    onBack = {},
                    onLogin = {},
                    readOnly = true,
                    offlineStudy = study,
                    onSetFavorite = { study = study.copy(favorite = it) },
                    onSetQuestionMark = { id, mark, marked ->
                        val marks = study.marks[id].orEmpty().let { if (marked) it + mark else it - mark }
                        study = study.copy(marks = if (marks.isEmpty()) study.marks - id else study.marks + (id to marks))
                    },
                    onReadingPosition = onPosition,
                )
            }
        }
    }

    @Test
    fun allTabScrollThenAnalysisKeepsCurrentQuestionAndProgress() {
        val positions = mutableListOf<Pair<String, Int>>()
        screen(onPosition = { id, tab -> positions += id to tab })
        compose.onNodeWithTag("offline-questions").performScrollToIndex(10)
        compose.onNodeWithText("题目 10").assertIsDisplayed()
        compose.onNodeWithText("解析").performClick()
        compose.onNodeWithText("10  ·  10/30").assertIsDisplayed()
        compose.runOnIdle { assertEquals("q10" to 1, positions.last()) }
        compose.onNodeWithText("全部").performClick()
        compose.onNodeWithText("题目 10").assertIsDisplayed()
        compose.runOnIdle { assertTrue(positions.takeLast(2).all { it.first == "q10" }) }
    }

    @Test
    fun restoredOriginalTabKeepsQuestionAndSupportsMarkNavigation() {
        val positions = mutableListOf<Pair<String, Int>>()
        screen(OfflineStudyState(
            favorite = true,
            position = OfflineReadingPosition("q20", "20", tab = 3, readAtMillis = 1),
            marks = mapOf("q4" to setOf(OfflineQuestionMark.IMPORTANT, OfflineQuestionMark.REVIEW)),
        ), onPosition = { id, tab -> positions += id to tab })
        compose.onNodeWithText("20  ·  20/30").assertIsDisplayed()
        compose.onNodeWithContentDescription("取消收藏题卡").performClick()
        compose.onNodeWithContentDescription("收藏题卡").assertIsDisplayed()
        compose.onNodeWithContentDescription("查看标记题目").performClick()
        compose.onNodeWithText("标记题目（1）").assertIsDisplayed()
        compose.onNodeWithText("题目 4").performClick()
        compose.onNodeWithText("4  ·  4/30").assertIsDisplayed()
        compose.onNodeWithText("有疑问").performClick()
        compose.onNodeWithContentDescription("查看标记题目").performClick()
        compose.onNodeWithText("重点 · 有疑问 · 待复习").assertIsDisplayed()
        compose.runOnIdle { assertEquals("q4" to 3, positions.last()) }
    }

    @Test
    fun restoredAllTabStartsAtSavedQuestionWithoutWritingFirstQuestion() {
        val positions = mutableListOf<Pair<String, Int>>()
        screen(OfflineStudyState(position = OfflineReadingPosition("q24", "24", tab = 0, readAtMillis = 1)),
            onPosition = { id, tab -> positions += id to tab })
        compose.onNodeWithText("题目 24").assertIsDisplayed()
        compose.runOnIdle {
            assertTrue(positions.isNotEmpty())
            assertTrue(positions.all { it.first == "q24" })
        }
    }
}
