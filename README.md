# 妍键盘（yan-keyboard）v0.5

Android 离线九键五笔输入法，内置 **Rime（librime 1.19.0 + octagram）+ 白霜词库** 离线整句候选，**「只敲键不选词」**：没有候选栏，每按一个数字键，输入框里正在输入的文字会自动更新为当前最佳的整句读法；不想要当前读法时点右侧 **换读（↻）** 键循环本地候选句。可选配置 **opencode 模型**，停顿约 0.5 秒后由模型按整句语义选字。

## 更新记录：v0.5.0

- **九键界面重绘**：参考微信输入法 4.0.2 九键的实测尺寸与配色（对照 `wetype-analysis/docs/ux-reference.md`「键盘几何」及 `evidence/keyboard-layouts/S1ChineseT9Keyboard.json`，均为项目工作区内的调研，不随本应用分发）。以 1080 × 628 为比例基准：4 行，行高 140／末行 139，行间距 8，标点列跨三行、两侧各宽 181，中间数字键宽 210；底行「符号｜123｜空格｜中/英｜回车」宽度依次是 181／140／350／140／181。圆角 16、底阴影 3，白色字键与浅灰键盘底，深浅色跟随系统。短屏自动限制键盘高度，给输入框留空间。
- 键帽、图形、按压效果均原生自绘，未使用微信输入法的图片、资源或代码。仍然没有候选栏；保留换读、标点、删除、空格和中英／数字／符号层，不改解码策略。
- **内置教程**：首页「入门教程」有两个独立入口。「五笔教程」包含 86 版 25 键字根速查、拆字与识别码；「9 键五笔教程」包含字母映射、连打整句、手误容错及离线和 AI 隐私说明。不必启用键盘即可阅读；两页均打包在 APK 中，无脚本和网络请求。

## 更新记录：v0.4.0

- 修复 Rime 有候选时跳过 Java 解码的问题。正常输入、换读、删键都合并 Rime 前五与 Java 五笔候选；去重后严格码在前，单处手误候选另列，不占严格候选的名额。
- 启用个人记忆时，已确认的词句可在严格通道内提权；无记忆命中时保留 Rime 原顺序。输入框先显示本地首选，换读循环合并结果。
- Jev 仍在停顿后异步重排，单个选择题同时提供严格码（`C`）和手误纠错（`E`）候选，不再只选其中一路；OpenAI 兼容引擎继续按逐块严格字码验证回复。

## 功能（v0.3 引入，v0.4 保留）

- **Rime 本地词库（arm64-v8a，离线整句）**：
  - 用 GitHub Actions + Android NDK 编译 librime 1.19.0（commit `49c36d6d…`）+ octagram（commit `57d18b9f…`）为 `libyanrime.so`，JNI 只暴露打开会话、4 位数字块整句候选、关闭三个接口。
  - 用同一版本 librime 在 Linux 上预编译「白霜/雾凇来源词表」的 `yan_t9` schema（6,763 字 + 约 59.9 万词，`max_sentences: 5`，不捆绑语法模型），把 `build/yan_t9.{prism,table,reverse}.bin` 等约 21 MiB 资产打进 APK；首次启动后台解包到应用私有目录。
  - 4 位完整数字块送入 Rime，取前 5 个整句候选：与 Java 五笔合并后，**离线自动显示首选**，共用候选池供 **Jev 选句** 和 **换读** 使用；不足 4 位的 pending 尾数字照常接在候选后面。
  - 任意一步失败（非 arm64 设备、`libyanrime.so` 加载失败、资产缺失、会话打不开或无候选）静默回退到原有纯 Java 五笔引擎。
  - 许可：librime / octagram 为 BSD-3-Clause；白霜、雾凇词表数据为 **GPL-3.0**，来源与许可见 `app/src/main/assets/rime/NOTICE.txt` 和下方「许可」；未捆绑八股文/万象语法模型。
- **Jev 1.16 SystemOne 引擎（默认 AI 引擎）**：
  - 设置页「AI 引擎」可选 **Jev 1.16（默认）** 或 **OpenAI 兼容（DeepSeek）**，可分别保存模型名；旧版保存过的 opencode API Key 继续沿用。
  - Jev 走 `POST https://opencode.ai/inference/go/systemone/v1/systemone`，请求头 `User-Agent: pi/0.9.7`、`Authorization: Bearer <key>`、`Content-Type: application/json`；请求体 `{model: "jev-1.16", state, questions: {best: {type: "choice", instructions, criteria: {"C1": 候选句, ...}}}}`，取 `answers.best.choice`。
  - 只把本地完整整句候选编号交给模型选择，模型不能编造候选以外的句子；候选按严格通道、纠错通道依次列出；选中后保留尚未被解码的尾数字。
  - 测试连接按钮：Jev 发 1 条固定选择请求，OpenAI 兼容发「只回复OK」，显示延迟与成功/失败，不发送输入框内容。
