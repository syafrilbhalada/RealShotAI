package com.realshot.ai.analysis

import com.realshot.ai.data.UserPreset
import com.realshot.ai.data.UserPresetStore
import com.realshot.ai.engine.EditParams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PresetShareTest {
    @Test
    fun presetRoundTripsAsParametersNotPixels() {
        val params = EditParams().withAll(mapOf("contrast" to 9f, "sensorNoise" to 20f))
        val text = UserPresetStore.toShareText(UserPreset("x", "Tes", 0L, params, "manual"))
        val back = UserPresetStore.parseShareText(text)
        assertNotNull(back)
        assertEquals("Tes", back!!.first)
        assertTrue(back.second.sameAs(params))
        assertNull(UserPresetStore.parseShareText("bukan json"))
        assertNull(UserPresetStore.parseShareText("{\"a\":1}"))
    }
}
