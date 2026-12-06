package app.chillfin.shared.android

import android.content.Context
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.createJellyfin
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo

/**
 * The Jellyfin SDK instance on Android. Not used by the Android app yet: it keeps Wholphin's own
 * setup until the switch after the Wholphin 1.2.0 merge (docs/plan.md).
 */
fun createAndroidJellyfin(context: Context, deviceId: String, deviceName: String, appVersion: String): Jellyfin =
    createJellyfin {
        this.context = context.applicationContext
        clientInfo = ClientInfo(name = "chillfin", version = appVersion)
        deviceInfo = DeviceInfo(id = deviceId, name = deviceName)
    }
