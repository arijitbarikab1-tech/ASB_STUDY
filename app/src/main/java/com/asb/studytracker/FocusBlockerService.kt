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

class FocusBlockerService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var shortsOverlayView: TextView? = null
    private var lastCountIncrementTime = 0L
    private var lastShortsBackBlockTime = 0L
    private var wasInShortsFeed = false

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
        "com.android.chrome"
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

        while (queue.isNotEmpty() && visited < 160) {
            val (node, depth) = queue.removeFirst()
            visited++

            val resId = node.viewIdResourceName?.lowercase(Locale.US) ?: ""
            val txt = node.text?.toString()?.lowercase(Locale.US) ?: ""
            val desc = node.contentDescription?.toString()?.lowercase(Locale.US) ?: ""

            when (pkg) {
                "com.google.android.youtube" -> {
                    if (resId.contains("reel_recycler") ||
                        resId.contains("reel_watch_fragment") ||
                        resId.contains("reel_player_page") ||
                        resId.contains("shorts_player") ||
                        resId.contains("reel_progress_bar") ||
                        resId.contains("reel_dyn_remix") ||
                        resId.contains("reel_dyn_share") ||
                        resId.contains("reel_dyn_like") ||
                        resId.contains("reel_dyn_comment") ||
                        resId.contains("reel_player") ||
                        resId.contains("reel_pivot_button") ||
                        resId.contains("reel_channel_bar") ||
                        resId.contains("reel_time_bar")
                    ) {
                        return true
                    }
                }
                "com.instagram.android" -> {
                    if (resId.contains("clips_viewer_view_pager") ||
                        resId.contains("clips_video_container") ||
                        resId.contains("clips_author_info") ||
                        resId.contains("clips_media_component")
                    ) {
                        return true
                    }
                }
                "com.facebook.katana" -> {
                    if (resId.contains("reels_viewer") ||
                        resId.contains("fb_shorts") ||
                        resId.contains("reel_player") ||
                        desc.contains("reels player")
                    ) {
                        return true
                    }
                }
                "com.android.chrome" -> {
                    if (resId.contains("url_bar") && (
                        txt.contains("youtube.com/shorts") ||
                        txt.contains("instagram.com/reels") ||
                        txt.contains("facebook.com/reel")
                    )) {
                        return true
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
        return false
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return

        // Never display the Shorts watermark inside Attempt to Score Boost itself
        if (pkg == packageName) {
            wasInShortsFeed = false
            hideTransparentShortsWatermark()
            return
        }

        val prefs = getSharedPreferences("asb_focus_prefs", Context.MODE_PRIVATE)
        val rulesJson = parseRulesJson(prefs.getString("latest_rules_json", null))

        val hudEnabled = rulesJson?.optBoolean("shortsHudEnabled", true) ?: true
        val shortsLimit = rulesJson?.optInt("shortsLimit", 30) ?: 30

        // 1. Check if the user is inside a Shorts / Reels vertical feed
        if (shortVideoPackages.contains(pkg)) {
            val inShorts = try {
                isInShortVideoFeed(pkg, rootInActiveWindow)
            } catch (_: Exception) {
                false
            }

            if (inShorts) {
                val now = System.currentTimeMillis()
                var count = getTodayShortsCount(prefs)

                // Count on entering Shorts OR on each swipe/scroll to a new Short (2.2s debounce)
                val isSwipeEvent = event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED ||
                    event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                if (!wasInShortsFeed || (isSwipeEvent && (now - lastCountIncrementTime) > 2200L)) {
                    lastCountIncrementTime = now
                    count = incrementTodayShortsCount(prefs)
                }
                wasInShortsFeed = true

                // If Shorts daily limit is reached, block ONLY Shorts (press Back) so normal YouTube stays open!
                if (shortsLimit > 0 && count > shortsLimit) {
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
                    showTransparentCenterWatermark(count, shortsLimit)
                } else {
                    hideTransparentShortsWatermark()
                }
            } else {
                // User exited Shorts back to normal YouTube/Instagram/Home — hide watermark immediately
                wasInShortsFeed = false
                hideTransparentShortsWatermark()
            }
        } else if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            wasInShortsFeed = false
            hideTransparentShortsWatermark()
        }

        // 2. Full App Limit / Anti-Uninstall / Sleep Lock enforcement (only on window changes)
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || rulesJson == null) return

        val antiUninstall = rulesJson.optBoolean("antiUninstall", false)
        val blockedArr = rulesJson.optJSONArray("blocked")

        if (antiUninstall && (pkg == "com.android.packageinstaller" || pkg == "com.google.android.packageinstaller")) {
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
    private fun showTransparentCenterWatermark(count: Int, limit: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) return
        mainHandler.post {
            if (windowManager == null) {
                windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            }
            val label = "$count / $limit"
            val textColor = if (count >= limit) {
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

    private fun redirectToApp() {
        wasInShortsFeed = false
        hideTransparentShortsWatermark()
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
    }

    override fun onInterrupt() {
        wasInShortsFeed = false
        hideTransparentShortsWatermark()
    }

    override fun onDestroy() {
        wasInShortsFeed = false
        hideTransparentShortsWatermark()
        super.onDestroy()
    }
}
