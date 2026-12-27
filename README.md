# 搜题助手（QuestionSearch）

一款**完全本地运行、无联网**的搜题 APP。通过屏幕识别（OCR）或手动输入，在本地题库中实时匹配题目答案，并以悬浮窗形式展示结果，全程无需切换应用。

> APP DESIGN BY TAMY

---

## 一、核心功能

| 功能 | 说明 |
|------|------|
| 📥 Excel 题库导入 | 支持 `.xls` / `.xlsx`，内置模板下载，导入前可预览、自动去重 |
| 👁 识屏搜题 | 实时识别屏幕内容，在本地题库中匹配答案 |
| ⌨️ 文本搜题 | 悬浮按钮 + 输入框，输入即出结果，不切换应用 |
| 🪟 悬浮结果窗 | 可调透明度、高度，支持上下左右拖动、右下角缩放、最小化/恢复 |
| 💾 题库备份 | 一键导出全部题目为 Excel，可随时重新导入恢复 |
| 🔒 完全离线 | 数据仅保存在本机，无任何网络请求，隐私安全 |

---

## 二、技术栈

- **语言**：Kotlin
- **IDE**：Android Studio（JDK 17）
- **数据库**：Room（本地存储）
- **OCR**：ML Kit 离线中文识别
- **屏幕捕获**：MediaProjection + 前台服务
- **悬浮窗**：`TYPE_APPLICATION_OVERLAY`
- **相似度匹配**：bigram 覆盖率 × 0.75 + 字符覆盖率 × 0.25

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

> ⚠️ 正式签名密钥 `app/questionsearch.jks` 已加入 `.gitignore`，**不会**上传到仓库。请务必自行备份该文件，后续更新必须使用同一密钥签名，否则用户无法覆盖安装。

---

## 五、使用步骤

1. **导入题库**：下载模板 → 整理题目 → 选择文件 → 核对预览 → 确认导入
2. **开始搜题**：点击「开始搜题」，授予悬浮窗和录屏权限
3. **识别搜题**：切换到题目所在 App，点击悬浮「搜题」按钮，实时识别并匹配答案
4. **文本搜题**：点击悬浮按钮弹出带输入框的结果窗，输入题干即时出结果
5. **结果查看**：上下滑动查看多个答案；窗口可调透明度和高度、拖动位置、缩放大小

---

## 六、注意事项

- 部分 App 开启**防截屏/防录屏**后无法识别，请改用「文本搜题」
- 小米 MIUI 需在开发者选项开启「USB 安装」，并允许悬浮窗权限
- 首次使用需授予**悬浮窗权限**、**录屏权限**和**通知权限**

---

## 七、目录结构

```
QuestionSearch/
├── app/
│   ├── build.gradle.kts          # 应用构建配置（含签名配置）
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── java/com/example/questionsearch/
│       │   ├── MainActivity.kt           # 主界面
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

## 八、署名

**APP DESIGN BY TAMY**
