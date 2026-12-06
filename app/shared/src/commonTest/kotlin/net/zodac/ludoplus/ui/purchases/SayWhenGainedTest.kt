package net.zodac.ludoplus.ui.purchases

import androidx.compose.runtime.CompositionLocalProvider
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.flow.MutableStateFlow
import net.zodac.ludoplus.UiTest
import net.zodac.ludoplus.platform.LocalPlatformServices
import net.zodac.ludoplus.platform.PlatformServices
import net.zodac.ludoplus.purchases.Entitlement
import net.zodac.ludoplus.purchases.LocalStore
import net.zodac.ludoplus.purchases.Product
import net.zodac.ludoplus.purchases.ProductState
import net.zodac.ludoplus.purchases.Store
import net.zodac.ludoplus.purchases.StoreState
import net.zodac.ludoplus.ui.common.SilentPlatformServices

/** [SayWhenGained]: a word when a purchase completes on the page, and only then. */
class SayWhenGainedTest : UiTest() {

    private val state = MutableStateFlow<StoreState>(StoreState.Loading)
    private val store = object : Store {
        override val state = this@SayWhenGainedTest.state

        override fun buy(product: Product): Boolean = true
    }
    private val said = mutableListOf<String>()
    private val platform = object : PlatformServices by SilentPlatformServices {
        override fun showTransientMessage(message: String) {
            said += message
        }
    }

    private fun owning(vararg owned: Product) = StoreState.Ready(owned.associateWith { ProductState.Owned })

    private fun show() = compose.setContent {
        CompositionLocalProvider(LocalStore provides store, LocalPlatformServices provides platform) {
            SayWhenGained(Entitlement.NO_ADS, "Ads removed")
        }
    }

    @Test
    fun `gaining it on the page says so once, and another entitlement or a pending payment says nothing`() = uiTest {
        state.value = owning()
        show()
        compose.waitForIdle()
        state.value = StoreState.Ready(mapOf(Product.REMOVE_ADS to ProductState.Pending))
        compose.waitForIdle()
        state.value = owning(Product.UNLOCK_ALL_STYLES)
        compose.waitForIdle()
        assertEquals(emptyList(), said)

        state.value = owning(Product.UNLOCK_ALL_STYLES, Product.REMOVE_ADS)
        compose.waitForIdle()
        state.value = owning(Product.REMOVE_ADS)
        compose.waitForIdle()
        assertEquals(listOf("Ads removed"), said)
    }

    @Test
    fun `a store still answering as the page opens, then owning it, isn't a purchase made here`() = uiTest {
        show()
        compose.waitForIdle()
        state.value = owning(Product.REMOVE_ADS)
        compose.waitForIdle()
        assertEquals(emptyList(), said)
    }
}
