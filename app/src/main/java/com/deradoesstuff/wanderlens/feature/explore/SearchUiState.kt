package com.deradoesstuff.wanderlens.feature.explore

import com.deradoesstuff.wanderlens.domain.model.Place

/**
 * State of the autocomplete place search overlay on Explore.
 */
sealed interface SearchUiState {
    data object Idle : SearchUiState
    data object Loading : SearchUiState
    data class Success(val places: List<Place>) : SearchUiState
    data object Empty : SearchUiState
    data class Error(val message: String) : SearchUiState
}
