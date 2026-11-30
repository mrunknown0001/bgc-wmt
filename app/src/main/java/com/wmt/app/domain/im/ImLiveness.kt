package com.wmt.app.domain.im

/** What the app has said about itself that decides whether chat is live. */
enum class LifecycleSignal { SIGNED_IN, SIGNED_OUT, FOREGROUND, BACKGROUND, ENABLED, DISABLED }

/**
 * Whether this device is "live" for chat: signed in, in the foreground and enabled by
 * the server. Live means the heartbeat runs (and the socket is up); anything else means
 * the server stops seeing beats, treats the person as away from the app within 90
 * seconds, and starts sending pushes.
 */
data class Liveness(
    val signedIn: Boolean = false,
    val foreground: Boolean = false,
    val enabled: Boolean = false,
) {
    val live: Boolean get() = signedIn && foreground && enabled

    fun on(signal: LifecycleSignal): Liveness = when (signal) {
        LifecycleSignal.SIGNED_IN -> copy(signedIn = true)
        // Signing out also forgets the server's answer: the next person must be asked again.
        LifecycleSignal.SIGNED_OUT -> copy(signedIn = false, enabled = false)
        LifecycleSignal.FOREGROUND -> copy(foreground = true)
        LifecycleSignal.BACKGROUND -> copy(foreground = false)
        LifecycleSignal.ENABLED -> copy(enabled = true)
        LifecycleSignal.DISABLED -> copy(enabled = false)
    }
}

/**
 * The beats a heartbeat loop sends for a run of results: a 429 skips the next beat, as
 * the server asks, and anything else carries on at the interval. Returns the delay
 * before the next beat in multiples of the interval.
 */
fun beatsUntilNext(rateLimited: Boolean): Int = if (rateLimited) 2 else 1

/** The custom status presets, which save in one tap. */
val CUSTOM_STATUS_PRESETS: List<CustomStatus> = listOf(
    CustomStatus("😊", "Feeling happy"),
    CustomStatus("🌴", "On vacation"),
    CustomStatus("📅", "In a meeting"),
    CustomStatus("🏠", "Working from home"),
    CustomStatus("🤒", "Out sick"),
    CustomStatus("🚗", "Commuting"),
    CustomStatus("🎯", "Focusing"),
    CustomStatus("🍽️", "Out for lunch"),
)

/** The most a custom status text may hold. */
const val CUSTOM_STATUS_MAX_TEXT = 100

/**
 * What `PUT /api/im/me/custom-status` is sent: blank halves become null, and both null
 * clears the status.
 */
fun customStatusBody(emoji: String?, text: String?): Pair<String?, String?> =
    emoji?.trim()?.takeIf { it.isNotEmpty() } to text?.trim()?.takeIf { it.isNotEmpty() }
