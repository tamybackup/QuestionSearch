package com.example.questionsearch

import jxl.Workbook
import jxl.write.Label
import jxl.write.WritableWorkbook
import org.dhatim.fastexcel.reader.ReadableWorkbook
import java.io.InputStream
import java.io.OutputStream
import java.util.stream.Collectors

object ExcelHelper {
    private val headers = listOf("题型", "题目", "选项A", "选项B", "选项C", "选项D", "选项E", "选项F", "选项G", "选项H", "答案", "解析")

    data class ImportPreview(
        val questions: List<Question>,
        val invalidRows: Int,
        val duplicateRows: Int
    )

    fun writeTemplate(outputStream: OutputStream) {
        val workbook: WritableWorkbook = Workbook.createWorkbook(outputStream)
        try {
            val sheet = workbook.createSheet("题库模板", 0)
            headers.forEachIndexed { column, title -> sheet.addCell(Label(column, 0, title)) }
            val sample1 = listOf(
                "单选题",
                "《国家电网公司电力安全工作规程（信息部分）》中的通信卡特指用户接入（ ）等社会公众通信网络所使用的SIM卡等。",
                "电话行政交换网", "社会移动通信网", "互联网", "物联网", "", "", "", "", "A", "请依据题库原始资料核对答案。"
            )
            val sample2 = listOf(
                "判断题", "社会公众通信网络属于物联网。", "", "", "", "", "", "", "", "", "错误", "示例题，正式导入前请删除示例行。"
            )
            listOf(sample1, sample2).forEachIndexed { rowIndex, row ->
                row.forEachIndexed { column, value -> sheet.addCell(Label(column, rowIndex + 1, value)) }
            }
            workbook.write()
        } finally {
            workbook.close()
        }
    }

    /**
     * 导出全部题目为 Excel 备份文件，与模板列结构一致，可直接通过「导入题库」恢复。
     */
    fun writeBackup(outputStream: OutputStream, questions: List<Question>) {
        val workbook: WritableWorkbook = Workbook.createWorkbook(outputStream)
        try {
            val sheet = workbook.createSheet("题库备份", 0)
            headers.forEachIndexed { column, title -> sheet.addCell(Label(column, 0, title)) }
            questions.forEachIndexed { index, q ->
                val rowIndex = index + 1
                val row = listOf(
                    q.questionType, q.question,
                    q.optionA, q.optionB, q.optionC, q.optionD,
                    q.optionE, q.optionF, q.optionG, q.optionH,
                    q.answer, q.analysis
                )
                row.forEachIndexed { column, value -> sheet.addCell(Label(column, rowIndex, value)) }
            }
            workbook.write()
        } finally {
            workbook.close()
        }
    }

    fun parse(inputStream: InputStream, extension: String): ImportPreview {
        val rows = when (extension.lowercase()) {
            "xls" -> readXls(inputStream)
            "xlsx" -> readXlsx(inputStream)
            else -> throw IllegalArgumentException("仅支持 .xls 和 .xlsx 文件")
        }
        if (rows.isEmpty()) throw IllegalArgumentException("Excel 中没有数据")

        val headerRow = rows.first().map { it.replace(" ", "").trim() }
        val questionColumn = headerRow.indexOf("题目")
        val answerColumn = headerRow.indexOf("答案")
        if (questionColumn < 0 || answerColumn < 0) {
            throw IllegalArgumentException("未找到“题目”或“答案”列，请使用 App 下载的模板")
        }

        fun column(name: String): Int = headerRow.indexOf(name)
        fun value(row: List<String>, index: Int): String = if (index >= 0) row.getOrElse(index) { "" }.trim() else ""

        var invalidRows = 0
        var duplicateRows = 0
        val seen = mutableSetOf<String>()
        val questions = mutableListOf<Question>()

        rows.drop(1).forEach { row ->
            if (row.all { it.isBlank() }) return@forEach
            val questionText = value(row, questionColumn)
            val answer = value(row, answerColumn)
            val normalized = TextNormalizer.normalize(questionText)
            if (questionText.isBlank() || answer.isBlank() || normalized.length < 2) {
                invalidRows++
                return@forEach
            }
            if (!seen.add(normalized)) {
                duplicateRows++
                return@forEach
            }
            questions += Question(
                bankId = 0,
                questionType = value(row, column("题型")).ifBlank { "单选题" },
                question = questionText,
                optionA = value(row, column("选项A")),
                optionB = value(row, column("选项B")),
                optionC = value(row, column("选项C")),
                optionD = value(row, column("选项D")),
                optionE = value(row, column("选项E")),
                optionF = value(row, column("选项F")),
                optionG = value(row, column("选项G")),
                optionH = value(row, column("选项H")),
                answer = answer,
                analysis = value(row, column("解析")),
                normalizedQuestion = normalized
            )
        }
        if (questions.isEmpty() && invalidRows == 0 && duplicateRows == 0) {
            throw IllegalArgumentException("没有读取到题目，请检查第一个工作表")
        }
        return ImportPreview(questions, invalidRows, duplicateRows)
    }

    private fun readXls(inputStream: InputStream): List<List<String>> {
        val workbook = Workbook.getWorkbook(inputStream)
        return try {
            val sheet = workbook.getSheet(0)
            (0 until sheet.rows).map { row ->
                (0 until headers.size).map { column ->
                    if (column < sheet.columns) sheet.getCell(column, row).contents.trim() else ""
                }
            }
        } finally {
            workbook.close()
        }
    }

    private fun readXlsx(inputStream: InputStream): List<List<String>> {
        ReadableWorkbook(inputStream).use { workbook ->
            val stream = workbook.firstSheet.openStream()
            return try {
                stream.map { row ->
                    (0 until headers.size).map { column -> row.getCellText(column).orEmpty().trim() }
                }.collect(Collectors.toList())
            } finally {
                stream.close()
            }
        }
    }
}
