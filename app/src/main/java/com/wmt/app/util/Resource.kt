package com.wmt.app.util

/**
 * A generic wrapper describing the outcome of a data operation that may surface
 * cached data alongside a loading or error state.
 */
sealed interface Resource<out T> {
    data class Success<T>(val data: T) : Resource<T>

    data class Loading<T>(val data: T? = null) : Resource<T>

    data class Error<T>(
        val error: AppError,
        val data: T? = null,
    ) : Resource<T>
}

/** Domain-level classification of failures, mapped from HTTP/IO errors. */
sealed class AppError(val message: String) {
    companion object {
        /** What every "not found" says, whatever the server wrote. */
        const val NOT_FOUND_MESSAGE = "Record not found or deleted. Please report this to your administrator."
    }

    data object Unauthorized : AppError("Your session has expired. Please log in again.")
    data class Validation(val fieldErrors: Map<String, List<String>>, val summary: String) :
        AppError(summary)
    /**
     * 403 — the person genuinely may not do this; the detail is the server's own words.
     * [code] is set when the server names the refusal, e.g. `im_not_enabled`.
     */
    data class Forbidden(val detail: String, val code: String? = null) : AppError(detail)

    /**
     * 404 — the thing does not exist, or this person is not allowed to know it does.
     * Always the same plain words: see [NOT_FOUND_MESSAGE].
     */
    data class NotFound(val detail: String = NOT_FOUND_MESSAGE) : AppError(detail)

    /** 410 — it existed and is gone for good; [code] says why (`attachment_expired`). */
    data class Gone(val detail: String, val code: String? = null) : AppError(detail)

    /**
     * 429 — the API throttled us. [retryAfterSeconds] is the `Retry-After` delta the
     * server asked us to wait; callers back off on it instead of retrying immediately.
     */
    data class RateLimited(val detail: String, val retryAfterSeconds: Int?) : AppError(detail)
    data object Server : AppError("Something went wrong. Please try again.")
    data object NoConnection : AppError("No connection.")
    data object Timeout : AppError("Server not responding. Check your connection.")
    data class Unknown(val detail: String) : AppError(detail)
}
