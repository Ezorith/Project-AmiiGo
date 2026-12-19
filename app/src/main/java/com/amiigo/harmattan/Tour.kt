package com.amiigo.harmattan

import android.annotation.SuppressLint
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The first-run tour, after the N9's swipe tutorial (/usr/share/swipe-tutorial): light 40 px
 * instructions at the bottom over a dimmed home, a blue accent button, and "Skip the tour" in link
 * blue at the top right. Then what Harmattan Home adds, and the permissions it needs. Shown once;
 * About → Take the tour shows it again.
 */
@SuppressLint("ViewConstructor")
class TourOverlay(private val home: HomeActivity) : FrameLayout(home) {
    companion object {
        // Main.qml: instrFontSize 24, instrBigFontSize 40, buttonFontSize 24, blueColor #1080DD,
        // Overlay: fade in 250ms outexpo after 500ms, fade out 250ms.
        const val BLUE = 0xFF1080DD.toInt()
        const val SMALL = 24f
        const val BIG = 40f

        fun done(ctx: Context) = ctx.getSharedPreferences("home", Context.MODE_PRIVATE).getBoolean("tour_done", false)
        fun setDone(ctx: Context, v: Boolean) = ctx.getSharedPreferences("home", Context.MODE_PRIVATE).edit().putBoolean("tour_done", v).apply()
    }

    private enum class Step { WELCOME, ORIGINS, HOME, GESTURES, PERMISSIONS, END }
    private var step = Step.WELCOME
    private val visited = HashSet<Int>()

    private val dim = N9.bitmap(home, R.drawable.n9_tutorial_dim)
    private val dimPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val page = FrameLayout(home)
    var showing = false
        private set

    init {
        visibility = GONE
        setWillNotDraw(false)
        addView(page, LayoutParams(-1, -1))
    }

    /** On the home screens part, touches go through to home so you can flick between them. */
    private val passThrough get() = step == Step.HOME

    fun start() {
        showing = true
        step = Step.WELCOME
        visited.clear()
        visibility = VISIBLE
        alpha = 0f
        animate().alpha(1f).setStartDelay(0).setDuration(250).setInterpolator(Ease.outExpo).start()
        build()
    }

    fun finish() {
        TourOverlay.setDone(home, true)
        showing = false
        animate().alpha(0f).setDuration(250).setInterpolator(Ease.outExpo).withEndAction { visibility = GONE; page.removeAllViews() }.start()
    }

    /** Home settled on [p] (HomeActivity's page numbers). */
    fun onPage(p: Int) {
        if (!showing || step != Step.HOME) return
        visited += p
        build()
    }

    /** Back from Android's settings: the permission rows show what's now allowed. */
    fun onResume() { if (showing && step == Step.PERMISSIONS) build() }

    private fun go(s: Step) {
        // Each part fades over (Overlay: 250ms out, then in).
        page.animate().cancel()
        page.animate().alpha(0f).setDuration(150).setInterpolator(Ease.outExpo).withEndAction {
            step = s
            if (s == Step.HOME) { visited.clear(); visited += home.currentPage(); home.goToPage(HomeActivity.LAUNCHER); visited += HomeActivity.LAUNCHER }
            build()
            page.animate().alpha(1f).setDuration(250).setInterpolator(Ease.outExpo).start()
        }.start()
    }

    // ---- drawing and touch ----

