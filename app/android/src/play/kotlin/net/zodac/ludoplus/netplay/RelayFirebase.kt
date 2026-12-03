package net.zodac.ludoplus.netplay

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.core.content.edit
import androidx.annotation.VisibleForTesting
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import net.zodac.ludoplus.BuildConfig

/**
 * Online play's Firebase project: the only code that starts Firebase. Its ids come from the build (CI's `FIREBASE_*`
 * repository variables, the play release's alone); a build without all four has no online play.
 *
 * Firebase never starts at launch (its `FirebaseInitProvider` is disabled in the manifest), only on [start], and its
 * database is offline until a session puts it online: the app holds no connection outside an online game. App Check
 * vouches for each request with Play Integrity, so only installs from Google Play reach the database. See
 * `.claude/NETPLAY.md`.
 */
internal object RelayFirebase {

    /** The build's Firebase project, or null without all four of its ids. */
    val options: FirebaseOptions? = options(
        appId = BuildConfig.FIREBASE_APP_ID,
        apiKey = BuildConfig.FIREBASE_API_KEY,
        projectId = BuildConfig.FIREBASE_PROJECT_ID,
        databaseUrl = BuildConfig.FIREBASE_DATABASE_URL,
    )

    /** Whether this build can play online. */
    val available: Boolean get() = options != null

    /**
     * The project from its four ids, or null without all of them. Its sender id is the project number, the second field of
     * [appId] (`1:<project number>:android:<hex>`): App Check's Play Integrity provider asks Play Integrity for a verdict
     * for that number, and without it every token is a placeholder the relay refuses.
     */
    @VisibleForTesting
    internal fun options(appId: String, apiKey: String, projectId: String, databaseUrl: String): FirebaseOptions? {
        if (listOf(appId, apiKey, projectId, databaseUrl).any { it.isBlank() }) return null
        val projectNumber = appId.split(":").getOrNull(1)?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) } ?: return null
        return FirebaseOptions.Builder()
            .setApplicationId(appId)
            .setApiKey(apiKey)
            .setProjectId(projectId)
            .setDatabaseUrl(databaseUrl)
            .setGcmSenderId(projectNumber)
            .build()
    }

    /**
     * Firebase, started on the first call (App Check's provider installed before anything else asks for a token), with
     * its database offline; null in a build without the project's ids. Later calls give the same services.
     */
    @Synchronized
    fun start(context: Context): RelayServices? {
        val options = options ?: return null
        val app = FirebaseApp.getApps(context).firstOrNull { it.name == FirebaseApp.DEFAULT_APP_NAME }
            ?: FirebaseApp.initializeApp(context.applicationContext, options).also { app ->
                FirebaseAppCheck.getInstance(app).installAppCheckProviderFactory(PlayIntegrityAppCheckProviderFactory.getInstance())
                FirebaseDatabase.getInstance(app).goOffline()
            }
        return RelayServices(FirebaseAuth.getInstance(app), FirebaseDatabase.getInstance(app), FirebaseAppCheck.getInstance(app))
    }
}

/**
 * Whether this phone is on the internet, as Android has checked it (a validated network): online play's failures are
 * "no internet" without, "busy" with.
 */
internal fun hasInternet(context: Context): Boolean {
    val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return true
    val network = connectivity.getNetworkCapabilities(connectivity.activeNetwork) ?: return false
    return network.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}

/** The started project's sign-in and database, for the relay, and its App Check (none on the emulator) for its error reports. */
internal class RelayServices(val auth: FirebaseAuth, val database: FirebaseDatabase, val appCheck: FirebaseAppCheck? = null)

/**
 * Where [RelayNetplay] keeps the code of the room this phone has open: this device's own preferences
 * ([PREFERENCES_FILE]), which backups and transfers leave out, as a room is this device's alone.
 */
internal class PreferencesOpenRoom(context: Context) : RelayNetplay.OpenRoom {
    private val preferences = context.getSharedPreferences(PREFERENCES_FILE, Context.MODE_PRIVATE)

    override var code: String?
        get() = preferences.getString(OPEN_ROOM, null)
        set(value) = preferences.edit { if (value == null) remove(OPEN_ROOM) else putString(OPEN_ROOM, value) }

    companion object {
        const val PREFERENCES_FILE = "netplay"
        private const val OPEN_ROOM = "open_room"
    }
}
