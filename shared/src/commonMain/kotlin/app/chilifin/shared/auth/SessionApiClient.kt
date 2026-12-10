package app.chilifin.shared.auth

import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.HttpMethod
import org.jellyfin.sdk.api.client.RawResponse
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo

/** Observes rejected authenticated SDK requests without changing their result. */
internal class SessionApiClient(
    private val delegate: ApiClient,
    private val onUnauthorized: () -> Unit,
) : ApiClient() {
    override val baseUrl get() = delegate.baseUrl
    override val accessToken get() = delegate.accessToken
    override val clientInfo get() = delegate.clientInfo
    override val deviceInfo get() = delegate.deviceInfo
    override val httpClientOptions get() = delegate.httpClientOptions
    override val webSocket get() = delegate.webSocket

    override fun update(baseUrl: String?, accessToken: String?, clientInfo: ClientInfo, deviceInfo: DeviceInfo) =
        delegate.update(baseUrl, accessToken, clientInfo, deviceInfo)

    override suspend fun request(
        method: HttpMethod,
        pathTemplate: String,
        pathParameters: Map<String, Any?>,
        queryParameters: Map<String, Any?>,
        requestBody: Any?,
    ): RawResponse = try {
        delegate.request(method, pathTemplate, pathParameters, queryParameters, requestBody)
    } catch (e: InvalidStatusException) {
        // 403 can mean a missing permission; only 401 rejects the session itself.
        if (e.status == 401) onUnauthorized()
        throw e
    }
}
