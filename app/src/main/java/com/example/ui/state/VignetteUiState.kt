package com.example.ui.state

import androidx.compose.runtime.Immutable
import com.example.data.model.StudyMode

/**
 * UI state for a single clinical vignette / QBank question card.
 */
@Immutable
data class VignetteUiState(
    val optionsRevealed: Boolean = false,
    val socraticProbeVisible: Boolean = false,
    val selectedOptionIndex: Int? = null,
    val isOptionLocked: Boolean = false,
    val showRationale: Boolean = false
) {
    fun revealOptions(): VignetteUiState = copy(optionsRevealed = true)

    fun toggleSocraticProbe(mode: StudyMode, isSubmitted: Boolean = false): VignetteUiState {
        if (mode == StudyMode.TEST && !isSubmitted) {
            return copy(socraticProbeVisible = false)
        }
        return copy(socraticProbeVisible = !socraticProbeVisible)
    }

    fun selectOption(
        optionIndex: Int,
        mode: StudyMode,
        isSubmitted: Boolean = false
    ): VignetteUiState {
        if (isOptionLocked || isSubmitted) return this
        return when (mode) {
            StudyMode.PRACTICE,
            StudyMode.PROBE -> copy(
                optionsRevealed = true,
                selectedOptionIndex = optionIndex,
                isOptionLocked = true,
                showRationale = true
            )
            StudyMode.TEST -> copy(
                optionsRevealed = true,
                selectedOptionIndex = optionIndex,
                isOptionLocked = false,
                showRationale = false
            )
        }
    }

    fun withBlockSubmitted(mode: StudyMode): VignetteUiState = copy(
        optionsRevealed = true,
        isOptionLocked = true,
        showRationale = true
    )

    companion object {
        fun resetForQuestion(mode: StudyMode): VignetteUiState = VignetteUiState(
            optionsRevealed = false,
            socraticProbeVisible = (mode == StudyMode.PROBE),
            selectedOptionIndex = null,
            isOptionLocked = false,
            showRationale = false
        )

        fun initialForQuestion(
            mode: StudyMode,
            selectedOptionIndex: Int? = null,
            isSubmitted: Boolean = false
        ): VignetteUiState {
            if (isSubmitted) {
                return VignetteUiState(
                    optionsRevealed = true,
                    socraticProbeVisible = (mode == StudyMode.PROBE),
                    selectedOptionIndex = selectedOptionIndex,
                    isOptionLocked = true,
                    showRationale = true
                )
            }
            if (selectedOptionIndex != null) {
                return when (mode) {
                    StudyMode.PRACTICE,
                    StudyMode.PROBE -> VignetteUiState(
                        optionsRevealed = true,
                        socraticProbeVisible = (mode == StudyMode.PROBE),
                        selectedOptionIndex = selectedOptionIndex,
                        isOptionLocked = true,
                        showRationale = true
                    )
                    StudyMode.TEST -> VignetteUiState(
                        optionsRevealed = true,
                        socraticProbeVisible = false,
                        selectedOptionIndex = selectedOptionIndex,
                        isOptionLocked = false,
                        showRationale = false
                    )
                }
            }
            return resetForQuestion(mode)
        }
    }
}
