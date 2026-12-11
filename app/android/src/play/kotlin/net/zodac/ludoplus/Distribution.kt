package net.zodac.ludoplus

import android.app.Application
import androidx.activity.ComponentActivity
import net.zodac.ludoplus.ads.AdMobAds
import net.zodac.ludoplus.ads.Ads
import net.zodac.ludoplus.netplay.NoNetplay
import net.zodac.ludoplus.netplay.Netplay
import net.zodac.ludoplus.netplay.PreferencesOpenRoom
import net.zodac.ludoplus.netplay.RelayFirebase
import net.zodac.ludoplus.netplay.RelayNetplay
import net.zodac.ludoplus.netplay.hasInternet
import net.zodac.ludoplus.online.GameServices
import net.zodac.ludoplus.online.PlayGamesServices
import net.zodac.ludoplus.platform.ProgressFiles
import net.zodac.ludoplus.purchases.PlayBillingStore
import net.zodac.ludoplus.purchases.Store

/**
 * The play flavour's own part of the app, for Google Play: Google Play Games, Play Billing, AdMob's banner, and no
 * progress files.
 */
internal object Distribution {

    /**
     * Sets Play Games up (it starts once the player has signed in from Settings). The relay doesn't connect at launch: an
     * online room this phone left open is kept for its game's Continue, and removed once that game is over or replaced
     * ([Netplay.tidy]).
     */
    fun initialize(application: Application) {
        PlayGamesServices.initialize(application)
    }

    fun gameServices(activity: ComponentActivity): GameServices = PlayGamesServices.attach(activity)

    fun store(activity: ComponentActivity): Store = PlayBillingStore.attach(activity)

    fun ads(activity: ComponentActivity): Ads = AdMobAds.attach(activity)

    /** Online play over the relay (.claude/NETPLAY.md), where the build has the Firebase project's ids; none otherwise. */
    fun netplay(activity: ComponentActivity): Netplay = relay(activity.application) ?: NoNetplay

    private var relay: RelayNetplay? = null

    /** The process's one relay, made on first use, or null in a build without the Firebase project's ids (every debug build). */
    private fun relay(application: Application): RelayNetplay? {
        if (!RelayFirebase.available) return null
        return relay ?: RelayNetplay(
            services = { checkNotNull(RelayFirebase.start(application)) },
            online = { hasInternet(application) },
            openRoom = PreferencesOpenRoom(application),
        ).also { relay = it }
    }

    /** None: a file's progress could otherwise reach Play Games' achievements and leaderboards. */
    fun progressFiles(activity: ComponentActivity): ProgressFiles? = null
}
