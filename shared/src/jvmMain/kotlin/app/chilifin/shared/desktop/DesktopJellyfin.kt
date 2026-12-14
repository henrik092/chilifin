package app.chilifin.shared.desktop

import app.chilifin.shared.runCatchingCancellable
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.createJellyfin
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo
import java.net.InetAddress

/**
 * The Jellyfin SDK instance for the PC app. The server lists the PC as "ChiliFin on <host>".
 * [deviceId] is the installation's id; SessionManager gives every saved account its own device id
 * and keeps this one only for an account taken over from a single-account version.
 */
fun createDesktopJellyfin(deviceId: String, appVersion: String, deviceName: String = defaultDeviceName()): Jellyfin =
    createJellyfin {
        clientInfo = ClientInfo(name = "ChiliFin", version = appVersion)
        deviceInfo = DeviceInfo(id = deviceId, name = deviceName)
    }

fun defaultDeviceName(): String {
    val host = runCatchingCancellable { InetAddress.getLocalHost().hostName }.getOrNull()
        ?: System.getenv("COMPUTERNAME") ?: System.getenv("HOSTNAME") ?: "PC"
    return "ChiliFin on $host"
}
