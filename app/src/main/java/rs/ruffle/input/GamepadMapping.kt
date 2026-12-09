package rs.ruffle.input

import org.json.JSONObject

/**
 * Per-game button mapping: a virtual/physical gamepad role -> a Ruffle key tag.
 *
 * The tag must be one that [rs.ruffle] understands in `keycodes.rs`
 * (A-Z, 0-9, UP/DOWN/LEFT/RIGHT, SPACE, ALT, CTRL). Anything else is silently
 * dropped by the native layer, so [VALID_TAGS] is used to constrain the editor.
 */
data class GamepadMapping(
    val up: String = "UP",
    val down: String = "DOWN",
    val left: String = "LEFT",
    val right: String = "RIGHT",
    val a: String = "SPACE",
    val b: String = "J",
    val x: String = "K",
    val y: String = "S",
) {
    /** Role -> tag, used by the input layer to translate presses. */
    fun tagFor(role: Role): String = when (role) {
        Role.UP -> up
        Role.DOWN -> down
        Role.LEFT -> left
        Role.RIGHT -> right
        Role.A -> a
        Role.B -> b
        Role.X -> x
        Role.Y -> y
    }

    fun with(role: Role, tag: String): GamepadMapping = when (role) {
        Role.UP -> copy(up = tag)
        Role.DOWN -> copy(down = tag)
        Role.LEFT -> copy(left = tag)
        Role.RIGHT -> copy(right = tag)
        Role.A -> copy(a = tag)
        Role.B -> copy(b = tag)
        Role.X -> copy(x = tag)
        Role.Y -> copy(y = tag)
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("up", up); put("down", down); put("left", left); put("right", right)
        put("a", a); put("b", b); put("x", x); put("y", y)
    }

    enum class Role {
        UP, DOWN, LEFT, RIGHT, A, B, X, Y
    }

    companion object {
        /** Tags accepted by the native key_tag_to_key_descriptor. */
        val VALID_TAGS: List<String> =
            ('A'..'Z').map { it.toString() } +
                (0..9).map { it.toString() } +
                listOf("UP", "DOWN", "LEFT", "RIGHT", "SPACE", "ALT", "CTRL")

        val DEFAULT = GamepadMapping()

        fun fromJson(o: JSONObject, fallback: GamepadMapping = DEFAULT): GamepadMapping =
            GamepadMapping(
                up = o.optString("up", fallback.up),
                down = o.optString("down", fallback.down),
                left = o.optString("left", fallback.left),
                right = o.optString("right", fallback.right),
                a = o.optString("a", fallback.a),
                b = o.optString("b", fallback.b),
                x = o.optString("x", fallback.x),
                y = o.optString("y", fallback.y),
            )
    }
}
