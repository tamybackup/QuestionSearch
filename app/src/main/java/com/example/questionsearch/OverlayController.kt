package com.example.questionsearch

import android.annotation.SuppressLint
import android.app.Service
import android.graphics.PixelFormat
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.roundToInt

class OverlayController(
    private val service: Service,
    private val windowManager: WindowManager,
    private val onToggleSearch: () -> Unit,
    private val onClose: () -> Unit,
    private val onTextQuery: (String) -> Unit
) {
    private var iconView: View? = null
    private var panelView: View? = null
    private var iconParams: WindowManager.LayoutParams? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var hasResults = false
    // 文本搜题模式标记：true 时结果窗可聚焦以接收键盘输入。
    private var textMode = false

    private fun dp(value: Int): Int = (value * service.resources.displayMetrics.density).roundToInt()

    private fun baseParams(width: Int, height: Int) = WindowManager.LayoutParams(
        width,
        height,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
    )

    @SuppressLint("ClickableViewAccessibility")
    fun showIcon() {
        if (iconView != null) return
        val view = LayoutInflater.from(service).inflate(R.layout.overlay_icon, null)
        val params = baseParams(dp(66), dp(66)).apply {
            gravity = Gravity.TOP or Gravity.START
            x = service.resources.displayMetrics.widthPixels - dp(86)
            y = (service.resources.displayMetrics.heightPixels * 0.62f).toInt()
        }
        view.setOnClickListener { onToggleSearch() }
        view.setOnTouchListener(object : View.OnTouchListener {
            private var startX = 0
            private var startY = 0
            private var downRawX = 0f
            private var downRawY = 0f
            private var moved = false

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = params.x
                        startY = params.y
                        downRawX = event.rawX
                        downRawY = event.rawY
                        moved = false
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.rawX - downRawX
                        val dy = event.rawY - downRawY
                        if (kotlin.math.abs(dx) > 8 || kotlin.math.abs(dy) > 8) moved = true
                        params.x = (startX + dx).toInt().coerceIn(0, service.resources.displayMetrics.widthPixels - view.width)
                        params.y = (startY + dy).toInt().coerceIn(0, service.resources.displayMetrics.heightPixels - view.height)
                        windowManager.updateViewLayout(view, params)
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved) v.performClick()
                        return true
                    }
                }
                return false
            }
        })
        windowManager.addView(view, params)
        iconView = view
        iconParams = params
    }

    fun showPanel() {
        textMode = false
        if (panelView != null) {
            // 从文本模式切换回识屏模式时，恢复为不可聚焦，避免抢焦点。
            ensureNotFocusable()
            movePanelToBottom()
            panelView?.visibility = View.VISIBLE
            return
        }
        createPanelView()
    }

    /** 收起结果窗，只保留悬浮按钮。 */
    fun minimizePanel() {
        panelView?.visibility = View.GONE
        showIcon()
    }

    /** 恢复结果窗。 */
    fun restorePanel() {
        showIcon()
        if (textMode) {
            // 文本搜题模式恢复时，重新固定到顶部并保持可聚焦，保证输入框与键盘正常。
            showTextSearchPanel()
        } else {
            panelView?.visibility = View.VISIBLE
        }
    }

    /**
     * 文本搜题模式：显示带输入框的结果窗，窗口可聚焦以接收键盘输入。
     * 点「最小化」或退出时窗口隐藏，不持续抢焦点；悬浮按钮可恢复。
     */
    fun showTextSearchPanel() {
        textMode = true
        if (panelView == null) {
            createPanelView()
        }
        val view = panelView ?: return
        view.visibility = View.VISIBLE
        setupTextSearchInput(view)
        // 文本搜题需要窗口聚焦才能弹出键盘；首次显示时主动请求焦点并唤起键盘。
        ensureFocusable()
        // 文本搜题模式：窗口固定到屏幕顶部，键盘从底部弹出不会遮挡输入框，也不会压缩窗口。
        // 放在 ensureFocusable 之后，确保最终 softInputMode 为 ADJUST_NOTHING，窗口不被键盘挤压。
        movePanelToTop()
        // 等待视图 attach 后再请求焦点并唤起软键盘，避免窗口未就绪导致 showSoftInput 被忽略。
        val input = view.findViewById<EditText>(R.id.inputTextSearch)
        input?.post {
            Log.d("QuestionSearch", "post 执行，请求焦点")
            input.isFocusableInTouchMode = true
            input.requestFocus()
            val imm = service.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    /** 将结果窗移动到屏幕顶部并固定，供文本搜题使用，避免键盘弹出压缩/遮挡窗口。 */
    private fun movePanelToTop() {
        val view = panelView ?: return
        val params = panelParams ?: return
        val updated = WindowManager.LayoutParams().apply {
            copyFrom(params)
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(8)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        }
        windowManager.updateViewLayout(view, updated)
        panelParams = updated
    }

    private fun createPanelView() {
        val view = LayoutInflater.from(service).inflate(R.layout.overlay_results, null)
        val screenHeight = service.resources.displayMetrics.heightPixels
        val params = baseParams(
            service.resources.displayMetrics.widthPixels - dp(16),
            (screenHeight * 0.45f).toInt()
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(10)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
        }
        view.findViewById<Button>(R.id.buttonPause).setOnClickListener { onToggleSearch() }
        view.findViewById<Button>(R.id.buttonClose).setOnClickListener { onClose() }
        view.findViewById<Button>(R.id.buttonMinimize).setOnClickListener { minimizePanel() }

        val root = view.findViewById<View>(R.id.resultRoot)
        view.findViewById<SeekBar>(R.id.seekAlpha).setOnSeekBarChangeListener(
            simpleSeekBar { progress -> root.alpha = 0.4f + progress / 100f }
        )
        attachDragAndResize(view)
        windowManager.addView(view, params)
        panelView = view
        panelParams = params
    }

    /** 配置文本搜题输入框：显示输入框、隐藏暂停按钮、挂实时搜索监听。可重复调用。 */
    private fun setupTextSearchInput(view: View) {
        val input = view.findViewById<EditText>(R.id.inputTextSearch)
        val pauseButton = view.findViewById<Button>(R.id.buttonPause)
        input.visibility = View.VISIBLE
        pauseButton.visibility = View.GONE

        if (input.tag == null) {
            input.tag = "listener-attached"
            Log.d("QuestionSearch", "挂载 TextWatcher")
            input.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    Log.d("QuestionSearch", "afterTextChanged 触发: ${s?.toString()}")
                    onTextQuery(s?.toString().orEmpty().trim())
                }
            })
            input.setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    onTextQuery(input.text.toString().trim())
                    true
                } else false
            }
        }
    }

    /** 将结果窗移动到屏幕底部并固定，供识屏搜题使用。 */
    private fun movePanelToBottom() {
        val view = panelView ?: return
        val params = panelParams ?: return
        val updated = WindowManager.LayoutParams().apply {
            copyFrom(params)
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(10)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
        }
        windowManager.updateViewLayout(view, updated)
        panelParams = updated
    }

    /** 让结果窗可聚焦，供文本搜题接收键盘输入。 */
    private fun ensureFocusable() {
        val view = panelView ?: return
        val params = panelParams ?: return
        if (params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE == 0) return
        val focusable = WindowManager.LayoutParams().apply {
            copyFrom(params)
            flags = flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
        }
        windowManager.updateViewLayout(view, focusable)
        panelParams = focusable
    }

    /** 让结果窗恢复不可聚焦，避免抢焦点影响其他 App。 */
    private fun ensureNotFocusable() {
        val view = panelView ?: return
        val params = panelParams ?: return
        if (params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0) return
        val unfocusable = WindowManager.LayoutParams().apply {
            copyFrom(params)
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        windowManager.updateViewLayout(view, unfocusable)
        panelParams = unfocusable
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDragAndResize(view: View) {
        val display = service.resources.displayMetrics
        val screenWidth = display.widthPixels
        val screenHeight = display.heightPixels

        // 1) 标题栏 + 顶部把手：按住可整窗上下左右拖动（改变窗口位置 x / y）。
        val titleBar = view.findViewById<View>(R.id.titleBar)
        val dragHandle = view.findViewById<View>(R.id.dragHandle)
        val dragListener = createDragListener(view, screenWidth, screenHeight)
        titleBar.setOnTouchListener(dragListener)
        dragHandle.setOnTouchListener(dragListener)
        // 状态文字区域（标题栏左侧大片空白）也作为拖动把手，方便按住拖动。
        view.findViewById<View>(R.id.textStatus).setOnTouchListener(dragListener)

        // 2) 右下角把手：拖动同时调整窗口宽度和高度。
        val resizeHandle = view.findViewById<View>(R.id.resizeHandle)
        val minWidth = (screenWidth * 0.5f).toInt()
        val maxWidth = screenWidth - dp(8)
        val minHeight = (screenHeight * 0.28f).toInt()
        val maxHeight = (screenHeight * 0.85f).toInt()
        resizeHandle.setOnTouchListener(object : View.OnTouchListener {
            private var startWidth = 0
            private var startHeight = 0
            private var downRawX = 0f
            private var downRawY = 0f

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        val p = panelParams ?: return false
                        startWidth = p.width
                        startHeight = p.height
                        downRawX = event.rawX
                        downRawY = event.rawY
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val p = panelParams ?: return true
                        val dx = (event.rawX - downRawX).toInt()
                        val dy = (event.rawY - downRawY).toInt()
                        // 向右下拖动手势增大宽高。
                        p.width = (startWidth + dx).coerceIn(minWidth, maxWidth)
                        p.height = (startHeight + dy).coerceIn(minHeight, maxHeight)
                        windowManager.updateViewLayout(view, p)
                        return true
                    }
                    MotionEvent.ACTION_UP -> return true
                }
                return false
            }
        })
    }

    /** 生成整窗拖动监听，供标题栏与顶部把手复用。 */
    private fun createDragListener(view: View, screenWidth: Int, screenHeight: Int): View.OnTouchListener {
        return object : View.OnTouchListener {
            private var startX = 0
            private var startY = 0
            private var downRawX = 0f
            private var downRawY = 0f

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        val p = panelParams ?: return false
                        startX = p.x
                        startY = p.y
                        downRawX = event.rawX
                        downRawY = event.rawY
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val p = panelParams ?: return true
                        val dx = (event.rawX - downRawX).toInt()
                        val dy = (event.rawY - downRawY).toInt()
                        p.x = (startX + dx).coerceIn(0, (screenWidth - p.width).coerceAtLeast(0))
                        // gravity 为 TOP 时 y 是距顶距离（向下拖动增大），BOTTOM 时 y 是距底距离（向下拖动减小）。
                        // 注意不能用 and Gravity.TOP 判断，因为 TOP(0x30) 与 BOTTOM(0x50) 位掩码重叠会误判。
                        val vertical = p.gravity and Gravity.VERTICAL_GRAVITY_MASK
                        val isTop = vertical == Gravity.TOP
                        p.y = if (isTop) {
                            (startY + dy).coerceIn(0, (screenHeight - p.height).coerceAtLeast(0))
                        } else {
                            (startY - dy).coerceIn(0, (screenHeight - p.height).coerceAtLeast(0))
                        }
                        windowManager.updateViewLayout(view, p)
                        return true
                    }
                    MotionEvent.ACTION_UP -> return true
                }
                return false
            }
        }
    }

    fun setSearching(searching: Boolean) {
        panelView?.findViewById<Button>(R.id.buttonPause)?.text = if (searching) "暂停" else "继续"
        iconView?.findViewById<TextView>(R.id.iconSearch)?.text = if (searching) "识别中" else "搜题"
    }

    fun updateStatusOnly(status: String) {
        panelView?.findViewById<TextView>(R.id.textStatus)?.text = status
    }

    fun update(status: String, recognizedText: String, results: List<SearchResult>, emptyMessage: String? = null) {
        val view = panelView ?: return
        view.findViewById<TextView>(R.id.textStatus).text = status
        view.findViewById<TextView>(R.id.textRecognized).text = if (recognizedText.isBlank()) {
            "请将题目完整显示在屏幕中"
        } else {
            "输入／识别：${recognizedText.replace('\n', ' ').take(180)}"
        }
        hasResults = results.isNotEmpty()
        val emptyView = view.findViewById<TextView>(R.id.textEmpty)
        emptyView.visibility = if (hasResults) View.GONE else View.VISIBLE
        emptyView.text = emptyMessage ?: "未找到可靠答案，请尝试完整展示题干"

        val container = view.findViewById<LinearLayout>(R.id.resultsContainer)
        container.removeAllViews()
        results.forEachIndexed { index, result ->
            val item = LayoutInflater.from(service).inflate(R.layout.item_result, container, false)
            item.findViewById<TextView>(R.id.textResultNumber).text = "结果 ${index + 1} · ${result.question.questionType}"
            item.findViewById<TextView>(R.id.textAnswer).text = "答案：${result.question.answer}"
            item.findViewById<TextView>(R.id.textResultQuestion).text = result.question.question
            item.findViewById<TextView>(R.id.textResultOptions).text = result.question.optionsText()
            item.findViewById<TextView>(R.id.textResultAnalysis).text = if (result.question.analysis.isBlank()) {
                "解析：暂无"
            } else {
                "解析：${result.question.analysis}"
            }
            item.findViewById<TextView>(R.id.textScore).text = "匹配度 ${(result.score * 100).toInt()}%"
            container.addView(item)
        }
    }

    fun removeAll() {
        iconView?.let { runCatching { windowManager.removeView(it) } }
        panelView?.let { runCatching { windowManager.removeView(it) } }
        iconView = null
        panelView = null
        iconParams = null
        panelParams = null
    }

    private fun simpleSeekBar(onProgress: (Int) -> Unit) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) = onProgress(progress)
        override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
        override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
    }
}
