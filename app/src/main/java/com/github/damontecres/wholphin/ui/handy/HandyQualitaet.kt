package com.github.damontecres.wholphin.ui.handy

// chillfin: own file for the phone UI (phase 2), not from Wholphin.
// Quality per network (step 2.5): one limit for Wi-Fi, one for mobile data. The player asks
// once at the start of playback which network is active and passes the matching limit to
// Wholphin's PlaybackViewModel. The TV keeps Wholphin's single bitrate setting.

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.github.damontecres.wholphin.preferences.AppPreference
import com.github.damontecres.wholphin.services.KeyValueService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/** The kind of network the phone is on, as far as the quality limit is concerned. */
enum class HandyNetz { WLAN, MOBIL }

/** Stored value for "no limit": the server may play the original file directly. */
const val HANDY_UNBEGRENZT = 0L

/** What is sent to the server for "no limit". Jellyfin compares the file's bitrate with it. */
const val HANDY_BITRATE_OHNE_LIMIT = Int.MAX_VALUE.toLong()

/** Defaults chosen in decisions.md (2026-12-06): Wi-Fi unlimited, mobile data 8 Mbit/s. */
const val HANDY_STANDARD_WLAN = HANDY_UNBEGRENZT
const val HANDY_STANDARD_MOBIL = 8 * AppPreference.MEGA_BIT

/** Choices on the settings page: "unlimited" first, then Wholphin's steps (0.5 to 200 Mbit/s). */
val handyBitrateWahl: List<Long> = listOf(HANDY_UNBEGRENZT) + AppPreference.bitrateValues

/**
 * Decides from the properties of the active network whether it counts as Wi-Fi or mobile data.
 *
 * - No network known: mobile data (the cautious choice).
 * - Cellular is always mobile data, even if the carrier reports it as unmetered.
 * - Otherwise an unmetered network (home Wi-Fi, Ethernet) is Wi-Fi.
 * - A VPN (e.g. Tailscale) that reports itself as metered, but runs over Wi-Fi or Ethernet,
 *   still counts as Wi-Fi. Android merges the transports of the underlying network into the VPN.
 * - A metered Wi-Fi (e.g. a phone hotspot) counts as mobile data.
 */
fun netzArt(
    vorhanden: Boolean,
    mobilfunk: Boolean,
    wlanOderLan: Boolean,
    vpn: Boolean,
    unbegrenzt: Boolean,
): HandyNetz =
    when {
        !vorhanden -> HandyNetz.MOBIL
        mobilfunk -> HandyNetz.MOBIL
        unbegrenzt -> HandyNetz.WLAN
        vpn && wlanOderLan -> HandyNetz.WLAN
        else -> HandyNetz.MOBIL
    }

/** The limit sent to the server for [netz]; a stored 0 (or less) means "no limit". */
fun bitrateFuer(
    netz: HandyNetz,
    wlan: Long,
    mobil: Long,
): Long {
    val wert = if (netz == HandyNetz.WLAN) wlan else mobil
    return if (wert <= 0) HANDY_BITRATE_OHNE_LIMIT else wert
}

/** Reads the active network from Android. */
fun aktuellesNetz(context: Context): HandyNetz {
    val caps =
        try {
            val cm = context.getSystemService(ConnectivityManager::class.java)
            cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        } catch (ex: Exception) { // not a coroutine: system service call
            // e.g. SecurityException without ACCESS_NETWORK_STATE; then be cautious
            Timber.w(ex, "chillfin: could not read the network")
            null
        }
    return netzArt(
        vorhanden = caps != null,
        mobilfunk = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true,
        wlanOderLan =
            caps != null &&
                (
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                ),
        vpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true,
        unbegrenzt = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true,
    )
}

/**
 * The two limits of the phone. Stored for the device (not per user) in Wholphin's key-value
 * store, so Wholphin's settings stay untouched.
 */
@Singleton
class HandyQualitaet
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val keyValueService: KeyValueService,
    ) {
        val wlan: Flow<Long> = keyValueService.get(SCHLUESSEL_WLAN, HANDY_STANDARD_WLAN)
        val mobil: Flow<Long> = keyValueService.get(SCHLUESSEL_MOBIL, HANDY_STANDARD_MOBIL)

        suspend fun setzen(
            netz: HandyNetz,
            wert: Long,
        ) {
            keyValueService.save(if (netz == HandyNetz.WLAN) SCHLUESSEL_WLAN else SCHLUESSEL_MOBIL, wert)
        }

        fun netzJetzt(): HandyNetz = aktuellesNetz(context)

        /** Network now and the limit for it, read when playback starts. */
        suspend fun limitJetzt(): Pair<HandyNetz, Long> {
            val netz = netzJetzt()
            val limit = bitrateFuer(netz, wlan.first(), mobil.first())
            Timber.i("chillfin: network %s, max bitrate %s", netz, limit)
            return netz to limit
        }

        companion object {
            private const val SCHLUESSEL_WLAN = "chilifin_handy_max_bitrate_wifi"
            private const val SCHLUESSEL_MOBIL = "chilifin_handy_max_bitrate_mobile"
        }
    }
