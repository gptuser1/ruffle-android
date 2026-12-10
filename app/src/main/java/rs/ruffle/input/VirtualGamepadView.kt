package rs.ruffle.input

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/**
 * On-screen gamepad overlay: a D-pad on the left and A/B/X/Y buttons on the right.
 * Presses are translated to Ruffle key tags via [mapping] and dispatched through
 * [onKey] (tag, isDown). Multi-touch is supported so a direction and an action
 * button can be held together, which most side-scrollers need.
 *
 * The whole surface is transparent; only the drawn controls are visible.
 * Touches outside every control are ignored (pass-through to the game).
 */
class VirtualGamepadView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyle: Int = 0
) : View(context, attrs, defStyle) {

    /** Shared press/release router; physical gamepad can share this instance. */
    val router = GamepadKeyRouter()

    /** Called with (keyTag, isDown) for every translated press/release. */
    var onKey: ((String, Boolean) -> Unit)?
        get() = router.onKey
        set(value) { router.onKey = value }

    /** Mapping in effect; change it live when the user edits button bindings. */
    var mapping: GamepadMapping = GamepadMapping.DEFAULT
        set(value) { field = value; router.mapping = value; invalidate() }

    /** Overall opacity of the drawn controls, 0..255. */
    var overlayAlpha: Int = 150
        set(value) { field = value.coerceIn(40, 255); invalidate() }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    // Geometry, recomputed in onSizeChanged.
    private var dpadCx = 0f
    private var dpadCy = 0f
    private var dpadR = 0f
    private val centers = HashMap<GamepadMapping.Role, Pair<Float, Float>>()
    private var actionBtnRadius = 0f

    // Pointer id -> set of roles it currently holds.
    private val pointerRoles = HashMap<Int, Set<GamepadMapping.Role>>()

    private val deadZoneRatio = 0.22f

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        dpadR = min(w, h) * 0.20f
        dpadCx = dpadR * 1.15f
        dpadCy = h - dpadR * 1.15f

        actionBtnRadius = min(w, h) * 0.082f
        val ax = w - actionBtnRadius * 3.6f
        val ay = h - actionBtnRadius * 1.35f
        val gap = actionBtnRadius * 1.02f
        centers[GamepadMapping.Role.A] = ax + gap to ay                 // right
        centers[GamepadMapping.Role.B] = ax to ay + gap                 // bottom
        centers[GamepadMapping.Role.X] = ax to ay - gap                 // top
        centers[GamepadMapping.Role.Y] = ax - gap to ay                 // left
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        drawDpad(canvas)
        drawButtons(canvas)
    }

    private fun drawDpad(canvas: Canvas) {
        fill.color = Color.argb((overlayAlpha * 0.28f).toInt(), 0, 0, 0)
        canvas.drawCircle(dpadCx, dpadCy, dpadR, fill)
        stroke.color = Color.argb((overlayAlpha * 0.55f).toInt(), 255, 255, 255)
        stroke.strokeWidth = dpadR * 0.05f
        canvas.drawCircle(dpadCx, dpadCy, dpadR, stroke)

        val armW = dpadR * 0.30f
        val armL = dpadR * 0.92f
        val held = currentRoles()
        drawArm(canvas, 0, armW, armL, GamepadMapping.Role.UP, held)
        drawArm(canvas, 1, armW, armL, GamepadMapping.Role.DOWN, held)
        drawArm(canvas, 2, armW, armL, GamepadMapping.Role.LEFT, held)
        drawArm(canvas, 3, armW, armL, GamepadMapping.Role.RIGHT, held)

        fill.color = Color.argb(overlayAlpha, 210, 210, 210)
        canvas.drawCircle(dpadCx, dpadCy, armW * 0.55f, fill)
    }

    private fun drawArm(
        canvas: Canvas, dir: Int, armW: Float, armL: Float,
        role: GamepadMapping.Role, held: Set<GamepadMapping.Role>
    ) {
        fill.color = if (role in held)
            Color.argb(overlayAlpha, 0xFF, 0x8A, 0x3D)
        else
            Color.argb(overlayAlpha, 0xF2, 0xF2, 0xF2)
        when (dir) {
            0 -> canvas.drawRoundRect(dpadCx - armW, dpadCy - armL, dpadCx + armW, dpadCy, armW * 0.6f, armW * 0.6f, fill)
            1 -> canvas.drawRoundRect(dpadCx - armW, dpadCy, dpadCx + armW, dpadCy + armL, armW * 0.6f, armW * 0.6f, fill)
            2 -> canvas.drawRoundRect(dpadCx - armL, dpadCy - armW, dpadCx, dpadCy + armW, armW * 0.6f, armW * 0.6f, fill)
            3 -> canvas.drawRoundRect(dpadCx, dpadCy - armW, dpadCx + armL, dpadCy + armW, armW * 0.6f, armW * 0.6f, fill)
        }
    }

    private fun drawButtons(canvas: Canvas) {
        val held = currentRoles()
        val labels = mapOf(
            GamepadMapping.Role.A to "A",
            GamepadMapping.Role.B to "B",
            GamepadMapping.Role.X to "X",
            GamepadMapping.Role.Y to "Y",
        )
        for ((role, center) in centers) {
            val (cx, cy) = center
            fill.color = if (role in held)
                Color.argb(overlayAlpha, 0xFF, 0x8A, 0x3D)
            else
                Color.argb((overlayAlpha * 0.55f).toInt(), 0, 0, 0)
            canvas.drawCircle(cx, cy, actionBtnRadius, fill)
            stroke.color = Color.argb(overlayAlpha, 255, 255, 255)
            stroke.strokeWidth = actionBtnRadius * 0.08f
            canvas.drawCircle(cx, cy, actionBtnRadius, stroke)

            text.color = Color.argb(overlayAlpha, 255, 255, 255)
            text.textSize = actionBtnRadius * 1.05f
            canvas.drawText(labels[role] ?: "", cx, cy + text.textSize * 0.35f, text)
        }
    }

    private fun currentRoles(): Set<GamepadMapping.Role> {
        val set = HashSet<GamepadMapping.Role>()
        for (roles in pointerRoles.values) set.addAll(roles)
        return set
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN,
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    val pid = event.getPointerId(i)
                    val roles = rolesAt(event.getX(i), event.getY(i))
                    updatePointer(pid, roles)
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val pid = event.getPointerId(event.actionIndex)
                updatePointer(pid, emptySet())
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                for (pid in pointerRoles.keys.toList()) updatePointer(pid, emptySet())
            }
        }
        invalidate()
        return true
    }

    /** Which roles does a touch at (x, y) press? May be two (diagonal D-pad). */
    private fun rolesAt(x: Float, y: Float): Set<GamepadMapping.Role> {
        val result = HashSet<GamepadMapping.Role>()
        // D-pad half
        val d = hypot(x - dpadCx, y - dpadCy)
        if (d <= dpadR * 1.05f) {
            val nx = (x - dpadCx) / dpadR
            val ny = (y - dpadCy) / dpadR
            if (abs(nx) > deadZoneRatio) {
                result.add(if (nx > 0) GamepadMapping.Role.RIGHT else GamepadMapping.Role.LEFT)
            }
            if (abs(ny) > deadZoneRatio) {
                result.add(if (ny > 0) GamepadMapping.Role.DOWN else GamepadMapping.Role.UP)
            }
        }
        // Action buttons
        for ((role, center) in centers) {
            val (cx, cy) = center
            if (hypot(x - cx, y - cy) <= actionBtnRadius * 1.15f) {
                result.add(role)
            }
        }
        return result
    }

    /** Diffs a pointer's held roles, dispatching down/up accordingly. */
    private fun updatePointer(pid: Int, newRoles: Set<GamepadMapping.Role>) {
        val oldRoles = pointerRoles[pid] ?: emptySet()
        // Released roles
        for (role in oldRoles) {
            if (role !in newRoles) router.release(role)
        }
        // Pressed roles
        for (role in newRoles) {
            if (role !in oldRoles) router.press(role)
        }
        if (newRoles.isEmpty()) pointerRoles.remove(pid) else pointerRoles[pid] = newRoles
    }

    /** Releases every held key; call when hiding the overlay. */
    fun releaseAll() {
        pointerRoles.clear()
        router.releaseAll()
        invalidate()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != VISIBLE) releaseAll()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        releaseAll()
    }
}