- **前文上下文（默认关闭）**：
  - 每次开始新一轮输入时，通过 `InputConnection.getTextBeforeCursor` 取光标前最多 120 字符；仅保留汉字与标点/空格参考，URL、邮箱、字母数字串替换为 `◆`（NFKC 归一化，非匿名保证）。
  - 仅当设置页勾选「允许随 AI 请求发送前文」且 AI 已配置时随请求发送；关闭则完全不读取前文。
- **九键手误纠正（本地候选 + 换读）**：
  - 单处手误模型：相邻键替换（九宫格横竖相邻，含 1 键未映射字母）、漏按一位（3 位补成 4 位）、同键重复（5 位去相邻重复）。
  - 严格候选通道始终在前，纠错候选单独追加、不挤掉严格结果；正常输入也可纠正完整码块的一处邻键误按；跨块重分段（漏按或同键重复）只在「换读」或删键时扩展。
- **本地个人记忆（默认关闭）**：
  - 仅学习用妍键盘确认上屏（2–12 个汉字）的词句及 2–6 字片段，保存在本机私有 SharedPreferences；不读取历史聊天或剪贴板。
  - 命中记忆的词句/后缀片段在本地 beam 排序中加权（最长后缀计一次，上限 14），帮助常用人名、项目名和口癖排在前面。
  - 设置页可开关、可一键「清除个人记忆」；密码框、邮箱/网址输入框及声明禁止个性化的输入框不学习、不启用记忆。
- **更稳的输入状态**：失去光标选区、切换输入框、收起键盘时结束组合并取消在途 AI 请求，避免迟到的模型回复覆盖新光标位置；上屏时 `commitText` 失败不会误记个人记忆。
- **单测覆盖**：本地 word/片段记忆、手误模型、严格/纠错双通道、Jev 请求/解析、前文脱敏、OpenAI 兼容请求与回复校验。

## 功能（v0.2 保留）

- **九键五笔 86（1–9，2=ABC … 9=WXYZ）**：
  - 编码：每字统一 **4 位数字码**。取该字 Wubi 86 最长非 `z` 全码，字母按 9 键映射为数字（`2=abc 3=def 4=ghi 5=jkl 6=mno 7=pqrs 8=tuv 9=wxyz`）；3 位全码末尾补数字 `1`（数字 `1` 键标「补位」）。
  - 例：你（wqiy）→ 9749；好（vbg）→ 8241；中（khk）→ 5451；今天天气怎么样 → `9962 4341 4341 7621 8436 8281 7834`。
  - 输入缓冲按 4 位一组解析：不足 4 位的尾块为 pending，输入框里显示已输入数字；每凑满 4 位立即查本地词库（按字频排序，保留 top 20 候选）。
- **本地即时整句**：本地按单字频做小 beam 搜索（最多 12 字/48 位数字）生成 top 20 整句候选，输入框内用 `setComposingText` 实时显示本地 top1；不卡 UI。
- **换读（↻）**：点一下循环本地候选句；若当前显示的是模型结果，第一次点换读会丢弃模型读法并切到下一个本地候选。
- **模型整句选字（opencode，可选）**：
  - 每次 buffer 变化后 debounce 500 ms（后台线程，取消旧请求），把当前完整块的键码与候选发给模型；失败、超时或回复无效时静默回落本地结果，不崩溃、不卡键盘。
  - OpenAI 兼容端点：`POST https://opencode.ai/inference/go/openai/v1/chat/completions`，`model` 默认 `deepseek-v4.1-flash`，`max_tokens: 3000`，`temperature: 0`，`reasoning_effort` 可选 `low`（默认）/ `none`；请求头带 `User-Agent: pi/1.10.0`、`x-opencode-client: pi`、`x-opencode-session: <随机 UUID>`。只接受回复里的汉字，且每字必须属于对应块的候选集合，否则回落本地。
  - 模型配置卡片包含 API Key（密码输入，可勾选显示）、AI 引擎、模型、推理强度（仅 OpenAI 兼容）、启用 AI、允许前文、保存、测试连接、状态行。
- **键盘布局**：中文层 4 行 9 键：数字 1 标「补位/1」，2–9 带 ABC…WXYZ；左侧 ，。？ 标点列，右侧 ⌫、换读、回车；底行符号 / 123 / 空格 / 中英 / 回车。英文 QWERTY、数字层、符号层保留。
- **删键 / 空格 / 回车**：⌫ 有 buffer 时删一位并立即重算，长按清空；空格上屏当前读法（空 buffer 连按两次空格输入「。」）；回车有 buffer 时先上屏再执行发送/搜索/换行等 action。
- 深浅色跟随系统；圆角键帽、功能键灰底、按下高亮、按键触感；五笔词库打包在 APK 内，离线可用。

