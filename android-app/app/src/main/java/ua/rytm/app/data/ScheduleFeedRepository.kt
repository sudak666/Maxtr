package ua.rytm.app.data

import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom

/**
 * A secret calendar link to one of the account's own profiles' shift schedule
 * (`schedule_feeds/{token}` → the `scheduleFeed` function serves it as .ics).
 * Family subscribe to it in their calendar app and see shift names only — no
 * pay, no finances, no Rytm account. Deleting the doc turns the link off.
 */
class ScheduleFeedRepository(private val db: FirebaseFirestore) {
    private val feeds get() = db.collection("schedule_feeds")

    suspend fun find(uid: String, profileId: String): String? =
        feeds.whereEqualTo("uid", uid).whereEqualTo("profileId", profileId).limit(1).get().await().documents.firstOrNull()?.id

    suspend fun create(uid: String, profileId: String): String {
        val token = newToken()
        feeds.document(token).set(mapOf("uid" to uid, "profileId" to profileId, "createdAt" to System.currentTimeMillis())).await()
        return token
    }

    suspend fun revoke(token: String) {
        feeds.document(token).delete().await()
    }

    companion object {
        private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"
        private const val HOST = "maxtr-c238f.web.app"

        fun url(token: String) = "https://$HOST/cal/$token.ics"

        /** webcal:// opens «subscribe» straight away on iPhone and in most desktop calendars. */
        fun webcalUrl(token: String) = "webcal://$HOST/cal/$token.ics"

        fun newToken(): String {
            val random = SecureRandom()
            return (1..32).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("")
        }
    }
}
