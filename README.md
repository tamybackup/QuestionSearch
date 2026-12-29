# 搜题助手（QuestionSearch）

一款**完全本地运行、无联网**的搜题 APP。通过屏幕识别（OCR）或手动输入，在本地题库中实时匹配题目答案，并以悬浮窗形式展示结果，全程无需切换应用。

> APP DESIGN BY TAMY

---

## 一、核心功能

| 功能 | 说明 |
|------|------|
| 📥 Excel 题库导入 | 支持 `.xls` / `.xlsx`，内置模板下载，导入前可预览、自动去重 |
| 📚 多题库管理 | 支持多个题库，可启用/停用、重命名、按题库备份、删除 |
| 👁 识屏搜题 | 实时识别屏幕内容，在本地题库中匹配答案 |
| ⌨️ 文本搜题 | 悬浮按钮 + 输入框，输入即出结果，不切换应用 |
| 🪟 悬浮结果窗 | 可调窗口透明度、拖动位置、右下角缩放、最小化/恢复 |
| 🎯 答案高亮 | 自动标注正确答案选项，字号精简、结果清爽 |
| 💾 题库备份 | 按题库一键导出为 Excel，可随时重新导入恢复 |
| 🔒 完全离线 | 数据仅保存在本机，无任何网络请求，隐私安全 |

---

## 二、技术栈

- **语言**：Kotlin
- **IDE**：Android Studio（JDK 17）
- **数据库**：Room（本地存储，含多题库关系表）
- **OCR**：ML Kit 离线中文识别
- **屏幕捕获**：MediaProjection + 前台服务
- **悬浮窗**：`TYPE_APPLICATION_OVERLAY`
- **相似度匹配**：bigram 覆盖率 × 0.75 + 字符覆盖率 × 0.25，跨启用题库匹配

---

## 三、环境要求

- Android 8.0（API 26）及以上
- 构建环境：JDK 17 + Android SDK（compileSdk 35）

---

## 四、构建方法

```bash
# Debug 包（可直接安装调试，自带调试签名）
./gradlew assembleDebug

# Release 正式签名包
./gradlew assembleRelease
```

构建产物位于：

- Debug：`app/build/outputs/apk/debug/app-debug.apk`
- Release：`app/build/outputs/apk/release/app-release.apk`

---

## 五、使用步骤

1. **导入题库**：在「题库」页填写题库名称 → 下载模板 → 整理题目 → 选择文件 → 核对预览 → 确认导入
2. **启用题库**：在题库列表中打开要参与搜题的题库开关
3. **识屏搜题**：点击「OCR 搜题」，授予悬浮窗和录屏权限，切换到题目所在 App，点击悬浮「搜题」按钮实时识别
4. **文本搜题**：点击「文本搜题」，在输入框输入题干即时出结果
5. **结果查看**：上下滑动查看多个答案；窗口可调透明度、拖动位置、缩放大小；点「≡」菜单可暂停/最小化/退出

---

## 六、注意事项

- 部分 App 开启**防截屏/防录屏**后无法识别，请改用「文本搜题」
- 需在开发者选项开启「USB 安装」，并允许悬浮窗权限
- 首次使用需授予**悬浮窗权限**、**录屏权限**和**通知权限**
- 所有题库均未启用时，搜题页会给出提示，需先在「题库」页启用

---

## 七、版本记录

### V1.2
- 结果窗透明度只作用于背景，结果内容字体保持不变
- 删除结果项题型标题，答案字号精简，正确选项自动标色高亮
- 最小化、暂停、退出集成到一个「≡」菜单按钮，精简窗口
- 窗口背景改为灰色，识别内容默认隐藏（可在「关于」页开启）
- 结果窗显示时隐藏悬浮按钮，最小化后恢复；修复最小化后再搜题无结果的问题
- 未启用题库时搜题页给出友好提示并实时同步状态

### V1.1
- 新增底部导航栏：搜题 / 题库 / 关于
- 支持多题库管理，可启用/停用、删除、按题库备份
- 搜题跨所有启用题库一起匹配
- 新增「关于」页：检查更新、版本日志、免责声明

### V1.0
- 上线 OCR 识屏搜题、文本搜题与 Excel 题库导入

---

## 八、目录结构

```
QuestionSearch/
├── app/
│   ├── build.gradle.kts          # 应用构建配置（含签名配置）
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── java/com/example/questionsearch/
│       │   ├── MainActivity.kt           # 主界面（三 Tab：搜题/题库/关于）
│       │   ├── ImportActivity.kt         # 题库导入
│       │   ├── SearchService.kt          # 前台服务（识屏/文本搜题）
│       │   ├── OverlayController.kt      # 悬浮窗管理
│       │   ├── LocalOcr.kt               # 离线 OCR
│       │   ├── LocalQuestionMatcher.kt   # 相似度匹配
│       │   ├── ExcelHelper.kt            # Excel 导入导出
│       │   ├── AppDatabase.kt            # Room 数据库
│       │   └── Question.kt               # 数据模型
│       └── res/
│           ├── layout/                   # 界面布局
│           ├── drawable/                 # 图标与背景
│           └── values/                   # 颜色、字符串、主题
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
└── README.md
```

---

## 九、署名

**APP DESIGN BY TAMY**
