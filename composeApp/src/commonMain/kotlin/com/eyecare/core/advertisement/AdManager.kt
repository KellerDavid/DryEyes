package com.eyecare.core.advertisement

import org.jetbrains.compose.resources.DrawableResource
import com.eyecare.resources.Res
import com.eyecare.resources.banner_one
import com.eyecare.resources.banner_two
import com.eyecare.resources.banner_three

/** Where a banner may appear. Exercise, success, reminder and first-launch surfaces never show ads (US-18). */
enum class AdPlacement(val allowsAds: Boolean) {
    PANEL(true),
    ONBOARDING(false),
    EXERCISE(false),
    SUCCESS(false),
    REMINDER(false),
}

/** A bundled, static banner (no ad network in the MVP). */
enum class AdBanner(val brand: String, val title: String, val subtitle: String, val drawable: DrawableResource) {
    AQUALID("AquaLid", "AquaLid hidratáló szemcsepp", "Statikus minta banner", Res.drawable.banner_one),
    BLUESHIELD("BlueShield", "Kékfény-szűrős szemüveg", "Statikus minta banner", Res.drawable.banner_two),
    ERGOSTAND("ErgoStand", "Állítható monitorállvány", "Statikus minta banner", Res.drawable.banner_three),
}

class AdManager(private val banners: List<AdBanner> = AdBanner.entries) {
    private var cursor = 0

    /** Next banner in rotation for [placement], or null where ads are not allowed. */
    fun bannerFor(placement: AdPlacement): AdBanner? {
        if (!placement.allowsAds || banners.isEmpty()) return null
        return banners[cursor++ % banners.size]
    }
}
