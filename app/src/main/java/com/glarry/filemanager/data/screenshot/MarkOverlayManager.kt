package com.glarry.filemanager.data.screenshot

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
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
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.glarry.filemanager.core.common.FileActions
import com.glarry.filemanager.core.security.FastVault
import java.io.File
import java.util.concurrent.Executors

/**
 * Full Mark-style floating overlay popup rendered directly via WindowManager TYPE_APPLICATION_OVERLAY.
 * Includes: Edit, Custom Reminder Bell, Shredder graphic, 45m/2h/3d/Keep, Share & delete,
 * Share, Collection, Pin, Copy text (OCR), Hide (Vault), Note, Scan QR, and PDF export.
 */
object MarkOverlayManager {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var activeOverlay: View? = null
    private var windowManager: WindowManager? = null

    fun show(context: Context, file: File): Boolean {
        val app = context.applicationContext
        if (!Settings.canDrawOverlays(app)) return false
        ScreenshotMetadataStore.ensureLoaded(app)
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
                softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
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

    private fun buildOverlayView(ctx: Context, initialFile: File): View {
        var currentFile = initialFile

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
        val bellPinkBg = Color.parseColor("#FAD7DE")
        val cocoaPrimary = Color.parseColor("#5A4540")
        val textDark = Color.parseColor("#2C2220")
        val textMuted = Color.parseColor("#6E5D58")
        val softTile = Color.parseColor("#F2EAE8")
        val circleBg = Color.parseColor("#FFFFFF")
        val dangerBg = Color.parseColor("#F8DFDD")
        val dangerFg = Color.parseColor("#B9433D")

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

        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(cardBg, 30)
            elevation = dp(18).toFloat()
            setPadding(dp(18), dp(18), dp(18), dp(16))
            isClickable = true
            isFocusable = true
        }

        // Dynamic inline panel for Note / Collection / Reminder / OCR / QR / PDF output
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
        }

        fun hideInline() {
            val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(inlinePanel.windowToken, 0)
            inlinePanel.visibility = View.GONE
            inlinePanel.removeAllViews()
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
            }

