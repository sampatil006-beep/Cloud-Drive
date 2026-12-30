package com.glarry.filemanager.data.screenshot

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.glarry.filemanager.core.common.FileActions
import com.glarry.filemanager.core.security.FastVault
import java.io.File
import java.util.concurrent.Executors

/**
 * True Mark-style floating overlay popup rendered directly via WindowManager TYPE_APPLICATION_OVERLAY.
 * Unlike startActivity(), this is never blocked by Android 14/15/16 background activity launch rules
 * and floats smoothly over any app immediately after a screenshot is taken.
 */
object MarkOverlayManager {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var activeOverlay: View? = null
    private var windowManager: WindowManager? = null

    fun show(context: Context, file: File): Boolean {
        val app = context.applicationContext
        if (!Settings.canDrawOverlays(app)) return false
        mainHandler.post {
            dismiss()
            val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            windowManager = wm
            val root = buildOverlayView(app, file)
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
            }
            runCatching {
                wm.addView(root, params)
                activeOverlay = root
                root.alpha = 0f
                root.scaleX = 0.94f
                root.scaleY = 0.94f
                root.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200).start()
            }.onFailure { err ->
                activeOverlay = null
                Toast.makeText(app, "Popup error: ${err.message}", Toast.LENGTH_LONG).show()
            }
        }
        return true
    }

    fun dismiss() {
        val view = activeOverlay ?: return
        activeOverlay = null
        runCatching { windowManager?.removeViewImmediate(view) }
    }

    private fun buildOverlayView(ctx: Context, file: File): View {
        fun dp(v: Int) = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), ctx.resources.displayMetrics
        ).toInt()

        fun rounded(color: Int, radiusDp: Int): GradientDrawable = GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
        }

        fun ripple(color: Int, radiusDp: Int, rippleColor: Int = Color.parseColor("#22000000")): RippleDrawable =
            RippleDrawable(ColorStateList.valueOf(rippleColor), rounded(color, radiusDp), rounded(color, radiusDp))

        val cardBg = Color.parseColor("#FAF4F2")
        val blushPill = Color.parseColor("#F6E0DB")
        val cocoaPrimary = Color.parseColor("#5A4540")
        val textDark = Color.parseColor("#2C2220")
        val textMuted = Color.parseColor("#6E5D58")
        val softTile = Color.parseColor("#F2E8E5")
        val dangerBg = Color.parseColor("#F8DFDD")
        val dangerFg = Color.parseColor("#B9433D")

        // Full-screen backdrop container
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
            setBackgroundColor(Color.parseColor("#33000000"))
            setOnClickListener { dismiss() }
        }

        // Main rounded Mark card
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(cardBg, 30)
            elevation = dp(18).toFloat()
            setPadding(dp(18), dp(18), dp(18), dp(16))
            isClickable = true
            isFocusable = true
        }

        // ---- Top Row: Screenshot Preview + Title + 2x2 Timer Pills ----
        val topRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val thumbFrame = FrameLayout(ctx).apply {
            background = rounded(Color.parseColor("#2B2523"), 22)
            clipToOutline = true
            setOnClickListener {
                dismiss()
                runCatching { FileActions.open(ctx, file) }
            }
        }
        val thumbView = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        thumbFrame.addView(thumbView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        topRow.addView(thumbFrame, LinearLayout.LayoutParams(dp(112), dp(200)))

        // Load thumbnail async
        io.execute {
            val bmp = runCatching {
                val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                BitmapFactory.decodeFile(file.absolutePath, opts)
            }.getOrNull()
            if (bmp != null) {
                mainHandler.post { thumbView.setImageBitmap(bmp) }
            }
        }

        val rightCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, 0, 0)
        }

        rightCol.addView(TextView(ctx).apply {
            text = "Mark"
            textSize = 24f
            setTextColor(textDark)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        })
        rightCol.addView(TextView(ctx).apply {
            text = "Delete this screenshot after"
            textSize = 13f
            setTextColor(textMuted)
            setPadding(0, dp(2), 0, dp(14))
        })

        fun makePill(label: String, bg: Int, fg: Int, onClick: () -> Unit): TextView =
            TextView(ctx).apply {
                text = label
                textSize = 13.5f
                setTextColor(fg)
                gravity = Gravity.CENTER
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                background = ripple(bg, 22)
                setOnClickListener { onClick() }
            }

        val row1 = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        row1.addView(
            makePill("45 mins", blushPill, textDark) {
                ScreenshotAutoDeleteManager.scheduleDelete(ctx, file, 45)
                Toast.makeText(ctx, "Will delete in 45 min", Toast.LENGTH_SHORT).show()
                dismiss()
            },
            LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(8) }
        )
        row1.addView(
            makePill("2 hours", blushPill, textDark) {
                ScreenshotAutoDeleteManager.scheduleDelete(ctx, file, 120)
                Toast.makeText(ctx, "Will delete in 2 hours", Toast.LENGTH_SHORT).show()
                dismiss()
            },
            LinearLayout.LayoutParams(0, dp(42), 1f)
        )
        rightCol.addView(row1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(8)
        })

        val row2 = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        row2.addView(
            makePill("3 days", blushPill, textDark) {
                ScreenshotAutoDeleteManager.scheduleDelete(ctx, file, 4320)
                Toast.makeText(ctx, "Will delete in 3 days", Toast.LENGTH_SHORT).show()
                dismiss()
            },
            LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(8) }
        )
        row2.addView(
            makePill("Keep", cocoaPrimary, Color.WHITE) {
                ScreenshotAutoDeleteManager.keep(ctx, file.absolutePath)
                Toast.makeText(ctx, "Screenshot kept", Toast.LENGTH_SHORT).show()
                dismiss()
            },
            LinearLayout.LayoutParams(0, dp(42), 1f)
        )
        rightCol.addView(row2, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        topRow.addView(rightCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(topRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // ---- Middle Row: Share & delete (1h) + Share + Vault ----
        val midRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(16), 0, 0)
        }

        val shareDeleteTile = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = ripple(softTile, 20)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setOnClickListener {
                ScreenshotAutoDeleteManager.scheduleDelete(ctx, file, 60)
                dismiss()
                runCatching { FileActions.share(ctx, listOf(file)) }
                Toast.makeText(ctx, "Shared — deletes in 1 hour", Toast.LENGTH_SHORT).show()
            }
        }
        shareDeleteTile.addView(TextView(ctx).apply {
            text = "Share & delete"
            textSize = 13.5f
            setTextColor(textDark)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        })
        shareDeleteTile.addView(TextView(ctx).apply {
            text = "Deletes in 1 hour"
            textSize = 11.5f
            setTextColor(textMuted)
        })
        midRow.addView(shareDeleteTile, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.35f).apply { marginEnd = dp(8) })

        fun makeActionButton(label: String, bg: Int, fg: Int, onClick: () -> Unit): TextView =
            TextView(ctx).apply {
                text = label
                textSize = 12.5f
                setTextColor(fg)
                gravity = Gravity.CENTER
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                background = ripple(bg, 20)
                setPadding(dp(8), dp(14), dp(8), dp(14))
                setOnClickListener { onClick() }
            }

        midRow.addView(
            makeActionButton("Share", softTile, textDark) {
                dismiss()
                runCatching { FileActions.share(ctx, listOf(file)) }
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.7f).apply { marginEnd = dp(8) }
        )
        midRow.addView(
            makeActionButton("Vault", softTile, textDark) {
                io.execute {
                    val res = FastVault.moveToVault(ctx, file)
                    mainHandler.post {
                        Toast.makeText(ctx, if (res.isSuccess) "Moved to Private Vault!" else "Vault failed", Toast.LENGTH_SHORT).show()
                    }
                }
                dismiss()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.7f)
        )
        card.addView(midRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // ---- Bottom Row: Open / Delete Now / Close ----
        val bottomRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        bottomRow.addView(
            makeActionButton("Open", softTile, textDark) {
                dismiss()
                runCatching { FileActions.open(ctx, file) }
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
        )
        bottomRow.addView(
            makeActionButton("Delete now", dangerBg, dangerFg) {
                ScreenshotAutoDeleteManager.deleteNow(ctx, file.absolutePath)
                Toast.makeText(ctx, "Screenshot deleted", Toast.LENGTH_SHORT).show()
                dismiss()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
        )
        bottomRow.addView(
            makeActionButton("Close", softTile, textMuted) { dismiss() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.8f)
        )
        card.addView(bottomRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val cardParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        ).apply {
            marginStart = dp(18)
            marginEnd = dp(18)
        }
        backdrop.addView(card, cardParams)
        return backdrop
    }
}