    override fun onDraw(c: Canvas) {
        if (step == Step.HOME) {
            // meegotouch-tutorial-dimming-launcher (flat black at 166/255), then -dimming-half on top:
            // darker still at the top band and behind the bottom text.
            c.drawColor(0xA6000000.toInt())
            c.drawBitmap(dim, null, RectF(0f, 0f, width.toFloat(), height.toFloat()), dimPaint)
        } else c.drawColor(Color.BLACK)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean = !passThrough

    // ---- the parts ----

    private fun text(s: CharSequence, size: Float, light: Boolean = false, color: Int = Color.WHITE, bold: Boolean = false) = TextView(home).apply {
        text = s
        setTextColor(color)
        typeface = when { bold -> N9.bold; light -> N9.light; else -> N9.regular }
        setTextSize(TypedValue.COMPLEX_UNIT_PX, N9.px(size))
        gravity = Gravity.CENTER_HORIZONTAL
        setLineSpacing(0f, 1.05f)
    }

    /** meegotouch-tutorial-button-accent (334 x 64), text FONT bold 24. */
    private fun button(label: String, onTap: () -> Unit) = TextView(home).apply {
        text = label
        setTextColor(Color.WHITE)
        typeface = N9.bold
        setTextSize(TypedValue.COMPLEX_UNIT_PX, N9.px(SMALL))
        gravity = Gravity.CENTER
        background = android.graphics.drawable.StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), android.graphics.drawable.BitmapDrawable(resources, N9.bitmap(home, R.drawable.n9_tutorial_button_pressed)))
            addState(intArrayOf(), android.graphics.drawable.BitmapDrawable(resources, N9.bitmap(home, R.drawable.n9_tutorial_button)))
        }
        isClickable = true
        setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY); onTap() }
    }

    /** RefButton: link-blue text at the top right (rightMargin 26, top swipeWidth 12). */
    private fun corner(label: String, onTap: () -> Unit) {
        val t = text(label, SMALL, color = BLUE).apply {
            setPadding(N9.ipx(12), N9.ipx(14), N9.ipx(12), N9.ipx(14))
            isClickable = true
            setOnClickListener { onTap() }
        }
        page.addView(t, LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { topMargin = home.topInset() + N9.ipx(12); rightMargin = N9.ipx(26) - N9.ipx(12) })
    }

    /** The N9 layout: small text above big text, both centred, the big one 60 px off the bottom. */
    private fun bottomTexts(small: CharSequence?, big: CharSequence, extra: View? = null) {
        val col = LinearLayout(home).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        if (small != null) col.addView(text(small, SMALL), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = N9.ipx(40) })
        col.addView(text(big, BIG, light = true), LinearLayout.LayoutParams(-1, -2))
        if (extra != null) col.addView(extra, LinearLayout.LayoutParams(N9.ipx(334), N9.ipx(64)).apply { topMargin = N9.ipx(40) })
        page.addView(col, LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            leftMargin = N9.ipx(40); rightMargin = N9.ipx(40); bottomMargin = home.bottomInset() + N9.ipx(60)
        })
    }

    private fun build() {
        page.removeAllViews()
        isClickable = !passThrough
        invalidate()
        when (step) {
            Step.WELCOME -> {
                corner("Skip the tour") { finish() }
                page.addView(text("To get started, here's a quick look around your Harmattan Home.", BIG, light = true),
                    LayoutParams(-1, -2, Gravity.CENTER_VERTICAL).apply { leftMargin = N9.ipx(40); rightMargin = N9.ipx(40) })
                page.addView(button("Start the tour") { go(Step.ORIGINS) },
                    LayoutParams(N9.ipx(334), N9.ipx(64), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = home.bottomInset() + N9.ipx(72) })
            }
            Step.ORIGINS -> {
                corner("Skip the tour") { finish() }
                val col = LinearLayout(home).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
                col.addView(text("The Nokia N9, 2011", SMALL, color = 0xFF8C8C8C.toInt(), bold = true), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = N9.ipx(20) })
                col.addView(text("Harmattan Home is the N9's home screen, rebuilt for Android.", BIG, light = true), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = N9.ipx(40) })
                col.addView(text("Its layouts, colours, fonts, artwork and motion come from the N9's own firmware: " +
                    "MeeGo 1.2 Harmattan, the phone you could use with one hand and a swipe.", SMALL), LinearLayout.LayoutParams(-1, -2))
                page.addView(col, LayoutParams(-1, -2, Gravity.CENTER_VERTICAL).apply { leftMargin = N9.ipx(40); rightMargin = N9.ipx(40) })
                page.addView(button("Continue") { go(Step.HOME) },
                    LayoutParams(N9.ipx(334), N9.ipx(64), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = home.bottomInset() + N9.ipx(72) })
            }
            Step.HOME -> {
                corner("Skip the tour") { finish() }
                val all = visited.containsAll(listOf(HomeActivity.LAUNCHER, HomeActivity.SWITCHER, HomeActivity.EVENTS))
                val (small, big) = when (home.currentPage()) {
                    HomeActivity.EVENTS -> "This is where you can check your latest news and events in one place." to
                        if (all) "That's all three." else "Flick to get to your other home screens."
                    HomeActivity.SWITCHER -> "This view shows open apps so you can find them quickly." to
                        if (all) "That's all three." else "Flick to get to your other home screens."
                    else -> "Harmattan Home has 3 home screens. You'll find all your apps on this one." to
                        if (all) "That's all three." else "Flick to get to your other home screens."
                }
                bottomTexts(small, big, if (all) button("Continue") { go(Step.GESTURES) } else null)
            }
            Step.GESTURES -> {
                corner("Skip the tour") { finish() }
                val col = LinearLayout(home).apply { orientation = LinearLayout.VERTICAL }
                col.addView(text("A few more things", BIG, light = true), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = N9.ipx(36) })
                for ((t, d) in listOf(
                    "Pull down" to "from the top of your apps or Today to search your apps and the web.",
                    "Pinch in" to "on your apps or Today for the Home editor, where each screen has its own settings.",
                    "Hold" to "Today for the Feed and Settings. Hold apps or open apps to rearrange or close them.",
                )) {
                    col.addView(text(t, SMALL, bold = true), LinearLayout.LayoutParams(-1, -2))
                    col.addView(text(d, SMALL, color = 0xFFC8C8C8.toInt()), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = N9.ipx(26) })
                }
                page.addView(col, LayoutParams(-1, -2, Gravity.CENTER_VERTICAL).apply { leftMargin = N9.ipx(40); rightMargin = N9.ipx(40) })
                page.addView(button("Continue") { go(Step.PERMISSIONS) },
                    LayoutParams(N9.ipx(334), N9.ipx(64), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = home.bottomInset() + N9.ipx(72) })
            }
            Step.PERMISSIONS -> {
                corner("Skip the tour") { finish() }
                val col = LinearLayout(home).apply { orientation = LinearLayout.VERTICAL }
                col.addView(text("A few permissions", BIG, light = true), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = N9.ipx(16) })
                col.addView(text("Each one is optional, but the screens they fill stay empty without them.", SMALL, color = 0xFFC8C8C8.toInt()),
                    LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = N9.ipx(32) })
                permission(col, "Home app", "So the Home key brings you here.", isHome()) { askHome() }
                permission(col, "Notifications", "For Today, the feed, Now Playing and badges.", notificationsAllowed()) {
                    open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }
                permission(col, "Usage access", "So Overview follows apps you open from anywhere.", Apps.hasUsageAccess()) {
                    open(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                }
                page.addView(col, LayoutParams(-1, -2, Gravity.CENTER_VERTICAL).apply { leftMargin = N9.ipx(40); rightMargin = N9.ipx(40) })
                page.addView(button("Continue") { go(Step.END) },
                    LayoutParams(N9.ipx(334), N9.ipx(64), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = home.bottomInset() + N9.ipx(72) })
            }
            Step.END -> {
                corner("Start again") { go(Step.WELCOME) }
                val col = LinearLayout(home).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
                col.addView(text("That's it", BIG, light = true), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = N9.ipx(40) })
                col.addView(text("Shizuku, if you have it, lets Overview match Android's recent apps with live previews: " +
                    "Home settings → Overview. Everything else is in Home settings too.", SMALL), LinearLayout.LayoutParams(-1, -2))
                page.addView(col, LayoutParams(-1, -2, Gravity.CENTER_VERTICAL).apply { leftMargin = N9.ipx(40); rightMargin = N9.ipx(40) })
                page.addView(button("End the tour") { finish() },
                    LayoutParams(N9.ipx(334), N9.ipx(64), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = home.bottomInset() + N9.ipx(72) })
            }
        }
    }

    /** A permission: its name and why, and Allow (blue) or Allowed (the N9's notification green). */
    private fun permission(col: LinearLayout, title: String, why: String, granted: Boolean, ask: () -> Unit) {
        val row = LinearLayout(home).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val texts = LinearLayout(home).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(text(title, 26f, bold = true).apply { gravity = Gravity.START })
        texts.addView(text(why, 20f, color = 0xFFA0A0A0.toInt()).apply { gravity = Gravity.START })
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        if (granted) row.addView(text("Allowed", SMALL, color = 0xFF7FB133.toInt(), bold = true), LinearLayout.LayoutParams(-2, -2).apply { marginStart = N9.ipx(16) })
        else row.addView(button("Allow", ask), LinearLayout.LayoutParams(N9.ipx(132), N9.ipx(52)).apply { marginStart = N9.ipx(16) })
        col.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = N9.ipx(28) })
    }

    private fun open(i: Intent) { runCatching { home.startActivity(i) } }

    private fun isHome(): Boolean =
        home.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)?.activityInfo?.packageName == home.packageName

    private fun askHome() {
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = home.getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME)) {
                @Suppress("DEPRECATION")
                runCatching { home.startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), 0x70) }.onSuccess { return }
            }
        }
        open(Intent(Settings.ACTION_HOME_SETTINGS))
    }

    private fun notificationsAllowed(): Boolean {
        val listener = ComponentName(home, EventsListenerService::class.java).flattenToString()
        return Settings.Secure.getString(home.contentResolver, "enabled_notification_listeners")?.contains(listener) == true
    }
}