        // ---- Top Row: Screenshot Preview (with Edit button) + Title + Bell + Shredder + 2x2 Pills ----
        val topRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val thumbFrame = FrameLayout(ctx).apply {
            background = rounded(Color.parseColor("#2B2523"), 22)
            clipToOutline = true
            setOnClickListener {
                dismiss()
                runCatching { FileActions.open(ctx, currentFile) }
            }
        }
        val thumbView = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        thumbFrame.addView(thumbView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // Edit pencil badge in top-right of thumbnail
        val editBtn = FrameLayout(ctx).apply {
            background = ripple(Color.parseColor("#CC5A4540"), 16)
            setOnClickListener {
                dismiss()
                runCatching { FileActions.editImage(ctx, currentFile) }
            }
        }
        editBtn.addView(
            MarkGlyphView(ctx, MarkGlyph.EDIT, Color.WHITE),
            FrameLayout.LayoutParams(dp(15), dp(15), Gravity.CENTER)
        )
        thumbFrame.addView(
            editBtn,
            FrameLayout.LayoutParams(dp(30), dp(30), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(8); marginEnd = dp(8)
            }
        )

        topRow.addView(thumbFrame, LinearLayout.LayoutParams(dp(116), dp(224)))

        io.execute {
            val bmp = runCatching {
                val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                BitmapFactory.decodeFile(currentFile.absolutePath, opts)
            }.getOrNull()
            if (bmp != null) mainHandler.post { thumbView.setImageBitmap(bmp) }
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
                textSize = 24f
                setTextColor(textDark)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        val bellBtn = FrameLayout(ctx).apply {
            background = ripple(bellPinkBg, 20)
            setOnClickListener {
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
        }
        bellBtn.addView(
            MarkGlyphView(ctx, MarkGlyph.BELL, Color.parseColor("#8A3A52")),
            FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER)
        )
        titleRow.addView(bellBtn, LinearLayout.LayoutParams(dp(36), dp(36)))
        rightCol.addView(titleRow)

        rightCol.addView(TextView(ctx).apply {
            text = "Delete this screenshot after"
            textSize = 13f
            setTextColor(textMuted)
            setPadding(0, dp(2), 0, dp(6))
        })

        // Shredder mini graphic
        rightCol.addView(
            ShredderGraphicView(ctx),
            LinearLayout.LayoutParams(dp(84), dp(46)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(8)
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
            }

        val row1 = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        row1.addView(
            makePill("45 mins", blushPill, textDark) {
                ScreenshotAutoDeleteManager.scheduleDelete(ctx, currentFile, 45)
                Toast.makeText(ctx, "Will delete in 45 min", Toast.LENGTH_SHORT).show()
                dismiss()
            },
            LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(8) }
        )
        row1.addView(
            makePill("2 hours", blushPill, textDark) {
                ScreenshotAutoDeleteManager.scheduleDelete(ctx, currentFile, 120)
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
                ScreenshotAutoDeleteManager.scheduleDelete(ctx, currentFile, 4320)
                Toast.makeText(ctx, "Will delete in 3 days", Toast.LENGTH_SHORT).show()
                dismiss()
            },
            LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(8) }
        )
        row2.addView(
            makePill("Keep", cocoaPrimary, Color.WHITE) {
                ScreenshotAutoDeleteManager.keep(ctx, currentFile.absolutePath)
                Toast.makeText(ctx, "Screenshot kept", Toast.LENGTH_SHORT).show()
                dismiss()
            },
            LinearLayout.LayoutParams(0, dp(42), 1f)
        )
        rightCol.addView(row2)

        topRow.addView(rightCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(topRow)

        // Helper for circle icon+label actions
        fun makeCircleAction(
            glyph: MarkGlyph,
            label: String,
            bg: Int = circleBg,
            tint: Int = textDark,
            onClick: () -> Unit
        ): Pair<LinearLayout, Triple<FrameLayout, MarkGlyphView, TextView>> {
            val col = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setOnClickListener { onClick() }
            }
            val circle = FrameLayout(ctx).apply {
                background = ripple(bg, 23)
            }
            val icon = MarkGlyphView(ctx, glyph, tint)
            circle.addView(icon, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
            col.addView(circle, LinearLayout.LayoutParams(dp(46), dp(46)))
            val tv = TextView(ctx).apply {
                text = label
                textSize = 11f
                setTextColor(textDark)
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(0, dp(4), 0, 0)
            }
            col.addView(tv)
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
            setPadding(dp(12), dp(14), dp(12), dp(14))
            setOnClickListener {
                ScreenshotAutoDeleteManager.scheduleDelete(ctx, currentFile, 60)
                dismiss()
                runCatching { FileActions.share(ctx, listOf(currentFile)) }
                Toast.makeText(ctx, "Shared — deletes in 1 hour", Toast.LENGTH_SHORT).show()
            }
        }
        shareDeleteTile.addView(
            MarkGlyphView(ctx, MarkGlyph.AUTO_DELETE, textDark),
            LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(8) }
        )
        val sdTextCol = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        sdTextCol.addView(TextView(ctx).apply {
            text = "Share & delete"
            textSize = 13f
            setTextColor(textDark)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            maxLines = 1
        })
        sdTextCol.addView(TextView(ctx).apply {
            text = "Deletes in 1 hour"
            textSize = 11f
            setTextColor(textMuted)
            maxLines = 1
        })
        shareDeleteTile.addView(sdTextCol)
        midRow.addView(shareDeleteTile, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.55f).apply { marginEnd = dp(6) })

