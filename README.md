# 外出记录 · Android 版

每天定时提醒填写上午/下午去向，月初一键导出与原表格完全同格式的 XLSX。

## 技术方案

- **原生 Kotlin 壳**（WebView 容器 + 通知 + 文件分享）+ **内嵌离线网页应用**
- 网页文件打包在 APK 内部，**不联网、不依赖服务器**
- 数据全部存在手机本地（localStorage），不上传
- 通知用系统 `AlarmManager`，导出用 `FileProvider` 系统分享

## 功能（与 iOS 版一致）

- 上午/下午分开填写：公司 / 外出客户 + 销售 + 售前售后
- 可选添加晚上记录（加班单独拆一行，与不同客户同样处理）
- 销售名单可增删改，客户名自动记忆
- 首页默认显示当天日期
- 日多条定时提醒（预置 12:00、18:00，可自加），每月 1 号导出提醒
- 提醒使用**系统精确闹钟**（`setAlarmClock`，状态栏有闹钟图标，触发后自动排下一次）
  - 已在 manifest 声明 `USE_EXACT_ALARM`(13+) / `SCHEDULE_EXACT_ALARM`(12)，缺权限时自动降级为
    `setExactAndAllowWhileIdle` → `set`，不会因权限问题崩溃或静默丢提醒
  - 注意：Android 没有公开 API 能把提醒写进系统「时钟」App 的闹钟列表；`setAlarmClock`
    是能做到的最接近的效果（系统按闹钟对待、免 Doze 延迟、状态栏图标）
- 月历页：显示周几、周末标黄、统计卡（外出次数 / 在公司天数）
- **应用内自更新**：设置页「检查更新」→ 下载 → 拉起系统安装器覆盖安装，数据不丢
- 数据备份导出 / 清空
- 一键导出 XLSX（完全对齐原表）：
  - 无表头，A 列日期序列号（Excel 格式 yyyy/m/d）
  - B 列内容 / C 列销售 / D 列售前售后
  - 不在公司的记录**红字**；周末行 B 列**黄底**、无外出时留空
  - 全天在公司 → 只一条「公司」；半天公司半天外出 → 一行
  - 上午下午不同客户 → 两行并合并日期；晚上加班追加行

## 应用内自更新（侧载 APK 专用）

设置页底部有「版本更新」卡片：`检查更新` → 显示新版本与大小 → `立即更新` →
下载 → 拉起系统安装器 → 点「安装」覆盖，**本地记录与提醒设置全部保留**。

原理与必要条件：

- 版本号统一由根目录 **`version.properties`** 控制（构造函数里读入 `versionCode`/`versionName`）。
- App 拉取 `version.json` 比对 `versionCode`，大于当前才提示更新。
- **覆盖安装保留数据的前提**：包名一致 + **签名证书一致** + `versionCode` 递增。
  三项任一不满足，系统会拒绝覆盖（签名不同只能卸载重装，数据会丢）。
- 需要 `INTERNET` + `REQUEST_INSTALL_PACKAGES` 权限，首次会跳到「安装未知应用」授权页，
  授权后返回再点一次「立即更新」即可（已下载的包不会重复下载）。
- 安装前 App 会校验下载包的包名、版本号、签名，与当前安装不一致则直接报错，不会拉起安装器。

### 发布新版本

1. 改代码，push 到 `main`。
2. CI 自动编译签名，成功后自动：
   - 把签名包放到 `updates/worklog-<versionCode>.apk`（只保留最新一版）
   - 生成 `version.json`（含 `versionCode` / `size` / `sha256` / 多个下载镜像）
   - 提交时带 `[skip ci]`，并自动把 `version.properties` 递增（如 1.1 → 1.2）
   - 调 jsDelivr purge，让版本信息立刻刷新
3. 手机上打开 App → 设置 → 检查更新 → 立即更新。

`version.json` 的读取顺序（国内优先）：`cdn.jsdelivr.net` → `fastly.jsdelivr.net` →
`raw.githubusercontent.com`。若三者都不通，可在「更新源」输入框填自定义的 `version.json` 地址
（例如放到自己服务器上），App 会只用这个地址。

> 说明：仓库内 `updates/` 会随每次发布新增一个约 2.6 MB 的 APK（旧版自动删除），
> git 历史会慢慢变大，属于正常现象。

## 出 APK（GitHub Actions，已跑通）

仓库 `zhouyiming0713/worklog-android` 的 `main` 分支配了
`.github/workflows/build-apk.yml`，**每次 push 自动编译 + 云端签名**。

1. push 代码到 `main`。
2. 打开仓库 **Actions** 页，等 `Build Android APK` 变绿。
3. 在该次 run 的 **Artifacts** 下载 `app-release-signed`
   （内含 `app-release-signed.apk` 和 `worklog.jks`）。
4. 把 APK 传到安卓手机安装（需允许「安装未知来源应用」）。

依赖源用**官方** `google()` / `mavenCentral()`，Gradle 分发用
`services.gradle.org`——GitHub 海外 runner 直连最快。
（曾为极狐国内机器加过阿里云镜像，但海外访问会 502，已改回。）

> ⚠️ **签名密钥已固化**（`.github/worklog.jks.b64`，base64 文本）
> keystore 别名 `worklog`，storepass/keypass 均为 `123456`。
> workflow 每次解码**同一个 keystore** 签名，因此后续版本可直接覆盖安装。
> 请另行备份 `WorkLog-签名密钥.jks`。换签名会导致无法覆盖升级，只能卸载重装。
> 注：仓库为 public，该密钥仅用于本自用 App 签名（不上架商店）；如介意可将仓库设为 private。

> 说明：极狐 GitLab 的共享 runner 拉不动 Docker 大镜像（Docker Hub 国内不通），
> 已放弃该路径；Codemagic 也存在登录态卡住的问题，故统一走 GitHub Actions。

## 本地验证

```bash
python tools/check_android.py
```

包含：XML 合法性、Gradle 配置、Manifest、Kotlin 括号配对、资源引用、导出逻辑断言（Node）。

## 目录结构

```
app/src/main/
  assets/          内嵌网页（index.html / app.js 数据逻辑 / ui.js 界面）
  java/com/worklog/app/
    MainActivity.kt     WebView 容器 + JS 桥接（通知/分享/更新）
    UpdateManager.kt    检查更新 + 下载 + 校验 + 拉起系统安装器
    Notifier.kt         通知排程（每日/每月）
    AlarmReceiver.kt    通知触发
    BootReceiver.kt     开机恢复排程
    XlsxWriter.kt       纯 Kotlin 生成 OOXML xlsx
  res/               图标 / 主题 / FileProvider 路径
```
