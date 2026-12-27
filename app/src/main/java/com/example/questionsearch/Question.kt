package com.example.questionsearch

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "questions",
    indices = [Index(value = ["normalizedQuestion"], unique = true)]
)
data class Question(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val questionType: String,
    val question: String,
    val optionA: String = "",
    val optionB: String = "",
    val optionC: String = "",
    val optionD: String = "",
    val optionE: String = "",
    val optionF: String = "",
    val optionG: String = "",
    val optionH: String = "",
    val answer: String,
    val analysis: String = "",
    val normalizedQuestion: String
) {
    fun optionsText(): String {
        val values = listOf(optionA, optionB, optionC, optionD, optionE, optionF, optionG, optionH)
        return values.mapIndexed { index, value ->
            if (value.isBlank()) "" else "${'A' + index}. $value"
        }.filter { it.isNotBlank() }.joinToString("\n")
    }
}

data class SearchResult(
    val question: Question,
    val score: Float
)
