package com.czy.timetable.ads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdMobKeysTest {

    private val realAppId = "ca-app-pub-1111111111111111~2222222222"
    private val realUnitId = "ca-app-pub-1111111111111111/3333333333"

    @Test
    fun adsStayOffWhenEitherKeyIsMissingOrBlank() {
        assertFalse(AdMobKeys.adsEnabled(null, null))
        assertFalse(AdMobKeys.adsEnabled(null, realUnitId))
        assertFalse(AdMobKeys.adsEnabled(realAppId, null))
        assertFalse(AdMobKeys.adsEnabled("", realUnitId))
        assertFalse(AdMobKeys.adsEnabled(realAppId, ""))
        assertFalse(AdMobKeys.adsEnabled("   ", " \n\t "))
        assertFalse(AdMobKeys.adsEnabled("  $realAppId  ", "   "))
    }

    @Test
    fun googleSampleIdsDoNotEnableAds() {
        assertFalse(AdMobKeys.isRealAdMobId(AdMobKeys.GOOGLE_TEST_APP_ID))
        assertFalse(AdMobKeys.isRealAdMobId(AdMobKeys.GOOGLE_TEST_REWARDED_UNIT_ID))
        assertFalse(
            AdMobKeys.adsEnabled(
                AdMobKeys.GOOGLE_TEST_APP_ID,
                AdMobKeys.GOOGLE_TEST_REWARDED_UNIT_ID
            )
        )
        assertFalse(
            AdMobKeys.adsEnabled(
                "  ${AdMobKeys.GOOGLE_TEST_APP_ID}  ",
                realUnitId
            )
        )
        assertFalse(
            AdMobKeys.adsEnabled(
                realAppId,
                AdMobKeys.GOOGLE_TEST_REWARDED_UNIT_ID
            )
        )
        // Other official sample units share the same publisher.
        assertFalse(AdMobKeys.isRealAdMobId("${AdMobKeys.GOOGLE_SAMPLE_PUBLISHER}/6300978111"))
        assertFalse(
            AdMobKeys.isRealAdMobId(AdMobKeys.GOOGLE_TEST_APP_ID.uppercase())
        )
    }

    @Test
    fun bothRealKeysEnableAdsAndKeepTheConfiguredUnitId() {
        assertTrue(AdMobKeys.adsEnabled("  $realAppId  ", "\t$realUnitId\n"))
        assertEquals(realAppId, AdMobKeys.manifestAppId("  $realAppId  "))
        assertEquals(
            realUnitId,
            AdMobKeys.rewardedUnitIdForBuild("  $realAppId  ", "\t$realUnitId\n")
        )
    }

    @Test
    fun missingKeysUseTheSampleAppIdAndCompileNoUnitId() {
        assertEquals(AdMobKeys.GOOGLE_TEST_APP_ID, AdMobKeys.manifestAppId(null))
        assertEquals(AdMobKeys.GOOGLE_TEST_APP_ID, AdMobKeys.manifestAppId("  "))
        assertEquals(
            AdMobKeys.GOOGLE_TEST_APP_ID,
            AdMobKeys.manifestAppId(AdMobKeys.GOOGLE_TEST_APP_ID)
        )
        assertEquals("", AdMobKeys.rewardedUnitIdForBuild(null, null))
        assertEquals(
            "",
            AdMobKeys.rewardedUnitIdForBuild(realAppId, AdMobKeys.GOOGLE_TEST_REWARDED_UNIT_ID)
        )
        assertEquals("", AdMobKeys.rewardedUnitIdForBuild(AdMobKeys.GOOGLE_TEST_APP_ID, realUnitId))
    }
}