        val (shareCol, _) = makeCircleAction(MarkGlyph.SHARE, "Share") {
            dismiss()
            runCatching { FileActions.share(ctx, listOf(currentFile)) }
        }
        midRow.addView(shareCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.72f))

        val (collectionCol, _) = makeCircleAction(MarkGlyph.COLLECTION, "Collection") {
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
        lateinit var pinTriple: Triple<FrameLayout, MarkGlyphView, TextView>
        val (pinCol, pt) = makeCircleAction(
            MarkGlyph.PIN,
            if (isPinned) "Pinned" else "Pin",
            bg = if (isPinned) cocoaPrimary else circleBg,
            tint = if (isPinned) Color.WHITE else textDark
        ) {
            isPinned = ScreenshotMetadataStore.togglePin(ctx, currentFile.absolutePath)
            pinTriple.first.background = ripple(if (isPinned) cocoaPrimary else circleBg, 23)
            pinTriple.second.setTint(if (isPinned) Color.WHITE else textDark)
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

        val (ocrCol, _) = makeCircleAction(MarkGlyph.COPY_TEXT, "Copy text") {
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

        val (hideCol, _) = makeCircleAction(MarkGlyph.LOCK, "Hide") {
            io.execute {
                val res = FastVault.moveToVault(ctx, currentFile)
                mainHandler.post {
                    Toast.makeText(ctx, if (res.isSuccess) "Hidden in Private Vault!" else "Vault failed", Toast.LENGTH_SHORT).show()
                }
            }
            dismiss()
        }
        toolRow.addView(hideCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val (noteCol, _) = makeCircleAction(MarkGlyph.NOTE, "Note") {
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
                btns.addView(makeSmallChip("Save Note", cocoaPrimary, Color.WHITE) {
                    ScreenshotMetadataStore.setNote(ctx, currentFile.absolutePath, input.text.toString())
                    Toast.makeText(ctx, "Note saved!", Toast.LENGTH_SHORT).show()
                    hideInline()
                })
                panel.addView(btns)
                input.requestFocus()
            }
        }
        toolRow.addView(noteCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val (qrCol, _) = makeCircleAction(MarkGlyph.QR, "Scan QR") {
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
                                    makeSmallChip("Open", cocoaPrimary, Color.WHITE) {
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

        val (pdfCol, _) = makeCircleAction(MarkGlyph.PDF, "PDF") {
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
                                makeSmallChip("Open PDF", cocoaPrimary, Color.WHITE) {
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
        return backdrop
    }
}

private enum class MarkGlyph {
    EDIT, BELL, AUTO_DELETE, SHARE, COLLECTION, PIN, COPY_TEXT, LOCK, NOTE, QR, PDF
}

private class MarkGlyphView(
    context: Context,
    private val glyph: MarkGlyph,
    private var tintColor: Int
) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = tintColor
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = tintColor
        style = Paint.Style.FILL
    }

    fun setTint(color: Int) {
        tintColor = color
        paint.color = color
        fillPaint.color = color
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val sw = (minOf(w, h) * 0.095f).coerceAtLeast(2.2f)
        paint.strokeWidth = sw
        when (glyph) {
            MarkGlyph.EDIT -> {
                val p = Path().apply {
                    moveTo(w * 0.22f, h * 0.78f)
                    lineTo(w * 0.30f, h * 0.56f)
                    lineTo(w * 0.68f, h * 0.18f)
                    lineTo(w * 0.82f, h * 0.32f)
                    lineTo(w * 0.44f, h * 0.70f)
                    close()
                }
                canvas.drawPath(p, paint)
            }
            MarkGlyph.BELL -> {
                val p = Path().apply {
                    moveTo(w * 0.25f, h * 0.72f)
                    lineTo(w * 0.75f, h * 0.72f)
                    lineTo(w * 0.68f, h * 0.42f)
                    cubicTo(w * 0.68f, h * 0.20f, w * 0.32f, h * 0.20f, w * 0.32f, h * 0.42f)
                    close()
                }
                canvas.drawPath(p, paint)
                canvas.drawCircle(w * 0.5f, h * 0.80f, sw * 0.65f, fillPaint)
                canvas.drawLine(w * 0.78f, h * 0.14f, w * 0.78f, h * 0.34f, paint)
                canvas.drawLine(w * 0.68f, h * 0.24f, w * 0.88f, h * 0.24f, paint)
            }
            MarkGlyph.AUTO_DELETE -> {
                canvas.drawLine(w * 0.18f, h * 0.26f, w * 0.72f, h * 0.26f, paint)
                canvas.drawRoundRect(RectF(w * 0.25f, h * 0.26f, w * 0.65f, h * 0.82f), 4f, 4f, paint)
                canvas.drawCircle(w * 0.72f, h * 0.70f, w * 0.18f, Paint(paint).apply { style = Paint.Style.FILL; color = Color.WHITE })
                canvas.drawCircle(w * 0.72f, h * 0.70f, w * 0.16f, paint)
                canvas.drawLine(w * 0.72f, h * 0.62f, w * 0.72f, h * 0.71f, paint)
                canvas.drawLine(w * 0.72f, h * 0.71f, w * 0.79f, h * 0.74f, paint)
            }
            MarkGlyph.SHARE -> {
                canvas.drawLine(w * 0.30f, h * 0.50f, w * 0.70f, h * 0.24f, paint)
                canvas.drawLine(w * 0.30f, h * 0.50f, w * 0.70f, h * 0.76f, paint)
                canvas.drawCircle(w * 0.26f, h * 0.50f, w * 0.10f, fillPaint)
                canvas.drawCircle(w * 0.74f, h * 0.22f, w * 0.10f, fillPaint)
                canvas.drawCircle(w * 0.74f, h * 0.78f, w * 0.10f, fillPaint)
            }
            MarkGlyph.COLLECTION -> {
                val p = Path().apply {
                    moveTo(w * 0.26f, h * 0.20f)
                    lineTo(w * 0.64f, h * 0.20f)
                    lineTo(w * 0.64f, h * 0.82f)
                    lineTo(w * 0.45f, h * 0.68f)
                    lineTo(w * 0.26f, h * 0.82f)
                    close()
                }
                canvas.drawPath(p, paint)
                canvas.drawLine(w * 0.76f, h * 0.18f, w * 0.76f, h * 0.40f, paint)
                canvas.drawLine(w * 0.65f, h * 0.29f, w * 0.87f, h * 0.29f, paint)
            }
            MarkGlyph.PIN -> {
                canvas.drawLine(w * 0.34f, h * 0.22f, w * 0.66f, h * 0.22f, paint)
                canvas.drawLine(w * 0.39f, h * 0.22f, w * 0.35f, h * 0.52f, paint)
                canvas.drawLine(w * 0.61f, h * 0.22f, w * 0.65f, h * 0.52f, paint)
                canvas.drawLine(w * 0.24f, h * 0.52f, w * 0.76f, h * 0.52f, paint)
                canvas.drawLine(w * 0.50f, h * 0.52f, w * 0.50f, h * 0.86f, paint)
            }
            MarkGlyph.COPY_TEXT -> {
                canvas.drawRoundRect(RectF(w * 0.18f, h * 0.18f, w * 0.64f, h * 0.70f), 4f, 4f, paint)
                canvas.drawRoundRect(RectF(w * 0.36f, h * 0.32f, w * 0.82f, h * 0.84f), 4f, 4f, paint)
            }
            MarkGlyph.LOCK -> {
                canvas.drawArc(RectF(w * 0.30f, h * 0.14f, w * 0.70f, h * 0.54f), 180f, 180f, false, paint)
                canvas.drawRoundRect(RectF(w * 0.22f, h * 0.42f, w * 0.78f, h * 0.84f), 5f, 5f, paint)
                canvas.drawCircle(w * 0.50f, h * 0.62f, w * 0.06f, fillPaint)
            }
            MarkGlyph.NOTE -> {
                canvas.drawLine(w * 0.18f, h * 0.28f, w * 0.74f, h * 0.28f, paint)
                canvas.drawLine(w * 0.18f, h * 0.48f, w * 0.58f, h * 0.48f, paint)
                canvas.drawLine(w * 0.18f, h * 0.68f, w * 0.44f, h * 0.68f, paint)
                canvas.drawLine(w * 0.56f, h * 0.76f, w * 0.82f, h * 0.50f, paint)
            }
            MarkGlyph.QR -> {
                canvas.drawRect(RectF(w * 0.16f, h * 0.16f, w * 0.44f, h * 0.44f), paint)
                canvas.drawRect(RectF(w * 0.56f, h * 0.16f, w * 0.84f, h * 0.44f), paint)
                canvas.drawRect(RectF(w * 0.16f, h * 0.56f, w * 0.44f, h * 0.84f), paint)
                canvas.drawRect(RectF(w * 0.58f, h * 0.58f, w * 0.70f, h * 0.70f), fillPaint)
                canvas.drawRect(RectF(w * 0.74f, h * 0.74f, w * 0.84f, h * 0.84f), fillPaint)
                canvas.drawRect(RectF(w * 0.58f, h * 0.74f, w * 0.68f, h * 0.84f), fillPaint)
            }
            MarkGlyph.PDF -> {
                canvas.drawRoundRect(RectF(w * 0.20f, h * 0.14f, w * 0.80f, h * 0.86f), 5f, 5f, paint)
                val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = tintColor
                    textSize = h * 0.25f
                    textAlign = Paint.Align.CENTER
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
                canvas.drawText("PDF", w * 0.5f, h * 0.60f, tp)
            }
        }
    }
}

private class ShredderGraphicView(context: Context) : View(context) {
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#6D828E") }
    private val slotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#475761") }
    private val paperPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#DFE6E9") }
    private val ledPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#B5E2C3") }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        // Paper going in top
        canvas.drawRoundRect(RectF(w * 0.24f, h * 0.04f, w * 0.76f, h * 0.34f), 4f, 4f, paperPaint)
        // Shredded strips coming out bottom
        for (i in 0 until 6) {
            val sx = w * (0.24f + i * 0.088f)
            val len = if (i % 2 == 0) h * 0.96f else h * 0.84f
            canvas.drawRoundRect(RectF(sx, h * 0.64f, sx + w * 0.055f, len), 3f, 3f, paperPaint)
        }
        // Shredder body
        canvas.drawRoundRect(RectF(w * 0.08f, h * 0.28f, w * 0.92f, h * 0.70f), 10f, 10f, bodyPaint)
        // Dark slot
        canvas.drawRoundRect(RectF(w * 0.20f, h * 0.54f, w * 0.80f, h * 0.63f), 5f, 5f, slotPaint)
        // Status dots
        canvas.drawCircle(w * 0.72f, h * 0.41f, h * 0.045f, ledPaint)
        canvas.drawCircle(w * 0.79f, h * 0.41f, h * 0.045f, ledPaint)
        canvas.drawCircle(w * 0.86f, h * 0.41f, h * 0.045f, ledPaint)
    }
}
