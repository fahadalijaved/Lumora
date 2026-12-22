package com.fahadali.lumora.data.stremio

import java.util.Base64

/**
 * What is on Netflix, Prime Video, Disney+, Apple TV+... as rows on Home, through the community's
 * "Streaming Catalogs" addon (github.com/rleroi/Stremio-Streaming-Catalogs-Addon, lists from
 * JustWatch). Lumora only builds that addon's link from the services picked and installs it like any
 * other: off until the user picks one, listed and removable in Stremio addons. It lists titles; what
 * plays them is the profile's own sources.
 *
 * The link's one path part is base64 of "providers:rpdbKey:country:installedAt:top10Global:top10Country:countryCode".
 * Country and dates are left out: the addon doesn't need them, and its server keeps statistics.
 */
object StreamingServices {

    data class Service(val code: String, val name: String)

    val ALL = listOf(
        Service("nfx", "Netflix"), Service("amp", "Prime Video"), Service("dnp", "Disney+"), Service("atp", "Apple TV+"),
        Service("hbm", "HBO Max"), Service("hlu", "Hulu"), Service("pmp", "Paramount+"), Service("pcp", "Peacock"),
        Service("cru", "Crunchyroll"), Service("jhs", "JioHotstar"), Service("zee", "ZEE5"), Service("sonyliv", "Sony LIV"),
        Service("sha", "Shahid"),
    )

    const val ADDON_ID = "pw.ers.netflix-catalog"
    private const val BASE = "https://7a82163c306e-stremio-netflix-catalog-addon.baby-beamup.club"

    /** The addon's link for [codes]; Netflix brings its Top 10 along. */
    fun link(codes: Collection<String>): String {
        val picked = ALL.map { it.code }.filter { it in codes }
        val top10 = if ("nfx" in picked) "1" else "0"
        val config = "${picked.joinToString(",")}::::$top10:0:"
        return "$BASE/${Base64.getUrlEncoder().withoutPadding().encodeToString(config.toByteArray())}/manifest.json"
    }

    /** The services an installed copy of the addon was set up with (its catalogs say so, whoever made the link). */
    fun picked(addons: List<Addon>): Set<String> =
        addons.firstOrNull { it.manifest.id == ADDON_ID }?.manifest?.catalogs?.map { it.id }?.filter { id -> ALL.any { it.code == id } }?.toSet().orEmpty()

    /**
     * Home says that these rows exist (2026-12-22, the owner: "I didnt see shit named netflix, prime etc": the switches
     * sit two pages down in Settings, off, and nothing pointed there): on a profile whose addons are known, with no
     * service picked and the card not closed. Nothing is asked of the addon's server for it.
     */
    fun invites(addons: List<Addon>, closed: Boolean): Boolean = addons.isNotEmpty() && !closed && picked(addons).isEmpty()

    /** The card was closed on this profile. */
    fun closedKey(profileId: Long) = "services_card_closed_$profileId"

    /** A catalog's name when it is one of the services' ("Prime  Video" as the addon spells it), else null. */
    fun serviceOf(catalogName: String): String? {
        val name = catalogName.trim().replace(SPACES, " ")
        if (name.startsWith("Netflix Top 10", ignoreCase = true)) return "Netflix Top 10"
        // "Shahid VIP" is the addon's name for Shahid.
        return ALL.firstOrNull { it.name.equals(name.removeSuffix(" VIP"), ignoreCase = true) }?.name
    }

    /** The service a catalog is (its [Service.code]), from its name or a row's title ("Netflix \u00b7 Movies"); null: none of them. */
    fun codeOf(catalogName: String): String? {
        val name = serviceOf(catalogName.substringBefore('\u00b7')) ?: return null
        return ALL.firstOrNull { name.startsWith(it.name) }?.code
    }

    private val SPACES = Regex("\\s+")
}
