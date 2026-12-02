package ai.agent44

import ai.agent44.core.MemoryStorage
import ai.agent44.core.IdentityStore
import ai.agent44.core.SecureIdentityStorage
import ai.agent44.core.compareVersions
import ai.agent44.core.isAllowedCampaignLink
import ai.agent44.core.isAllowedContentLink
import ai.agent44.core.POWERED_BY_URL
import ai.agent44.core.isAllowedStoreLink
import ai.agent44.core.parseDeepLinkSchemes
import ai.agent44.engagement.InAppMessageCoordinator
import ai.agent44.engagement.resolveStoreLink
import ai.agent44.model.InAppMessage
import ai.agent44.model.MediaResolver
import ai.agent44.core.sdkJson
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class RulesTest {
    @Test fun links() {
        val schemes = parseDeepLinkSchemes(listOf(" MyApp:// ", "other:", ""))
        assertEquals(setOf("myapp", "other"), schemes)
        try {
            parseDeepLinkSchemes(listOf("1bad"))
            fail()
        } catch (_: IllegalArgumentException) {
        }
        assertTrue(isAllowedCampaignLink("https://acme.com/offer", schemes))
        assertTrue(isAllowedCampaignLink("myapp://offers", schemes))
        assertFalse(isAllowedCampaignLink("http://acme.com", schemes))
        assertFalse(isAllowedCampaignLink("tel:123", schemes))
        assertTrue(isAllowedContentLink("http://acme.com", schemes))
        assertTrue(isAllowedContentLink("mailto:help@acme.com", schemes))
        assertFalse(isAllowedContentLink("mailto:", schemes))
        assertFalse(isAllowedContentLink("intent://x#Intent;end", schemes))
        assertFalse(isAllowedContentLink("javascript:alert(1)", schemes))
        assertFalse(isAllowedContentLink("file:///sdcard/x", schemes))
        assertTrue(isAllowedStoreLink("https://play.google.com/store/apps/details?id=x"))
        assertFalse(isAllowedStoreLink("market://details?id=x"))
    }

    @Test fun poweredByLeadsToAgent44TaggedAsAndroid() {
        assertEquals("https://agent44.ai/?utm_source=android_sdk&utm_medium=referral&utm_campaign=powered_by", POWERED_BY_URL)
        assertTrue(isAllowedStoreLink(POWERED_BY_URL))
    }

    @Test fun storeLinks() {
        assertEquals("https://example.com/beta", resolveStoreLink(testDevice, " https://example.com/beta "))
        assertEquals("https://play.google.com/store/apps/details?id=com.example.app", resolveStoreLink(testDevice, "market://details?id=x"))
        assertNull(resolveStoreLink(testDevice.copy(bundleId = null), null))
    }

    @Test fun versions() {
        assertEquals(0, compareVersions("4.2", "4.2.0"))
        assertEquals(-1, compareVersions("4.2.0", "4.10"))
        assertEquals(1, compareVersions("5.0-beta", "4.9.9"))
    }

    private fun message(text: String) = InAppMessage.fromJson(sdkJson.parseToJsonElement(text) as JsonObject, MediaResolver.NONE)!!

    @Test fun inAppEligibility() {
        val once = message("""{"id":"once","kind":"announcement"}""")
        val every = message("""{"id":"every","kind":"announcement","frequency":"every_launch"}""")
        val clicked = message("""{"id":"clicked","kind":"announcement","frequency":"until_clicked"}""")
        val force = message("""{"id":"force","kind":"force_update"}""")
        val all = listOf(force, once, every, clicked)
        assertEquals(all, InAppMessageCoordinator.eligible(all, emptySet(), emptySet()))
        val seen = setOf("once", "every", "clicked", "force")
        assertEquals(listOf("force", "every", "clicked"), InAppMessageCoordinator.eligible(all, seen, emptySet()).map { it.id })
        assertEquals(listOf("force", "every"), InAppMessageCoordinator.eligible(all, seen, setOf("clicked", "force")).map { it.id })
    }

    @Test fun promptsSendTheDevicesSystem() = runBlocking {
        val server = MockWebServer().apply { start() }
        try {
            val client = testClient(server, this, MemoryStorage(mapOf("last_app_version" to "4.1.0")))
            server.enqueue(MockResponse().setBody("""{"prompts":[{"id":"p","kind":"whats_new"},{"id":"q","kind":"unknown"}]}"""))
            assertEquals(1, client.engagement.inAppMessages().size)
            assertEquals(
                "/v1/prompts?platform=android&app_version=4.2.0&previous_version=4.1.0&os_version=14&os_api_level=34",
                server.takeRequest().path,
            )
        } finally {
            server.shutdown()
        }
    }

    @Test fun segmentsAndEventNames() = runBlocking {
        val server = MockWebServer().apply { start() }
        try {
            val client = testClient(server, this)
            try {
                client.users.setSegments(listOf("VIP", "bad segment"))
                fail()
            } catch (_: IllegalArgumentException) {
            }
            server.enqueue(MockResponse().setResponseCode(204))
            client.users.setSegments(listOf(" VIP ", "vip", "beta"))
            assertEquals("""{"segments":["vip","beta"],"overwrite":false}""", server.takeRequest().body.readUtf8())
            try {
                ai.agent44.api.UsersApi.checkEventName("Checkout failed!")
                fail()
            } catch (_: IllegalArgumentException) {
            }
            // Best effort: a refused event isn't thrown.
            server.enqueue(MockResponse().setResponseCode(429))
            client.users.trackEvent("Checkout failed", mapOf("cart" to 3))
            assertTrue(server.takeRequest().body.readUtf8().contains("\"color\":\"blue\""))
        } finally {
            server.shutdown()
        }
    }

    @Test fun secureIdentityStorageMovesAndForgets() = runBlocking {
        val plain = MemoryStorage(mapOf("user_id" to "u_1", "user_hash" to "h", "anonymous_id" to "abcdefgh12"))
        val secure = MemoryStorage()
        val storage = SecureIdentityStorage(secure, plain)
        val identity = IdentityStore(storage).also { it.load() }
        assertEquals("u_1", identity.userId)
        assertEquals("u_1", secure.values["user_id"])
        assertNull(plain.values["user_id"])
        assertEquals("abcdefgh12", identity.anonymousId)
        // A secure store this install never wrote (a reinstall, a restored backup) is ignored.
        val fresh = SecureIdentityStorage(MemoryStorage(mapOf("user_id" to "someone")), MemoryStorage())
        assertNull(fresh.read("user_id"))
        identity.reset()
        assertNull(secure.values["user_id"])
    }

    @Test fun anInvalidStoredAnonymousIdIsReplaced() = runBlocking {
        val storage = MemoryStorage(mapOf("anonymous_id" to "x"))
        val identity = IdentityStore(storage).also { it.load() }
        assertEquals(32, identity.anonymousId.length)
        assertEquals(identity.anonymousId, storage.values["anonymous_id"])
    }
}
