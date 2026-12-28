package com.neo.allinonegames

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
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
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnAttach
import androidx.core.view.updatePadding
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.WebViewAssetLoader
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

        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        webView = WebView(this).apply {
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

        setContentView(webView)

        webView.doOnAttach { view ->
            ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
                val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
                v.updatePadding(
                    left = maxOf(systemBars.left, cutout.left),
                    top = maxOf(systemBars.top, cutout.top),
                    right = maxOf(systemBars.right, cutout.right),
                    bottom = maxOf(systemBars.bottom, cutout.bottom)
                )
                val topPx = maxOf(systemBars.top, cutout.top)
                val density = resources.displayMetrics.density
                val topDp = topPx / density
                webView.evaluateJavascript(
                    "document.documentElement.style.setProperty('--android-top-inset', '${topDp}px');",
                    null
                )
                insets
            }
            ViewCompat.requestApplyInsets(view)
        }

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

    inner class AndroidUpdaterBridge {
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