## 启用步骤

1. 安装 `yan-keyboard-v0.5.apk`（需要允许「安装未知来源应用」；debug 签名，个人自用）。
2. 打开「妍键盘」App，点「① 启用妍键盘」，在系统设置里打开「妍键盘」开关。
3. 回到 App 点「② 选择输入法」，选择「妍键盘」（或在任意输入框弹出键盘后用系统键盘切换按钮切换）。
4. 可选：在「模型配置（opencode）」填入自己的 opencode API Key；选择 AI 引擎（默认 Jev 1.16）点「保存设置」，可点「测试连接」确认。不填 Key 或关闭 AI 时纯本地五笔可用。
5. 可选：按需勾选「允许随 AI 请求发送前文」和「启用个人记忆」（两者默认关闭）。
6. 在 App 内「试一试」输入框试用，或到任意 App 输入框使用。首页的两份教程随时可查看，不依赖这些启用步骤。

## 隐私

- Manifest **只申请 `android.permission.INTERNET`**，仅用于连接 opencode 模型接口；没有存储、通讯录、剪贴板等权限。
- 五笔词库打包在 APK assets 内，本地解码；**未配置 API Key 或关闭 AI（或关闭 AI 前文功能）时不会因为模型/前文而联网**。
- API Key 只保存在本机 App 私有 SharedPreferences，不写入日志、不硬编码、不上传到 opencode 以外的地方；`android:allowBackup="false"`，不参与系统备份。
- 开启 AI 时，把当前输入的键码与候选发给 `https://opencode.ai/inference/go/`（Jev 接收整句候选，OpenAI 兼容端点接收逐块候选）。
- 只有勾选「允许随 AI 请求发送前文」才会读取光标前最多 120 字符，且先对 URL、邮箱、字母数字串脱敏（替换为 `◆`，保留汉字与标点）；该脱敏不是匿名保证，不发送前文时完全不读取。
- 个人记忆默认关闭。开启后，上屏内容（2–12 个汉字）、片段及次数在本机保存和加权；Jev 可看到经本地加权后进入候选池的句子，不会单独收到记忆表或次数。设置页可清除记忆；密码、邮箱、网址输入框和禁止个性化的输入框不学习、不发送前文。
- 无广告、无统计、无第三方 SDK。

## 限制与已知问题

- Debug 签名（个人自用）；正式分发需自行配置签名。
- 离线词库覆盖 GB2312 常用 6763 汉字（含测试常用字），每字 4 位码，频率用 jieba 单字频（缺失为 0）。字母→数字折叠后同码字较多，本地按单字频选 top1，不整句理解；非常用字靠换读或 AI 模型。
- Java 回退引擎未内置多字词/语言模型（离线长句为逐字 beam 组合）；Rime 路线内置词级候选但未配语法模型；本地个人记忆只对已有候选路径加权，不会自动补出词库外汉字；手误纠正只处理单处相邻键替换/漏按/重复，不含连续两错、邻键额外多按等；纠错候选排在所有严格候选之后。
- AI 整句需要用户自己填 opencode API Key，会产生少量额度/费用；Jev 一次约 0.6 秒，OpenAI 兼容略有延迟（实测本机 1–4 秒），期间显示本地 top1；不流式；前文只取开始输入时的光标前文本（每轮至多 120 字符），不读取聊天历史。
- 仅内置中文五笔九键 + 英文 QWERTY + 数字/符号；不含手写、语音、表情、剪贴板面板。
- 输入法子类型仅 `zh_CN` 五笔九键。
- Rime 原生库仅打包 `arm64-v8a`（其余 ABI 自动回退 Java 引擎）；Rime top5 的离线准确率来自同版本 Linux 基准（45 句 top1 41/45、top5 45/45），未在真机做冷启动/峰值内存/耗电实测；首次启动需后台解包约 21 MiB 资产。

## 构建（GitHub Actions）

推送到 `main` 或手动触发 `.github/workflows/android.yml`，包含 3 个 job：

1. `rime-native`（ubuntu-latest）：clone 固定版本 librime 1.19.0 + submodules + octagram，下载 Boost 1.83 头文件，用 NDK 编译 `arm64-v8a` 的 `libyanrime.so`。
2. `rime-data`（ubuntu-22.04）：编译同版本 Linux librime，下载并校验白霜来源四个词表，生成 `yan_t9` schema 并部署编译成 prebuilt 数据；冒烟测试不 deploy 直接加载。
3. `build`（ubuntu-latest）：下载上述两个 artifact 注入 `app/src/main/assets/rime/` 与 `app/src/main/jniLibs/arm64-v8a/`，再跑 `gradle testDebugUnitTest assembleDebug --no-daemon --stacktrace`。

