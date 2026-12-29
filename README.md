# 妍键盘（yan-keyboard）v0.2

Android 离线九键五笔输入法，**「只敲键不选词」**：没有候选栏，每按一个数字键，输入框里正在输入的文字会自动更新为当前最佳的整句读法；不想要当前读法时点右侧 **换读（↻）** 键循环本地候选句。可选配置 **opencode 模型**，停顿约 0.5 秒后由模型按整句语义选字。

## 功能（v0.2）

- **九键五笔 86（1–9，2=ABC … 9=WXYZ）**：
  - 编码：每字统一 **4 位数字码**。取该字 Wubi 86 最长非 `z` 全码，字母按 9 键映射为数字（`2=abc 3=def 4=ghi 5=jkl 6=mno 7=pqrs 8=tuv 9=wxyz`）；3 位全码末尾补数字 `1`（数字 `1` 键标「补位」）。
  - 例：你（wqiy）→ 9749；好（vbg）→ 8241；中（khk）→ 5451；今天天气怎么样 → `9962 4341 4341 7621 8436 8281 7834`。
  - 输入缓冲按 4 位一组解析：不足 4 位的尾块为 pending，输入框里显示已输入数字；每凑满 4 位立即查本地词库（按字频排序，保留 top 20 候选）。
- **本地即时整句**：本地按单字频做小 beam 搜索（最多 12 字/48 位数字）生成 top 20 整句候选，输入框内用 `setComposingText` 实时显示本地 top1；不卡 UI。
- **换读（↻）**：点一下循环本地候选句；若当前显示的是模型结果，第一次点换读会丢弃模型读法并切到下一个本地候选。
- **模型整句选字（opencode，可选）**：
  - 设置页填入 API Key 并开启「启用 AI 整句选择」后，每次输入 buffer 变化后 debounce 500 ms（后台线程，取消旧请求），把当前每个完整 4 位块的键码 + top 12 候选字发给 opencode OpenAI 兼容端点，让模型选最自然的整句，返回后更新输入框显示。
  - 请求：`POST https://opencode.ai/inference/go/openai/v1/chat/completions`，`model` 默认 `deepseek-v4.1-flash`，`max_tokens: 3000`，`temperature: 0`，`reasoning_effort` 可选 `low`（默认）/ `none`；请求头带 `User-Agent: pi/1.10.0`、`x-opencode-client: pi`、`x-opencode-session: <随机 UUID>`。
  - 失败、超时（约 30 秒）或模型没返回可用汉字时静默回落本地 top1，不崩溃、不卡键盘；只取回复里的汉字，缺少的字用本地 top1 补齐，pending 尾数字保留。
- **模型配置区（设置页）**：「模型配置（opencode）」卡片包含 API Key（密码输入，可勾选显示）、模型（默认 `deepseek-v4.1-flash`）、推理强度下拉 `low` / `none`、启用 AI 整句选择复选框、固定只读 Base URL `https://opencode.ai/inference/go/openai/v1`、保存按钮、测试连接按钮（发 1 次短请求「只回复OK」，显示成功/失败 + 延迟 + 错误摘要）、状态行（未配置 / 已配置）。设置保存在本机 SharedPreferences。
- **键盘布局**：中文层 4 行 9 键：数字 1 标「补位/1」，2–9 带 ABC…WXYZ；左侧 ，。？ 标点列，右侧 ⌫、换读、回车；底行 123 / 中英 / 空格 / 符号 / 回车。英文 QWERTY、数字层、符号层保留。
- **删键 / 空格 / 回车**：⌫ 有 buffer 时删一位并立即重算，长按清空；空格上屏当前读法（空 buffer 连按两次空格输入「。」）；回车有 buffer 时先上屏再执行发送/搜索/换行等 action。
- 深浅色跟随系统；圆角键帽、功能键灰底、按下高亮、按键触感；五笔词库打包在 APK 内，离线可用。

## 启用步骤

1. 安装 `yan-keyboard-v0.2.apk`（需要允许「安装未知来源应用」；debug 签名，个人自用）。
2. 打开「妍键盘」App，点「① 启用妍键盘」，在系统设置里打开「妍键盘」开关。
3. 回到 App 点「② 选择输入法」，选择「妍键盘」（或在任意输入框弹出键盘后用系统键盘切换按钮切换）。
4. 可选：在 App 的「模型配置（opencode）」填入自己的 opencode API Key，点「保存设置」，可点「测试连接」确认；不填 Key 或关闭 AI 时纯本地五笔可用。
5. 在 App 内「试一试」输入框试用，或到任意 App 输入框使用。

