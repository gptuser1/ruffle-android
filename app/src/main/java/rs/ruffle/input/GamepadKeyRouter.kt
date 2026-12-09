package rs.ruffle.input

/**
 * Shared press/release router for gamepad roles. Both the on-screen
 * [VirtualGamepadView] and [PhysicalGamepadHandler] feed roles here, so a key
 * held by two sources isn't released until both let go (reference counted).
 *
 * Emits Ruffle key tags via [onKey].
 */
class GamepadKeyRouter {

    var onKey: ((tag: String, isDown: Boolean) -> Unit)? = null

    var mapping: GamepadMapping = GamepadMapping.DEFAULT
        set(value) { field = value }

    private val tagCount = HashMap<String, Int>()
    private val roleHeld = HashMap<GamepadMapping.Role, Int>()

    /** Press a role; down is emitted only on the 0->1 transition for its tag. */
    fun press(role: GamepadMapping.Role) {
        val roles = (roleHeld[role] ?: 0) + 1
        roleHeld[role] = roles
        if (roles > 1) return
        val tag = mapping.tagFor(role) ?: return
        val count = (tagCount[tag] ?: 0) + 1
        tagCount[tag] = count
        if (count == 1) onKey?.invoke(tag, true)
    }

    /** Release a role; up is emitted only when its tag's count hits 0. */
    fun release(role: GamepadMapping.Role) {
        val roles = (roleHeld[role] ?: 1) - 1
        if (roles > 0) { roleHeld[role] = roles; return }
        roleHeld.remove(role)
        val tag = mapping.tagFor(role) ?: return
        val count = (tagCount[tag] ?: 1) - 1
        if (count <= 0) {
            tagCount.remove(tag)
            onKey?.invoke(tag, false)
        } else {
            tagCount[tag] = count
        }
    }

    /** Release everything currently held (e.g. on hide/detach). */
    fun releaseAll() {
        val tags = tagCount.keys.toList()
        tagCount.clear()
        roleHeld.clear()
        for (tag in tags) onKey?.invoke(tag, false)
    }
}
