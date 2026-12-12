package com.glacialhex.hearth.protocol

/**
 * A command the app sends. [text] is the exact line (without the newline), and the
 * board confirms it with `ACK:<text>`.
 */
sealed interface BoardCommand {
    val text: String

    data class Lamp(val on: Boolean) : BoardCommand {
        override val text get() = "LAMP:${on.digit}"
    }

    data class Plug(val on: Boolean) : BoardCommand {
        override val text get() = "PLUG:${on.digit}"
    }

    data class Limit(val celsius: Int) : BoardCommand {
        override val text get() = "LIMIT:$celsius"
    }

    data object Status : BoardCommand {
        override val text get() = "STATUS?"
    }

    data class Lock(val locked: Boolean) : BoardCommand {
        override val text get() = "LOCK:${locked.digit}"
    }

    /** Turns the extra messages (motion, light, gas, latch...) on or off for this link. */
    data class Extended(val on: Boolean) : BoardCommand {
        override val text get() = "EXT:${on.digit}"
    }

    /**
     * Commands that change the same setting share a key, so a newer one replaces an
     * older one that is still waiting for its ACK.
     */
    val key: String get() = text.takeWhile { it != ':' && it != '?' }

    companion object {
        const val LAMP = "LAMP"
        const val PLUG = "PLUG"
        const val LIMIT = "LIMIT"
        const val LOCK = "LOCK"

        fun parse(raw: String): BoardCommand? {
            val text = raw.trim().uppercase()
            if (text == "STATUS?") return Status
            val colon = text.indexOf(':')
            if (colon < 0) return null
            val value = text.substring(colon + 1)
            return when (text.substring(0, colon)) {
                LAMP -> flag(value)?.let(::Lamp)
                PLUG -> flag(value)?.let(::Plug)
                LOCK -> flag(value)?.let(::Lock)
                "EXT" -> flag(value)?.let(::Extended)
                LIMIT -> integer(value)?.let(::Limit)
                else -> null
            }
        }
    }
}

internal val Boolean.digit: Int get() = if (this) 1 else 0
