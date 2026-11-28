# 英语研读

Android 12 及以上的英语精读笔记应用，面向平板。支持 PDF 原页手写、EPUB 和 TXT 的原文关联手写卡片、打字批注、AI 查词与自由提问、逐句朗读，以及资料文件夹管理。

## 构建

在 Android Studio 打开项目，使用 JDK 17 或 21 和 Android SDK Platform 36。安装 Android SDK Build-Tools 35.0.0，并在 SDK Manager 中按提示处理 SDK 许可。

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

调试 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。

## 在电脑上演示

当前开发机的 Android SDK、Emulator 和 Pixel Tablet API 35 虚拟设备都放在 D 盘。

- SDK：D:\Android\Sdk
- AVD：D:\Android\Avd\Pixel_Tablet_API_35.avd
- APK：app/build/outputs/apk/debug/app-debug.apk

构建完成后，可以在项目目录运行：

\`\`\`powershell
.\scripts\start-pixel-tablet.ps1
\`\`\`

本项目是 Android 平板应用，需要在 Android 模拟器或安卓设备中演示。使用 Android Studio 的 Device Manager 新建一个 Pixel Tablet 虚拟设备并安装对应的 Android 系统镜像。完成上面的构建后，可从 Android Studio 启动该虚拟设备，在项目目录运行：

```powershell
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

模拟器可以演示导入资料、选词、AI 查询、键盘输入和笔记列表等流程。鼠标输入不能验证实体触控笔和手掌误触体验。

## 数据和功能范围

- 应用使用系统选择器导入资料，原文件与笔记均保存在本机。EPUB 支持无 DRM 的可重排正文，当前按章节提取正文，原书排版及插图不随正文呈现。
- AI 设置使用支持 `/chat/completions` 的 HTTPS 地址、模型名称和用户密钥。选文查询会发送选文、附近文字和最近 6 轮同选区问答。AI 助手可直接提问，有选文时可带上选文上下文；两种临时会话都只保留在当前资料打开期间。保存解释可将回答添加到本地笔记。
- 资料库支持创建多级文件夹、移动或重命名文件夹与资料，以及删除文件夹或资料。删除文件夹会把其中资料和子文件夹移到上一级。资料删除会同时删除关联笔记。
- 逐句朗读使用已下载的系统离线英语语音。扫描 PDF 可看、画与输入批注，手动粘贴的内容也能查询与朗读。
- PDF 选文和朗读依赖文件的文字层及其阅读顺序。双栏等复杂版面的段落顺序可能有偏差。
- PDF 副本保留原版面并叠加批注。Markdown 输出正文摘录与文字笔记。资料库 ZIP 可以恢复资料、文件夹层级、可编辑笔迹和笔记，恢复会导入为独立副本，也兼容旧版备份。备份不含 AI 密钥。

技术实现参考 [Jetpack Ink](https://developer.android.com/develop/ui/views/touch-and-input/stylus-input/ink-api)、[PdfBox-Android](https://github.com/TomRoush/PdfBox-Android) 和 [Readium Kotlin Toolkit](https://github.com/readium/kotlin-toolkit)。Jetpack Ink 绘制保存的笔画，PdfBox-Android 提取文字并导出带批注的 PDF，Readium 提供 EPUB 选文的位置数据格式。

## 平板验收

1. 在三星 S Pen 和另一品牌主动笔平板上导入同一份文字 PDF，试手掌误触、压感、橡皮、双指缩放、跨行选词和重开后笔迹位置。
2. 测试双栏、旋转、带裁切区域和纯扫描 PDF。检查已存的词句和笔迹能回到预期页，导出的 PDF 能在外部阅读器打开。
3. EPUB 和 TXT 改字号并切换横竖屏，核对从备注、手写卡片和生词回跳仍定位到同一原句。
4. 使用自己的 AI 配置测试查询、错误密钥和断网，安装离线英语语音后测试单句循环、调整语速和跨页播放。
5. 导出 ZIP 到第二台设备恢复，核对原始资料、阅读位置、笔迹和文本笔记。
