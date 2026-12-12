package com.winzone.companion.capture

import com.winzone.companion.data.state.MatchLayout
import com.winzone.companion.util.Constants

/**
 * Pure-Kotlin detector that decides when a match has started and when it has ended
 * so video recording only runs during active match play.
 */
object MatchLifecycleDetector {

    private val terminalLayouts = setOf(
        MatchLayout.FULL_TIME,
        MatchLayout.OPPONENT_DISCONNECTED,
        MatchLayout.OPPONENT_CONCEDED
    )

    fun hasMatchStarted(analysis: FrameAnalysis, isKickoffTriggered: Boolean): Boolean {
        if (isKickoffTriggered) return true
        if (analysis.layout != MatchLayout.IN_PLAY) return false
        if (analysis.layoutConfidence < Constants.LAYOUT_CONFIDENCE_THRESHOLD) return false
        return analysis.clockSeconds != null || (analysis.scoreA != null && analysis.scoreB != null)
    }

    fun hasMatchEnded(analysis: FrameAnalysis, isFinalizeTriggered: Boolean): Boolean {
        if (isFinalizeTriggered) return true
        return analysis.layout in terminalLayouts &&
            analysis.layoutConfidence >= Constants.LAYOUT_CONFIDENCE_THRESHOLD
    }
}
