package ai.agent44

import ai.agent44.core.Agent44Http
import ai.agent44.core.DeviceContext
import ai.agent44.core.IdentityStore
import ai.agent44.core.MemoryStorage
import kotlinx.coroutines.CoroutineScope
import okhttp3.mockwebserver.MockWebServer

internal const val KEY = "a44_pub_test_0123456789abcdef"

internal val testDevice = DeviceContext(
    platform = "android", appVersion = "4.2.0", build = "42", osVersion = "14", osApiLevel = 34,
    deviceModel = "Google Pixel 8", locale = "en-GB", bundleId = "com.example.app",
)

internal suspend fun testClient(server: MockWebServer, scope: CoroutineScope, storage: MemoryStorage = MemoryStorage()): Agent44Client =
    Agent44Client.create(KEY, storage, testDevice, scope, apiBaseUrl = server.url("/").toString().trimEnd('/'))

internal suspend fun testHttp(server: MockWebServer, identity: IdentityStore? = null): Agent44Http {
    val store = identity ?: IdentityStore(MemoryStorage()).also { it.load() }
    return Agent44Http(server.url("/").toString(), KEY, store::headers, backoff = { 0 })
}
