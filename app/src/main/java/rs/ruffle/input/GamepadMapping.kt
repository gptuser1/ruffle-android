package rs.ruffle.input

import org.json.JSONObject

/**
 * Per-game gamepad mapping: a controller role -> a Ruffle key tag.
 *
 * A role mapped to [NONE] is ignored, which is how a button the player never
 * needs (a shoulder paddle, say) can be switched off without inventing a key.
 * Tags must be ones the native `keycodes.rs` understands; [VALID_TAGS] is the
 * single source of truth for the editor.
 */
data class GamepadMapping(
    val tags: Map<Role, String> = DEFAULT_TAGS,
) {
    /** Tag to press for [role], or null when the role is switched off. */
    fun tagFor(role: Role): String? = tags[role]?.takeIf { it.isNotEmpty() && it != NONE }

    fun with(role: Role, tag: String): GamepadMapping =
        copy(tags = tags + (role to tag))

    fun toJson(): JSONObject = JSONObject().apply {
        tags.forEach { (role, tag) -> put(role.key, tag) }
    }

    /** Display name for the current target, used across the UI. */
    fun labelFor(role: Role): String = tagFor(role)?.let(::tagLabel) ?: "不映射"

    /**
     * Controller roles. D-pad and face buttons keep the familiar names; the rest
     * cover what a Bluetooth pad actually exposes on Android.
     */
    enum class Role(val key: String, val display: String, val group: String) {
        UP("up", "十字键 上", GROUP_DPAD),
        DOWN("down", "十字键 下", GROUP_DPAD),
        LEFT("left", "十字键 左", GROUP_DPAD),
        RIGHT("right", "十字键 右", GROUP_DPAD),
        A("a", "A", GROUP_FACE),
        B("b", "B", GROUP_FACE),
        X("x", "X", GROUP_FACE),
        Y("y", "Y", GROUP_FACE),
        L1("l1", "L1", GROUP_SHOULDER),
        L2("l2", "L2", GROUP_SHOULDER),
        R1("r1", "R1", GROUP_SHOULDER),
        R2("r2", "R2", GROUP_SHOULDER),
        SELECT("select", "SELECT", GROUP_MENU),
        START("start", "START", GROUP_MENU),
        HOME("home", "HOME", GROUP_MENU),
        THUMB_L("thumb_l", "左摇杆按下", GROUP_STICK),
        THUMB_R("thumb_r", "右摇杆按下", GROUP_STICK),
    }

    companion object {
        const val NONE = "none"

        const val GROUP_DPAD = "方向"
        const val GROUP_FACE = "功能键"
        const val GROUP_SHOULDER = "肩键"
        const val GROUP_MENU = "菜单键"
        const val GROUP_STICK = "摇杆"

        val GROUPS = listOf(GROUP_DPAD, GROUP_FACE, GROUP_SHOULDER, GROUP_MENU, GROUP_STICK)

        /** Tags accepted by the native `key_tag_to_key_descriptor`. */
        val VALID_TAGS: List<String> =
            ('A'..'Z').map { it.toString() } +
                (0..9).map { it.toString() } +
                listOf("UP", "DOWN", "LEFT", "RIGHT", "SPACE", "ALT", "CTRL") +
                listOf("SHIFT", "ENTER", "TAB", "ESC", "BACKSPACE")

        /** Human readable target for a tag; letters and digits speak for themselves. */
        fun tagLabel(tag: String): String = when (tag) {
            "UP" -> "方向键 上"
            "DOWN" -> "方向键 下"
            "LEFT" -> "方向键 左"
            "RIGHT" -> "方向键 右"
            "SPACE" -> "空格"
            "ALT" -> "Alt"
            "CTRL" -> "Ctrl"
            "SHIFT" -> "Shift"
            "ENTER" -> "回车"
            "TAB" -> "Tab"
            "ESC" -> "Esc"
            "BACKSPACE" -> "退格"
            NONE -> "不映射"
            else -> tag
        }

        private val DEFAULT_TAGS: Map<Role, String> = mapOf(
            Role.UP to "UP",
            Role.DOWN to "DOWN",
            Role.LEFT to "LEFT",
            Role.RIGHT to "RIGHT",
            Role.A to "SPACE",
            Role.B to "J",
            Role.X to "K",
            Role.Y to "S",
            Role.L1 to "U",
            Role.L2 to "I",
            Role.R1 to "O",
            Role.R2 to "P",
            Role.START to "ENTER",
            Role.SELECT to "ESC",
            // The guide button is what a pad fires when the player wants to leave a game, so it
            // stays silent until someone maps it on purpose.
            Role.HOME to NONE,
            Role.THUMB_L to NONE,
            Role.THUMB_R to NONE,
        )

        val DEFAULT = GamepadMapping()

        fun fromJson(o: JSONObject, fallback: GamepadMapping = DEFAULT): GamepadMapping {
            val merged = fallback.tags.toMutableMap()
            Role.entries.forEach { role ->
                if (o.has(role.key)) {
                    val value = o.optString(role.key, merged[role] ?: NONE)
                    if (value.isNotEmpty()) merged[role] = value
                }
            }
            return GamepadMapping(merged)
        }
    }
}
