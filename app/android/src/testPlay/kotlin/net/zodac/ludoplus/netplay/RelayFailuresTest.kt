package net.zodac.ludoplus.netplay

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Status
import com.google.firebase.FirebaseException
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.database.DatabaseError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Which of the relay's failures are load (busy, or no internet) and which are errors for the crash page
 * ([RelayNetplay]'s companion): the cases the emulator can't give, as Firebase's real services word them.
 */
@RunWith(AndroidJUnit4::class)
class RelayFailuresTest {

    @Test
    fun `sign-in - a network failure or its rate limit is load, anything else an error`() {
        assertTrue(RelayNetplay.isSignInLoad(FirebaseNetworkException("A network error has occurred.")))
        assertTrue(RelayNetplay.isSignInLoad(FirebaseTooManyRequestsException("We have blocked all requests from this device.")))
        assertFalse(RelayNetplay.isSignInLoad(FirebaseException("Firebase App Check token is invalid.")))
        assertFalse(RelayNetplay.isSignInLoad(null))
    }

    @Test
    fun `the database - out of reach, unavailable, or a transaction retried too often is load, anything else an error`() {
        val load = setOf(DatabaseError.DISCONNECTED, DatabaseError.MAX_RETRIES, DatabaseError.UNAVAILABLE, DatabaseError.NETWORK_ERROR)
        val codes = listOf(
            DatabaseError.DATA_STALE, DatabaseError.OPERATION_FAILED, DatabaseError.PERMISSION_DENIED, DatabaseError.DISCONNECTED,
            DatabaseError.EXPIRED_TOKEN, DatabaseError.INVALID_TOKEN, DatabaseError.MAX_RETRIES, DatabaseError.OVERRIDDEN_BY_SET,
            DatabaseError.UNAVAILABLE, DatabaseError.USER_CODE_EXCEPTION, DatabaseError.NETWORK_ERROR, DatabaseError.WRITE_CANCELED,
            DatabaseError.UNKNOWN_ERROR,
        )
        for (code in codes) assertEquals("code $code", code in load, RelayNetplay.isLoadCode(code))
    }

    @Test
    fun `a read's failure - its words read as the database's code, and said with it`() {
        val denied = Exception("Permission denied")
        assertEquals(DatabaseError.PERMISSION_DENIED, RelayNetplay.readCode(denied))
        assertEquals(DatabaseError.UNAVAILABLE, RelayNetplay.readCode(Exception("unavailable")))
        assertEquals("Permission denied (-3)", RelayNetplay.describe(denied))

        val offline = Exception("Client is offline")
        assertEquals(DatabaseError.UNKNOWN_ERROR, RelayNetplay.readCode(offline))
        assertEquals("Client is offline", RelayNetplay.describe(offline))
        assertEquals(DatabaseError.UNKNOWN_ERROR, RelayNetplay.readCode(null))
    }

    @Test
    fun `App Check - Play Integrity failing on the phone is a refusal said plainly, unless it's load`() {
        assertEquals(
            "There's no official Google Play Store on this phone. (Play Integrity error -2)",
            RelayNetplay.appCheckRefusal(ApiException(Status(-2))),
        )
        assertEquals("Google Play services needs an update. (Play Integrity error -15)", RelayNetplay.appCheckRefusal(ApiException(Status(-15))))
        assertEquals("Play Integrity failed on the phone. (Play Integrity error -13)", RelayNetplay.appCheckRefusal(ApiException(Status(-13))))
        for (load in listOf(-3, -8, -12, -17, -100)) assertNull("code $load", RelayNetplay.appCheckRefusal(ApiException(Status(load))))
    }

    @Test
    fun `App Check - Firebase refusing the verdict is a refusal with its reason, its load or a retry's refusal not`() {
        val body = "{\n  \"error\": {\n    \"code\": 403,\n    \"message\": \"App attestation failed.\",\n    \"status\": \"PERMISSION_DENIED\"\n  }\n}\n"
        assertEquals(
            "Firebase refused this phone's Play Integrity verdict (HTTP 403: App attestation failed.). What it asks for is under " +
                "App Check > Apps > Play Integrity in the Firebase console.",
            RelayNetplay.appCheckRefusal(FirebaseException("Error returned from API. code: 403 body: $body")),
        )
        assertEquals(
            "Firebase refused this phone's Play Integrity verdict (HTTP 400: Bad request). What it asks for is under " +
                "App Check > Apps > Play Integrity in the Firebase console.",
            RelayNetplay.appCheckRefusal(FirebaseException("Error returned from API. code: 400 body: Bad request")),
        )
        assertNull(RelayNetplay.appCheckRefusal(FirebaseException("Error returned from API. code: 503 body: Service unavailable.")))
        assertNull(RelayNetplay.appCheckRefusal(FirebaseException("Error returned from API. code: 429 body: Quota exceeded.")))
        assertNull(RelayNetplay.appCheckRefusal(FirebaseException("Too many attempts.")))
        assertNull(RelayNetplay.appCheckRefusal(java.io.IOException("Unable to resolve host")))
        assertNull(RelayNetplay.appCheckRefusal(null))
    }

    @Test
    fun `App Check without a token - its latest failure said, then the first since a token`() {
        assertEquals("no token: Too many attempts.", RelayNetplay.appCheckStatus(listOf("Too many attempts.")))
        assertEquals(
            "no token: Too many attempts.\nFirst failure: Error returned from API. code: 403 body: App attestation failed.",
            RelayNetplay.appCheckStatus(listOf("Too many attempts.", "Error returned from API. code: 403 body: App attestation failed.")),
        )
    }
}
