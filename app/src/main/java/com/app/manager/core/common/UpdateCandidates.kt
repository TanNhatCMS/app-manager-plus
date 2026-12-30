package com.app.manager.core.common

import com.app.manager.domain.model.AppStatus
import com.app.manager.domain.model.RevancedApp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/** Background checks use the same computed eligibility and vendor/channel visibility as the UI. */
object UpdateCandidates {
    suspend fun from(results: Flow<Result<List<RevancedApp>>>, showBeta: Boolean): List<RevancedApp> {
        return when (val result = results.first { it !is Result.Loading }) {
            is Result.Success -> result.data.filter {
                it.status == AppStatus.UPDATE_AVAILABLE && (it.vendor == null || it.vendor == "morphe") &&
                    (showBeta || it.channel != "beta")
            }
            is Result.Error -> throw result.exception
            Result.Loading -> emptyList()
        }
    }
}
