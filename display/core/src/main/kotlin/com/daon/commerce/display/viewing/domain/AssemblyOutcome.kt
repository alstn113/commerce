package com.daon.commerce.display.viewing.domain

sealed interface AssemblyOutcome {
    data class Ready(val snapshot: ExhibitionSnapshot) : AssemblyOutcome

    data object NotFound : AssemblyOutcome

    data class Failed(val failure: AssemblyFailure) : AssemblyOutcome
}
