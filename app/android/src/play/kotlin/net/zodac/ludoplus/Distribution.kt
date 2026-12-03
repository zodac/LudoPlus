package net.zodac.ludoplus

import android.app.Application
import androidx.activity.ComponentActivity
import net.zodac.ludoplus.ads.AdMobAds
import net.zodac.ludoplus.ads.Ads
import net.zodac.ludoplus.netplay.NoNetplay
import net.zodac.ludoplus.netplay.Netplay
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

    /** Only sets Play Games up: it starts once the player has signed in from Settings. */
    fun initialize(application: Application) = PlayGamesServices.initialize(application)

    fun gameServices(activity: ComponentActivity): GameServices = PlayGamesServices.attach(activity)

    fun store(activity: ComponentActivity): Store = PlayBillingStore.attach(activity)

    fun ads(activity: ComponentActivity): Ads = AdMobAds.attach(activity)

    /**
     * None yet: the relay (netplay/RelayNetplay) is built, but stays out of the app until hosting and joining are on
     * screen and every wait has its time limit (Phase 13, slices 5 and 6: .claude/NETPLAY.md).
     */
    fun netplay(activity: ComponentActivity): Netplay = NoNetplay

    /** None: a file's progress could otherwise reach Play Games' achievements and leaderboards. */
    fun progressFiles(activity: ComponentActivity): ProgressFiles? = null
}
