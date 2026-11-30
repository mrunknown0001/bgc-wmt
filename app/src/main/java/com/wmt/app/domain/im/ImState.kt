package com.wmt.app.domain.im

/**
 * Everything the app knows about instant messaging, held once for the whole app by
 * `ImRepository`. Every rule that changes it is a pure function in this file, so it can
 * be tested without Android, a socket or a server.
 */
data class ImStoreState(
    /** False until `GET /api/im/me` says yes, and again the moment the server says no. */
    val enabled: Boolean = false,
    val me: ImMe? = null,
    /** The badge: the latest total the server reported, adjusted locally between reports. */
    val unreadTotal: Int = 0,
)

/** What everyone sees after sign-out or a revoke: no chat at all. */
fun ImStoreState.disabled(): ImStoreState = ImStoreState()
