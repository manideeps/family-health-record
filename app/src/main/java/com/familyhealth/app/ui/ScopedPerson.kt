package com.familyhealth.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.familyhealth.app.domain.logic.PersonScope
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.repository.HealthRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The person a person-only screen shows (DESIGN-V3 section 4). [id] starts as the route argument, or the scope
 * resolution ([PersonScope]) when there is none; [select] changes this screen's person only and remembers it as
 * the last scoped person. It never calls `selectPerson`, so the household-wide scope is untouched.
 */
@Stable
internal class ScopedPerson(val id: String?, val select: (String) -> Unit)

@Composable
internal fun rememberScopedPerson(
    state: HealthState,
    routePersonId: String?,
    repository: HealthRepository,
    scope: CoroutineScope,
    prefer: (String) -> Boolean = { false },
): ScopedPerson {
    // A deliberate change of the household scope wins over an earlier in-screen choice.
    var chosen by rememberSaveable(routePersonId, state.selectedPersonId) { mutableStateOf(routePersonId) }
    val id = chosen?.takeIf { candidate -> state.people.any { it.id == candidate } } ?: PersonScope.resolve(state, prefer)
    return ScopedPerson(id) { picked ->
        chosen = picked
        scope.launch { repository.rememberScopedPerson(picked) }
    }
}
