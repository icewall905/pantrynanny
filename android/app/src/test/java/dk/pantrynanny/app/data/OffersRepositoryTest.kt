package dk.pantrynanny.app.data

import dk.pantrynanny.app.data.remote.ApiResult
import dk.pantrynanny.app.domain.offers.ProductAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OffersRepositoryTest {
    @Test fun errorCodes() {
        val unconf = ApiResult.HttpError(503, "offers source not configured", """{"detail":"offers source not configured","code":"offers_unconfigured"}""")
        val unreach = ApiResult.HttpError(502, "offers source unreachable", """{"detail":"x","code":"offers_unreachable"}""")
        assertEquals("offers_unconfigured", unconf.errorCode())
        assertTrue(unconf.isUnconfigured())
        assertFalse(unreach.isUnconfigured())
        assertFalse(ApiResult.HttpError(503, null, "<html>Service Unavailable</html>").isUnconfigured())
        assertFalse(ApiResult.HttpError(503, null, "").isUnconfigured())
        assertFalse(ApiResult.Ok(Unit).isUnconfigured())
    }

    @Test fun actionMatching() {
        val fav = ProductAction("1", "Agurk", "Lidl", ProductAction.ACTION_FAVORITE)
        assertTrue(OffersRepository.matches(fav, "Agurk", "Lidl", ProductAction.ACTION_FAVORITE))
        assertFalse(OffersRepository.matches(fav, "agurk", "Lidl", ProductAction.ACTION_FAVORITE))
        assertFalse(OffersRepository.matches(fav, "Agurk", "Lidl", ProductAction.ACTION_BLACKLIST))
        val hide = ProductAction("2", "Agurk", "Lidl", ProductAction.ACTION_BLACKLIST)
        assertTrue(OffersRepository.matches(hide, "AGURK", "lidl", ProductAction.ACTION_BLACKLIST))
    }
}