## 隐私

- Manifest **只申请 `android.permission.INTERNET`**，仅用于连接 opencode 模型接口；没有存储、通讯录、剪贴板等权限。
- 五笔词库打包在 APK assets 内，本地解码；**未配置 API Key 或关闭 AI 时完全不联网**。
- API Key 只保存在本机 App 私有 SharedPreferences，不写入日志、不硬编码、不上传到 opencode 以外的地方；`android:allowBackup="false"`，不参与系统备份。
- 开启 AI 时，仅把当前输入的键码与候选字列表（不含其他输入框内容）发送给 `https://opencode.ai/inference/go/openai/v1`。
- 无广告、无统计、无第三方 SDK。

## 限制与已知问题

- Debug 签名（个人自用）；正式分发需自行配置签名。
- 离线词库覆盖 GB2312 常用 6763 汉字（含测试常用字），每字 4 位码，频率用 jieba 单字频（缺失为 0）。字母→数字折叠后同码字较多，本地按单字频选 top1，不整句理解；非常用字靠换读或 AI 模型。
- 未内置多字词/语言模型；离线长句为逐字 beam 组合。
- AI 整句需要用户自己填 opencode API Key，会产生少量 API 费用；模型响应有 0.5 s debounce + 网络延迟（实测约 1–4 s），期间显示本地 top1；暂只支持 opencode 端点，不流式，不记忆上下文。
- 仅内置中文五笔九键 + 英文 QWERTY + 数字/符号；不含手写、语音、表情、剪贴板面板。
- 输入法子类型仅 `zh_CN` 五笔九键。

## 构建（GitHub Actions）

推送到 `main` 或手动触发 `.github/workflows/android.yml`：

- JDK 17（temurin）+ Gradle 8.9 + AGP 8.7.3，`compileSdk 35`，`minSdk 26`，`targetSdk 35`，`versionName 0.2.0` / `versionCode 2`。
- 运行 `gradle testDebugUnitTest assembleDebug --no-daemon --stacktrace`。
- 产物：`yan-keyboard-v0.2.apk`，作为 artifact `yan-keyboard-apk-v0.2` 上传。

本地构建（需 Android SDK 35 + JDK 17）：

```bash
gradle testDebugUnitTest assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

重新生成五笔词库（需要 `/tmp/wubi86.yaml` 或脚本自动下载，jieba 可选）：

```bash
python3 tools/build_wubi_lexicon.py \
  --wubi /tmp/wubi86.yaml \
  --out app/src/main/assets/wubi_lexicon.tsv
```

## 目录

```
app/src/main/java/com/yan/keyboard/
  KeyboardView.java      自绘键盘（中文五笔九键/英文 QWERTY/数字/符号，深浅色）
  YanImeService.java     InputMethodService：buffer、本地五笔整句、换读、AI 防抖请求、上屏
  WubiEngine.java        五笔 4 位码索引 + 每块候选 + beam 本地整句
  ModelPrompt.java       opencode 提示词构造 / 回复汉字提取与补齐
  ModelClient.java       opencode OpenAI 兼容 HTTP 客户端（Key 由调用方传入）
  Json.java              无依赖 JSON 读写工具
  ModelSettings.java     本机模型设置（SharedPreferences）
  MainActivity.java      引导/状态/试打/模型配置页
app/src/main/assets/wubi_lexicon.tsv  离线五笔词库（字<TAB>4位数字码<TAB>freq）
tools/build_wubi_lexicon.py           词库构建脚本（可复现）
app/src/test/java/.../WubiEngineTest.java    五笔解析/候选/换读测试
app/src/test/java/.../ModelClientTest.java   Prompt/JSON/响应解析测试
```

## 版本

- v0.2.0（2026-12-29）：中文输入改为 9 键五笔（4 位码、3 码补 1、本地即时整句 + 换读）；新增 opencode 模型配置区与 AI 整句选字；Manifest 仅加 INTERNET；版本号 0.2.0/2。
- v0.1.0（2026-12-28）：离线九键拼音整句输入法（首次上线）。
