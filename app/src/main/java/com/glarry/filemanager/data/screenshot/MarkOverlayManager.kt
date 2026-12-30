package com.glarry.filemanager.data.screenshot

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.glarry.filemanager.R
import com.glarry.filemanager.core.common.FileActions
import com.glarry.filemanager.core.design.ThemeMode
import com.glarry.filemanager.core.design.ThemePreferences
import com.glarry.filemanager.core.security.FastVault
import java.io.File
import java.util.concurrent.Executors

/**
 * Polished Snap floating overlay popup rendered via WindowManager TYPE_APPLICATION_OVERLAY.
 * Features crisp Material vector icons, animated shredder graphic, spring/overshoot entrance,
 * staggered button pop-in, press-bounce feedback, smooth exit animation, and full actions:
 * Edit, Custom Timer Bell, 45m/2h/3d/Keep, Share & delete, Share, Collection, Pin,
 * Copy text (OCR), Hide (Vault), Note, Scan QR, and PDF export.
 */
object MarkOverlayManager {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var activeOverlay: View? = null
    private var activeCard: View? = null
    private var activeShredder: AnimatedShredderView? = null
    private var activeBellIcon: View? = null
    private var activeBellRunnable: Runnable? = null
    private var windowManager: WindowManager? = null
    private var isDismissing = false

