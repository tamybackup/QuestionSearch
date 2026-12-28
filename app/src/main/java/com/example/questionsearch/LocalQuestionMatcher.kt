package com.example.questionsearch

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max

/**
 * 搜题引擎抽象。V1.0 使用本地实现；以后新增 RemoteAiSearchEngine 即可接入 AI，
 * 页面和悬浮窗不需要跟着改写。
 */
interface AnswerSearchEngine {
    suspend fun search(recognizedText: String): List<SearchResult>
}

class LocalQuestionMatcher(context: Context) : AnswerSearchEngine {
    private val dao = AppDatabase.get(context).questionDao()
    private val bankDao = AppDatabase.get(context).questionBankDao()

    override suspend fun search(recognizedText: String): List<SearchResult> = withContext(Dispatchers.Default) {
        val normalizedScreen = TextNormalizer.normalize(recognizedText)
        if (normalizedScreen.length < 4) return@withContext emptyList()

        // 跨所有「启用」题库一起匹配；没有启用题库时不返回结果。
        val enabledIds = bankDao.getEnabled().map { it.id }
        if (enabledIds.isEmpty()) return@withContext emptyList()
        val questions = dao.getByBankIds(enabledIds)

        questions.mapNotNull { question ->
            val target = question.normalizedQuestion
            if (target.length < 4) return@mapNotNull null
            val score = similarity(normalizedScreen, target)
            if (score >= 0.32f) SearchResult(question, score) else null
        }.sortedByDescending { it.score }.take(5)
    }

    private fun similarity(screen: String, target: String): Float {
        // 任一方向包含都视为完全匹配：既支持输入完整题干，也支持输入题干中的关键词片段。
        if (screen.contains(target) || target.contains(screen)) return 1f

        val targetPairs = target.windowed(2)
        if (targetPairs.isEmpty()) return 0f
        val pairCoverage = targetPairs.count { screen.contains(it) }.toFloat() / targetPairs.size
        val distinctChars = target.toSet()
        val charCoverage = distinctChars.count { screen.contains(it) }.toFloat() / max(1, distinctChars.size)
        return pairCoverage * 0.75f + charCoverage * 0.25f
    }
}

object TextNormalizer {
    fun normalize(text: String): String = buildString(text.length) {
        text.lowercase().forEach { char ->
            if (char.isLetterOrDigit()) append(char)
        }
    }
}