- JDK 17（temurin）+ Gradle 8.9 + AGP 8.7.3，`compileSdk 35`，`minSdk 26`，`targetSdk 35`，`versionName 0.5.0` / `versionCode 5`。
- 产物：`yan-keyboard-v0.5.apk`（约 15 MB），作为 artifact `yan-keyboard-apk-v0.5` 上传。
- 仓库不提交 21 MiB 词表二进制与 `.so`；本地直接 `gradle assembleDebug` 得到的是不含 Rime 的纯 Java 回退版，可正常使用但与 CI 产物不同。

本地构建（需 Android SDK 35 + JDK 17）：

```bash
gradle testDebugUnitTest assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

纯 Java 单测可在无 Android SDK 环境用 javac+JUnit 跑核心类（CandidatePool/Json/ModelPrompt/EditorContext/JevPrompt/PersonalMemory/SlipModel/WubiEngine/ModelClient）。

重新生成五笔词库（需要 `/tmp/wubi86.yaml` 或脚本自动下载，jieba 可选）：

```bash
python3 tools/build_wubi_lexicon.py \
  --wubi /tmp/wubi86.yaml \
  --out app/src/main/assets/wubi_lexicon.tsv
```

## 许可（Rime 阶段 B）

- **librime 1.19.0**：BSD-3-Clause。
- **librime-octagram**（commit `57d18b9f58e5284bd891d559f6bdd16cf60341e9`）：BSD-3-Clause。
- **白霜（rime-frost）/ 雾凇（rime-ice）**：**GPL-3.0**；本 APK 内置由 `rime-wubi-sentence` 固定 commit `584a9d9a…` 的 `8105 / 41448 / base / ext` 四个词表转写、合并并编译出的 9 键五笔词表数据（`app/src/main/assets/rime/build/` 或 CI 注入）。数据分发遵循 GPL-3.0，保留来源与同样许可；构建脚本在 `tools/rime/`，可据此重建。
- **rime-wubi**（五笔字码来源之一）：LGPL-3.0。
- 词表并非由妍键盘原创：`rime-wubi-sentence` 顶层 MIT 不代表其归并的数据也是纯 MIT；上游词表头列明白霜/雾凇/八股文/腾讯等来源，按 GPL-3.0 义务分发。
- 完整说明见 `app/src/main/assets/rime/NOTICE.txt`；GPL-3.0 文本：<https://www.gnu.org/licenses/gpl-3.0.txt>。
- 未捆绑八股文语法模型（LGPL-3.0）或万象 LTS 模型（CC BY 4.0，约 366 MiB）。

## 目录

```
app/src/main/java/com/yan/keyboard/
  KeyboardView.java        自绘键盘（中文五笔九键/英文 QWERTY/数字/符号，深浅色）
  KeyboardGeometry.java    九键参考几何与短屏高度约束
  TutorialActivity.java    离线教程阅读页（固定资产路径，无网络/JS）
  YanImeService.java       InputMethodService：buffer、本地五笔整句、换读、手误候选、AI 防抖请求、前文、个人记忆、上屏
  CandidatePool.java       Rime / Java 严格池与纠错池合并、去重及记忆加权
  WubiEngine.java          五笔 4 位码索引 + 每块候选 + beam 本地整句 + 严格/纠错通道
  SlipModel.java           九键单处手误反推（邻键替换/漏按/重复）
  RimeEngine.java          Rime JNI 封装 + 资产解包（不可用/失败回退 Java）
  PersonalMemory.java      本地个人记忆内容（学习片段、加权、JSON 编解码）
  PersonalMemoryStore.java 个人记忆 SharedPreferences 存储
  EditorContext.java       前文读取后的脱敏与 prompt 片段
  EditorPrivacy.java       密码/邮箱/网址等输入框的隐私门控
  JevPrompt.java           Jev 1.16 SystemOne choice 请求构造与解析
  ModelPrompt.java         opencode 提示词构造 / 回复汉字提取与校验
  ModelClient.java         opencode Jev + OpenAI 兼容 HTTP 客户端（Key 由调用方传入）
  Json.java                无依赖 JSON 读写工具
  ModelSettings.java       本机模型设置（SharedPreferences）
app/src/main/assets/tutorial/  五笔 86 版、九键五笔两份内置 HTML
app/src/main/jni/          libyanrime.so 的 CMake + JNI 薄封装 + Find 模块
tools/rime/                固定来源词表下载、yan_t9 schema 生成、rime_tool（deploy/query）
```