    fun show(context: Context, file: File): Boolean {
        val app = context.applicationContext
        if (!Settings.canDrawOverlays(app)) return false
        ScreenshotMetadataStore.ensureLoaded(app)
        mainHandler.post {
            removeImmediate()
            isDismissing = false
            val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            windowManager = wm
            val (root, card, shredder, bellIcon, animatedActions) = buildOverlayView(app, file)
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_DIM_BEHIND or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.CENTER
                dimAmount = 0.48f
                softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
            }
            runCatching {
                wm.addView(root, params)
                activeOverlay = root
                activeCard = card
                activeShredder = shredder
                activeBellIcon = bellIcon

                // Gentle periodic bell-ring wiggle so the custom timer button feels alive
                val ringRunnable = object : Runnable {
                    override fun run() {
                        val b = activeBellIcon ?: return
                        b.pivotX = b.width * 0.46f
                        b.pivotY = b.height * 0.12f
                        ObjectAnimator.ofFloat(b, View.ROTATION, 0f, -14f, 13f, -9f, 7f, -3f, 0f).apply {
                            duration = 680L
                            interpolator = DecelerateInterpolator()
                            start()
                        }
                        mainHandler.postDelayed(this, 3200L)
                    }
                }
                activeBellRunnable = ringRunnable
                mainHandler.postDelayed(ringRunnable, 650L)

                // 1. Backdrop snappy fade-in
                root.alpha = 0f
                root.animate()
                    .alpha(1f)
                    .setDuration(140)
                    .setInterpolator(DecelerateInterpolator())
                    .start()

                // 2. Card crisp spring-overshoot slide-up entrance
                val liftPx = TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP, 28f, app.resources.displayMetrics
                )
                card.alpha = 0f
                card.scaleX = 0.90f
                card.scaleY = 0.90f
                card.translationY = liftPx
                card.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .translationY(0f)
                    .setDuration(230)
                    .setInterpolator(OvershootInterpolator(1.04f))
                    .start()

                // 3. Crisp rapid staggered pop-in on action buttons
                animatedActions.forEachIndexed { idx, v ->
                    v.alpha = 0f
                    v.scaleX = 0.78f
                    v.scaleY = 0.78f
                    v.translationY = liftPx * 0.2f
                    v.animate()
                        .alpha(1f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .translationY(0f)
                        .setStartDelay(55L + idx * 14L)
                        .setDuration(175)
                        .setInterpolator(OvershootInterpolator(1.1f))
                        .start()
                }
            }.onFailure { err ->
                activeOverlay = null
                activeCard = null
                activeShredder = null
                Toast.makeText(app, "Popup error: ${err.message}", Toast.LENGTH_LONG).show()
            }
        }
        return true
    }

    fun dismiss() {
        val root = activeOverlay ?: return
        if (isDismissing) return
        isDismissing = true
        activeShredder?.stopAnimation()
        val card = activeCard
        if (card != null) {
            card.animate()
                .alpha(0f)
                .scaleX(0.92f)
                .scaleY(0.92f)
                .translationY(28f)
                .setDuration(165)
                .setInterpolator(AccelerateInterpolator())
                .start()
        }
        root.animate()
            .alpha(0f)
            .setDuration(175)
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    removeImmediate()
                    isDismissing = false
                }
            })
            .start()
    }

    private fun removeImmediate() {
        activeBellRunnable?.let { mainHandler.removeCallbacks(it) }
        activeBellRunnable = null
        activeBellIcon = null
        activeShredder?.stopAnimation()
        activeShredder = null
        activeCard = null
        val view = activeOverlay ?: return
        activeOverlay = null
        runCatching { windowManager?.removeViewImmediate(view) }
    }

    private data class OverlayBundle(
        val root: View,
        val card: View,
        val shredder: AnimatedShredderView,
        val bellIcon: View,
        val animatedActions: List<View>
    )

    @SuppressLint("ClickableViewAccessibility")
    private fun attachBounce(view: View) {
        view.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().scaleX(0.91f).scaleY(0.91f).setDuration(85)
                        .setInterpolator(DecelerateInterpolator()).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(180)
                        .setInterpolator(OvershootInterpolator(1.6f)).start()
                }
            }
            false // Preserve click & ripple handling!
        }
    }

    private data class SnapPalette(
        val isDark: Boolean,
        val cardBg: Int,
        val cardBorder: Int,
        val blushPill: Int,
        val primaryBg: Int,
        val primaryFg: Int,
        val bellGradStart: Int,
        val bellGradEnd: Int,
        val bellBorder: Int,
        val bellTint: Int,
        val textDark: Int,
        val textMuted: Int,
        val softTile: Int,
        val circleBg: Int,
        val dangerBg: Int,
        val dangerFg: Int,
        val backdropDim: Float,
        val thumbBg: Int
    )

    private fun resolvePalette(ctx: Context): SnapPalette {
        val mode = ThemePreferences.mode.value
        val sysDark = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        return when {
            mode == ThemeMode.MARK_DARK -> SnapPalette(
                isDark = true,
                cardBg = Color.parseColor("#231D1B"),
                cardBorder = Color.parseColor("#3D322E"),
                blushPill = Color.parseColor("#392F2B"),
                primaryBg = Color.parseColor("#E3C3B9"),
                primaryFg = Color.parseColor("#211A17"),
                bellGradStart = Color.parseColor("#4E2B37"),
                bellGradEnd = Color.parseColor("#3E212B"),
                bellBorder = Color.parseColor("#66E89BAE"),
                bellTint = Color.parseColor("#F7B8C8"),
                textDark = Color.parseColor("#F5ECE8"),
                textMuted = Color.parseColor("#B8A69F"),
                softTile = Color.parseColor("#2F2724"),
                circleBg = Color.parseColor("#342B28"),
                dangerBg = Color.parseColor("#4A2220"),
                dangerFg = Color.parseColor("#FF8A80"),
                backdropDim = 0.62f,
                thumbBg = Color.parseColor("#181312")
            )
            mode == ThemeMode.AMOLED -> SnapPalette(
                isDark = true,
                cardBg = Color.parseColor("#0D0F12"),
                cardBorder = Color.parseColor("#262B33"),
                blushPill = Color.parseColor("#1C2128"),
                primaryBg = Color.parseColor("#3B82F6"),
                primaryFg = Color.WHITE,
                bellGradStart = Color.parseColor("#2D1E2F"),
                bellGradEnd = Color.parseColor("#221624"),
                bellBorder = Color.parseColor("#55C084FC"),
                bellTint = Color.parseColor("#E9B4FA"),
                textDark = Color.parseColor("#F1F5F9"),
                textMuted = Color.parseColor("#94A3B8"),
                softTile = Color.parseColor("#161A20"),
                circleBg = Color.parseColor("#1B2028"),
                dangerBg = Color.parseColor("#3A1616"),
                dangerFg = Color.parseColor("#FF7A72"),
                backdropDim = 0.70f,
                thumbBg = Color.parseColor("#050608")
            )
            mode == ThemeMode.DARK || (mode == ThemeMode.SYSTEM && sysDark) -> SnapPalette(
                isDark = true,
                cardBg = Color.parseColor("#1B1F26"),
                cardBorder = Color.parseColor("#2E3540"),
                blushPill = Color.parseColor("#272E3A"),
                primaryBg = Color.parseColor("#3B82F6"),
                primaryFg = Color.WHITE,
                bellGradStart = Color.parseColor("#382332"),
                bellGradEnd = Color.parseColor("#2B1B27"),
                bellBorder = Color.parseColor("#55F472B6"),
                bellTint = Color.parseColor("#F9A8D4"),
                textDark = Color.parseColor("#F1F5F9"),
                textMuted = Color.parseColor("#9BA6B8"),
                softTile = Color.parseColor("#232933"),
                circleBg = Color.parseColor("#272E38"),
                dangerBg = Color.parseColor("#3E1B1A"),
                dangerFg = Color.parseColor("#FF8A80"),
                backdropDim = 0.62f,
                thumbBg = Color.parseColor("#12151A")
            )
            mode == ThemeMode.MARK_LIGHT -> SnapPalette(
                isDark = false,
                cardBg = Color.parseColor("#FAF4F2"),
                cardBorder = Color.parseColor("#225A4540"),
                blushPill = Color.parseColor("#F6E0DB"),
                primaryBg = Color.parseColor("#5A4540"),
                primaryFg = Color.WHITE,
                bellGradStart = Color.parseColor("#FCE0E6"),
                bellGradEnd = Color.parseColor("#F7C8D4"),
                bellBorder = Color.parseColor("#44C97D92"),
                bellTint = Color.parseColor("#8A3A52"),
                textDark = Color.parseColor("#2C2220"),
                textMuted = Color.parseColor("#6E5D58"),
                softTile = Color.parseColor("#F2EAE8"),
                circleBg = Color.parseColor("#FFFFFF"),
                dangerBg = Color.parseColor("#F8DFDD"),
                dangerFg = Color.parseColor("#B9433D"),
                backdropDim = 0.48f,
                thumbBg = Color.parseColor("#2B2523")
            )
            else -> SnapPalette(
                isDark = false,
                cardBg = Color.parseColor("#FFFFFF"),
                cardBorder = Color.parseColor("#1A0F172A"),
                blushPill = Color.parseColor("#EAF1FF"),
                primaryBg = Color.parseColor("#2563EB"),
                primaryFg = Color.WHITE,
                bellGradStart = Color.parseColor("#FCE4EC"),
                bellGradEnd = Color.parseColor("#F8BBD0"),
                bellBorder = Color.parseColor("#44EC407A"),
                bellTint = Color.parseColor("#9C2754"),
                textDark = Color.parseColor("#0F172A"),
                textMuted = Color.parseColor("#64748B"),
                softTile = Color.parseColor("#F1F5F9"),
                circleBg = Color.parseColor("#F8FAFC"),
                dangerBg = Color.parseColor("#FEE2E2"),
                dangerFg = Color.parseColor("#B91C1C"),
                backdropDim = 0.46f,
                thumbBg = Color.parseColor("#1E293B")
            )
        }
    }

    private fun buildOverlayView(ctx: Context, initialFile: File): OverlayBundle {
        var currentFile = initialFile
        val animatedActions = mutableListOf<View>()
        val pal = resolvePalette(ctx)

        fun dp(v: Int) = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), ctx.resources.displayMetrics
        ).toInt()

        fun rounded(color: Int, radiusDp: Int): GradientDrawable = GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
        }

        fun ripple(color: Int, radiusDp: Int, rippleColor: Int = if (pal.isDark) Color.parseColor("#2AFFFFFF") else Color.parseColor("#1A5A4540")): RippleDrawable =
            RippleDrawable(ColorStateList.valueOf(rippleColor), rounded(color, radiusDp), rounded(color, radiusDp))

        fun vectorIcon(resId: Int, tint: Int): ImageView = ImageView(ctx).apply {
            setImageResource(resId)
            setColorFilter(tint)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }

        val cardBg = pal.cardBg
        val blushPill = pal.blushPill
        val cocoaPrimary = pal.primaryBg
        val textDark = pal.textDark
        val textMuted = pal.textMuted
        val softTile = pal.softTile
        val circleBg = pal.circleBg
        val dangerBg = pal.dangerBg
        val dangerFg = pal.dangerFg

        val backdrop = object : FrameLayout(ctx) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    dismiss()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            isFocusableInTouchMode = true
            requestFocus()
            setBackgroundColor(Color.parseColor("#2A000000"))
            setOnClickListener { dismiss() }
        }

        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(cardBg)
                cornerRadius = dp(30).toFloat()
                setStroke(dp(1), pal.cardBorder)
            }
            elevation = dp(20).toFloat()
            setPadding(dp(18), dp(18), dp(18), dp(16))
            isClickable = true
            isFocusable = true
        }

        // Dynamic inline panel with smooth expand/fade animation
        val inlinePanel = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(softTile, 18)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            visibility = View.GONE
        }

        fun showInline(builder: (LinearLayout) -> Unit) {
            inlinePanel.removeAllViews()
            builder(inlinePanel)
            inlinePanel.visibility = View.VISIBLE
            inlinePanel.alpha = 0f
            inlinePanel.translationY = -dp(6).toFloat()
            inlinePanel.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(200)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }

        fun hideInline() {
            val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(inlinePanel.windowToken, 0)
            inlinePanel.animate()
                .alpha(0f)
                .translationY(-dp(4).toFloat())
                .setDuration(140)
                .setListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        inlinePanel.visibility = View.GONE
                        inlinePanel.removeAllViews()
                    }
                })
                .start()
        }

        fun makeSmallChip(label: String, bg: Int, fg: Int, onClick: () -> Unit): TextView =
            TextView(ctx).apply {
                text = label
                textSize = 12f
                setTextColor(fg)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                background = ripple(bg, 16)
                setPadding(dp(12), dp(7), dp(12), dp(7))
                setOnClickListener { onClick() }
                attachBounce(this)
            }

        // ---- Top Row: Screenshot Preview (with Edit) + Title + Bell + Animated Shredder + 2x2 Pills ----
        val topRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val thumbFrame = FrameLayout(ctx).apply {
            background = rounded(pal.thumbBg, 22)
            clipToOutline = true
            elevation = dp(4).toFloat()
            setOnClickListener {
                dismiss()
                runCatching { FileActions.open(ctx, currentFile) }
            }
            attachBounce(this)
        }
        val thumbView = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            alpha = 0f
        }
        thumbFrame.addView(thumbView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val editBtn = FrameLayout(ctx).apply {
            background = ripple(Color.parseColor("#B83B2E2A"), 16, Color.parseColor("#44FFFFFF")).also {
                val stroke = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#B83B2E2A"))
                    setStroke(dp(1), Color.parseColor("#55FFFFFF"))
                }
                this.foreground = null
                this.background = RippleDrawable(ColorStateList.valueOf(Color.parseColor("#44FFFFFF")), stroke, stroke)
            }
            elevation = dp(3).toFloat()
            setOnClickListener {
                dismiss()
                runCatching { FileActions.editImage(ctx, currentFile) }
            }
            attachBounce(this)
        }
        editBtn.addView(
            vectorIcon(R.drawable.ic_snap_edit, Color.WHITE),
            FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER)
        )
        thumbFrame.addView(
            editBtn,
            FrameLayout.LayoutParams(dp(29), dp(29), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(8); marginEnd = dp(8)
            }
        )

        topRow.addView(thumbFrame, LinearLayout.LayoutParams(dp(116), dp(228)))

        io.execute {
            val bmp = runCatching {
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = 6
                    inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
                }
                BitmapFactory.decodeFile(currentFile.absolutePath, opts)
            }.getOrNull()
            if (bmp != null) {
                mainHandler.post {
                    thumbView.setImageBitmap(bmp)
                    thumbView.animate().alpha(1f).setDuration(120).start()
                }
            }
        }

        val rightCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, 0, 0)
        }

        val titleRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(
            TextView(ctx).apply {
                text = "Snap"
                textSize = 25f
                setTextColor(textDark)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                letterSpacing = -0.02f
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        val bellIconView = vectorIcon(R.drawable.ic_snap_bell, pal.bellTint)
        val bellDrawable = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            colors = intArrayOf(pal.bellGradStart, pal.bellGradEnd)
            orientation = GradientDrawable.Orientation.TL_BR
            setStroke(dp(1), pal.bellBorder)
        }
        val bellBtn = FrameLayout(ctx).apply {
            background = RippleDrawable(ColorStateList.valueOf(pal.bellBorder), bellDrawable, bellDrawable)
            elevation = dp(2).toFloat()
            setOnClickListener {
                // Play a crisp celebratory bell ring when tapped!
                bellIconView.pivotX = bellIconView.width * 0.46f
                bellIconView.pivotY = bellIconView.height * 0.12f
                ObjectAnimator.ofFloat(bellIconView, View.ROTATION, 0f, -18f, 16f, -12f, 9f, -4f, 0f).apply {
                    duration = 560L
                    interpolator = DecelerateInterpolator()
                    start()
                }
                showInline { panel ->
                    panel.addView(TextView(ctx).apply {
                        text = "Custom auto-delete timer"
                        textSize = 12.5f
                        setTextColor(textDark)
                        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                        setPadding(0, 0, 0, dp(8))
                    })
                    val scroll = HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false }
                    val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
                    listOf("15m" to 15, "1h" to 60, "6h" to 360, "1d" to 1440, "7d" to 10080).forEach { (lbl, mins) ->
                        row.addView(
                            makeSmallChip(lbl, blushPill, textDark) {
                                ScreenshotAutoDeleteManager.scheduleDelete(ctx, currentFile, mins)
                                Toast.makeText(ctx, "Will delete in $lbl", Toast.LENGTH_SHORT).show()
                                dismiss()
                            },
                            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                                marginEnd = dp(6)
                            }
                        )
                    }
                    row.addView(
                        makeSmallChip("Delete now", dangerBg, dangerFg) {
                            ScreenshotAutoDeleteManager.deleteNow(ctx, currentFile.absolutePath)
                            Toast.makeText(ctx, "Screenshot deleted", Toast.LENGTH_SHORT).show()
                            dismiss()
                        },
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            marginEnd = dp(6)
                        }
                    )
                    row.addView(makeSmallChip("Close", circleBg, textMuted) { hideInline() })
                    scroll.addView(row)
                    panel.addView(scroll)
                }
            }
            attachBounce(this)
        }
        bellBtn.addView(
            bellIconView,
            FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER)
        )
        titleRow.addView(bellBtn, LinearLayout.LayoutParams(dp(40), dp(40)))
        rightCol.addView(titleRow)

        rightCol.addView(TextView(ctx).apply {
            text = "Delete this screenshot after"
            textSize = 12.8f
            setTextColor(textMuted)
            setPadding(0, dp(2), 0, dp(4))
        })

        // Studio-grade animated shredder graphic
        val shredderView = AnimatedShredderView(ctx, pal.isDark)
        rightCol.addView(
            shredderView,
            LinearLayout.LayoutParams(dp(116), dp(66)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(2)
                bottomMargin = dp(6)
            }
        )

        fun makePill(label: String, bg: Int, fg: Int, onClick: () -> Unit): TextView =
            TextView(ctx).apply {
                text = label
                textSize = 13f
                setTextColor(fg)
                gravity = Gravity.CENTER
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                background = ripple(bg, 22)
                setOnClickListener { onClick() }
                attachBounce(this)
            }

        val slots = ScreenshotAutoDeleteManager.timerSlots.value
        val slot0 = slots.getOrNull(0) ?: TimerSlot(45, TimerUnit.MINUTES)
        val slot1 = slots.getOrNull(1) ?: TimerSlot(2, TimerUnit.HOURS)
        val slot2 = slots.getOrNull(2) ?: TimerSlot(3, TimerUnit.DAYS)

        val row1 = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val p45 = makePill(slot0.pillLabel(), blushPill, textDark) {
            ScreenshotAutoDeleteManager.scheduleDelete(ctx, currentFile, slot0.toMinutes())
            Toast.makeText(ctx, "Will delete in ${slot0.fullLabel()}", Toast.LENGTH_SHORT).show()
            dismiss()
        }
        val p2h = makePill(slot1.pillLabel(), blushPill, textDark) {
            ScreenshotAutoDeleteManager.scheduleDelete(ctx, currentFile, slot1.toMinutes())
            Toast.makeText(ctx, "Will delete in ${slot1.fullLabel()}", Toast.LENGTH_SHORT).show()
            dismiss()
        }
        row1.addView(p45, LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(8) })
        row1.addView(p2h, LinearLayout.LayoutParams(0, dp(42), 1f))
        rightCol.addView(row1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(8)
        })

        val row2 = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val p3d = makePill(slot2.pillLabel(), blushPill, textDark) {
            ScreenshotAutoDeleteManager.scheduleDelete(ctx, currentFile, slot2.toMinutes())
            Toast.makeText(ctx, "Will delete in ${slot2.fullLabel()}", Toast.LENGTH_SHORT).show()
            dismiss()
        }
        val pKeep = makePill("Keep", cocoaPrimary, pal.primaryFg) {
            ScreenshotAutoDeleteManager.keep(ctx, currentFile.absolutePath)
            Toast.makeText(ctx, "Screenshot kept", Toast.LENGTH_SHORT).show()
            dismiss()
        }
        row2.addView(p3d, LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(8) })
        row2.addView(pKeep, LinearLayout.LayoutParams(0, dp(42), 1f))
        rightCol.addView(row2)

        topRow.addView(rightCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(topRow)

        // Crisp Material-vector circle action helper
        fun makeCircleAction(
            iconRes: Int,
            label: String,
            bg: Int = circleBg,
            tint: Int = textDark,
            onClick: () -> Unit
        ): Pair<LinearLayout, Triple<FrameLayout, ImageView, TextView>> {
            val col = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setOnClickListener { onClick() }
                attachBounce(this)
            }
            val circle = FrameLayout(ctx).apply {
                background = ripple(bg, 23)
                elevation = dp(1).toFloat()
            }
            val icon = vectorIcon(iconRes, tint)
            circle.addView(icon, FrameLayout.LayoutParams(dp(21), dp(21), Gravity.CENTER))
            col.addView(circle, LinearLayout.LayoutParams(dp(46), dp(46)))
            val tv = TextView(ctx).apply {
                text = label
                textSize = 11f
                setTextColor(textDark)
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(0, dp(5), 0, 0)
            }
            col.addView(tv)
            animatedActions.add(col)
            return col to Triple(circle, icon, tv)
        }

        // ---- Middle Row: Share & delete (1h) + Share + Collection + Pin ----
        val midRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(16), 0, 0)
        }

        val shareDeleteTile = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ripple(circleBg, 20)
            elevation = dp(1).toFloat()
            setPadding(dp(10), dp(13), dp(10), dp(13))
            setOnClickListener {
                ScreenshotAutoDeleteManager.scheduleDelete(ctx, currentFile, 60)
                dismiss()
                runCatching { FileActions.share(ctx, listOf(currentFile)) }
                Toast.makeText(ctx, "Shared — deletes in 1 hour", Toast.LENGTH_SHORT).show()
            }
            attachBounce(this)
        }
        shareDeleteTile.addView(
            vectorIcon(R.drawable.ic_snap_auto_delete, textDark),
            LinearLayout.LayoutParams(dp(19), dp(19)).apply { marginEnd = dp(7) }
        )
        val sdTextCol = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        sdTextCol.addView(TextView(ctx).apply {
            text = "Share & delete"
            textSize = 11.8f
            setTextColor(textDark)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            maxLines = 1
        })
        sdTextCol.addView(TextView(ctx).apply {
            text = "Deletes in 1 hr"
            textSize = 10.5f
            setTextColor(textMuted)
            maxLines = 1
        })
        shareDeleteTile.addView(sdTextCol)
        animatedActions.add(shareDeleteTile)
        midRow.addView(shareDeleteTile, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.85f).apply { marginEnd = dp(6) })

        val (shareCol, _) = makeCircleAction(R.drawable.ic_snap_share, "Share") {
            dismiss()
            runCatching { FileActions.share(ctx, listOf(currentFile)) }
        }
        midRow.addView(shareCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.72f))

        val (collectionCol, _) = makeCircleAction(R.drawable.ic_snap_collection, "Collection") {
            showInline { panel ->
                panel.addView(TextView(ctx).apply {
                    text = "Move to collection"
                    textSize = 12.5f
                    setTextColor(textDark)
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    setPadding(0, 0, 0, dp(8))
                })
                val scroll = HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false }
                val chips = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
                ScreenshotMetadataStore.collections.value.forEach { name ->
                    chips.addView(
                        makeSmallChip(name, blushPill, textDark) {
                            io.execute {
                                val res = ScreenshotMetadataStore.moveToCollection(ctx, currentFile, name)
                                mainHandler.post {
                                    res.onSuccess { moved ->
                                        currentFile = moved
                                        Toast.makeText(ctx, "Saved to \"$name\"", Toast.LENGTH_SHORT).show()
                                        hideInline()
                                    }.onFailure { err ->
                                        Toast.makeText(ctx, "Failed: ${err.message}", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        },
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            marginEnd = dp(6)
                        }
                    )
                }
                chips.addView(makeSmallChip("Cancel", circleBg, textMuted) { hideInline() })
                scroll.addView(chips)
                panel.addView(scroll)
            }
        }
        midRow.addView(collectionCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.85f))

        var isPinned = ScreenshotMetadataStore.isPinned(ctx, currentFile.absolutePath)
        lateinit var pinTriple: Triple<FrameLayout, ImageView, TextView>
        val (pinCol, pt) = makeCircleAction(
            R.drawable.ic_snap_pin,
            if (isPinned) "Pinned" else "Pin",
            bg = if (isPinned) cocoaPrimary else circleBg,
            tint = if (isPinned) pal.primaryFg else textDark
        ) {
            isPinned = ScreenshotMetadataStore.togglePin(ctx, currentFile.absolutePath)
            pinTriple.first.background = ripple(if (isPinned) cocoaPrimary else circleBg, 23)
            pinTriple.second.setColorFilter(if (isPinned) pal.primaryFg else textDark)
            pinTriple.third.text = if (isPinned) "Pinned" else "Pin"
            Toast.makeText(ctx, if (isPinned) "Pinned (won't auto-delete)" else "Unpinned", Toast.LENGTH_SHORT).show()
        }
        pinTriple = pt
        midRow.addView(pinCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.68f))

        card.addView(midRow)

        // ---- Action Row 3: Copy text | Hide | Note | Scan QR | PDF ----
        val toolRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(14), 0, 0)
        }

        val (ocrCol, _) = makeCircleAction(R.drawable.ic_snap_copy_text, "Copy text") {
            Toast.makeText(ctx, "Reading text…", Toast.LENGTH_SHORT).show()
            ScreenshotTools.extractTextOcr(currentFile) { res ->
                mainHandler.post {
                    res.onSuccess { ocrText ->
                        ScreenshotMetadataStore.setOcrText(ctx, currentFile.absolutePath, ocrText)
                        ScreenshotTools.copyToClipboard(ctx, "Screenshot text", ocrText)
                        Toast.makeText(ctx, "Copied text!", Toast.LENGTH_SHORT).show()
                        showInline { panel ->
                            panel.addView(TextView(ctx).apply {
                                text = "Text copied to clipboard"
                                textSize = 12f
                                setTextColor(cocoaPrimary)
                                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                            })
                            panel.addView(TextView(ctx).apply {
                                text = ocrText.take(260) + if (ocrText.length > 260) "…" else ""
                                textSize = 12f
                                setTextColor(textDark)
                                maxLines = 4
                                setPadding(0, dp(4), 0, dp(6))
                            })
                            panel.addView(makeSmallChip("Close", circleBg, textMuted) { hideInline() })
                        }
                    }.onFailure { err ->
                        Toast.makeText(ctx, err.message ?: "OCR unavailable", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
        toolRow.addView(ocrCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val (hideCol, _) = makeCircleAction(R.drawable.ic_snap_lock, "Hide") {
            io.execute {
                val res = FastVault.moveToVault(ctx, currentFile)
                mainHandler.post {
                    Toast.makeText(ctx, if (res.isSuccess) "Hidden in Private Vault!" else "Vault failed", Toast.LENGTH_SHORT).show()
                }
            }
            dismiss()
        }
        toolRow.addView(hideCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val (noteCol, _) = makeCircleAction(R.drawable.ic_snap_note, "Note") {
            val existing = ScreenshotMetadataStore.getNote(ctx, currentFile.absolutePath)
            showInline { panel ->
                panel.addView(TextView(ctx).apply {
                    text = "Note for this screenshot"
                    textSize = 12.5f
                    setTextColor(textDark)
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    setPadding(0, 0, 0, dp(6))
                })
                val input = EditText(ctx).apply {
                    setText(existing)
                    hint = "Add a quick reminder or context…"
                    setTextColor(textDark)
                    setHintTextColor(textMuted)
                    textSize = 13f
                    background = rounded(circleBg, 14)
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    maxLines = 3
                }
                panel.addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                val btns = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.END
                    setPadding(0, dp(8), 0, 0)
                }
                btns.addView(
                    makeSmallChip("Cancel", circleBg, textMuted) { hideInline() },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) }
                )
                btns.addView(makeSmallChip("Save Note", cocoaPrimary, pal.primaryFg) {
                    ScreenshotMetadataStore.setNote(ctx, currentFile.absolutePath, input.text.toString())
                    Toast.makeText(ctx, "Note saved!", Toast.LENGTH_SHORT).show()
                    hideInline()
                })
                panel.addView(btns)
                input.requestFocus()
            }
        }
        toolRow.addView(noteCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val (qrCol, _) = makeCircleAction(R.drawable.ic_snap_qr, "Scan QR") {
            io.execute {
                val res = ScreenshotTools.scanQrCode(currentFile)
                mainHandler.post {
                    res.onSuccess { decoded ->
                        showInline { panel ->
                            panel.addView(TextView(ctx).apply {
                                text = "QR / Barcode found"
                                textSize = 12f
                                setTextColor(cocoaPrimary)
                                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                            })
                            panel.addView(TextView(ctx).apply {
                                text = decoded
                                textSize = 12.5f
                                setTextColor(textDark)
                                maxLines = 3
                                setPadding(0, dp(4), 0, dp(8))
                            })
                            val btns = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
                            btns.addView(
                                makeSmallChip("Copy", blushPill, textDark) {
                                    ScreenshotTools.copyToClipboard(ctx, "QR code", decoded)
                                    Toast.makeText(ctx, "Copied!", Toast.LENGTH_SHORT).show()
                                },
                                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) }
                            )
                            if (decoded.startsWith("http://", true) || decoded.startsWith("https://", true) || decoded.startsWith("upi://", true)) {
                                btns.addView(
                                    makeSmallChip("Open", cocoaPrimary, pal.primaryFg) {
                                        dismiss()
                                        runCatching {
                                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(decoded)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                        }
                                    },
                                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) }
                                )
                            }
                            btns.addView(makeSmallChip("Close", circleBg, textMuted) { hideInline() })
                            panel.addView(btns)
                        }
                    }.onFailure { err ->
                        Toast.makeText(ctx, err.message ?: "No QR found", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
        toolRow.addView(qrCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val (pdfCol, _) = makeCircleAction(R.drawable.ic_snap_pdf, "PDF") {
            io.execute {
                val res = ScreenshotTools.exportToPdf(ctx, currentFile)
                mainHandler.post {
                    res.onSuccess { pdf ->
                        Toast.makeText(ctx, "Saved PDF: ${pdf.name}", Toast.LENGTH_SHORT).show()
                        showInline { panel ->
                            panel.addView(TextView(ctx).apply {
                                text = "Saved to Documents/CLOUD_PDFs/${pdf.name}"
                                textSize = 12f
                                setTextColor(textDark)
                                setPadding(0, 0, 0, dp(8))
                            })
                            val btns = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
                            btns.addView(
                                makeSmallChip("Open PDF", cocoaPrimary, pal.primaryFg) {
                                    dismiss()
                                    runCatching { FileActions.open(ctx, pdf) }
                                },
                                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) }
                            )
                            btns.addView(
                                makeSmallChip("Share PDF", blushPill, textDark) {
                                    dismiss()
                                    runCatching { FileActions.share(ctx, listOf(pdf)) }
                                },
                                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) }
                            )
                            btns.addView(makeSmallChip("Close", circleBg, textMuted) { hideInline() })
                            panel.addView(btns)
                        }
                    }.onFailure { err ->
                        Toast.makeText(ctx, "PDF error: ${err.message}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
        toolRow.addView(pdfCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        card.addView(toolRow)

        card.addView(
            inlinePanel,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(12)
            }
        )

        val cardParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        ).apply {
            marginStart = dp(16)
            marginEnd = dp(16)
        }
        backdrop.addView(card, cardParams)
        return OverlayBundle(backdrop, card, shredderView, bellIconView, animatedActions)
    }
}

/**
 * Dimensional, studio-grade animated shredder graphic:
 *  - Crisp mini-screenshot card with header & fake UI lines feeding smoothly into the intake slot
 *  - Gradient metallic body with top bevel highlight, dark throat & chamfered side trim
 *  - Three gently pulsing status LEDs (mint, soft amber, coral wave)
 *  - Gently fluttering curved paper strips emerging below and fading softly
 *  - Subtle soft shadow anchoring the shredder cleanly onto the card surface
 */
private class AnimatedShredderView(context: Context, private val isDark: Boolean = false) : View(context) {
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDark) Color.parseColor("#35000000") else Color.parseColor("#18362B28")
    }
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bevelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDark) Color.parseColor("#2AFFFFFF") else Color.parseColor("#3BFFFFFF")
    }
    private val lowerTrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2A000000") }
    private val intakePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#303E47") }
    private val outputSlotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#253139") }
    private val paperPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDark) Color.parseColor("#E6DDD9") else Color.parseColor("#FFFFFF")
    }
    private val paperBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDark) Color.parseColor("#7A6B66") else Color.parseColor("#D5C9C5")
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDark) Color.parseColor("#B59E97") else Color.parseColor("#DFC7C1")
    }
    private val accentBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDark) Color.parseColor("#DE9B92") else Color.parseColor("#F0B8B0")
    }
    private val stripPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ledPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stripPath = Path()

    private var phase = 0f
    private val animator: ValueAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1900L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            invalidate()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        bodyPaint.shader = LinearGradient(
            0f, h * 0.28f, 0f, h * 0.69f,
            intArrayOf(Color.parseColor("#7D95A3"), Color.parseColor("#5F7582"), Color.parseColor("#4B5F6B")),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!animator.isStarted) animator.start()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    fun stopAnimation() {
        animator.cancel()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()

        // 1. Soft grounding shadow below strips
        canvas.drawOval(RectF(w * 0.14f, h * 0.89f, w * 0.86f, h * 0.99f), shadowPaint)

        // 2. Mini-screenshot paper sheet feeding smoothly downward into top intake
        val feedY = phase * (h * 0.18f)
        val paperL = w * 0.25f
        val paperR = w * 0.75f
        val paperT = (h * 0.02f) + feedY
        val paperB = (h * 0.42f) + feedY
        val paperRect = RectF(paperL, paperT, paperR, paperB)
        val sheetAlpha = (if (phase > 0.82f) ((1f - phase) / 0.18f * 255f) else 255f).toInt().coerceIn(0, 255)

        paperPaint.alpha = sheetAlpha
        paperBorderPaint.alpha = (sheetAlpha * 0.7f).toInt()
        linePaint.alpha = sheetAlpha
        accentBarPaint.alpha = sheetAlpha

        canvas.save()
        canvas.clipRect(0f, 0f, w, h * 0.36f)
        canvas.drawRoundRect(paperRect, 8f, 8f, paperPaint)
        canvas.drawRoundRect(paperRect, 8f, 8f, paperBorderPaint)
        // Mini header + content lines inside screenshot sheet
        canvas.drawRoundRect(RectF(paperL + w * 0.06f, paperT + h * 0.055f, paperL + w * 0.24f, paperT + h * 0.105f), 4f, 4f, accentBarPaint)
        canvas.drawRoundRect(RectF(paperL + w * 0.06f, paperT + h * 0.14f, paperR - w * 0.08f, paperT + h * 0.175f), 3f, 3f, linePaint)
        canvas.drawRoundRect(RectF(paperL + w * 0.06f, paperT + h * 0.205f, paperR - w * 0.16f, paperT + h * 0.24f), 3f, 3f, linePaint)
        canvas.drawRoundRect(RectF(paperL + w * 0.06f, paperT + h * 0.27f, paperR - w * 0.12f, paperT + h * 0.305f), 3f, 3f, linePaint)
        canvas.restore()

        // 3. Curved fluttering shredded paper strips emerging underneath
        val stripCount = 7
        val totalStripWidth = w * 0.50f
        val startX = w * 0.25f
        val slotStep = totalStripWidth / stripCount
        val stripW = slotStep * 0.68f
        for (i in 0 until stripCount) {
            val sp = (phase + i * 0.14f) % 1f
            val sx = startX + i * slotStep + (slotStep - stripW) * 0.5f
            val topY = h * 0.62f
            val len = h * (0.16f + sp * 0.20f)
            val sway = kotlin.math.sin((phase * 2f * Math.PI) + i * 0.9f).toFloat() * (w * 0.018f) * (0.4f + sp)
            val alpha = ((1f - sp * 0.58f) * 255f).toInt().coerceIn(60, 245)

            stripPath.reset()
            stripPath.moveTo(sx, topY)
            stripPath.quadTo(sx + sway * 0.5f, topY + len * 0.55f, sx + sway, topY + len)
            stripPath.lineTo(sx + stripW + sway, topY + len)
            stripPath.quadTo(sx + stripW + sway * 0.5f, topY + len * 0.55f, sx + stripW, topY)
            stripPath.close()

            stripPaint.color = if (isDark) {
                if (i % 2 == 0) Color.parseColor("#E6DDD9") else Color.parseColor("#C9BCB7")
            } else {
                if (i % 2 == 0) Color.WHITE else Color.parseColor("#EFE4E0")
            }
            stripPaint.alpha = alpha
            canvas.drawPath(stripPath, stripPaint)
        }

        // 4. Dimensional shredder chassis
        val bodyRect = RectF(w * 0.09f, h * 0.29f, w * 0.91f, h * 0.69f)
        canvas.drawRoundRect(bodyRect, 16f, 16f, bodyPaint)

        // Subtle top intake groove
        canvas.drawRoundRect(RectF(w * 0.20f, h * 0.305f, w * 0.80f, h * 0.355f), 6f, 6f, intakePaint)

        // Top gloss bevel highlight
        canvas.drawRoundRect(RectF(w * 0.13f, h * 0.31f, w * 0.87f, h * 0.33f), 4f, 4f, bevelPaint)

        // Subtle lower rim edge shadow
        canvas.drawRoundRect(RectF(w * 0.12f, h * 0.65f, w * 0.88f, h * 0.682f), 6f, 6f, lowerTrimPaint)

        // Front output throat slot
        canvas.drawRoundRect(RectF(w * 0.19f, h * 0.54f, w * 0.81f, h * 0.618f), 7f, 7f, outputSlotPaint)

        // Small decorative vent lines on left
        val ventPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#441E282E")
            strokeWidth = 2.6f
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawLine(w * 0.16f, h * 0.425f, w * 0.24f, h * 0.425f, ventPaint)
        canvas.drawLine(w * 0.16f, h * 0.47f, w * 0.22f, h * 0.47f, ventPaint)

        // 3 sequential pulsing LED dots on right (mint -> amber -> coral glow wave)
        val ledColors = intArrayOf(
            Color.parseColor("#A7E8BE"),
            Color.parseColor("#FFE09B"),
            Color.parseColor("#F9B2B2")
        )
        for (i in 0..2) {
            val wave = 0.5f + 0.5f * kotlin.math.sin((phase * 2f * Math.PI) - i * 0.9f).toFloat()
            val cx = w * (0.70f + i * 0.068f)
            val cy = h * 0.435f
            ledPaint.color = ledColors[i]
            ledPaint.alpha = (wave * 95f).toInt()
            canvas.drawCircle(cx, cy, h * 0.056f, ledPaint)
            ledPaint.alpha = (165 + wave * 90).toInt().coerceIn(0, 255)
            canvas.drawCircle(cx, cy, h * 0.032f, ledPaint)
        }
    }
}
