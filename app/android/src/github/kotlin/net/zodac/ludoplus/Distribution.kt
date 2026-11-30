package net.zodac.ludoplus

import android.app.Application
import androidx.activity.ComponentActivity
import net.zodac.ludoplus.ads.Ads
import net.zodac.ludoplus.ads.NoAds
import net.zodac.ludoplus.device.AndroidProgressFiles
import net.zodac.ludoplus.netplay.NoNetplay
import net.zodac.ludoplus.netplay.Netplay
import net.zodac.ludoplus.online.GameServices
import net.zodac.ludoplus.online.NoGameServices
import net.zodac.ludoplus.platform.ProgressFiles
import net.zodac.ludoplus.purchases.NoStore
import net.zodac.ludoplus.purchases.Store

/**
 * The github flavour's own part of the app (.claude/DESIGN.md, "Distribution"): progress files, and no online game
 * service, store, or ads.
 */
internal object Distribution {

    fun initialize(application: Application) = Unit

    /** None: the github app has no online service. */
    fun gameServices(activity: ComponentActivity): GameServices = NoGameServices

    /** None: the github app sells nothing. */
    fun store(activity: ComponentActivity): Store = NoStore

    /** None: the github app has no ads, and no network. */
    fun ads(activity: ComponentActivity): Ads = NoAds

    /** None: the github app has no network. */
    fun netplay(activity: ComponentActivity): Netplay = NoNetplay

    /** [activity]'s progress files: registered as it's created, before it starts. */
    fun progressFiles(activity: ComponentActivity): ProgressFiles = AndroidProgressFiles.attach(activity)
}
