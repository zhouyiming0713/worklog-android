package com.worklog.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * 应用内自更新（侧载 APK 专用）
 *
 * 流程：拉 version.json -> 比 versionCode -> 下载 APK -> 校验包名/版本/签名 -> 拉起系统安装器覆盖安装。
 * 覆盖安装要求：包名一致 + 签名证书一致 + versionCode 更大，满足这三条系统会保留全部应用数据。
 */
object UpdateManager {

    private const val TIMEOUT_MS = 15000
    private const val MIN_APK_BYTES = 100_000L

    /** version.json 的候选地址，按顺序尝试（国内优先 jsDelivr） */
    private val MANIFEST_URLS = listOf(
        "https://cdn.jsdelivr.net/gh/zhouyiming0713/worklog-android@main/version.json",
        "https://fastly.jsdelivr.net/gh/zhouyiming0713/worklog-android@main/version.json",
        "https://raw.githubusercontent.com/zhouyiming0713/worklog-android/main/version.json"
    )

    @Volatile private var pendingUrls: List<String> = emptyList()
    @Volatile private var pendingName: String = ""

    fun currentVersionCode(ctx: Context): Int = try {
        versionCodeOf(pkgInfoOf(ctx, ctx.packageName))
    } catch (e: Exception) {
        0
    }

    fun currentVersionName(ctx: Context): String = try {
        pkgInfoOf(ctx, ctx.packageName).versionName ?: "1.0"
    } catch (e: Exception) {
        "1.0"
    }

    // ---------------- 检查更新 ----------------

    fun checkUpdate(ctx: Context, customUrl: String, emit: (JSONObject) -> Unit) {
        Thread {
            emit(JSONObject().put("type", "checking"))
            val sources = if (customUrl.isNotBlank()) listOf(customUrl.trim()) else MANIFEST_URLS
            var lastError = "网络连接失败"
            for (src in sources) {
                try {
                    val manifest = JSONObject(httpGet(src))
                    val remoteCode = manifest.optInt("versionCode", 0)
                    val remoteName = manifest.optString("versionName", "")
                    if (remoteCode <= 0) {
                        lastError = "版本信息格式不对"
                        continue
                    }
                    if (remoteCode <= currentVersionCode(ctx)) {
                        emit(
                            JSONObject()
                                .put("type", "latest")
                                .put("versionName", currentVersionName(ctx))
                                .put("versionCode", currentVersionCode(ctx))
                        )
                        return@Thread
                    }
                    pendingUrls = apkUrlsOf(manifest)
                    pendingName = remoteName
                    if (pendingUrls.isEmpty()) {
                        lastError = "版本信息缺少下载地址"
                        continue
                    }
                    emit(
                        JSONObject()
                            .put("type", "available")
                            .put("versionName", remoteName)
                            .put("versionCode", remoteCode)
                            .put("notes", manifest.optString("notes", ""))
                            .put("size", manifest.optLong("size", 0))
                    )
                    return@Thread
                } catch (e: Exception) {
                    lastError = e.message ?: e.toString()
                }
            }
            emit(JSONObject().put("type", "error").put("message", "检查更新失败：$lastError"))
        }.start()
    }

