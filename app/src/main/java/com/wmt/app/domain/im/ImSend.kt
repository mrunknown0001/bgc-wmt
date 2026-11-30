package com.wmt.app.domain.im

import com.wmt.app.util.AppError
import com.wmt.app.util.Resource

/**
 * The rules for sending a message, apart from the network. The client_uuid is made once
 * per message, when it is first queued, and every attempt -- automatic or the person
 * tapping Retry -- sends that same one; the server answers a repeat with the original
 * (200), so a message that got through on a "failed" attempt is never posted twice.
 */

/** Waits between the automatic retries: three of them, then the message is failed. */
val SEND_RETRY_DELAYS_MS: List<Long> = listOf(1_000L, 2_000L, 4_000L)

/**
 * Runs [attempt] once, and again after each of [delays] while it fails for a reason
 * worth retrying: a timeout or no connection. A refusal (422, 403, 429, …) is answered
 * at once; retrying it would only be refused again.
 */
suspend fun <T> sendWithRetry(
    delays: List<Long> = SEND_RETRY_DELAYS_MS,
    sleep: suspend (Long) -> Unit,
    attempt: suspend () -> Resource<T>,
): Resource<T> {
    var result = attempt()
    for (delayMs in delays) {
        if (!(result is Resource.Error && result.error.isTransient())) return result
        sleep(delayMs)
        result = attempt()
    }
    return result
}

private fun AppError.isTransient(): Boolean = this is AppError.Timeout || this is AppError.NoConnection

/**
 * Why a message failed, as the failed bubble says it. The server's words where it gave
 * any: a 422 on `body`, on `attachments.N`, or on `recipient` (the other person in a
 * direct conversation no longer has chat).
 */
fun sendFailureText(error: AppError): String = when (error) {
    is AppError.Validation -> {
        val fields = error.fieldErrors
        val key = fields.keys.firstOrNull { it == "body" }
            ?: fields.keys.firstOrNull { it.startsWith("attachments") }
            ?: fields.keys.firstOrNull { it == "recipient" }
            ?: fields.keys.firstOrNull()
        key?.let { fields[it]?.firstOrNull() } ?: error.summary
    }
    is AppError.Timeout, is AppError.NoConnection -> "Not sent. Check your connection."
    else -> error.message
}

/** A failed message put back in the queue for Retry: same client_uuid, same files. */
fun ImMessage.forRetry(): ImMessage = copy(sendState = SendState.PENDING, error = null, uploadProgress = null)
