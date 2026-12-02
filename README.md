# 外出记录 · Android 版

每天定时提醒填写上午/下午去向，月初一键导出与原表格完全同格式的 XLSX。

## 技术方案

- **原生 Kotlin 壳**（WebView 容器 + 通知 + 文件分享）+ **内嵌离线网页应用**
- 网页文件打包在 APK 内部，**不联网、不依赖服务器**
- 数据全部存在手机本地（localStorage），不上传
- 通知用系统 `AlarmManager`，导出用 `FileProvider` 系统分享

## 功能（与 iOS 版一致）

- 上午/下午分开填写：公司 / 外出客户 + 销售 + 售前售后
- 可选添加晚上记录
- 销售名单可增删改，客户名自动记忆
- 每日多条定时提醒（预置 12:00、18:00，可自加），每月 1 号导出提醒
- 数据备份导出 / 清空
- 一键导出 XLSX：
  - 无表头，A 列日期序列号（Excel 格式 yyyy/m/d）
  - B 列内容 / C 列销售 / D 列售前售后
  - 不在公司的记录**红字**
  - 半天公司半天外出 → 一行；上午下午不同客户 → 两行并合并日期；晚上外出追加行

## 出 APK（Codemagic）

1. 登录 Codemagic → Add application → GitHub → 选 `zhouyiming0713/worklog-android`
2. 配置文件自动识别 `codemagic.yaml`
3. Start new build → 完成后在 Artifacts 下载 `app-release.apk`
4. 传到安卓手机安装（需允许"安装未知来源应用"）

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
    MainActivity.kt     WebView 容器 + JS 桥接（通知/分享）
    Notifier.kt         通知排程（每日/每月）
    AlarmReceiver.kt    通知触发
    BootReceiver.kt     开机恢复排程
    XlsxWriter.kt       纯 Kotlin 生成 OOXML xlsx
  res/               图标 / 主题 / FileProvider 路径
```
