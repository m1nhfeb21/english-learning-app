package com.example.laptrinhungdungdidong.ui.common

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.example.laptrinhungdungdidong.utils.UiPreferences
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/**
 * Playful non-intrusive black cat companion that gently roams around the app overlay,
 * blinks, sways its tail, and reacts with a joyful hop + short Vietnamese cheer when tapped.
 * Passes all touches outside the cat's own small hitbox straight through to views beneath.
 */
class RoamingCatView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private val catSize = 48f * density
    private val hitRadius = 30f * density
    private val speedPxPerSec = 58f * density
    private val safeMargin = 16f * density

    private var catX = 0f
    private var catY = 0f
    private var targetX = 0f
    private var targetY = 0f
    private var facingRight = true
    private var initialized = false

    private var perimeterTarget: View? = null
    private var perimeterPos = 0f
    private var perimeterDir = 1f
    private var perimeterInitialized = false
    private val myLoc = IntArray(2)
    private val targetLoc = IntArray(2)

    private var isWalking = false
    private var stateUntilMs = 0L
    private var lastFrameMs = 0L
    private var animTimeSec = 0f
    private var nextBlinkAtMs = 0L
    private var blinkEndMs = 0L

    private var hopStartMs = 0L
    private var hopActive = false
    private val doubleTapWindowMs = 420L
    private val vanishDurationMs = 380L
    private var lastTapMs = 0L
    private var vanishing = false
    private var vanishStartMs = 0L
    var onCatVanished: (() -> Unit)? = null
    private var bubbleText: String? = null
    private var bubbleUntilMs = 0L
    private val phrases = listOf("Meow!", "Cố lên!", "Ôn bài nào!", "Giỏi lắm!", "Học vui nhé!")

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#240F172A") }
    private val furPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#14181F") }
    private val tailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#14181F")
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val innerEarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#5C3C44") }
    private val eyeWhitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F59E0B") }
    private val eyeGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FCD34D") }
    private val pupilPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0F172A") }
    private val catchlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val collarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#167956")
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val bellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F59E0B") }
    private val bubbleBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val bubbleBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CFE5D8")
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
    }
    private val bubbleTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0F172A")
        textSize = 11.5f * density
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val poofPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E8F4EE") }
    private val sparklePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F59E0B") }

    private val rectF = RectF()
    private val path = Path()
    private var attached = false

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        attached = true
        lastFrameMs = SystemClock.uptimeMillis()
        scheduleNextBlink(lastFrameMs)
        if (visibility == VISIBLE) postInvalidateOnAnimation()
    }

    override fun onDetachedFromWindow() {
        attached = false
        super.onDetachedFromWindow()
    }

    override fun setVisibility(visibility: Int) {
        super.setVisibility(visibility)
        if (visibility == VISIBLE && attached) {
            vanishing = false
            lastTapMs = 0L
            hopActive = false
            bubbleText = null
            lastFrameMs = SystemClock.uptimeMillis()
            postInvalidateOnAnimation()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0 && !initialized) {
            initialized = true
            catX = w * 0.72f
            catY = h * 0.88f
            val now = SystemClock.uptimeMillis()
            isWalking = false
            stateUntilMs = now + 1800L
            scheduleNextBlink(now)
            pickNextWaypoint()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (visibility != VISIBLE || !initialized || vanishing) return false
        val dist = hypot(event.x - catX, event.y - catY)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            if (dist <= hitRadius) {
                val now = SystemClock.uptimeMillis()
                if (now - lastTapMs <= doubleTapWindowMs) {
                    lastTapMs = 0L
                    vanishing = true
                    vanishStartMs = now
                    isWalking = false
                    hopActive = false
                    bubbleText = "Tạm biệt!"
                    bubbleUntilMs = now + vanishDurationMs
                    postInvalidateOnAnimation()
                } else {
                    lastTapMs = now
                    triggerTapReaction()
                }
                return true
            }
            return false
        }
        return false
    }

    private fun triggerTapReaction() {
        val now = SystemClock.uptimeMillis()
        hopActive = true
        hopStartMs = now
        isWalking = false
        stateUntilMs = now + 2200L
        bubbleText = phrases[Random.nextInt(phrases.size)]
        bubbleUntilMs = now + 1800L
        postInvalidateOnAnimation()
    }

    fun setPerimeterTarget(target: View?) {
        perimeterTarget = target
        perimeterInitialized = false
        isWalking = true
        stateUntilMs = SystemClock.uptimeMillis() + 3600L
        postInvalidateOnAnimation()
    }

    private fun computePerimeterRect(): RectF? {
        val target = perimeterTarget ?: return null
        if (width <= 0 || height <= 0 || target.width <= 0 || target.height <= 0) return null
        getLocationInWindow(myLoc)
        target.getLocationInWindow(targetLoc)
        val relLeft = (targetLoc[0] - myLoc[0]).toFloat()
        val relTop = (targetLoc[1] - myLoc[1]).toFloat()
        val relRight = relLeft + target.width
        val relBottom = relTop + target.height

        val left = (relLeft + 20f * density).coerceIn(catSize * 0.45f, width * 0.25f)
        val right = (relRight - 20f * density).coerceIn(width * 0.75f, width - catSize * 0.45f)
        val top = (relTop - 10f * density).coerceIn(catSize * 0.8f, height * 0.55f)
        val bottom = (relBottom - 26f * density).coerceIn(top + catSize, height - 30f * density)
        return RectF(left, top, right, bottom)
    }

    private fun pointOnPerimeter(r: RectF, distRaw: Float): Triple<Float, Float, Boolean> {
        val w = r.width().coerceAtLeast(1f)
        val h = r.height().coerceAtLeast(1f)
        val total = 2f * (w + h)
        val d = ((distRaw % total) + total) % total
        return when {
            d < w -> Triple(r.left + d, r.top, perimeterDir > 0f)
            d < w + h -> Triple(r.right, r.top + (d - w), false)
            d < 2f * w + h -> Triple(r.right - (d - w - h), r.bottom, perimeterDir < 0f)
            else -> Triple(r.left, r.bottom - (d - 2f * w - h), true)
        }
    }

    private fun pickNextWaypoint() {
        val minX = safeMargin + catSize * 0.5f
        val maxX = (width - safeMargin - catSize * 0.5f).coerceAtLeast(minX + 1f)
        val minY = (height * 0.25f).coerceAtLeast(safeMargin + catSize)
        val maxY = (height - safeMargin - catSize * 0.55f).coerceAtLeast(minY + 1f)
        // Prefer gentle roaming across the lower/middle margins so the cat stays playful & out of the way
        val lowerBias = Random.nextFloat() < 0.65f
        targetX = minX + Random.nextFloat() * (maxX - minX)
        targetY = if (lowerBias) {
            val mid = (minY + maxY) * 0.55f
            mid + Random.nextFloat() * (maxY - mid)
        } else {
            minY + Random.nextFloat() * (maxY - minY)
        }
        facingRight = targetX >= catX
    }

    private fun scheduleNextBlink(now: Long) {
        nextBlinkAtMs = now + 2200L + Random.nextLong(2600L)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (visibility != VISIBLE || width == 0 || height == 0 || !initialized) return

        val now = SystemClock.uptimeMillis()
        val dt = ((now - lastFrameMs).coerceIn(0L, 64L)) / 1000f
        lastFrameMs = now
        animTimeSec += dt

        // Update state machine (skip while vanishing)
        val activePerimeter = computePerimeterRect()
        if (activePerimeter != null) {
            if (!perimeterInitialized) {
                perimeterPos = activePerimeter.width() * 0.76f
                perimeterInitialized = true
                initialized = true
                isWalking = true
                stateUntilMs = now + 3600L
            }
            if (!vanishing) {
                if (now >= stateUntilMs) {
                    isWalking = !isWalking
                    if (isWalking) {
                        if (Random.nextFloat() < 0.25f) perimeterDir = -perimeterDir
                        stateUntilMs = now + 3200L + Random.nextLong(2300L)
                    } else {
                        stateUntilMs = now + 1400L + Random.nextLong(1000L)
                    }
                }
                if (isWalking) {
                    perimeterPos += perimeterDir * speedPxPerSec * dt
                }
            }
            val (px, py, faceR) = pointOnPerimeter(activePerimeter, perimeterPos)
            catX = px
            catY = py
            facingRight = faceR
        } else if (!vanishing) {
            if (now >= stateUntilMs) {
                isWalking = !isWalking
                if (isWalking) {
                    pickNextWaypoint()
                    stateUntilMs = now + 2600L + Random.nextLong(2400L)
                } else {
                    stateUntilMs = now + 2200L + Random.nextLong(2600L)
                }
            }

            if (isWalking) {
                val dx = targetX - catX
                val dy = targetY - catY
                val dist = hypot(dx, dy)
                val step = speedPxPerSec * dt
                if (dist <= step || dist < 4f) {
                    catX = targetX
                    catY = targetY
                    isWalking = false
                    stateUntilMs = now + 2000L + Random.nextLong(2200L)
                } else {
                    catX += (dx / dist) * step
                    catY += (dy / dist) * step
                    facingRight = dx >= 0f
                }
            }
        }

        // Handle double-tap vanish ("poof") animation
        var vanishProgress = 0f
        if (vanishing) {
            vanishProgress = ((now - vanishStartMs).toFloat() / vanishDurationMs).coerceIn(0f, 1f)
            if (vanishProgress >= 1f) {
                vanishing = false
                bubbleText = null
                UiPreferences.setCatEnabled(context, false)
                visibility = GONE
                onCatVanished?.invoke()
                return
            }
        }

        // Hop offset on tap
        var hopOffset = 0f
        if (hopActive) {
            val t = (now - hopStartMs) / 420f
            if (t >= 1f) {
                hopActive = false
            } else {
                hopOffset = -sin(t * Math.PI).toFloat() * (16f * density)
            }
        }

        // Blink check
        val isBlinking = if (now in nextBlinkAtMs..blinkEndMs) {
            true
        } else if (now >= nextBlinkAtMs) {
            blinkEndMs = now + 140L
            scheduleNextBlink(blinkEndMs)
            true
        } else {
            false
        }

        val u = catSize / 48f
        val walkBob = if (isWalking) abs(sin(animTimeSec * 9f)) * 2.4f * u else 0f
        val drawY = catY + hopOffset - walkBob

        // Soft shadow on ground
        val shadowScale = if (vanishing) (1f - vanishProgress).coerceAtLeast(0.05f) else 1f
        rectF.set(
            catX - 18f * u * shadowScale,
            catY + 12f * u,
            catX + 18f * u * shadowScale,
            catY + 20f * u
        )
        shadowPaint.alpha = (0x24 * shadowScale).toInt().coerceIn(0, 0x24)
        canvas.drawOval(rectF, shadowPaint)

        val layerAlpha = if (vanishing) ((1f - vanishProgress) * 255).toInt().coerceIn(0, 255) else 255
        val savedLayer = if (vanishing) {
            canvas.saveLayerAlpha(
                catX - 48f * u,
                drawY - 48f * u,
                catX + 48f * u,
                drawY + 48f * u,
                layerAlpha
            )
        } else -1

        canvas.save()
        canvas.translate(catX, drawY)
        if (vanishing) {
            val shrink = (1f - vanishProgress).coerceAtLeast(0.05f)
            canvas.scale(shrink, shrink)
        }
        if (!facingRight) canvas.scale(-1f, 1f)

        // Swaying curved tail
        val tailSway = sin(animTimeSec * (if (isWalking) 6.5f else 2.8f)) * 5.5f * u
        tailPaint.strokeWidth = 5.2f * u
        path.reset()
        path.moveTo(-12f * u, 6f * u)
        path.cubicTo(-24f * u, 2f * u, -24f * u, -10f * u + tailSway, -17f * u, -15f * u + tailSway)
        canvas.drawPath(path, tailPaint)

        // Animated paws
        val legSwing = if (isWalking) sin(animTimeSec * 9f) * 3.5f * u else 0f
        rectF.set(-12f * u - legSwing, 8f * u, -4f * u - legSwing, 16.5f * u)
        canvas.drawRoundRect(rectF, 3.5f * u, 3.5f * u, furPaint)
        rectF.set(4f * u + legSwing, 8f * u, 12f * u + legSwing, 16.5f * u)
        canvas.drawRoundRect(rectF, 3.5f * u, 3.5f * u, furPaint)

        // Chubby rounded body
        rectF.set(-15f * u, -5f * u, 15f * u, 14f * u)
        canvas.drawRoundRect(rectF, 11f * u, 10f * u, furPaint)

        // Head
        canvas.drawCircle(5f * u, -7f * u, 12.2f * u, furPaint)

        // Pointed ears
        path.reset()
        path.moveTo(-3.5f * u, -12f * u)
        path.lineTo(-4.5f * u, -23.5f * u)
        path.lineTo(4.2f * u, -17f * u)
        path.close()
        canvas.drawPath(path, furPaint)

        path.reset()
        path.moveTo(5.8f * u, -17f * u)
        path.lineTo(13.8f * u, -23.5f * u)
        path.lineTo(15.2f * u, -11.5f * u)
        path.close()
        canvas.drawPath(path, furPaint)

        // Inner ears
        path.reset()
        path.moveTo(-2f * u, -14f * u)
        path.lineTo(-2.5f * u, -20.5f * u)
        path.lineTo(2.4f * u, -16.6f * u)
        path.close()
        canvas.drawPath(path, innerEarPaint)

        path.reset()
        path.moveTo(7.5f * u, -16.6f * u)
        path.lineTo(12.2f * u, -20.5f * u)
        path.lineTo(13f * u, -13.5f * u)
        path.close()
        canvas.drawPath(path, innerEarPaint)

        // Subtle forest-green collar + tiny bell matching EngBetter palette
        collarPaint.strokeWidth = 2.6f * u
        canvas.drawLine(-4f * u, 2.5f * u, 12f * u, 2.5f * u, collarPaint)
        canvas.drawCircle(10f * u, 4.2f * u, 2.2f * u, bellPaint)

        // Expressive golden-amber eyes
        if (isBlinking) {
            eyeWhitePaint.strokeWidth = 1.9f * u
            canvas.drawLine(0.5f * u, -7f * u, 5.2f * u, -7f * u, eyeWhitePaint)
            canvas.drawLine(8.2f * u, -7f * u, 12.8f * u, -7f * u, eyeWhitePaint)
        } else {
            canvas.drawCircle(2.9f * u, -7.2f * u, 3.6f * u, eyeWhitePaint)
            canvas.drawCircle(10.5f * u, -7.2f * u, 3.6f * u, eyeWhitePaint)
            canvas.drawCircle(2.9f * u, -7.0f * u, 2.5f * u, eyeGlowPaint)
            canvas.drawCircle(10.5f * u, -7.0f * u, 2.5f * u, eyeGlowPaint)
            canvas.drawCircle(3.4f * u, -7.1f * u, 1.55f * u, pupilPaint)
            canvas.drawCircle(11f * u, -7.1f * u, 1.55f * u, pupilPaint)
            canvas.drawCircle(2.3f * u, -8.3f * u, 0.95f * u, catchlightPaint)
            canvas.drawCircle(9.9f * u, -8.3f * u, 0.95f * u, catchlightPaint)
        }

        canvas.restore()
        if (savedLayer != -1) {
            canvas.restoreToCount(savedLayer)
        }

        // Expanding soft sage poof clouds & golden sparkles during vanish
        if (vanishing) {
            val effectAlpha = ((1f - vanishProgress) * 240).toInt().coerceIn(0, 240)
            poofPaint.alpha = effectAlpha
            sparklePaint.alpha = effectAlpha
            val puffDist = (6f + vanishProgress * 32f) * u
            val puffRadius = (10f + vanishProgress * 12f) * u * (1f - vanishProgress * 0.45f)
            for (i in 0 until 6) {
                val angle = i * (Math.PI / 3.0) + vanishProgress * 0.6
                val px = catX + (cos(angle) * puffDist).toFloat()
                val py = drawY + (sin(angle) * puffDist * 0.85).toFloat()
                canvas.drawCircle(px, py, puffRadius, poofPaint)
            }
            val sparkDist = (12f + vanishProgress * 40f) * u
            val sparkRadius = (3.4f * (1f - vanishProgress * 0.5f)) * u
            for (i in 0 until 4) {
                val angle = i * (Math.PI / 2.0) + Math.PI / 4.0
                val sx = catX + (cos(angle) * sparkDist).toFloat()
                val sy = drawY + (sin(angle) * sparkDist).toFloat()
                canvas.drawCircle(sx, sy, sparkRadius, sparklePaint)
            }
        }

        // Cute speech bubble when tapped
        val msg = bubbleText
        if (msg != null && now < bubbleUntilMs) {
            val textW = bubbleTextPaint.measureText(msg)
            val bw = textW + 20f * density
            val bh = 26f * density
            val bx = catX.coerceIn(bw * 0.5f + 8f * density, width - bw * 0.5f - 8f * density)
            val by = (drawY - 30f * u - bh).coerceAtLeast(8f * density)
            rectF.set(bx - bw * 0.5f, by, bx + bw * 0.5f, by + bh)
            canvas.drawRoundRect(rectF, 12f * density, 12f * density, bubbleBgPaint)
            canvas.drawRoundRect(rectF, 12f * density, 12f * density, bubbleBorderPaint)
            val textY = by + bh * 0.5f - (bubbleTextPaint.descent() + bubbleTextPaint.ascent()) * 0.5f
            canvas.drawText(msg, bx, textY, bubbleTextPaint)
        } else if (now >= bubbleUntilMs) {
            bubbleText = null
        }

        if (attached && visibility == VISIBLE) {
            postInvalidateOnAnimation()
        }
    }
}
