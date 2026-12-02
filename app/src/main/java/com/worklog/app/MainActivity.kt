package com.worklog.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Notifier.createChannel(this)
        requestNotificationPermission()

        webView = WebView(this)
        setContentView(webView)

        val settings: WebSettings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true      // localStorage 持久化
        settings.allowFileAccess = true
        settings.allowContentAccess = true
        settings.loadWithOverviewMode = true
        settings.useWideViewPort = true
        settings.textZoom = 100
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        }
        webView.webViewClient = WebViewClient()
        webView.webChromeClient = WebChromeClient()
        webView.addJavascriptInterface(WebBridge(this), "NativeBridge")

        webView.loadUrl("file:///android_asset/index.html")

        // App 启动时按当前设置重新排程（防止开机 receiver 没跑成功）
        try { Notifier.rescheduleFromPrefs(this) } catch (_: Exception) {}
        ensureExactAlarmPermission()
    }

    /**
     * Android 12+ 排精确闹钟需要「闹钟和提醒」权限，没有权限时提醒会被系统延迟甚至静默丢掉。
     * 声明 USE_EXACT_ALARM 后一般自动授予，这里只做兜底：缺权限时引导一次（只引导一次）。
     */
    private fun ensureExactAlarmPermission() {
        try {
            if (Notifier.hasExactAlarm(this)) return
            val prefs = getSharedPreferences("worklog_prefs", MODE_PRIVATE)
            if (prefs.getBoolean("asked_exact_alarm", false)) return
            prefs.edit().putBoolean("asked_exact_alarm", true).apply()
            val pkgUri = Uri.parse("package:$packageName")
            try {
                startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkgUri))
            } catch (e: Exception) {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri))
            }
        } catch (_: Exception) {
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(
                    this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2001
                )
            }
        }
    }

    override fun onBackPressed() {
        if (webView.canGoBack()) webView.goBack() else super.onBackPressed()
    }

    /** 把更新事件推回网页（网页侧监听 window.onUpdateEvent） */
    fun emitUpdateEvent(event: JSONObject) {
        runOnUiThread {
            try {
                webView.evaluateJavascript(
                    "window.onUpdateEvent && window.onUpdateEvent($event);", null
                )
            } catch (_: Exception) {
            }
        }
    }

    /** 供网页调用的原生能力 */
    class WebBridge(private val activity: MainActivity) {

        @JavascriptInterface
        fun scheduleReminders(remindersJson: String, monthly: Boolean) {
            try { Notifier.schedule(activity, remindersJson, monthly) } catch (_: Exception) {}
        }

        @JavascriptInterface
        fun showToast(message: String) {
            activity.runOnUiThread {
                Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
            }
        }

        /** 导出 XLSX：rowsJson 为行数组，导出后弹出系统分享 */
        @JavascriptInterface
        fun exportXlsx(rowsJson: String, fileName: String) {
            try {
                val bytes = XlsxWriter.build(rowsJson)
                activity.runOnUiThread { shareBytes(bytes, fileName, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet") }
            } catch (e: Exception) {
                activity.runOnUiThread { Toast.makeText(activity, "导出失败：${e.message}", Toast.LENGTH_LONG).show() }
            }
        }

        /** 分享任意文本（备份 JSON） */
        @JavascriptInterface
        fun shareText(content: String, fileName: String) {
            try {
                val bytes = content.toByteArray(Charsets.UTF_8)
                activity.runOnUiThread { shareBytes(bytes, fileName, "application/json") }
            } catch (e: Exception) {
                activity.runOnUiThread { Toast.makeText(activity, "导出失败：${e.message}", Toast.LENGTH_LONG).show() }
            }
        }

        /** 当前版本信息（网页初始化时读取） */
        @JavascriptInterface
        fun appVersion(): String = JSONObject()
            .put("versionName", UpdateManager.currentVersionName(activity))
            .put("versionCode", UpdateManager.currentVersionCode(activity))
            .toString()

        /** 检查更新，customUrl 为空则用内置更新源 */
        @JavascriptInterface
        fun checkUpdate(customUrl: String) {
            UpdateManager.checkUpdate(activity, customUrl) { activity.emitUpdateEvent(it) }
        }

        /** 下载已发现的更新包，并拉起系统安装器覆盖安装 */
        @JavascriptInterface
        fun downloadUpdate() {
            UpdateManager.downloadAndInstall(activity) { activity.emitUpdateEvent(it) }
        }

        /** 解析 base64 数据并分享（网页生成的通用文件） */
        @JavascriptInterface
        fun shareBase64(base64: String, fileName: String, mime: String) {
            try {
                val bytes = Base64.decode(base64, Base64.DEFAULT)
                activity.runOnUiThread { shareBytes(bytes, fileName, mime) }
            } catch (e: Exception) {
                activity.runOnUiThread { Toast.makeText(activity, "导出失败：${e.message}", Toast.LENGTH_LONG).show() }
            }
        }

        private fun shareBytes(bytes: ByteArray, fileName: String, mime: String) {
            try {
                val dir = File(activity.cacheDir, "shared")
                if (!dir.exists()) dir.mkdirs()
                val file = File(dir, fileName)
                file.writeBytes(bytes)
                val uri: Uri = FileProvider.getUriForFile(
                    activity, "${activity.packageName}.fileprovider", file
                )
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = mime
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, fileName)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                activity.startActivity(Intent.createChooser(intent, "保存 / 分享 $fileName"))
            } catch (e: Exception) {
                Toast.makeText(activity, "分享失败：${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }
}
