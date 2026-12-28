package com.neo.allinonegames

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.updatePadding
import androidx.webkit.WebViewAssetLoader
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
    private lateinit var webView: WebView
    private val updateExecutor = Executors.newSingleThreadExecutor()
    private var pendingApkFile: File? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        super.onCreate(savedInstanceState)

        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#070d1a"))
        }

        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        webView = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#070d1a"))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            addJavascriptInterface(AndroidUpdaterBridge(), "AndroidUpdater")

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest
                ): WebResourceResponse? = assetLoader.shouldInterceptRequest(request.url)

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    Log.e(
                        "BoardGames101",
                        "WebView error ${error?.errorCode}: ${error?.description} (${request?.url})"
                    )
                }
            }
        }

        root.addView(
            webView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(root)

        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.statusBars() or
                    WindowInsetsCompat.Type.navigationBars() or
                    WindowInsetsCompat.Type.displayCutout()
            )
            v.updatePadding(
                left = bars.left,
                top = bars.top,
                right = bars.right,
                bottom = bars.bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(root)

        webView.loadUrl("https://appassets.androidplatform.net/assets/www/index.html")
    }

    private fun emitUpdateEvent(payload: JSONObject) {
        val encoded = JSONObject.quote(payload.toString())
        runOnUiThread {
            if (this::webView.isInitialized) {
                webView.evaluateJavascript("window.__onApkUpdateEvent && window.__onApkUpdateEvent($encoded);", null)
            }
        }
    }

    private fun installApk(apkFile: File) {
        if (!apkFile.exists() || apkFile.length() == 0L) {
            emitUpdateEvent(JSONObject().put("state", "error").put("message", "Downloaded APK is missing or empty."))
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            pendingApkFile = apkFile
            emitUpdateEvent(
                JSONObject()
                    .put("state", "permission")
                    .put("message", "Allow 'Install unknown apps' for ALL IN ONE GAMES, then tap Install again.")
            )
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
            return
        }

        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(intent)
        emitUpdateEvent(JSONObject().put("state", "installing").put("message", "Launching installer..."))
    }

    override fun onResume() {
        super.onResume()
        val file = pendingApkFile
        if (file != null && (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || packageManager.canRequestPackageInstalls())) {
            pendingApkFile = null
            installApk(file)
        }
    }

    override fun onDestroy() {
        updateExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun httpGetJson(urlStr: String): Pair<Int, String> {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 20_000
                useCaches = false
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "ALL-IN-ONE-GAMES-Updater")
                connect()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            code to body
        } finally {
            conn?.disconnect()
        }
    }

    inner class AndroidUpdaterBridge {
        @JavascriptInterface
        fun getInstalledVersionInfo(): String {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(packageName, 0)
            }
            val versionName = info.versionName ?: ""
            val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
            return JSONObject()
                .put("versionName", versionName)
                .put("versionCode", versionCode)
                .toString()
        }

        @JavascriptInterface
        fun checkForLatestRelease(requestId: String) {
            updateExecutor.execute {
                try {
                    val baseApi = "https://api.github.com/repos/4WS0M3C0D3R/ALL_IN_ONE_GAMES/releases"
                    val bust = System.currentTimeMillis()
                    var (code, body) = httpGetJson("$baseApi/latest?t=$bust")

                    val releaseObj = when (code) {
                        in 200..299 -> JSONObject(body)
                        404 -> {
                            val (listCode, listBody) = httpGetJson("$baseApi?per_page=10&t=$bust")
                            if (listCode !in 200..299) throw IllegalStateException("HTTP $listCode")
                            val arr = JSONArray(listBody)
                            var found: JSONObject? = null
                            for (i in 0 until arr.length()) {
                                val item = arr.optJSONObject(i) ?: continue
                                if (!item.optBoolean("draft", false) && !item.optBoolean("prerelease", false)) {
                                    found = item
                                    break
                                }
                            }
                            found ?: throw IllegalStateException("No published release found")
                        }
                        403 -> throw IllegalStateException("GitHub API rate limit reached")
                        else -> throw IllegalStateException("HTTP $code")
                    }

                    val assets = releaseObj.optJSONArray("assets") ?: JSONArray()
                    var apkUrl = ""
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val name = asset.optString("name", "")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkUrl = asset.optString("browser_download_url", "")
                            break
                        }
                    }

                    emitUpdateEvent(
                        JSONObject()
                            .put("state", "release_checked")
                            .put("requestId", requestId)
                            .put("ok", true)
                            .put("tagName", releaseObj.optString("tag_name", ""))
                            .put("htmlUrl", releaseObj.optString("html_url", ""))
                            .put("apkUrl", apkUrl)
                    )
                } catch (e: Exception) {
                    Log.e("BoardGames101", "Release check failed", e)
                    emitUpdateEvent(
                        JSONObject()
                            .put("state", "release_checked")
                            .put("requestId", requestId)
                            .put("ok", false)
                            .put("message", e.message ?: "Network error")
                    )
                }
            }
        }

        @JavascriptInterface
        fun downloadAndInstall(url: String, tagName: String) {
            updateExecutor.execute {
                val updatesDir = File(cacheDir, "updates").apply { mkdirs() }
                val safeTag = tagName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val outFile = File(updatesDir, "ALL_IN_ONE_GAMES_${safeTag.ifBlank { "update" }}.apk")

                var conn: HttpURLConnection? = null
                try {
                    emitUpdateEvent(JSONObject().put("state", "downloading").put("percent", 0).put("speedBps", 0))
                    conn = (URL(url).openConnection() as HttpURLConnection).apply {
                        instanceFollowRedirects = true
                        connectTimeout = 15_000
                        readTimeout = 30_000
                        setRequestProperty("User-Agent", "ALL-IN-ONE-GAMES-Updater")
                        connect()
                    }
                    if (conn.responseCode !in 200..299) {
                        throw IllegalStateException("HTTP ${conn.responseCode}")
                    }

                    val totalBytes = conn.contentLengthLong
                    val buffer = ByteArray(64 * 1024)
                    var downloaded = 0L
                    var lastReportTime = System.nanoTime()
                    var lastReportBytes = 0L
                    val startTime = lastReportTime

                    conn.inputStream.use { input ->
                        FileOutputStream(outFile).use { output ->
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloaded += read

                                val now = System.nanoTime()
                                val elapsedSec = (now - lastReportTime) / 1_000_000_000.0
                                if (elapsedSec >= 0.25) {
                                    val deltaBytes = downloaded - lastReportBytes
                                    val speedBps = (deltaBytes / elapsedSec).toLong()
                                    val pct = if (totalBytes > 0L) ((downloaded * 100.0) / totalBytes).toInt().coerceIn(0, 100) else -1
                                    emitUpdateEvent(
                                        JSONObject()
                                            .put("state", "downloading")
                                            .put("percent", pct)
                                            .put("downloaded", downloaded)
                                            .put("total", totalBytes)
                                            .put("speedBps", speedBps)
                                    )
                                    lastReportTime = now
                                    lastReportBytes = downloaded
                                }
                            }
                            output.flush()
                        }
                    }

                    val totalElapsed = ((System.nanoTime() - startTime) / 1_000_000_000.0).coerceAtLeast(0.05)
                    val avgSpeed = (downloaded / totalElapsed).toLong()
                    emitUpdateEvent(
                        JSONObject()
                            .put("state", "downloaded")
                            .put("percent", 100)
                            .put("downloaded", downloaded)
                            .put("total", if (totalBytes > 0L) totalBytes else downloaded)
                            .put("speedBps", avgSpeed)
                    )
                    installApk(outFile)
                } catch (e: Exception) {
                    Log.e("BoardGames101", "APK download failed", e)
                    outFile.delete()
                    emitUpdateEvent(
                        JSONObject()
                            .put("state", "error")
                            .put("message", e.message ?: "Download failed")
                    )
                } finally {
                    conn?.disconnect()
                }
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (this::webView.isInitialized && webView.canGoBack()) {
            webView.goBack()
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }
}