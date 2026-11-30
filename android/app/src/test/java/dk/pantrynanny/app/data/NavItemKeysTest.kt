package dk.pantrynanny.app.data

import dk.pantrynanny.app.ui.design.NavItems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NavItemKeysTest {
    @Test
    fun missingSettingUsesDefault() {
        assertEquals(NavItemKeys.DEFAULT, NavItemKeys.parse(null))
    }

    @Test
    fun unknownAndDuplicateKeysAreDropped() {
        assertEquals(listOf("offers", "plan"), NavItemKeys.parse("offers,bogus,plan,offers"))
    }

    @Test
    fun tooFewFallsBackToDefaultAndTooManyIsCut() {
        assertEquals(NavItemKeys.DEFAULT, NavItemKeys.parse("scan"))
        assertEquals(NavItemKeys.ALL.take(NavItemKeys.MAX), NavItemKeys.sanitize(NavItemKeys.ALL))
    }

    @Test
    fun registryMatchesKeys() {
        assertEquals(NavItemKeys.ALL, NavItems.ALL.map { it.key })
    }

    @Test
    fun tabOfLightsConfiguredItemPartnerOrMore() {
        val bar = NavItems.resolve(listOf("scan", "inventory", "recipes"))
        assertEquals("inventory", NavItems.tabOf("product/{id}?register={register}", bar)?.key)
        assertEquals("recipes", NavItems.tabOf("plan", bar)?.key) // meal plan lights "Mad" when not in the bar
        assertEquals("scan", NavItems.tabOf(null, bar)?.key)
        assertNull(NavItems.tabOf("offers", bar))
        assertNull(NavItems.tabOf("settings", bar))
    }
}
