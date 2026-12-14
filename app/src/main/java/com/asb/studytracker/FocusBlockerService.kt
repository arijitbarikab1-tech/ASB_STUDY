package com.asb.studytracker

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import org.json.JSONTokener
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

class FocusBlockerService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var shortsOverlayView: TextView? = null

    private var lastCountIncrementTime = 0L
    private var lastShortsBackBlockTime = 0L
    private var lastShortsExitTime = 0L
    private var wasInShortsFeed = false
    private var lastShortSignature = ""
    private var lastShortsPkg = ""
    private var lastScrollIndex = -1

    private val packageToAppName = mapOf(
        "com.google.android.youtube" to "YouTube",
        "com.instagram.android" to "Instagram",
        "com.facebook.katana" to "Facebook",
        "com.zhiliaoapp.musically" to "TikTok",
        "com.twitter.android" to "X (Twitter)",
        "com.reddit.frontpage" to "Reddit",
        "com.whatsapp" to "WhatsApp",
        "org.telegram.messenger" to "Telegram"
    )

    private val shortVideoPackages = setOf(
        "com.google.android.youtube",
        "com.instagram.android",
        "com.facebook.katana",
        "com.facebook.lite",
        "com.instagram.lite",
        "com.microsoft.emmx",
        "com.android.chrome"
    )

    private val ignoredUiWords = setOf(
        "like", "dislike", "comment", "comments", "share", "remix", "subscribe",
        "subscribed", "shorts", "reels", "reel", "more", "more options", "audio",
        "original audio", "play", "pause", "mute", "unmute", "follow", "following",
        "send", "save", "saved", "search", "camera", "home", "subscriptions", "you",
        "library", "create", "close", "back", "next", "previous", "skip"
    )

    private fun parseRulesJson(raw: String?): JSONObject? {
        if (raw.isNullOrBlank() || raw == "null") return null
        return try {
            val parsed = JSONTokener(raw).nextValue()
            when (parsed) {
                is JSONObject -> parsed
                is String -> if (parsed.isNotBlank()) JSONObject(parsed) else null
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun todayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun getTodayShortsCount(prefs: android.content.SharedPreferences): Int {
        val today = todayKey()
        return if (prefs.getString("shorts_today_date", "") == today) {
            prefs.getInt("shorts_today_count", 0)
        } else {
            0
        }
    }

    private fun incrementTodayShortsCount(prefs: android.content.SharedPreferences): Int {
        val today = todayKey()
        val next = getTodayShortsCount(prefs) + 1
        prefs.edit()
            .putString("shorts_today_date", today)
            .putInt("shorts_today_count", next)
            .apply()
        return next
    }

    /**
     * Detects whether the user is specifically inside a Shorts / Reels vertical player
     * (and NOT watching a normal YouTube video or browsing home feeds).
     */
    private fun isInShortVideoFeed(pkg: String, root: AccessibilityNodeInfo?): Boolean {
        if (root == null) return false
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        queue.add(root to 0)
        var visited = 0
        var hasShortsPlayerUi = false
        var hasHomeOrNormalUi = false

        while (queue.isNotEmpty() && visited < 190) {
            val (node, depth) = queue.removeFirst()
            visited++

            val visible = node.isVisibleToUser
            val resId = node.viewIdResourceName?.lowercase(Locale.US) ?: ""
            val txt = node.text?.toString()?.lowercase(Locale.US) ?: ""
            val desc = node.contentDescription?.toString()?.lowercase(Locale.US) ?: ""

            if (visible) {
                when (pkg) {
                    "com.google.android.youtube" -> {
                        // Home feed, Search, Subscriptions, and normal horizontal video watch page markers
                        if (resId.contains("youtube_logo") ||
                            resId.contains("topbar_logo") ||
                            resId.contains("feed_filter_bar") ||
                            resId.contains("chip_bar") ||
                            resId.contains("watch_while_time_bar") ||
                            resId.contains("inline_player") ||
                            resId.contains("browse_header") ||
                            resId.contains("search_edit_text") ||
                            resId.contains("search_typeahead")
                        ) {
                            hasHomeOrNormalUi = true
                        }
                        // Strict full-screen Shorts player markers ONLY (never reel_recycler Home shelf)
                        if (resId.contains("reel_watch_fragment") ||
                            resId.contains("reel_player_page") ||
                            resId.contains("shorts_player") ||
                            resId.contains("reel_progress_bar") ||
                            resId.contains("reel_dyn_remix") ||
                            resId.contains("reel_dyn_share") ||
                            resId.contains("reel_dyn_like") ||
                            resId.contains("reel_dyn_comment") ||
                            resId.contains("reel_pivot_button") ||
                            resId.contains("reel_time_bar")
                        ) {
                            hasShortsPlayerUi = true
                        }
                    }
                    "com.instagram.android", "com.instagram.lite" -> {
                        if (resId.contains("title_logo") ||
                            resId.contains("action_bar_inbox_button") ||
                            (resId.contains("feed_tab") && node.isSelected)
                        ) {
                            hasHomeOrNormalUi = true
                        }
                        if (resId.contains("clips_viewer_view_pager") ||
                            resId.contains("clips_video_container") ||
                            resId.contains("clips_author_info") ||
                            resId.contains("clips_media_component")
                        ) {
                            hasShortsPlayerUi = true
                        }
                    }
                    "com.facebook.katana", "com.facebook.lite" -> {
                        if (resId.contains("fb_shorts_tray") || resId.contains("reels_tray")) {
                            hasHomeOrNormalUi = true
                        }
                        if (resId.contains("reels_viewer") ||
                            resId.contains("fb_shorts_viewer") ||
                            resId.contains("reel_player") ||
                            desc.contains("reels player")
                        ) {
                            hasShortsPlayerUi = true
                        }
                    }
                    "com.android.chrome", "com.microsoft.emmx" -> {
                        if (resId.contains("url_bar") && (
                            txt.contains("youtube.com/shorts") ||
                            txt.contains("instagram.com/reels") ||
                            txt.contains("instagram.com/reel/") ||
                            txt.contains("facebook.com/reel")
                        )) {
                            return true
                        }
                    }
                }
            }

            if (depth < 10) {
                val childCount = node.childCount
                for (i in 0 until childCount) {
                    val child = node.getChild(i)
                    if (child != null) queue.add(child to (depth + 1))
                }
            }
        }
        return hasShortsPlayerUi && !hasHomeOrNormalUi
    }

    private fun isNoiseToken(text: String): Boolean {
        val clean = text.trim()
        if (clean.length < 3) return true
        val lower = clean.lowercase(Locale.US)
        if (ignoredUiWords.contains(lower)) return true
        // Ignore pure counters, timestamps, percentages, view/like counts like "1.4K", "45M", "0:18", "12,345"
        if (Regex("^[\\d,.:\\s/%]+([kmb]|sec|min|hr|hrs)?$", RegexOption.IGNORE_CASE).matches(clean)) return true
        if (lower.startsWith("like this video") || lower.startsWith("dislike this video")) return true
        if (lower.startsWith("view ") && lower.contains("comment")) return true
        return false
    }

    /**
     * Builds a stable fingerprint for the currently playing Short / Reel (creator handle,
     * video title, caption, or Chrome URL) so progress-bar ticks and tiny finger movements
     * on the same Short NEVER double-count.
     */
    private fun extractCurrentShortSignature(pkg: String, root: AccessibilityNodeInfo?): String {
        if (root == null) return ""
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        queue.add(root to 0)
        var visited = 0
        val primaryTokens = LinkedHashSet<String>()
        val fallbackTokens = LinkedHashSet<String>()

        while (queue.isNotEmpty() && visited < 180) {
            val (node, depth) = queue.removeFirst()
            visited++

            val resId = node.viewIdResourceName?.lowercase(Locale.US) ?: ""
            val rawText = node.text?.toString()?.trim() ?: ""
            val rawDesc = node.contentDescription?.toString()?.trim() ?: ""

            when (pkg) {
                "com.android.chrome", "com.microsoft.emmx" -> {
                    if (resId.contains("url_bar") && rawText.isNotEmpty()) {
                        return rawText.lowercase(Locale.US)
                    }
                }
                "com.google.android.youtube" -> {
                    val isIdentityView = resId.contains("reel_channel_bar") ||
                        resId.contains("reel_channel_name") ||
                        resId.contains("reel_main_title") ||
                        resId.contains("reel_player_title") ||
                        resId.contains("reel_title") ||
                        resId.contains("reel_video_title") ||
                        resId.contains("reel_author")
                    if (isIdentityView) {
                        val candidate = if (rawText.isNotEmpty()) rawText else rawDesc
                        if (!isNoiseToken(candidate)) {
                            primaryTokens.add(candidate.lowercase(Locale.US).take(50))
                        }
                    } else if (rawText.startsWith("@") && rawText.length in 3..40) {
                        primaryTokens.add(rawText.lowercase(Locale.US))
                    }
                }
                "com.instagram.android", "com.instagram.lite" -> {
                    val isIdentityView = resId.contains("clips_author") ||
                        resId.contains("clips_caption") ||
                        resId.contains("clips_video_title") ||
                        resId.contains("clips_audio") ||
                        resId.contains("profile_name") ||
                        resId.contains("username")
                    if (isIdentityView) {
                        val candidate = if (rawText.isNotEmpty()) rawText else rawDesc
                        if (!isNoiseToken(candidate)) {
                            primaryTokens.add(candidate.lowercase(Locale.US).take(60))
                        }
                    } else if (rawText.length in 6..90 && !isNoiseToken(rawText)) {
                        fallbackTokens.add(rawText.lowercase(Locale.US).take(60))
                    }
                }
                "com.facebook.katana", "com.facebook.lite" -> {
                    if (rawText.length in 6..90 && !isNoiseToken(rawText)) {
                        fallbackTokens.add(rawText.lowercase(Locale.US).take(60))
                    }
                }
            }

            if (primaryTokens.size >= 3) break

            if (depth < 11) {
                val childCount = node.childCount
                for (i in 0 until childCount) {
                    val child = node.getChild(i)
                    if (child != null) queue.add(child to (depth + 1))
                }
            }
        }

        val chosen = if (primaryTokens.isNotEmpty()) primaryTokens else fallbackTokens
        return chosen.take(3).joinToString("|")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return

        // Never display the Shorts watermark inside Attempt to Score Boost itself
        if (pkg == packageName) {
            if (wasInShortsFeed) lastShortsExitTime = System.currentTimeMillis()
            wasInShortsFeed = false
            lastScrollIndex = -1
            hideTransparentShortsWatermark()
            return
        }

        val prefs = getSharedPreferences("asb_focus_prefs", Context.MODE_PRIVATE)
        val rulesJson = parseRulesJson(prefs.getString("latest_rules_json", null))

        val hudEnabled = rulesJson?.optBoolean("shortsHudEnabled", true) ?: true
        val shortsLimitEnabled = rulesJson?.optBoolean("shortsLimitEnabled", true) ?: true
        val shortsLimit = rulesJson?.optInt("shortsLimit", 30) ?: 30
        val laptopShorts = rulesJson?.optInt("laptopShorts", 0) ?: 0

        // 1. Check if the user is inside a Shorts / Reels vertical feed
        if (shortVideoPackages.contains(pkg)) {
            val root = rootInActiveWindow
            val inShorts = try {
                isInShortVideoFeed(pkg, root)
            } catch (_: Exception) {
                false
            }

            if (inShorts) {
                val now = System.currentTimeMillis()
                var count = getTodayShortsCount(prefs)
                val sig = try {
                    extractCurrentShortSignature(pkg, root)
                } catch (_: Exception) {
                    ""
                }

                if (!wasInShortsFeed) {
                    // Entered Shorts player: avoid double-counting brief notification/overlay flickers on the same Short
                    val sameRecentShort = (pkg == lastShortsPkg) &&
                        (now - lastShortsExitTime < 4500L) &&
                        (sig.isEmpty() || sig == lastShortSignature)
                    if (!sameRecentShort) {
                        lastCountIncrementTime = now
                        count = incrementTodayShortsCount(prefs)
                    }
                    if (sig.isNotEmpty()) lastShortSignature = sig
                    lastShortsPkg = pkg
                    lastScrollIndex = -1
                } else {
                    // Already inside Shorts: ONLY count when the actual Short changes (not a minor UI text tweak of the same Short)!
                    val sameShortOverlap = if (sig.isNotEmpty() && lastShortSignature.isNotEmpty()) {
                        val oldParts = lastShortSignature.split("|").toSet()
                        val newParts = sig.split("|").toSet()
                        oldParts.intersect(newParts).isNotEmpty()
                    } else false

                    if (sig.isNotEmpty() && lastShortSignature.isNotEmpty() && sig != lastShortSignature && !sameShortOverlap) {
                        if ((now - lastCountIncrementTime) > 2200L) {
                            lastCountIncrementTime = now
                            lastShortSignature = sig
                            count = incrementTodayShortsCount(prefs)
                        }
                    } else if (lastShortSignature.isEmpty() && sig.isNotEmpty()) {
                        // Signature became readable after initial load — lock it in without double counting
                        lastShortSignature = sig
                    } else if (sig.isEmpty() && lastShortSignature.isEmpty() &&
                        event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED
                    ) {
                        // Strict fallback only if player UI exposes no creator/title text at all
                        val fromIdx = event.fromIndex
                        val deltaY = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            abs(event.scrollDeltaY)
                        } else {
                            0
                        }
                        val majorSwipe = (fromIdx >= 0 && fromIdx != lastScrollIndex) || deltaY > 280
                        if (majorSwipe && (now - lastCountIncrementTime) > 2600L) {
                            lastCountIncrementTime = now
                            if (fromIdx >= 0) lastScrollIndex = fromIdx
                            count = incrementTodayShortsCount(prefs)
                        }
                    }
                }
                wasInShortsFeed = true

                val combinedCount = count + laptopShorts
                // If Shorts daily limit is ON and reached (Mobile + Laptop combined), block ONLY Shorts so normal YouTube stays open!
                if (shortsLimitEnabled && shortsLimit > 0 && combinedCount > shortsLimit) {
                    if (now - lastShortsBackBlockTime > 1500L) {
                        lastShortsBackBlockTime = now
                        hideTransparentShortsWatermark()
                        performGlobalAction(GLOBAL_ACTION_BACK)
                        mainHandler.post {
                            Toast.makeText(
                                this,
                                "Daily Shorts limit reached ($shortsLimit/$shortsLimit). Normal videos stay open.",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                    return
                }

                if (hudEnabled) {
                    showTransparentCenterWatermark(combinedCount, shortsLimit, shortsLimitEnabled)
                } else {
                    hideTransparentShortsWatermark()
                }
            } else {
                // User exited Shorts back to normal YouTube/Instagram/Home — hide watermark immediately
                if (wasInShortsFeed) lastShortsExitTime = System.currentTimeMillis()
                wasInShortsFeed = false
                lastScrollIndex = -1
                hideTransparentShortsWatermark()
            }
        } else if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if (wasInShortsFeed) lastShortsExitTime = System.currentTimeMillis()
            wasInShortsFeed = false
            lastScrollIndex = -1
            hideTransparentShortsWatermark()
        }

        // 2. Full Focus Lock / App Limit / Anti-Uninstall / Sleep Lock enforcement (only on window changes)
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || rulesJson == null) return

        val antiUninstall = rulesJson.optBoolean("antiUninstall", false)
        val fullFocusLock = rulesJson.optBoolean("fullFocusLock", false)
        val blockedArr = rulesJson.optJSONArray("blocked")

        if (antiUninstall && (pkg == "com.android.packageinstaller" || pkg == "com.google.android.packageinstaller")) {
            redirectToApp()
            return
        }

        if (fullFocusLock && !isSafeDuringFullFocusLock(pkg, rulesJson)) {
            mainHandler.post {
                Toast.makeText(
                    this,
                    "Focus Vault Full Lock active — all other apps stay locked until timer finishes.",
                    Toast.LENGTH_SHORT
                ).show()
            }
            redirectToApp()
            return
        }

        val friendlyName = packageToAppName[pkg] ?: return
        if (blockedArr != null) {
            for (i in 0 until blockedArr.length()) {
                if (blockedArr.optString(i).equals(friendlyName, ignoreCase = true)) {
                    redirectToApp()
                    return
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun showTransparentCenterWatermark(count: Int, limit: Int, limitEnabled: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) return
        mainHandler.post {
            if (windowManager == null) {
                windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            }
            val label = if (limitEnabled) "$count / $limit" else "$count"
            val textColor = if (limitEnabled && count >= limit) {
                Color.argb(140, 255, 110, 110) // Soft translucent red-white at daily cap
            } else {
                Color.argb(90, 255, 255, 255)  // Mostly transparent crisp white (~35% opacity)
            }

            if (shortsOverlayView == null) {
                val tv = TextView(this).apply {
                    text = label
                    setTextColor(textColor)
                    textSize = 46f
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    setShadowLayer(8f, 0f, 2f, Color.argb(75, 0, 0, 0))
                    setBackgroundColor(Color.TRANSPARENT)
                }
                val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    WindowManager.LayoutParams.TYPE_PHONE
                }

                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.CENTER
                }
                shortsOverlayView = tv
                try {
                    windowManager?.addView(tv, params)
                } catch (_: Exception) {}
            } else {
                shortsOverlayView?.text = label
                shortsOverlayView?.setTextColor(textColor)
            }
        }
    }

    private fun hideTransparentShortsWatermark() {
        mainHandler.post {
            shortsOverlayView?.let {
                try {
                    windowManager?.removeView(it)
                } catch (_: Exception) {}
                shortsOverlayView = null
            }
        }
    }

    private fun isSafeDuringFullFocusLock(pkg: String, rulesJson: JSONObject): Boolean {
        if (pkg == packageName) return true
        val p = pkg.lowercase(Locale.US)
        if (p == "com.android.systemui" ||
            p.contains("inputmethod") ||
            p.contains("keyboard") ||
            p.contains("dialer") ||
            p.contains("incallui") ||
            p == "com.android.phone" ||
            p.contains("launcher") ||
            p.contains("trebuchet") ||
            p.contains("nexuslauncher") ||
            p.contains("miui.home")
        ) return true

        val studyArr = rulesJson.optJSONArray("studyApps")
        if (studyArr != null) {
            val label = try {
                val ai = packageManager.getApplicationInfo(pkg, 0)
                packageManager.getApplicationLabel(ai).toString().lowercase(Locale.US)
            } catch (_: Exception) {
                ""
            }
            val compactPkg = p.replace(".", "").replace("_", "")
            val compactLabel = label.replace(" ", "")
            for (i in 0 until studyArr.length()) {
                val target = studyArr.optString(i).trim().lowercase(Locale.US)
                if (target.isEmpty()) continue
                val tCompact = target.replace(" ", "")
                if (label.contains(target) || compactLabel.contains(tCompact) || compactPkg.contains(tCompact)) {
                    return true
                }
            }
        }
        return false
    }

    private fun redirectToApp() {
        if (wasInShortsFeed) lastShortsExitTime = System.currentTimeMillis()
        wasInShortsFeed = false
        lastScrollIndex = -1
        hideTransparentShortsWatermark()
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
    }

    override fun onInterrupt() {
        wasInShortsFeed = false
        lastScrollIndex = -1
        hideTransparentShortsWatermark()
    }

    override fun onDestroy() {
        wasInShortsFeed = false
        lastScrollIndex = -1
        hideTransparentShortsWatermark()
        super.onDestroy()
    }
}
