package com.winzone.companion

import com.winzone.companion.capture.FrameAnalysis
import com.winzone.companion.capture.MatchLifecycleDetector
import com.winzone.companion.data.state.MatchLayout
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MatchLifecycleDetectorTest {

    private fun frame(
        layout: MatchLayout,
        scoreA: Int? = 0,
        scoreB: Int? = 0,
        clockSeconds: Int? = 10,
        layoutConfidence: Float = 0.90f
    ) = FrameAnalysis(
        layout = layout,
        teamA = "ARS",
        teamB = "CHE",
        scoreA = scoreA,
        scoreB = scoreB,
        penA = null,
        penB = null,
        clockSeconds = clockSeconds,
        ocrConfidence = 0.85f,
        layoutConfidence = layoutConfidence,
        capturedAtMs = 1_000L,
        rawText = "",
        rawBlocks = emptyList(),
        frameWidth = 1280,
        frameHeight = 720
    )

    @Test
    fun `hasMatchStarted returns false before kickoff`() {
        assertFalse(MatchLifecycleDetector.hasMatchStarted(frame(MatchLayout.UNKNOWN), false))
        assertFalse(MatchLifecycleDetector.hasMatchStarted(frame(MatchLayout.IN_PLAY, layoutConfidence = 0.40f), false))
        assertFalse(
            MatchLifecycleDetector.hasMatchStarted(
                frame(MatchLayout.IN_PLAY, scoreA = null, scoreB = null, clockSeconds = null),
                false
            )
        )
    }

    @Test
    fun `hasMatchStarted returns true on confident in_play or kickoff trigger`() {
        assertTrue(MatchLifecycleDetector.hasMatchStarted(frame(MatchLayout.IN_PLAY), false))
        assertTrue(MatchLifecycleDetector.hasMatchStarted(frame(MatchLayout.UNKNOWN), true))
    }

    @Test
    fun `hasMatchEnded returns false during play and true on terminal layouts`() {
        assertFalse(MatchLifecycleDetector.hasMatchEnded(frame(MatchLayout.IN_PLAY), false))
        assertFalse(MatchLifecycleDetector.hasMatchEnded(frame(MatchLayout.FULL_TIME, layoutConfidence = 0.30f), false))

        assertTrue(MatchLifecycleDetector.hasMatchEnded(frame(MatchLayout.FULL_TIME), false))
        assertTrue(MatchLifecycleDetector.hasMatchEnded(frame(MatchLayout.OPPONENT_DISCONNECTED), false))
        assertTrue(MatchLifecycleDetector.hasMatchEnded(frame(MatchLayout.OPPONENT_CONCEDED), false))
        assertTrue(MatchLifecycleDetector.hasMatchEnded(frame(MatchLayout.IN_PLAY), true))
    }
}
