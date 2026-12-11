package com.asb.studytracker

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.PendingIntent
import android.app.admin.DevicePolicyManager
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.provider.Settings
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewClientCompat
import org.json.JSONObject
import org.json.JSONTokener
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private val syncHandler = Handler(Looper.getMainLooper())
    private var permissionDialogShowing = false
    private var promptedOnceThisSession = false

    private val trackedPackages = mapOf(
        "com.google.android.youtube" to "YouTube",
        "com.instagram.android" to "Instagram",
        "com.facebook.katana" to "Facebook",
        "com.zhiliaoapp.musically" to "TikTok",
        "com.twitter.android" to "X (Twitter)",
        "com.reddit.frontpage" to "Reddit",
        "com.whatsapp" to "WhatsApp",
        "org.telegram.messenger" to "Telegram"
    )

    private val defaultStudyApps = listOf(
        "Learning Capsule",
        "Reasoning by Puneet Sir",
        "SmartKeeda",
        "English Class"
    )

    private val syncRunnable = object : Runnable {
        override fun run() {
            syncMobileUsageToWebApp()
            syncShortsCountToWebApp()
            pullRulesFromWebApp()
            syncHandler.postDelayed(this, 5_000L)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        webView = WebView(this)
        setContentView(webView)

        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.allowFileAccess = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.userAgentString = settings.userAgentString.replace("; wv", "")

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        webView.webViewClient = object : WebViewClientCompat() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): WebResourceResponse? {
                return assetLoader.shouldInterceptRequest(request.url)
            }
        }
        webView.webChromeClient = WebChromeClient()
        webView.addJavascriptInterface(AndroidNativeBridge(this), "ASBAndroidNative")

        webView.loadUrl("https://appassets.androidplatform.net/assets/www/index.html")
        syncHandler.postDelayed(syncRunnable, 4_000L)
    }

    override fun onDestroy() {
        syncHandler.removeCallbacks(syncRunnable)
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }

    private fun hasUsageAccess(): Boolean {
        val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun hasOverlayPermission(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val expected = "${packageName}/${FocusBlockerService::class.java.name}"
        val enabled = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.contains(expected, ignoreCase = true) ||
            enabled.contains("FocusBlockerService", ignoreCase = true)
    }

    private fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun showMissingPermissionsDialog(forceShow: Boolean = false) {
        if (permissionDialogShowing) return
        if (!forceShow && promptedOnceThisSession) return

        val missing = mutableListOf<Pair<String, () -> Unit>>()
        if (!hasNotificationPermission() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            missing.add("Notifications - Revision Reminders" to {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    1001
                )
            })
        }
        if (!hasUsageAccess()) {
            missing.add("Usage Access - Auto-Sync Study Apps & Social Media" to {
                try {
                    startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                } catch (_: Exception) {}
            })
        }
        if (!hasOverlayPermission()) {
            missing.add("Display Over Other Apps - Transparent Shorts Counter" to {
                try {
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")
                        )
                    )
                } catch (_: Exception) {}
            })
        }
        if (!isAccessibilityServiceEnabled()) {
            missing.add("Accessibility - ASB Focus Mode Guard" to {
                try {
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                } catch (_: Exception) {}
            })
        }

        if (missing.isEmpty()) return
        promptedOnceThisSession = true
        permissionDialogShowing = true

        val bulletList = missing.joinToString("\n") { "• ${it.first}" }
        AlertDialog.Builder(this)
            .setTitle("Enable ASB Focus Permissions")
            .setMessage("To enable the transparent Shorts counter, Shorts-only blocking, and automatic Study App tracking, please enable:\n\n$bulletList")
            .setPositiveButton("Grant Next (${missing.first().first.substringBefore(" -")})") { dialog, _ ->
                permissionDialogShowing = false
                dialog.dismiss()
                missing.first().second.invoke()
            }
            .setNegativeButton("Later") { dialog, _ ->
                permissionDialogShowing = false
                dialog.dismiss()
            }
            .setOnDismissListener { permissionDialogShowing = false }
            .show()
    }

    private fun getConfiguredStudyApps(): List<String> {
        val prefs = getSharedPreferences("asb_focus_prefs", Context.MODE_PRIVATE)
        val raw = prefs.getString("latest_rules_json", null) ?: return defaultStudyApps
        return try {
            val parsed = JSONTokener(raw).nextValue()
            val obj = when (parsed) {
                is JSONObject -> parsed
                is String -> JSONObject(parsed)
                else -> null
            }
            val arr = obj?.optJSONArray("studyApps") ?: return defaultStudyApps
            val list = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val s = arr.optString(i).trim()
                if (s.isNotEmpty()) list.add(s)
            }
            if (list.isEmpty()) defaultStudyApps else list
        } catch (_: Exception) {
            defaultStudyApps
        }
    }

    private fun resolveAppLabel(pkg: String): String {
        return try {
            val ai = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(ai).toString()
        } catch (_: Exception) {
            pkg
        }
    }

    private fun matchStudyApp(pkg: String, label: String, studyApps: List<String>): String? {
        val pkgLow = pkg.lowercase(Locale.US)
        val labelLow = label.lowercase(Locale.US)
        val compactPkg = pkgLow.replace(".", "").replace("_", "")
        val compactLabel = labelLow.replace(" ", "")

        for (target in studyApps) {
            val tLow = target.lowercase(Locale.US).trim()
            if (tLow.isEmpty()) continue
            val tCompact = tLow.replace(" ", "")
            if (labelLow.contains(tLow) || compactLabel.contains(tCompact) || compactPkg.contains(tCompact)) {
                return target
            }
            val tokens = tLow.split(" ").filter { it.length >= 5 }
            if (tokens.isNotEmpty() && tokens.any { labelLow.contains(it) || pkgLow.contains(it) }) {
                return target
            }
        }
        return null
    }

    private fun syncMobileUsageToWebApp() {
        if (!hasUsageAccess()) return
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val stats = usm.queryUsageStats(
            UsageStatsManager.INTERVAL_DAILY,
            cal.timeInMillis,
            System.currentTimeMillis()
        )
        if (stats.isNullOrEmpty()) return

        val studyApps = getConfiguredStudyApps()
        val socialTotals = mutableMapOf<String, Long>()
        val studyTotals = mutableMapOf<String, Long>()

        for (usage in stats) {
            val ms = usage.totalTimeInForeground
            if (ms <= 0L) continue
            val pkg = usage.packageName ?: continue
            if (pkg == packageName) continue

            val socialName = trackedPackages[pkg]
            if (socialName != null) {
                socialTotals[socialName] = (socialTotals[socialName] ?: 0L) + ms
                continue
            }

            val label = resolveAppLabel(pkg)
            val matchedStudy = matchStudyApp(pkg, label, studyApps)
            if (matchedStudy != null) {
                studyTotals[matchedStudy] = (studyTotals[matchedStudy] ?: 0L) + ms
            }
        }

        for ((appName, totalMs) in socialTotals) {
            val mins = (totalMs / 60_000L).toInt()
            if (mins >= 0) {
                val safeName = appName.replace("'", "\\'")
                val js = "window.ASBFocusBridge && window.ASBFocusBridge.pushUsageFromAndroid('$safeName', $mins);"
                runOnUiThread { webView.evaluateJavascript(js, null) }
            }
        }

        for ((studyName, totalMs) in studyTotals) {
            val mins = (totalMs / 60_000L).toInt()
            if (mins >= 1) {
                val safeName = studyName.replace("'", "\\'")
                val js = "window.ASBFocusBridge && window.ASBFocusBridge.pushStudyAppUsageFromAndroid('$safeName', $mins);"
                runOnUiThread { webView.evaluateJavascript(js, null) }
            }
        }
    }

    private fun syncShortsCountToWebApp() {
        val prefs = getSharedPreferences("asb_focus_prefs", Context.MODE_PRIVATE)
        val todayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val savedDay = prefs.getString("shorts_today_date", "")
        val sc = if (savedDay == todayKey) prefs.getInt("shorts_today_count", 0) else 0
        val js = "window.ASBFocusBridge && window.ASBFocusBridge.pushShortsFromAndroid($sc);"
        runOnUiThread { webView.evaluateJavascript(js, null) }
    }

    private fun pullRulesFromWebApp() {
        val js = "(function(){ if(!window.ASBFocusBridge) return ''; return JSON.stringify({ blocked: window.ASBFocusBridge.getBlockedApps(), antiUninstall: window.ASBFocusBridge.isAntiUninstallEnabled(), overnight: window.ASBFocusBridge.isOvernightLockActive(), shortsHudEnabled: window.ASBFocusBridge.isShortsHudEnabled(), shortsLimit: window.ASBFocusBridge.getShortsLimit(), studyApps: window.ASBFocusBridge.getStudyApps() }); })();"
        runOnUiThread {
            webView.evaluateJavascript(js) { raw ->
                if (raw.isNullOrBlank() || raw == "null" || raw == "\"\"") return@evaluateJavascript
                val prefs = getSharedPreferences("asb_focus_prefs", Context.MODE_PRIVATE)
                prefs.edit().putString("latest_rules_json", raw).apply()
            }
        }
    }

    inner class AndroidNativeBridge(private val ctx: Context) {
        @JavascriptInterface
        fun checkPermissionsPrompt() {
            runOnUiThread { showMissingPermissionsDialog(forceShow = false) }
        }

        @JavascriptInterface
        fun openUsageAccessSettings() {
            try {
                ctx.startActivity(
                    Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Exception) {}
        }

        @JavascriptInterface
        fun openAccessibilitySettings() {
            try {
                ctx.startActivity(
                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Exception) {}
        }

        @JavascriptInterface
        fun openOverlaySettings() {
            try {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${ctx.packageName}")
                )
                ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {}
        }

        @JavascriptInterface
        fun requestDeviceAdmin() {
            try {
                val comp = ComponentName(ctx, AntiUninstallAdminReceiver::class.java)
                val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                    putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, comp)
                    putExtra(
                        DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                        "Prevents impulsive uninstallation of Attempt to Score Boost while Anti-Uninstall Protection is enabled."
                    )
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                ctx.startActivity(intent)
            } catch (_: Exception) {}
        }

        @JavascriptInterface
        fun disableDeviceAdmin() {
            try {
                val dpm = ctx.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
                val comp = ComponentName(ctx, AntiUninstallAdminReceiver::class.java)
                if (dpm.isAdminActive(comp)) {
                    dpm.removeActiveAdmin(comp)
                }
            } catch (_: Exception) {}
        }

        @JavascriptInterface
        fun scheduleRevisionNotification(title: String, body: String, triggerAtMillis: Long) {
            try {
                val alarmManager = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
                val intent = Intent(ctx, RevisionNotificationReceiver::class.java).apply {
                    putExtra("title", title)
                    putExtra("body", body)
                }
                val reqCode = ((title + body + triggerAtMillis).hashCode() and 0x7fffffff)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                val pi = PendingIntent.getBroadcast(ctx, reqCode, intent, flags)
                val fireAt = maxOf(System.currentTimeMillis() + 5_000L, triggerAtMillis)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAt, pi)
                } else {
                    alarmManager.set(AlarmManager.RTC_WAKEUP, fireAt, pi)
                }
            } catch (_: Exception) {}
        }
    }
}
