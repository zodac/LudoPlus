package net.zodac.ludoplus.netplay

import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.zodac.ludoplus.BuildConfig
import net.zodac.ludoplus.Distribution
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric

/** Which builds have online play's Firebase project, and that Firebase never starts by itself. */
@RunWith(AndroidJUnit4::class)
class RelayFirebaseTest {

    @Test
    fun `the project is built from its four ids`() {
        val options = RelayFirebase.options(APP_ID, API_KEY, PROJECT_ID, DATABASE_URL)!!
        assertEquals(APP_ID, options.applicationId)
        assertEquals(API_KEY, options.apiKey)
        assertEquals(PROJECT_ID, options.projectId)
        assertEquals(DATABASE_URL, options.databaseUrl)
    }

    @Test
    fun `the project number is the app id's - App Check's Play Integrity provider asks for its verdict by it`() {
        assertEquals("123456789012", RelayFirebase.options(APP_ID, API_KEY, PROJECT_ID, DATABASE_URL)!!.gcmSenderId)
    }

    @Test
    fun `an app id without a project number - no project, as App Check could never vouch for it`() {
        assertNull(RelayFirebase.options("1::android:0123456789abcdef", API_KEY, PROJECT_ID, DATABASE_URL))
        assertNull(RelayFirebase.options("1:abc:android:0123456789abcdef", API_KEY, PROJECT_ID, DATABASE_URL))
        assertNull(RelayFirebase.options("not an app id", API_KEY, PROJECT_ID, DATABASE_URL))
    }

    @Test
    fun `any id missing - no project, so no online play`() {
        assertNull(RelayFirebase.options("", API_KEY, PROJECT_ID, DATABASE_URL))
        assertNull(RelayFirebase.options(APP_ID, " ", PROJECT_ID, DATABASE_URL))
        assertNull(RelayFirebase.options(APP_ID, API_KEY, "", DATABASE_URL))
        assertNull(RelayFirebase.options(APP_ID, API_KEY, PROJECT_ID, ""))
    }

    @Test
    fun `a debug build has no project - the real ids are the play release's alone`() {
        if (!BuildConfig.DEBUG) return
        assertFalse(RelayFirebase.available)
        assertNull(RelayFirebase.start(ApplicationProvider.getApplicationContext()))
    }

    @Test
    fun `a debug build offers no online play - the app's netplay is none`() {
        if (!BuildConfig.DEBUG) return
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).create().get()
        assertSame(NoNetplay, Distribution.netplay(activity))
    }

    @Test
    fun `the open room's code is kept on the device - until it's forgotten`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        PreferencesOpenRoom(context).code = "ABC234"
        assertEquals("ABC234", PreferencesOpenRoom(context).code)
        PreferencesOpenRoom(context).code = null
        assertNull(PreferencesOpenRoom(context).code)
    }

    @Test
    fun `Firebase can't start itself at launch - only for online play`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val flags = PackageManager.GET_PROVIDERS or PackageManager.MATCH_DISABLED_COMPONENTS
        val providers = context.packageManager.getPackageInfo(context.packageName, flags).providers.orEmpty()
        val init = providers.single { it.name == "com.google.firebase.provider.FirebaseInitProvider" }
        assertFalse("FirebaseInitProvider is enabled", init.enabled)
    }

    private companion object {
        const val APP_ID = "1:123456789012:android:0123456789abcdef"
        const val API_KEY = "AIzaSyTestTestTestTestTestTestTestTestT"
        const val PROJECT_ID = "demo-ludoplus"
        const val DATABASE_URL = "https://demo-ludoplus-default-rtdb.asia-southeast1.firebasedatabase.app"
    }
}
