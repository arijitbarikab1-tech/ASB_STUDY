package com.asb.studytracker

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.Dialog
import android.app.PendingIntent
import android.app.admin.DevicePolicyManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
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
    private var permissionsDialog: Dialog? = null
    private var permissionsRowsContainer: LinearLayout? = null
    private var permissionsSubtitleView: TextView? = null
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
        "Study Quick",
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

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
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

    override fun onResume() {
        super.onResume()
        refreshPermissionsSheetRows()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1001) {
            refreshPermissionsSheetRows()
        }
    }

    override fun onDestroy() {
        syncHandler.removeCallbacks(syncRunnable)
        try {
            permissionsDialog?.dismiss()
        } catch (_: Exception) {}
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

    private data class PermItem(
        val title: String,
        val subtitle: String,
        val granted: Boolean,
        val action: () -> Unit
    )

    private fun buildPermissionItems(): List<PermItem> {
        val items = mutableListOf<PermItem>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            items.add(
                PermItem(
                    title = "Notifications",
                    subtitle = "Revision reminders & Focus alerts",
                    granted = hasNotificationPermission(),
                    action = {
                        ActivityCompat.requestPermissions(
                            this,
                            arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                            1001
                        )
                    }
                )
            )
        }
        items.add(
            PermItem(
                title = "Usage Access",
                subtitle = "Auto-sync Study Apps & Digital Wellbeing",
                granted = hasUsageAccess(),
                action = {
                    try {
                        startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                    } catch (_: Exception) {}
                }
            )
        )
        items.add(
            PermItem(
                title = "Display Over Apps",
                subtitle = "Transparent Shorts & Reels counter",
                granted = hasOverlayPermission(),
                action = {
                    try {
                        startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:$packageName")
                            )
                        )
                    } catch (_: Exception) {}
                }
            )
        )
        items.add(
            PermItem(
                title = "Accessibility Guard",
                subtitle = "Accurate Shorts counter & Shorts-only blocker",
                granted = isAccessibilityServiceEnabled(),
                action = {
                    try {
                        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    } catch (_: Exception) {}
                }
            )
        )
        return items
    }

    private fun refreshPermissionsSheetRows() {
        val dlg = permissionsDialog ?: return
        if (!dlg.isShowing) return
        val container = permissionsRowsContainer ?: return

        val items = buildPermissionItems()
        val remaining = items.count { !it.granted }
        if (remaining == 0) {
            dlg.dismiss()
            permissionsDialog = null
            Toast.makeText(this, "All ASB Focus permissions enabled!", Toast.LENGTH_SHORT).show()
            return
        }

        permissionsSubtitleView?.text =
            "Allow the remaining $remaining permission${if (remaining > 1) "s" else ""} below. Tap any row to grant it:"

        container.removeAllViews()
        for (item in items) {
            val rowCard = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = GradientDrawable().apply {
                    cornerRadius = dp(18).toFloat()
                    setColor(if (item.granted) Color.parseColor("#112620") else Color.parseColor("#1D2538"))
                    setStroke(dp(1), if (item.granted) Color.parseColor("#1E4D3B") else Color.parseColor("#2B3650"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(10)
                }
            }

            val textCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(10)
                }
            }

            val titleTv = TextView(this).apply {
                text = item.title
                textSize = 15f
                setTextColor(Color.parseColor("#F8FAFC"))
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            }
            val subTv = TextView(this).apply {
                text = item.subtitle
                textSize = 12f
                setTextColor(Color.parseColor("#94A3B8"))
                setPadding(0, dp(2), 0, 0)
            }
            textCol.addView(titleTv)
            textCol.addView(subTv)

            val pillBtn = TextView(this).apply {
                text = if (item.granted) "✓ Allowed" else "Allow"
                textSize = 13f
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(dp(14), dp(8), dp(14), dp(8))
                setTextColor(if (item.granted) Color.parseColor("#34D399") else Color.WHITE)
                background = GradientDrawable().apply {
                    cornerRadius = dp(20).toFloat()
                    setColor(if (item.granted) Color.parseColor("#0F3D2E") else Color.parseColor("#3B82F6"))
                }
                if (!item.granted) {
                    setOnClickListener { item.action.invoke() }
                }
            }

            if (!item.granted) {
                rowCard.setOnClickListener { item.action.invoke() }
            }

            rowCard.addView(textCol)
            rowCard.addView(pillBtn)
            container.addView(rowCard)
        }
    }

    private fun showMissingPermissionsDialog(forceShow: Boolean = false) {
        if (permissionsDialog?.isShowing == true) {
            refreshPermissionsSheetRows()
            return
        }
        if (!forceShow && promptedOnceThisSession) return

        val items = buildPermissionItems()
        val remaining = items.count { !it.granted }
        if (remaining == 0) return

        promptedOnceThisSession = true

        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setCancelable(true)

        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(20))
            background = GradientDrawable().apply {
                cornerRadii = floatArrayOf(
                    dp(28).toFloat(), dp(28).toFloat(),
                    dp(28).toFloat(), dp(28).toFloat(),
                    dp(28).toFloat(), dp(28).toFloat(),
                    dp(28).toFloat(), dp(28).toFloat()
                )
                setColor(Color.parseColor("#131824"))
                setStroke(dp(1), Color.parseColor("#2A354D"))
            }
        }

        // Top drag handle pill (Modern Android 14/15 / One UI sheet aesthetic)
        val handle = View(this).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(4).toFloat()
                setColor(Color.parseColor("#475569"))
            }
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(16)
            }
        }
        sheet.addView(handle)

        val headerTv = TextView(this).apply {
            text = "Enable ASB Focus Permissions"
            textSize = 19f
            setTextColor(Color.parseColor("#F8FAFC"))
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        sheet.addView(headerTv)

        val subTv = TextView(this).apply {
            text = "Allow the remaining $remaining permission${if (remaining > 1) "s" else ""} below. Tap any row to grant it:"
            textSize = 13f
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(0, dp(6), 0, dp(16))
        }
        permissionsSubtitleView = subTv
        sheet.addView(subTv)

        val rowsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        permissionsRowsContainer = rowsContainer

        val scrollView = ScrollView(this).apply {
            addView(rowsContainer)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        sheet.addView(scrollView)

        val footerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(10), 0, 0)
        }

        val laterBtn = TextView(this).apply {
            text = "Not now"
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(dp(18), dp(10), dp(18), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(Color.parseColor("#1E293B"))
            }
            setOnClickListener {
                dialog.dismiss()
            }
        }
        footerRow.addView(laterBtn)
        sheet.addView(footerRow)

        val outerWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(16))
            addView(
                sheet,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }

        dialog.setContentView(outerWrap)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            setDimAmount(0.62f)
        }
        dialog.setOnDismissListener {
            if (permissionsDialog == dialog) {
                permissionsDialog = null
                permissionsRowsContainer = null
                permissionsSubtitleView = null
            }
        }

        permissionsDialog = dialog
        dialog.show()
        refreshPermissionsSheetRows()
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

    @Suppress("DEPRECATION")
    private fun isGamePackage(pkg: String): Boolean {
        val p = pkg.lowercase(Locale.US)
        if (p.contains("pubg") || p.contains("imobile") || p.contains("bgmi") ||
            p.contains("freefire") || p.contains("supercell") || p.contains("clash") ||
            p.contains("ludo") || p.contains("codm") || p.contains("roblox") ||
            p.contains("minecraft") || p.contains("candycrush") || p.contains("subway") ||
            p.contains("dream11") || p.contains("garena")
        ) return true
        return try {
            val ai = packageManager.getApplicationInfo(pkg, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && ai.category == ApplicationInfo.CATEGORY_GAME) {
                true
            } else {
                (ai.flags and ApplicationInfo.FLAG_IS_GAME) != 0
            }
        } catch (_: Exception) {
            false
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

    /**
     * Sums exact foreground sessions strictly between local midnight (00:00:00) and now
     * via UsageEvents (matching Android Digital Wellbeing, without yesterday's bucket leak).
     */
    @Suppress("DEPRECATION")
    private fun computeExactTodayForegroundMs(usm: UsageStatsManager, midnight: Long, now: Long): Map<String, Long> {
        val events = usm.queryEvents(midnight, now) ?: return emptyMap()
        val activeStart = mutableMapOf<String, Long>()
        val seenPkg = mutableSetOf<String>()
        val totals = mutableMapOf<String, Long>()
        val ev = UsageEvents.Event()

        while (events.hasNextEvent()) {
            events.getNextEvent(ev)
            val ts = ev.timeStamp.coerceIn(midnight, now)
            val type = ev.eventType

            if (type == UsageEvents.Event.SCREEN_NON_INTERACTIVE ||
                type == UsageEvents.Event.KEYGUARD_SHOWN
            ) {
                for ((openPkg, startTs) in activeStart) {
                    val dur = (ts - startTs).coerceAtLeast(0L)
                    totals[openPkg] = (totals[openPkg] ?: 0L) + dur
                }
                activeStart.clear()
                continue
            }

            val pkg = ev.packageName ?: continue
            when (type) {
                UsageEvents.Event.ACTIVITY_RESUMED,
                UsageEvents.Event.MOVE_TO_FOREGROUND -> {
                    if (!activeStart.containsKey(pkg)) {
                        activeStart[pkg] = ts
                    }
                    seenPkg.add(pkg)
                }
                UsageEvents.Event.ACTIVITY_PAUSED,
                UsageEvents.Event.MOVE_TO_BACKGROUND,
                UsageEvents.Event.ACTIVITY_STOPPED -> {
                    val startTs = activeStart.remove(pkg)
                    if (startTs != null) {
                        val dur = (ts - startTs).coerceAtLeast(0L)
                        totals[pkg] = (totals[pkg] ?: 0L) + dur
                    } else if (!seenPkg.contains(pkg)) {
                        val dur = (ts - midnight).coerceAtLeast(0L)
                        totals[pkg] = (totals[pkg] ?: 0L) + dur
                    }
                    seenPkg.add(pkg)
                }
            }
        }

        for ((openPkg, startTs) in activeStart) {
            val dur = (now - startTs).coerceAtLeast(0L)
            totals[openPkg] = (totals[openPkg] ?: 0L) + dur
        }
        return totals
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
        val midnight = cal.timeInMillis
        val now = System.currentTimeMillis()
        val exactTotals = computeExactTodayForegroundMs(usm, midnight, now)
        if (exactTotals.isEmpty()) return

        val studyApps = getConfiguredStudyApps()
        val socialTotals = mutableMapOf<String, Long>()
        val studyTotals = mutableMapOf<String, Long>()

        for ((pkg, ms) in exactTotals) {
            if (ms <= 0L || pkg == packageName) continue

            val socialName = trackedPackages[pkg]
            if (socialName != null) {
                socialTotals[socialName] = (socialTotals[socialName] ?: 0L) + ms
                continue
            }

            val label = resolveAppLabel(pkg)
            val matchedStudy = matchStudyApp(pkg, label, studyApps)
            if (matchedStudy != null) {
                studyTotals[matchedStudy] = (studyTotals[matchedStudy] ?: 0L) + ms
                continue
            }

            if (isGamePackage(pkg)) {
                socialTotals["BGMI / Games"] = (socialTotals["BGMI / Games"] ?: 0L) + ms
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
        val js = "(function(){ if(!window.ASBFocusBridge) return ''; return JSON.stringify({ blocked: window.ASBFocusBridge.getBlockedApps(), antiUninstall: window.ASBFocusBridge.isAntiUninstallEnabled(), overnight: window.ASBFocusBridge.isOvernightLockActive(), shortsHudEnabled: window.ASBFocusBridge.isShortsHudEnabled(), shortsLimitEnabled: window.ASBFocusBridge.isShortsLimitEnabled(), shortsLimit: window.ASBFocusBridge.getShortsLimit(), laptopShorts: window.ASBFocusBridge.getLaptopShortsCount ? window.ASBFocusBridge.getLaptopShortsCount() : 0, fullFocusLock: window.ASBFocusBridge.isFullDeviceFocusLockActive(), studyApps: window.ASBFocusBridge.getStudyApps() }); })();"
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
        fun openPermissionsSheet() {
            runOnUiThread { showMissingPermissionsDialog(forceShow = true) }
        }

        @JavascriptInterface
        fun resetNativeShortsCount() {
            val prefs = ctx.getSharedPreferences("asb_focus_prefs", Context.MODE_PRIVATE)
            val todayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            prefs.edit()
                .putString("shorts_today_date", todayKey)
                .putInt("shorts_today_count", 0)
                .apply()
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
