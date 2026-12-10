package rs.ruffle.input

import org.json.JSONArray
import org.json.JSONObject

/**
 * Per-game gamepad mapping: a controller role -> the Ruffle key tags to press.
 *
 * A role may hold more than one tag, which is how a fighting game's
 * "J + K" style combination move is expressed: every tag goes down in the same
 * tick and comes back up together. An empty list means the role is ignored,
 * which is how a button the player never needs can be switched off without
 * inventing a key.
 *
 * Tags must be ones the native `keycodes.rs` understands; [VALID_TAGS] is the
 * single source of truth for the editor.
 */
data class GamepadMapping(
    val tags: Map<Role, List<String>> = DEFAULT_TAGS,
) {
    /** Tags to press for [role]; empty when the role is switched off. */
    fun tagsFor(role: Role): List<String> = tags[role].orEmpty()

    fun with(role: Role, tags: List<String>): GamepadMapping =
        copy(tags = this.tags + (role to tags.filter { it.isNotEmpty() && it != NONE }))

    fun toJson(): JSONObject = JSONObject().apply {
        tags.forEach { (role, list) ->
            when (list.size) {
                // Keep the single-key form so files written by older builds and
                // by hand stay readable.
                0 -> put(role.key, NONE)
                1 -> put(role.key, list[0])
                else -> put(role.key, JSONArray(list))
            }
        }
    }

    /** Display name for the current target, used across the UI. */
    fun labelFor(role: Role): String {
        val list = tagsFor(role)
        return if (list.isEmpty()) "不映射" else list.joinToString(" + ") { tagLabel(it) }
    }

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

        /**
         * Defaults follow the pad's own layout rather than an arbitrary list:
         * the four face buttons sit in a diamond (Y on top, X left, B right,
         * A bottom) and map to the same diamond on the keyboard (I on top, U
         * left, K right, J bottom), which is the J/K/U/I block most 4399
         * fighting games expect. Shoulders fall on O and the space bar, so a
         * side-scroller that jumps with space still works.
         */
        private val DEFAULT_TAGS: Map<Role, List<String>> = mapOf(
            Role.UP to listOf("UP"),
            Role.DOWN to listOf("DOWN"),
            Role.LEFT to listOf("LEFT"),
            Role.RIGHT to listOf("RIGHT"),
            Role.A to listOf("J"),
            Role.B to listOf("K"),
            Role.X to listOf("U"),
            Role.Y to listOf("I"),
            Role.L1 to listOf("O"),
            Role.L2 to emptyList(),
            Role.R1 to listOf("SPACE"),
            Role.R2 to emptyList(),
            Role.START to listOf("ENTER"),
            Role.SELECT to listOf("ESC"),
            // The guide button is what a pad fires when the player wants to leave a game, so it
            // stays silent until someone maps it on purpose.
            Role.HOME to emptyList(),
            Role.THUMB_L to emptyList(),
            Role.THUMB_R to emptyList(),
        )

        val DEFAULT = GamepadMapping()

        fun fromJson(o: JSONObject, fallback: GamepadMapping = DEFAULT): GamepadMapping {
            val merged = fallback.tags.toMutableMap()
            Role.entries.forEach { role ->
                if (!o.has(role.key)) return@forEach
                val parsed: List<String>? = when (val raw = o.opt(role.key)) {
                    is JSONArray -> (0 until raw.length())
                        .map { raw.optString(it) }
                        .filter { it.isNotEmpty() && it != NONE }
                    is String -> if (raw.isEmpty() || raw == NONE) emptyList() else listOf(raw)
                    else -> null
                }
                if (parsed != null) merged[role] = parsed
            }
            return GamepadMapping(merged)
        }
    }
}
