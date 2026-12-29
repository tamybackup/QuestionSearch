package com.example.questionsearch

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.switchmaterial.SwitchMaterial
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private val dao by lazy { AppDatabase.get(this).questionDao() }
    private val bankDao by lazy { AppDatabase.get(this).questionBankDao() }
    private var questionCount = 0
    private var enabledBankCount = 0
    private var refreshJob: kotlinx.coroutines.Job? = null

    // 三个页面容器
    private lateinit var pageSearch: View
    private lateinit var pageBank: View
    private lateinit var pageAbout: View
    private lateinit var bankListContainer: LinearLayout
    private lateinit var textBankSummary: TextView

    // 底部导航
    private lateinit var tabSearch: View
    private lateinit var tabBank: View
    private lateinit var tabAbout: View
    private val tabViews = mutableListOf<Pair<View, ImageView>>()

    private val overlayLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (Settings.canDrawOverlays(this)) requestScreenCapture()
        else Toast.makeText(this, "需要悬浮窗权限才能在其他 App 上显示答案", Toast.LENGTH_LONG).show()
    }

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val serviceIntent = Intent(this, SearchService::class.java).apply {
                action = SearchService.ACTION_START
                putExtra(SearchService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(SearchService.EXTRA_RESULT_DATA, result.data)
            }
            ContextCompat.startForegroundService(this, serviceIntent)
            Toast.makeText(this, "请切换到题目所在 App，再点击悬浮“搜题”按钮", Toast.LENGTH_LONG).show()
            moveTaskToBack(true)
        } else {
            Toast.makeText(this, "未授予录屏权限，无法开始识屏", Toast.LENGTH_SHORT).show()
        }
    }

    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        // 导入完成后回到题库页刷新列表
        refreshBanks()
    }

    private val backupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.ms-excel")
    ) { uri ->
        val bankId = pendingBackupBankId
        pendingBackupBankId = null
        if (uri != null && bankId != null) saveBackup(uri, bankId)
    }
    private var pendingBackupBankId: Long? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        pageSearch = findViewById(R.id.pageSearch)
        pageBank = findViewById(R.id.pageBank)
        pageAbout = findViewById(R.id.pageAbout)
        bankListContainer = findViewById(R.id.bankListContainer)
        textBankSummary = findViewById(R.id.textBankSummary)

        tabSearch = findViewById(R.id.tabSearch)
        tabBank = findViewById(R.id.tabBank)
        tabAbout = findViewById(R.id.tabAbout)

        tabViews.add(tabSearch to findViewById(R.id.tabSearchIcon))
        tabViews.add(tabBank to findViewById(R.id.tabBankIcon))
        tabViews.add(tabAbout to findViewById(R.id.tabAboutIcon))

        tabSearch.setOnClickListener { switchTab(0) }
        tabBank.setOnClickListener { switchTab(1) }
        tabAbout.setOnClickListener { switchTab(2) }

        // 搜题页按钮
        findViewById<MaterialButton>(R.id.buttonStartSearch).setOnClickListener {
            if (questionCount == 0) {
                Toast.makeText(this, "请先在「题库」页导入题库", Toast.LENGTH_SHORT).show()
            } else if (enabledBankCount == 0) {
                Toast.makeText(this, "所有题库均未启用，请先在「题库」页启用题库", Toast.LENGTH_LONG).show()
            } else if (Settings.canDrawOverlays(this)) {
                requestScreenCapture()
            } else {
                showOverlayPermissionDialog()
            }
        }
        findViewById<MaterialButton>(R.id.buttonManualSearch).setOnClickListener {
            showTextSearchDialog()
        }

        // 题库页按钮
        findViewById<MaterialButton>(R.id.buttonImport).setOnClickListener {
            showBankNameDialog()
        }

        // 关于页：Github 与检查更新
        findViewById<View>(R.id.cardGithub).setOnClickListener {
            openUrl("https://github.com/tamybackup/QuestionSearch")
        }
        findViewById<View>(R.id.cardUpdate).setOnClickListener {
            openUrl("https://github.com/tamybackup/QuestionSearch/releases")
        }
        // 识别内容显示开关：读写 SharedPreferences，结果窗据此决定是否显示识别文字。
        val switchShowRecognized = findViewById<SwitchMaterial>(R.id.switchShowRecognized)
        switchShowRecognized.isChecked = getSharedPreferences("settings", MODE_PRIVATE)
            .getBoolean("show_recognized_text", false)
        switchShowRecognized.setOnCheckedChangeListener { _, checked ->
            getSharedPreferences("settings", MODE_PRIVATE)
                .edit().putBoolean("show_recognized_text", checked).apply()
        }
        // 版本日志：点击展开/收起详细更新内容
        val changelogDetail = findViewById<View>(R.id.changelogDetail)
        val changelogArrow = findViewById<TextView>(R.id.textChangelogArrow)
        findViewById<View>(R.id.cardChangelog).setOnClickListener {
            val expanded = changelogDetail.visibility == View.VISIBLE
            changelogDetail.visibility = if (expanded) View.GONE else View.VISIBLE
            changelogArrow.text = if (expanded) "▼" else "▲"
        }

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1001)
        }

        switchTab(0)
    }

    override fun onResume() {
        super.onResume()
        refreshCount()
        refreshBanks()
    }

    private fun refreshCount() {
        lifecycleScope.launch {
            questionCount = dao.count()
            enabledBankCount = bankDao.getEnabled().size
            findViewById<TextView>(R.id.textQuestionCount).text = when {
                questionCount == 0 -> "首次使用请先导入题库"
                enabledBankCount == 0 -> "题库未启用，请到「题库」页启用后搜题"
                else -> "本地题库已有 $questionCount 道题"
            }
        }
    }

    // ---------- 底部导航 ----------

    private fun switchTab(index: Int) {
        val pages = listOf(pageSearch, pageBank, pageAbout)
        pages.forEachIndexed { i, page -> page.visibility = if (i == index) View.VISIBLE else View.GONE }

        // 切回搜题页时同步刷新题库启用状态提示。
        if (index == 0) refreshCount()

        tabViews.forEachIndexed { i, (view, icon) ->
            val selected = i == index
            val color = if (selected) getColor(R.color.blue) else getColor(R.color.tab_unselected)
            icon.setColorFilter(color)
            val label = when (i) {
                0 -> findViewById<TextView>(R.id.tabSearchText)
                1 -> findViewById<TextView>(R.id.tabBankText)
                else -> findViewById<TextView>(R.id.tabAboutText)
            }
            label.setTextColor(color)
        }
    }

    // ---------- 题库：导入 ----------

    private fun showBankNameDialog() {
        val input = EditText(this).apply {
            hint = "例如：信息安规题库"
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine(true)
        }
        val container = FrameLayout(this).apply {
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle("填写题库名称")
            .setMessage("为即将导入的题目新建一个题库，名称用于识别与备份。")
            .setView(container)
            .setNegativeButton("取消", null)
            .setPositiveButton("下一步") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isEmpty()) {
                    Toast.makeText(this, "题库名称不能为空", Toast.LENGTH_SHORT).show()
                } else {
                    createBankAndImport(name)
                }
            }
            .show()
    }

    private fun createBankAndImport(name: String) {
        lifecycleScope.launch {
            // 同名题库则复用，否则新建
            val existing = bankDao.getAll().firstOrNull { it.name == name }
            val bankId = existing?.id ?: withContext(Dispatchers.IO) {
                bankDao.insert(QuestionBank(name = name, enabled = true))
            }
            val intent = Intent(this@MainActivity, ImportActivity::class.java).apply {
                putExtra(ImportActivity.EXTRA_BANK_ID, bankId)
                putExtra(ImportActivity.EXTRA_BANK_NAME, name)
            }
            importLauncher.launch(intent)
        }
    }

    // ---------- 题库：列表渲染 ----------

    private fun refreshBanks() {
        // 取消上一次未完成的刷新，避免并发交错导致列表重复渲染。
        refreshJob?.cancel()
        refreshJob = lifecycleScope.launch {
            val banks = bankDao.getAll()
            val total = dao.count()
            val enabledCount = banks.count { it.enabled }
            // 先一次性查完每个题库的题目数，再统一渲染，避免循环中挂起交错。
            val counts = banks.associate { it.id to dao.countByBankId(it.id) }

            textBankSummary.text = "共 ${banks.size} 个题库 · $total 道题 · 已启用 $enabledCount 个"

            bankListContainer.removeAllViews()
            if (banks.isEmpty()) {
                val empty = TextView(this@MainActivity).apply {
                    text = "还没有题库，点击上方「导入题库」开始"
                    setTextColor(getColor(R.color.text_secondary))
                    setPadding(0, 60, 0, 60)
                    gravity = android.view.Gravity.CENTER
                }
                bankListContainer.addView(empty)
                return@launch
            }

            banks.forEach { bank ->
                val item = LayoutInflater.from(this@MainActivity)
                    .inflate(R.layout.item_bank, bankListContainer, false)
                val count = counts[bank.id] ?: 0
                item.findViewById<TextView>(R.id.bankName).text = bank.name
                item.findViewById<TextView>(R.id.bankQuestionCount).text = "共 $count 道题"
                val switch = item.findViewById<SwitchMaterial>(R.id.bankEnabledSwitch)
                switch.isChecked = bank.enabled
                switch.setOnCheckedChangeListener { _, checked ->
                    lifecycleScope.launch {
                        bankDao.setEnabled(bank.id, checked)
                        refreshBanks()
                        refreshCount()
                    }
                }
                item.findViewById<MaterialButton>(R.id.bankBackup).setOnClickListener {
                    onBankBackupClick(bank)
                }
                item.findViewById<MaterialButton>(R.id.bankDelete).setOnClickListener {
                    confirmDeleteBank(bank, count)
                }
                bankListContainer.addView(item)
            }
        }
    }

    private fun confirmDeleteBank(bank: QuestionBank, count: Int) {
        AlertDialog.Builder(this)
            .setTitle("删除题库「${bank.name}」？")
            .setMessage("将删除该题库下的 $count 道题，且无法恢复。建议先「备份」该题库。")
            .setNegativeButton("取消", null)
            .setPositiveButton("确认删除") { _, _ ->
                lifecycleScope.launch {
                    bankDao.delete(bank.id)
                    Toast.makeText(this@MainActivity, "已删除「${bank.name}」", Toast.LENGTH_SHORT).show()
                    refreshBanks()
                    refreshCount()
                }
            }
            .show()
    }

    // ---------- 题库：备份 ----------

    private fun onBankBackupClick(bank: QuestionBank) {
        lifecycleScope.launch {
            val count = dao.countByBankId(bank.id)
            if (count == 0) {
                Toast.makeText(this@MainActivity, "该题库暂无题目，无需备份", Toast.LENGTH_SHORT).show()
                return@launch
            }
            pendingBackupBankId = bank.id
            val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date())
            val safeName = bank.name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
            backupLauncher.launch("${safeName}_$stamp.xls")
        }
    }

    private fun saveBackup(uri: Uri, bankId: Long) {
        lifecycleScope.launch {
            try {
                val count = withContext(Dispatchers.IO) {
                    val questions = dao.getByBankId(bankId)
                    contentResolver.openOutputStream(uri, "wt")?.use { ExcelHelper.writeBackup(it, questions) }
                        ?: throw IllegalStateException("无法创建备份文件")
                    questions.size
                }
                Toast.makeText(this@MainActivity, "备份成功，已导出 $count 道题", Toast.LENGTH_LONG).show()
            } catch (error: Exception) {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("备份失败")
                    .setMessage(error.message ?: "请稍后重试")
                    .setPositiveButton("知道了", null)
                    .show()
            }
        }
    }

    // ---------- 搜题 ----------

    private fun showOverlayPermissionDialog() {
        AlertDialog.Builder(this)
            .setTitle("允许显示悬浮窗")
            .setMessage("答案需要显示在其他 App 上方。请在系统设置中允许“搜题助手”显示悬浮窗，返回后会继续申请录屏权限。")
            .setNegativeButton("取消", null)
            .setPositiveButton("去设置") { _, _ ->
                val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                overlayLauncher.launch(intent)
            }.show()
    }

    private fun requestScreenCapture() {
        val manager = getSystemService(MediaProjectionManager::class.java)
        projectionLauncher.launch(manager.createScreenCaptureIntent())
    }

    private fun showTextSearchDialog() {
        if (questionCount == 0) {
            Toast.makeText(this, "请先在「题库」页导入题库", Toast.LENGTH_SHORT).show()
            return
        }
        if (enabledBankCount == 0) {
            Toast.makeText(this, "所有题库均未启用，请先在「题库」页启用题库", Toast.LENGTH_LONG).show()
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            showOverlayPermissionDialog()
            return
        }
        val serviceIntent = Intent(this, SearchService::class.java).apply {
            action = SearchService.ACTION_SEARCH_TEXT
        }
        ContextCompat.startForegroundService(this, serviceIntent)
        moveTaskToBack(true)
    }

    private fun openUrl(url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            startActivity(intent)
        } catch (error: Exception) {
            Toast.makeText(this, "无法打开链接，请检查网络或浏览器", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
    }
}
