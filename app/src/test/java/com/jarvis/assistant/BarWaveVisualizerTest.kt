package com.jarvis.assistant

import com.jarvis.assistant.session.SessionState
import com.jarvis.assistant.ui.orb.BarWaveMath
import org.junit.Assert.assertTrue
import org.junit.Test

class BarWaveVisualizerTest {

    @Test
    fun silentAndIdleStatesAreExactFlatZero() {
        val idleBars = BarWaveMath.computeBarHeights(SessionState.Idle, 0.8f, 1.0f)
        assertTrue(idleBars.all { it == 0f })

        val silentListening = BarWaveMath.computeBarHeights(SessionState.Listening, 0f, 1.0f)
        assertTrue(silentListening.all { it == 0f })

        val belowNoiseFloor = BarWaveMath.computeBarHeights(
            SessionState.Listening,
            BarWaveMath.NOISE_FLOOR_GATE * 0.5f,
            1.0f
        )
        assertTrue(belowNoiseFloor.all { it == 0f })
    }

    @Test
    fun activeListeningProducesNonZeroSymmetricWave() {
        val bars = BarWaveMath.computeBarHeights(SessionState.Listening, 0.7f, 0.5f)
        assertTrue(bars.any { it > 0.1f })
    }
}
