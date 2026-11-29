package com.orion.voicelab.engineering

import kotlinx.coroutines.CancellationException

/**
 * Converts expected operation failures to Result without swallowing structured cancellation.
 * Use around suspend work; coroutine cancellation must always reach its owner.
 */
internal suspend fun <T> runCatchingCancellable(
    block: suspend () -> T
): Result<T> = try {
    Result.success(block())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (error: Exception) {
    Result.failure(error)
}