    private fun apkUrlsOf(manifest: JSONObject): List<String> {
        val list = mutableListOf<String>()
        val arr: JSONArray? = manifest.optJSONArray("apkMirrors")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val u = arr.optString(i, "")
                if (u.isNotBlank()) list.add(u)
            }
        }
        val single = manifest.optString("apkUrl", "")
        if (single.isNotBlank() && !list.contains(single)) list.add(0, single)
        return list
    }

    // ---------------- 下载并安装 ----------------

    fun downloadAndInstall(activity: Activity, emit: (JSONObject) -> Unit) {
        val urls = pendingUrls
        if (urls.isEmpty()) {
            emit(JSONObject().put("type", "error").put("message", "没有可用的下载地址，请重新检查更新"))
            return
        }
        Thread {
            val dir = File(activity.cacheDir, "update")
            if (!dir.exists()) dir.mkdirs()
            val apk = File(dir, "worklog-$pendingName.apk")

            // 已下载过（例如刚去授权「安装未知应用」返回）就直接装，不重复下载
            if (apk.exists() && apk.length() >= MIN_APK_BYTES) {
                try {
                    verifyPackage(activity, apk)
                    activity.runOnUiThread { launchInstaller(activity, apk, emit) }
                    return@Thread
                } catch (e: Exception) {
                    apk.delete()
                }
            }

            var lastError = "下载失败"
            for (url in urls) {
                try {
                    if (apk.exists()) apk.delete()
                    download(url, apk) { pct ->
                        emit(JSONObject().put("type", "downloading").put("percent", pct))
                    }
                    verifyPackage(activity, apk)
                    activity.runOnUiThread { launchInstaller(activity, apk, emit) }
                    return@Thread
                } catch (e: Exception) {
                    lastError = e.message ?: e.toString()
                }
            }
            emit(JSONObject().put("type", "error").put("message", "下载失败：$lastError"))
        }.start()
    }

    private fun download(url: String, target: File, onProgress: (Int) -> Unit) {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = 60000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "WorkLog-Updater")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            val total = conn.contentLengthLong
            conn.inputStream.use { input ->
                FileOutputStream(target).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var lastPct = -1
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        done += read
                        if (total > 0) {
                            val pct = (done * 100 / total).toInt()
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(pct)
                            }
                        }
                    }
                    out.flush()
                }
            }
            if (target.length() < MIN_APK_BYTES) throw IllegalStateException("下载内容不是有效的安装包")
        } finally {
            conn.disconnect()
        }
    }

    /** 安装前校验：包名、版本号、签名必须与当前应用一致，否则系统也装不上 */
    private fun verifyPackage(ctx: Context, apk: File) {
        val pm = ctx.packageManager
        val archive = archiveInfo(pm, apk.absolutePath)
            ?: throw IllegalStateException("安装包解析失败，可能下载不完整")
        if (archive.packageName != ctx.packageName) {
            throw IllegalStateException("安装包包名不匹配")
        }
        if (versionCodeOf(archive) <= currentVersionCode(ctx)) {
            throw IllegalStateException("安装包版本不高于当前版本")
        }
        val ownSigns = signaturesOf(pm, pkgInfoOf(ctx, ctx.packageName))
        val apkSigns = signaturesOf(pm, archive)
        if (ownSigns.isNotEmpty() && apkSigns.isNotEmpty() && ownSigns.intersect(apkSigns).isEmpty()) {
            throw IllegalStateException("签名与当前安装不一致，无法覆盖安装（需要同一签名密钥）")
        }
    }

    private fun launchInstaller(activity: Activity, apk: File, emit: (JSONObject) -> Unit) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !activity.packageManager.canRequestPackageInstalls()
            ) {
                emit(JSONObject().put("type", "need_permission")
                    .put("message", "请先允许「安装未知应用」，返回后再点一次立即更新"))
                val intent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${activity.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                activity.startActivity(intent)
                return
            }
            val uri: Uri = FileProvider.getUriForFile(
                activity, "${activity.packageName}.fileprovider", apk
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activity.startActivity(intent)
            emit(JSONObject().put("type", "installing"))
        } catch (e: Exception) {
            emit(JSONObject().put("type", "error").put("message", "拉起安装失败：${e.message}"))
        }
    }

    // ---------------- 工具 ----------------

    private fun httpGet(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "WorkLog-Updater")
            setRequestProperty("Cache-Control", "no-cache")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    @Suppress("DEPRECATION")
    private fun pkgInfoOf(ctx: Context, packageName: String): PackageInfo {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        return ctx.packageManager.getPackageInfo(packageName, flags)
    }

    @Suppress("DEPRECATION")
    private fun archiveInfo(pm: PackageManager, path: String): PackageInfo? {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        return pm.getPackageArchiveInfo(path, flags)
    }

    @Suppress("DEPRECATION")
    private fun versionCodeOf(info: PackageInfo?): Int {
        if (info == null) return 0
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode.toInt()
        } else {
            info.versionCode
        }
    }

    @Suppress("DEPRECATION")
    private fun signaturesOf(pm: PackageManager, info: PackageInfo?): Set<String> {
        if (info == null) return emptySet()
        val signs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val si = info.signingInfo
            if (si == null) null
            else if (si.hasMultipleSigners()) si.apkContentsSigners
            else si.signingCertificateHistory
        } else {
            info.signatures
        }
        if (signs == null) return emptySet()
        return signs.mapNotNull { sha256(it.toByteArray()) }.toSet()
    }

    private fun sha256(bytes: ByteArray): String? = try {
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
    } catch (e: Exception) {
        null
    }
}
