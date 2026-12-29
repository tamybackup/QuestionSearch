package com.example.questionsearch

import android.app.AlertDialog
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ImportActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_BANK_ID = "bank_id"
        const val EXTRA_BANK_NAME = "bank_name"
    }

    private val dao by lazy { AppDatabase.get(this).questionDao() }
    private var bankId: Long = -1
    private var bankName: String = ""
    private var pendingPreview: ExcelHelper.ImportPreview? = null

    private lateinit var buttonChoose: MaterialButton
    private lateinit var buttonConfirm: MaterialButton
    private lateinit var buttonTemplate: MaterialButton
    private lateinit var buttonClear: MaterialButton
    private lateinit var textFileName: TextView
    private lateinit var textSummary: TextView
    private lateinit var previewContainer: LinearLayout

    private val templateLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.ms-excel")
    ) { uri ->
        if (uri != null) saveTemplate(uri)
    }

    private val fileLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) readSelectedFile(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_import)

        bankId = intent.getLongExtra(EXTRA_BANK_ID, -1)
        bankName = intent.getStringExtra(EXTRA_BANK_NAME) ?: ""

        buttonChoose = findViewById(R.id.buttonChoose)
        buttonConfirm = findViewById(R.id.buttonConfirm)
        buttonTemplate = findViewById(R.id.buttonTemplate)
        buttonClear = findViewById(R.id.buttonClear)
        textFileName = findViewById(R.id.textFileName)
        textSummary = findViewById(R.id.textImportSummary)
        previewContainer = findViewById(R.id.previewContainer)

        findViewById<MaterialButton>(R.id.buttonBack).setOnClickListener { finish() }
        buttonTemplate.setOnClickListener { templateLauncher.launch("搜题题库模板.xls") }
        buttonChoose.setOnClickListener {
            fileLauncher.launch(
                arrayOf(
                    "application/vnd.ms-excel",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    "application/excel",
                    "application/octet-stream"
                )
            )
        }
        buttonConfirm.setOnClickListener { confirmImport() }
        buttonClear.setOnClickListener { confirmClear() }

        if (bankName.isNotEmpty()) {
            findViewById<TextView>(R.id.textPreviewTitle).text = "导入到：$bankName"
        }
        renderPreview(null)
    }

    private fun saveTemplate(uri: Uri) {
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    contentResolver.openOutputStream(uri, "wt")?.use { ExcelHelper.writeTemplate(it) }
                        ?: throw IllegalStateException("无法创建模板文件")
                }
                Toast.makeText(this@ImportActivity, "模板已保存，可在文件管理器中找到", Toast.LENGTH_LONG).show()
            } catch (error: Exception) {
                showError("模板保存失败", error)
            }
        }
    }

    private fun readSelectedFile(uri: Uri) {
        val name = getDisplayName(uri)
        val extension = name.substringAfterLast('.', "").lowercase()
        if (extension !in listOf("xls", "xlsx")) {
            Toast.makeText(this, "请选择 .xls 或 .xlsx 文件", Toast.LENGTH_LONG).show()
            return
        }
        setBusy(true)
        textFileName.text = "正在读取：$name"
        lifecycleScope.launch {
            try {
                val preview = withContext(Dispatchers.IO) {
                    contentResolver.openInputStream(uri)?.use { ExcelHelper.parse(it, extension) }
                        ?: throw IllegalStateException("无法打开文件")
                }
                pendingPreview = preview
                textFileName.text = "$name\n已读取，请核对后确认导入"
                renderPreview(preview)
            } catch (error: Exception) {
                pendingPreview = null
                textFileName.text = "读取失败：$name"
                showError("题库读取失败", error)
                renderPreview(null)
            } finally {
                setBusy(false)
            }
        }
    }

    private fun renderPreview(preview: ExcelHelper.ImportPreview?) {
        previewContainer.removeAllViews()
        buttonConfirm.isEnabled = !preview?.questions.isNullOrEmpty()
        if (preview == null) {
            textSummary.text = "导入步骤：下载模板 → 填写题目 → 选择文件 → 核对预览 → 确认导入"
            return
        }

        findViewById<TextView>(R.id.textPreviewTitle).text = "题目预览（共 ${preview.questions.size} 道有效题）"
        preview.questions.take(10).forEachIndexed { index, question ->
            val item = layoutInflater.inflate(R.layout.item_result, previewContainer, false)
            item.findViewById<TextView>(R.id.textResultNumber).apply {
                visibility = android.view.View.VISIBLE
                text = "${index + 1} · ${question.questionType}"
            }
            item.findViewById<TextView>(R.id.textAnswer).text = "答案：${question.answer}"
            item.findViewById<TextView>(R.id.textResultQuestion).text = question.question
            item.findViewById<TextView>(R.id.textResultOptions).text = question.optionsText()
            item.findViewById<TextView>(R.id.textResultAnalysis).text = question.analysis
            item.findViewById<TextView>(R.id.textScore).text = "待确认导入"
            previewContainer.addView(item)
        }
        if (preview.questions.size > 10) {
            val more = TextView(this).apply {
                text = "仅预览前 10 道，其余 ${preview.questions.size - 10} 道将在确认后一起导入"
                setTextColor(getColor(R.color.text_secondary))
                setPadding(12, 16, 12, 16)
            }
            previewContainer.addView(more)
        }
        textSummary.text = "有效题 ${preview.questions.size} 道；格式无效 ${preview.invalidRows} 行；文件内重复 ${preview.duplicateRows} 行。无效和重复行不会导入。"
        if (preview.questions.isEmpty()) showError("没有可导入的题目", null)
    }

    private fun confirmImport() {
        val preview = pendingPreview ?: return
        if (bankId < 0) {
            Toast.makeText(this, "未指定题库，请返回重新操作", Toast.LENGTH_SHORT).show()
            return
        }
        setBusy(true)
        lifecycleScope.launch {
            try {
                val inserted = withContext(Dispatchers.IO) {
                    dao.insertAll(preview.questions.map { it.copy(bankId = bankId) })
                }
                val successCount = inserted.count { it != -1L }
                val databaseDuplicates = inserted.size - successCount
                textSummary.text = "导入完成：新增 $successCount 道题；本地已有重复题 $databaseDuplicates 道，已自动跳过。"
                textFileName.text = "导入完成"
                pendingPreview = null
                previewContainer.removeAllViews()
                findViewById<TextView>(R.id.textPreviewTitle).text = if (bankName.isNotEmpty()) "导入到：$bankName" else "题目预览"
                Toast.makeText(this@ImportActivity, "成功导入 $successCount 道题到「$bankName」", Toast.LENGTH_LONG).show()
            } catch (error: Exception) {
                showError("导入失败", error)
            } finally {
                setBusy(false)
                buttonConfirm.isEnabled = false
            }
        }
    }

    private fun confirmClear() {
        if (bankId < 0) {
            Toast.makeText(this, "未指定题库", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("清空题库「$bankName」？")
            .setMessage("此操作会删除该题库下的全部题目，请先备份 Excel 原文件。")
            .setNegativeButton("取消", null)
            .setPositiveButton("确认清空") { _, _ ->
                lifecycleScope.launch {
                    dao.deleteByBankId(bankId)
                    textSummary.text = "题库「$bankName」已清空"
                    Toast.makeText(this@ImportActivity, "已清空", Toast.LENGTH_SHORT).show()
                }
            }.show()
    }

    private fun getDisplayName(uri: Uri): String {
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) return cursor.getString(index)
        }
        return uri.lastPathSegment ?: "题库.xls"
    }

    private fun setBusy(busy: Boolean) {
        buttonChoose.isEnabled = !busy
        buttonTemplate.isEnabled = !busy
        buttonClear.isEnabled = !busy
        buttonConfirm.isEnabled = !busy && !pendingPreview?.questions.isNullOrEmpty()
    }

    private fun showError(title: String, error: Exception?) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(error?.message ?: "请检查文件内容是否与模板一致")
            .setPositiveButton("知道了", null)
            .show()
    }
}
