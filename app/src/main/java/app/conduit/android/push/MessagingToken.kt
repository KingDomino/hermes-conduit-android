package app.conduit.android.push

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * The push token the messaging library assigns this install (iOS
 * `requestDeviceToken`).
 */
interface MessagingToken {
    /** The token this install registers with the relay. */
    suspend fun token(): String

    /** Forgets the token, so the relay's registration can't reach this phone again. */
    suspend fun delete()
}

/**
 * [MessagingToken] over Firebase Cloud Messaging.
 *
 * A build without `google-services.json` has no default [FirebaseApp], so
 * asking for a token throws a clear [PushException] instead of crashing: the
 * app still compiles and runs, notifications just can't be turned on.
 */
class FirebaseMessagingToken(private val context: Context) : MessagingToken {

    override suspend fun token(): String {
        val messaging = messaging() ?: throw PushException(NO_FIREBASE_MESSAGE)
        return suspendCancellableCoroutine { continuation ->
            messaging.token.addOnCompleteListener { task ->
                val token = task.result
                if (task.isSuccessful && !token.isNullOrEmpty()) {
                    continuation.resume(token)
                } else {
                    continuation.resumeWithException(PushException(TOKEN_FAILED_MESSAGE, task.exception))
                }
            }
        }
    }

    override suspend fun delete() {
        val messaging = messaging() ?: return
        suspendCancellableCoroutine { continuation ->
            messaging.deleteToken().addOnCompleteListener { continuation.resume(Unit) }
        }
    }

    /** The default Firebase app's messaging client, or null when this build has none. */
    private fun messaging(): FirebaseMessaging? = try {
        if (FirebaseApp.getApps(context).isEmpty()) null else FirebaseMessaging.getInstance()
    } catch (t: Throwable) {
        // No default app, a manifest missing the service, or Play services too
        // old: all say the same thing to the person turning this on.
        null
    }

    private companion object {
        const val NO_FIREBASE_MESSAGE =
            "Notifications need Firebase in this build, and it doesn't have a google-services.json. Install a build that does."
        const val TOKEN_FAILED_MESSAGE =
            "Conduit couldn't get this phone's notification token. Check Google Play services and this device's network connection, then try again."
    }
}
