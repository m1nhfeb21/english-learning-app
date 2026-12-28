package com.example.laptrinhungdungdidong.ui.tree

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.min
import kotlin.math.sin

/**
 * Handcrafted minimalist botanical illustration rendered on Canvas in the EngBetter palette.
 * Draws 5 growth stages (0 = Seed, 1 = Sprout, 2 = Sapling, 3 = Tree, 4 = Blooming Tree)
 * with a gentle watering droplet & canopy bounce animation.
 */
class StudyTreeView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var stage: Int = 0
    private var waterAnimProgress: Float = 0f
    private var waterAnimating: Boolean = false
    private var bounceScale: Float = 1f

    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E8F4EE") }
    private val backdropPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F3F2EE") }
    private val potPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#C86D4B") }
    private val potRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#B35B3A") }
    private val soilPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#5C4033") }
    private val trunkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#5C4033")
        strokeCap = Paint.Cap.ROUND
        style = Paint.Style.STROKE
    }
    private val leafDarkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#115E43") }
    private val leafMainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#167956") }
    private val leafLightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2B936E") }
    private val leafSoftPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#7CCBA8") }
    private val seedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#8B6947") }
    private val flowerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#EAB308") }
    private val flowerCenterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FEF9C3") }
    private val dropPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2563EB") }
    private val rectF = RectF()
    private val path = Path()

    fun setGrowth(stageIndex: Int) {
        this.stage = stageIndex.coerceIn(0, 4)
        invalidate()
    }

    fun playWaterAnimation() {
        waterAnimating = true
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                waterAnimProgress = anim.animatedValue as Float
                bounceScale = 1f + 0.06f * sin(waterAnimProgress * Math.PI).toFloat()
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    waterAnimating = false
                    bounceScale = 1f
                    invalidate()
                }
            })
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val unit = min(w, h)

        // Subtle circular botanical backdrop
        canvas.drawCircle(cx, h * 0.50f, unit * 0.44f, haloPaint)
        canvas.drawCircle(cx, h * 0.52f, unit * 0.36f, backdropPaint)

        // Terracotta pot
        val potTopY = h * 0.72f
        val potBottomY = h * 0.90f
        val potHalfTop = unit * 0.145f
        val potHalfBottom = unit * 0.105f

        path.reset()
        path.moveTo(cx - potHalfTop, potTopY)
        path.lineTo(cx + potHalfTop, potTopY)
        path.lineTo(cx + potHalfBottom, potBottomY)
        path.lineTo(cx - potHalfBottom, potBottomY)
        path.close()
        canvas.drawPath(path, potPaint)

        // Pot rim
        rectF.set(cx - potHalfTop * 1.12f, potTopY - unit * 0.045f, cx + potHalfTop * 1.12f, potTopY + unit * 0.015f)
        canvas.drawRoundRect(rectF, unit * 0.02f, unit * 0.02f, potRimPaint)

        // Soil mound
        rectF.set(cx - potHalfTop * 0.92f, potTopY - unit * 0.065f, cx + potHalfTop * 0.92f, potTopY - unit * 0.015f)
        canvas.drawOval(rectF, soilPaint)

        val baseY = potTopY - unit * 0.04f

        canvas.save()
        canvas.scale(bounceScale, bounceScale, cx, baseY)
        when (stage) {
            0 -> drawSeed(canvas, cx, baseY, unit)
            1 -> drawSprout(canvas, cx, baseY, unit)
            2 -> drawSapling(canvas, cx, baseY, unit)
            3 -> drawTree(canvas, cx, baseY, unit, blooming = false)
            else -> drawTree(canvas, cx, baseY, unit, blooming = true)
        }
        canvas.restore()

        if (waterAnimating) {
            drawWaterDrops(canvas, cx, baseY, unit)
        }
    }

    private fun drawSeed(canvas: Canvas, cx: Float, baseY: Float, unit: Float) {
        rectF.set(cx - unit * 0.035f, baseY - unit * 0.045f, cx + unit * 0.035f, baseY + unit * 0.005f)
        canvas.drawOval(rectF, seedPaint)
        trunkPaint.strokeWidth = unit * 0.014f
        canvas.drawLine(cx, baseY - unit * 0.04f, cx + unit * 0.02f, baseY - unit * 0.09f, trunkPaint)
        drawLeaf(canvas, cx + unit * 0.025f, baseY - unit * 0.095f, unit * 0.045f, -30f, leafSoftPaint)
    }

    private fun drawSprout(canvas: Canvas, cx: Float, baseY: Float, unit: Float) {
        trunkPaint.strokeWidth = unit * 0.02f
        canvas.drawLine(cx, baseY, cx, baseY - unit * 0.19f, trunkPaint)
        drawLeaf(canvas, cx - unit * 0.055f, baseY - unit * 0.16f, unit * 0.075f, -145f, leafMainPaint)
        drawLeaf(canvas, cx + unit * 0.055f, baseY - unit * 0.19f, unit * 0.08f, -30f, leafLightPaint)
        drawLeaf(canvas, cx, baseY - unit * 0.23f, unit * 0.055f, -90f, leafSoftPaint)
    }

    private fun drawSapling(canvas: Canvas, cx: Float, baseY: Float, unit: Float) {
        trunkPaint.strokeWidth = unit * 0.028f
        canvas.drawLine(cx, baseY, cx, baseY - unit * 0.29f, trunkPaint)
        trunkPaint.strokeWidth = unit * 0.018f
        canvas.drawLine(cx, baseY - unit * 0.16f, cx - unit * 0.09f, baseY - unit * 0.22f, trunkPaint)
        canvas.drawLine(cx, baseY - unit * 0.19f, cx + unit * 0.09f, baseY - unit * 0.25f, trunkPaint)

        canvas.drawCircle(cx - unit * 0.09f, baseY - unit * 0.25f, unit * 0.085f, leafDarkPaint)
        canvas.drawCircle(cx + unit * 0.095f, baseY - unit * 0.27f, unit * 0.085f, leafMainPaint)
        canvas.drawCircle(cx, baseY - unit * 0.34f, unit * 0.105f, leafLightPaint)
        canvas.drawCircle(cx - unit * 0.03f, baseY - unit * 0.36f, unit * 0.045f, leafSoftPaint)
    }

    private fun drawTree(canvas: Canvas, cx: Float, baseY: Float, unit: Float, blooming: Boolean) {
        trunkPaint.strokeWidth = unit * 0.042f
        canvas.drawLine(cx, baseY, cx, baseY - unit * 0.32f, trunkPaint)
        trunkPaint.strokeWidth = unit * 0.022f
        canvas.drawLine(cx, baseY - unit * 0.18f, cx - unit * 0.13f, baseY - unit * 0.27f, trunkPaint)
        canvas.drawLine(cx, baseY - unit * 0.21f, cx + unit * 0.13f, baseY - unit * 0.29f, trunkPaint)

        canvas.drawCircle(cx - unit * 0.15f, baseY - unit * 0.32f, unit * 0.115f, leafDarkPaint)
        canvas.drawCircle(cx + unit * 0.15f, baseY - unit * 0.32f, unit * 0.115f, leafDarkPaint)
        canvas.drawCircle(cx - unit * 0.08f, baseY - unit * 0.42f, unit * 0.125f, leafMainPaint)
        canvas.drawCircle(cx + unit * 0.085f, baseY - unit * 0.42f, unit * 0.125f, leafMainPaint)
        canvas.drawCircle(cx, baseY - unit * 0.45f, unit * 0.145f, leafLightPaint)
        canvas.drawCircle(cx - unit * 0.04f, baseY - unit * 0.48f, unit * 0.06f, leafSoftPaint)
        canvas.drawCircle(cx + unit * 0.06f, baseY - unit * 0.36f, unit * 0.05f, leafSoftPaint)

        if (blooming) {
            val blossoms = listOf(
                cx - unit * 0.13f to baseY - unit * 0.34f,
                cx + unit * 0.12f to baseY - unit * 0.36f,
                cx - unit * 0.05f to baseY - unit * 0.49f,
                cx + unit * 0.06f to baseY - unit * 0.47f,
                cx to baseY - unit * 0.38f
            )
            blossoms.forEach { (fx, fy) ->
                canvas.drawCircle(fx, fy, unit * 0.024f, flowerPaint)
                canvas.drawCircle(fx, fy, unit * 0.01f, flowerCenterPaint)
            }
        }
    }

    private fun drawLeaf(canvas: Canvas, x: Float, y: Float, size: Float, angleDeg: Float, paint: Paint) {
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(angleDeg)
        rectF.set(-size, -size * 0.45f, size, size * 0.45f)
        canvas.drawOval(rectF, paint)
        canvas.restore()
    }

    private fun drawWaterDrops(canvas: Canvas, cx: Float, baseY: Float, unit: Float) {
        val alpha = ((1f - waterAnimProgress) * 230).toInt().coerceIn(0, 230)
        dropPaint.alpha = alpha
        val offsets = listOf(-0.12f, -0.05f, 0.0f, 0.06f, 0.12f)
        offsets.forEachIndexed { i, dx ->
            val fallStart = baseY - unit * (0.48f + (i % 2) * 0.06f)
            val y = fallStart + waterAnimProgress * unit * 0.46f
            canvas.drawCircle(cx + unit * dx, y, unit * 0.016f, dropPaint)
        }
    }
}
