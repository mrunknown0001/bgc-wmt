package com.wmt.app.domain.im

import com.squareup.moshi.Moshi
import com.wmt.app.data.remote.dto.ImCustomStatusRequest
import com.wmt.app.data.repository.customStatusJson
import com.wmt.app.domain.im.LifecycleSignal.BACKGROUND
import com.wmt.app.domain.im.LifecycleSignal.DISABLED
import com.wmt.app.domain.im.LifecycleSignal.ENABLED
import com.wmt.app.domain.im.LifecycleSignal.FOREGROUND
import com.wmt.app.domain.im.LifecycleSignal.SIGNED_IN
import com.wmt.app.domain.im.LifecycleSignal.SIGNED_OUT
import org.junit.Assert.assertEquals
import org.junit.Test

class PresenceAndStatusTest {

    /** Whether the heartbeat runs after each signal in turn. */
    private fun liveAfter(vararg signals: LifecycleSignal): List<Boolean> {
        var liveness = Liveness()
        return signals.map { signal ->
            liveness = liveness.on(signal)
            liveness.live
        }
    }

    @Test
    fun `the heartbeat starts on foreground once enabled and stops in the background`() {
        assertEquals(
            listOf(false, false, true, false, true),
            liveAfter(SIGNED_IN, FOREGROUND, ENABLED, BACKGROUND, FOREGROUND),
        )
    }

    @Test
    fun `a revoke or a sign-out stops it, and a new sign-in waits for the server`() {
        assertEquals(
            listOf(false, false, true, false),
            liveAfter(SIGNED_IN, FOREGROUND, ENABLED, DISABLED),
        )
        assertEquals(
            listOf(false, false, true, false, false, true),
            liveAfter(SIGNED_IN, FOREGROUND, ENABLED, SIGNED_OUT, SIGNED_IN, ENABLED),
        )
    }

    @Test
    fun `a 429 skips one beat`() {
        assertEquals(1, beatsUntilNext(rateLimited = false))
        assertEquals(2, beatsUntilNext(rateLimited = true))
    }

    private val adapter = Moshi.Builder().build().adapter(ImCustomStatusRequest::class.java).serializeNulls()

    @Test
    fun `a preset sends its emoji and text`() {
        val preset = CUSTOM_STATUS_PRESETS.first { it.text == "On vacation" }
        assertEquals(
            """{"emoji":"🌴","text":"On vacation"}""",
            customStatusJson(adapter, preset.emoji, preset.text),
        )
    }

    @Test
    fun `a text-only status sends a null emoji`() {
        assertEquals("""{"emoji":null,"text":"Back at 3"}""", customStatusJson(adapter, "", " Back at 3 "))
    }

    @Test
    fun `clearing sends both as null`() {
        assertEquals("""{"emoji":null,"text":null}""", customStatusJson(adapter, null, null))
    }

    @Test
    fun `there are eight presets`() {
        assertEquals(
            listOf(
                "Feeling happy", "On vacation", "In a meeting", "Working from home",
                "Out sick", "Commuting", "Focusing", "Out for lunch",
            ),
            CUSTOM_STATUS_PRESETS.map { it.text },
        )
    }
}
