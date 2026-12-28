# 妍键盘（yan-keyboard）

Android 离线九键中文输入法，**「只敲键不选词」**：没有候选栏，每按一个数字键，输入框里正在输入的文字会自动更新为解码器当前最佳的整句读法；不想要当前读法时点右侧 **换读（↻）** 键循环切换。

## 功能

- **中文九键（1–9，2=ABC … 9=WXYZ）**：4 行 9 键布局，左侧列常用标点（，。？），右侧列 ⌫、换读、回车。
- **自动整句改写**：输入框内用 `setComposingText` 实时显示 top1 整句；30 位数字内的整句分词/前缀补全解码，45ms debounce + 后台线程解码，不卡 UI。
- **换读**：点一下在候选读法列表里循环切换当前显示读法（不常显候选栏）。无解时显示数字提示，不崩溃。
- **删键**：有数字 buffer 时删一位并重算；buffer 空时删输入框内容；长按清空 buffer（长按继续连删）。
- **回车**：有 buffer 时先上屏当前读法，再执行输入框 action（发送/搜索/前往等）或换行；空 buffer 时直接执行 action 或换行。
- **英文 QWERTY**：中/英切换，Shift 大写一次，⌫、123、空格、回车、中/英。
- **数字层 / 符号层**：常用符号（，。？！、：；“”‘’（）《》…～·）与数字。
- **空格**：有 buffer 时上屏当前读法；空 buffer 在中文层连按两次空格输入「。」。
- 深浅色跟随系统；圆角键帽、功能键灰底、按下高亮、按键触感；完全离线。
- **引导页**：启用输入法 → 选择输入法 → 状态显示 → 试用输入框 → 使用说明/隐私说明。

## 启用步骤

1. 安装 `yan-keyboard-debug.apk`（需要允许「安装未知来源应用」）。
2. 打开「妍键盘」App，点「① 启用妍键盘」，在系统设置里打开「妍键盘」开关。
3. 回到 App 点「② 选择输入法」，选择「妍键盘」（或在任意输入框弹出键盘后，用系统键盘切换按钮切换）。
4. 在 App 内「试一试」输入框试用，或到任意 App 输入框使用。

## 限制

- Debug 签名（个人自用）；若要正式签名需自行配置。
- 词典为离线精简版（约 9.7 万条词/字，单字 + 2–6 字常用词），不含用户词库/云联想/长句语言模型；非常用词可能需用「换读」或切换英文/符号。
- 仅内置中文九键 + 英文 QWERTY + 数字/符号；不含手写、语音、表情、剪贴板面板。
- 未做输入法子类型切换 UI（仅 zh_CN 九键子类型）。

## 隐私

- Manifest **未申请任何权限**（无 INTERNET、无存储、无剪贴板读取）。
- 不收集、不上传输入内容；无广告、无统计、无第三方 SDK；词典打包在 APK assets 内，本机解码。
- `android:allowBackup="false"`，不参与系统备份。

## 构建（GitHub Actions）

推送到 `main` 或手动触发 `.github/workflows/android.yml`：

- JDK 17（temurin）+ Gradle 8.9 + AGP 8.7.3，`compileSdk 35`，`minSdk 26`，`targetSdk 35`。
- 运行 `gradle testDebugUnitTest assembleDebug --no-daemon --stacktrace`。
- 产物：`yan-keyboard-debug.apk`，作为 artifact `yan-keyboard-apk` 上传，也可在 Actions run 页面下载。

本地构建（需 Android SDK 35 + JDK 17）：

```bash
gradle testDebugUnitTest assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

## 目录

```
app/src/main/java/com/yan/keyboard/
  KeyboardView.java      自绘键盘（中文九键/英文 QWERTY/数字/符号，深浅色）
  YanImeService.java     InputMethodService：buffer、异步解码、换读、上屏
  NineKeyEngine.java     T9 词典索引 + beam 搜索整句解码
  MainActivity.java      引导/状态/试打页面
app/src/main/assets/lexicon.tsv.gz   离线词典（text \t pattern \t freq）
app/src/test/java/.../NineKeyEngineTest.java  解码器单元测试
```
