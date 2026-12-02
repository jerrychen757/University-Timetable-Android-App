package com.czy.timetable.ads

/**
 * Decides whether a build has real AdMob keys.
 *
 * The Gradle build calls this when it sets `BuildConfig.ADS_ENABLED`.
 * Unit tests compile this same file so the flag rules stay in one place.
 *
 * Google's public sample publisher is `ca-app-pub-3940256099942544`.
 * Every official test app id and test ad unit id uses that publisher,
 * including the sample app id and the sample rewarded unit id below.
 */
object AdMobKeys {
    const val GOOGLE_SAMPLE_PUBLISHER = "ca-app-pub-3940256099942544"
    const val GOOGLE_TEST_APP_ID = "$GOOGLE_SAMPLE_PUBLISHER~3347511713"
    const val GOOGLE_TEST_REWARDED_UNIT_ID = "$GOOGLE_SAMPLE_PUBLISHER/5224354917"

    fun normalize(value: String?): String = value?.trim().orEmpty()

    /**
     * True when [value] is present, non-blank, and not a Google sample id.
     * Missing and whitespace-only values are not real keys.
     */
    fun isRealAdMobId(value: String?): Boolean {
        val id = normalize(value)
        if (id.isEmpty()) return false
        return !id.startsWith(GOOGLE_SAMPLE_PUBLISHER, ignoreCase = true)
    }

    /** Both the app id and the rewarded unit id must be real keys. */
    fun adsEnabled(appId: String?, rewardedUnitId: String?): Boolean =
        isRealAdMobId(appId) && isRealAdMobId(rewardedUnitId)

    /**
     * `com.google.android.gms.ads.APPLICATION_ID` written into the manifest.
     * A real app id is used when one is configured. Otherwise Google's sample
     * app id is written so the Mobile Ads SDK does not crash on startup.
     */
    fun manifestAppId(appId: String?): String =
        if (isRealAdMobId(appId)) normalize(appId) else GOOGLE_TEST_APP_ID

    /**
     * Rewarded unit id compiled into the app.
     * Empty when ads are disabled, so a public build has nothing to request.
     * Debug and release both receive this value; debug builds are not rewritten
     * to [GOOGLE_TEST_REWARDED_UNIT_ID].
     */
    fun rewardedUnitIdForBuild(appId: String?, rewardedUnitId: String?): String =
        if (adsEnabled(appId, rewardedUnitId)) normalize(rewardedUnitId) else ""
}
