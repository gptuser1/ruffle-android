package rs.ruffle.input

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent

/**
 * Translates physical Bluetooth/USB gamepad input into [GamepadKeyRouter] role
 * events. Call from the Activity's dispatchKeyEvent / dispatchGenericMotionEvent.
 *
 * Handled:
 *  - Buttons: KEYCODE_BUTTON_A/B/X/Y, KEYCODE_DPAD_UP/DOWN/LEFT/RIGHT,
 *    KEYCODE_BUTTON_MODE (the guide / Home key), shoulders, triggers and stick clicks
 *  - Analog sticks: left-stick X/Y axes and hat axes, thresholded into D-pad roles
 */
class PhysicalGamepadHandler(private val router: GamepadKeyRouter) {

    private val stickThreshold = 0.5f
    private var hatX = 0f
    private var hatY = 0f

    /** Returns true if the event was a gamepad event we handled. */
    fun onKeyEvent(event: KeyEvent): Boolean {
        val role = keyCodeToRole(event.keyCode) ?: return false
        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                // Ignore auto-repeat; the router is idempotent but this keeps it clean.
                if (event.repeatCount == 0) router.press(role)
            }
            KeyEvent.ACTION_UP -> router.release(role)
            else -> return false
        }
        return true
    }

    /** Returns true if the motion event was a handled gamepad stick/hat move. */
    fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_MOVE) return false
        val source = event.source
        val isJoystick = (source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
        val isDpad = (source and InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD
        if (!isJoystick && !isDpad) return false

        // Analog stick (or hat) -> direction roles, edge-triggered by sign changes.
        val x = pickAxis(event, MotionEvent.AXIS_X, MotionEvent.AXIS_HAT_X)
        val y = pickAxis(event, MotionEvent.AXIS_Y, MotionEvent.AXIS_HAT_Y)
        applyAxis(x, y)
        return true
    }

    private fun pickAxis(event: MotionEvent, stickAxis: Int, hatAxis: Int): Float {
        val hat = event.getAxisValue(hatAxis)
        if (hat != 0f) return hat
        return event.getAxisValue(stickAxis)
    }

    private fun applyAxis(x: Float, y: Float) {
        // Horizontal
        if (x <= -stickThreshold) setDir(GamepadMapping.Role.LEFT, GamepadMapping.Role.RIGHT, left = true)
        else if (x >= stickThreshold) setDir(GamepadMapping.Role.LEFT, GamepadMapping.Role.RIGHT, left = false)
        else releaseDir(GamepadMapping.Role.LEFT, GamepadMapping.Role.RIGHT)

        // Vertical (stick up is negative)
        if (y <= -stickThreshold) setDir(GamepadMapping.Role.UP, GamepadMapping.Role.DOWN, left = true)
        else if (y >= stickThreshold) setDir(GamepadMapping.Role.UP, GamepadMapping.Role.DOWN, left = false)
        else releaseDir(GamepadMapping.Role.UP, GamepadMapping.Role.DOWN)
    }

    private var leftHeld = false
    private var rightHeld = false
    private var upHeld = false
    private var downHeld = false

    private fun setDir(neg: GamepadMapping.Role, pos: GamepadMapping.Role, left: Boolean) {
        val target = if (left) neg else pos
        val other = if (left) pos else neg
        val otherHeld = when (other) {
            GamepadMapping.Role.LEFT -> leftHeld
            GamepadMapping.Role.RIGHT -> rightHeld
            GamepadMapping.Role.UP -> upHeld
            GamepadMapping.Role.DOWN -> downHeld
            else -> false
        }
        if (otherHeld) router.release(other)
        setHeld(other, false)
        if (!isHeld(target)) {
            router.press(target)
            setHeld(target, true)
        }
    }

    private fun releaseDir(a: GamepadMapping.Role, b: GamepadMapping.Role) {
        if (isHeld(a)) { router.release(a); setHeld(a, false) }
        if (isHeld(b)) { router.release(b); setHeld(b, false) }
    }

    private fun isHeld(role: GamepadMapping.Role): Boolean = when (role) {
        GamepadMapping.Role.LEFT -> leftHeld
        GamepadMapping.Role.RIGHT -> rightHeld
        GamepadMapping.Role.UP -> upHeld
        GamepadMapping.Role.DOWN -> downHeld
        else -> false
    }

    private fun setHeld(role: GamepadMapping.Role, held: Boolean) {
        when (role) {
            GamepadMapping.Role.LEFT -> leftHeld = held
            GamepadMapping.Role.RIGHT -> rightHeld = held
            GamepadMapping.Role.UP -> upHeld = held
            GamepadMapping.Role.DOWN -> downHeld = held
            else -> {}
        }
    }

    private fun keyCodeToRole(keyCode: Int): GamepadMapping.Role? = when (keyCode) {
        KeyEvent.KEYCODE_BUTTON_A -> GamepadMapping.Role.A
        KeyEvent.KEYCODE_BUTTON_B -> GamepadMapping.Role.B
        KeyEvent.KEYCODE_BUTTON_X -> GamepadMapping.Role.X
        KeyEvent.KEYCODE_BUTTON_Y -> GamepadMapping.Role.Y
        KeyEvent.KEYCODE_BUTTON_L1 -> GamepadMapping.Role.L1
        KeyEvent.KEYCODE_BUTTON_L2 -> GamepadMapping.Role.L2
        KeyEvent.KEYCODE_BUTTON_R1 -> GamepadMapping.Role.R1
        KeyEvent.KEYCODE_BUTTON_R2 -> GamepadMapping.Role.R2
        KeyEvent.KEYCODE_BUTTON_START -> GamepadMapping.Role.START
        KeyEvent.KEYCODE_BUTTON_SELECT -> GamepadMapping.Role.SELECT
        KeyEvent.KEYCODE_BUTTON_THUMBL -> GamepadMapping.Role.THUMB_L
        KeyEvent.KEYCODE_BUTTON_THUMBR -> GamepadMapping.Role.THUMB_R
        KeyEvent.KEYCODE_BUTTON_MODE -> GamepadMapping.Role.HOME
        KeyEvent.KEYCODE_DPAD_UP -> GamepadMapping.Role.UP
        KeyEvent.KEYCODE_DPAD_DOWN -> GamepadMapping.Role.DOWN
        KeyEvent.KEYCODE_DPAD_LEFT -> GamepadMapping.Role.LEFT
        KeyEvent.KEYCODE_DPAD_RIGHT -> GamepadMapping.Role.RIGHT
        else -> null
    }
}
