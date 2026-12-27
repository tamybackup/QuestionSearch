package com.example.questionsearch

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private val dao by lazy { AppDatabase.get(this).questionDao() }
    private var questionCount = 0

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

    private val backupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.ms-excel")
    ) { uri ->
        if (uri != null) saveBackup(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        findViewById<MaterialButton>(R.id.buttonImport).setOnClickListener {
            startActivity(Intent(this, ImportActivity::class.java))
        }
        findViewById<MaterialButton>(R.id.buttonStartSearch).setOnClickListener {
            if (questionCount == 0) {
                Toast.makeText(this, "请先导入题库", Toast.LENGTH_SHORT).show()
            } else if (Settings.canDrawOverlays(this)) {
                requestScreenCapture()
            } else {
                showOverlayPermissionDialog()
            }
        }
        findViewById<MaterialButton>(R.id.buttonManualSearch).setOnClickListener {
            showTextSearchDialog()
        }
        findViewById<MaterialButton>(R.id.buttonBackup).setOnClickListener {
            onBackupClick()
        }

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1001)
        }
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            questionCount = dao.count()
            findViewById<android.widget.TextView>(R.id.textQuestionCount).text = if (questionCount == 0) {
                "首次使用请先导入题库"
            } else {
                "本地题库已有 $questionCount 道题"
            }
        }
    }

    private fun onBackupClick() {
        if (questionCount == 0) {
            Toast.makeText(this, "题库为空，暂无可备份内容", Toast.LENGTH_SHORT).show()
            return
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date())
        backupLauncher.launch("搜题题库备份_$stamp.xls")
    }

    private fun saveBackup(uri: Uri) {
        lifecycleScope.launch {
            try {
                val count = withContext(Dispatchers.IO) {
                    val questions = dao.getAll()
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
            Toast.makeText(this, "请先导入题库", Toast.LENGTH_SHORT).show()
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
        // 结果通过悬浮窗口显示，回到后台让用户继续停留在当前 App。
        moveTaskToBack(true)
    }

    override fun onDestroy() {
        super.onDestroy()
    }
}
