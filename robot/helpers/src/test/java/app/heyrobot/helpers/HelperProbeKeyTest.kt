// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.helpers

import app.heyrobot.core.HelperFailure
import app.heyrobot.core.RLog
import app.heyrobot.core.helpers.HelperConfig
import app.heyrobot.core.helpers.Presets
import app.heyrobot.helpers.connect.TlsFixture
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.QueueDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.security.KeyStore

/**
 * m30-1 (code-review-14, fix-cr-14-b): Test connection with a key the server refuses never says ready or Connected. A key
 * only goes over https, so the fake server speaks TLS with TlsFixture's test CA, and the JVM's default trust store (what
 * HelperHttp's client trusts, as the app trusts Android's) points at that CA during each test and is put back after.
 * The helper is a new "Another company" one, with no model chosen yet, as Settings › Helpers › Add makes it.
 */
class HelperProbeKeyTest {
    private val key = "sk-proj-ROBOTTESTKEY0123456789abcdefghijklmnop-not-a-real-key"
    private lateinit var server: MockWebServer
    private lateinit var store: File
    private val props = listOf("javax.net.ssl.trustStore", "javax.net.ssl.trustStoreType", "javax.net.ssl.trustStorePassword")
    private val saved = HashMap<String, String?>()
    private val logged = mutableListOf<String>()

    @Before fun up() {
        props.forEach { saved[it] = System.getProperty(it) }
        store = File.createTempFile("robot-probe-trust", ".p12")
        val ks = KeyStore.getInstance("PKCS12").apply { load(null, null) }
        ks.setCertificateEntry("ca", TlsFixture.trust.acceptedIssuers.single())
        store.outputStream().use { ks.store(it, PASS.toCharArray()) }
        System.setProperty(props[0], store.path)
        System.setProperty(props[1], "PKCS12")
        System.setProperty(props[2], PASS)
        server = MockWebServer()
        // Nothing queued: a 404 at once, never a test that waits for ever.
        server.dispatcher = QueueDispatcher().apply { setFailFast(true) }
        server.useHttps(TlsFixture.signed.socketFactory, false)
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        RLog.sink = { synchronized(logged) { logged += it } }
    }

    @After fun down() {
        RLog.sink = null
        server.shutdown()
        props.forEach { p -> saved[p]?.let { System.setProperty(p, it) } ?: System.clearProperty(p) }
        store.delete()
        synchronized(logged) { for (l in logged) assertFalse(l, l.contains("ROBOTTESTKEY") || l.contains("not-a-real-key")) }
    }

    private val base get() = server.url("/v1").toString()
    private fun company(model: String = "") = HelperConfig.of(Presets.OTHER, "h9", "am_puck", "Acme", base).copy(model = model)
    private fun refused(code: Int = 401) = MockResponse().setResponseCode(code)
        .setBody("""{"error":{"message":"Incorrect API key provided","type":"invalid_request_error","code":"invalid_api_key"}}""")

    // m30-1: a mistyped key, Test connection (question = true): on the base line 106 lets a sent key through and line 109
    // returns no failure, so ok is true (the window says ready and Connected, with no Add key button).
    @Test fun aMistypedKeyIsRefused_notConnected() = runBlocking {
        server.enqueue(refused())
        val typo = key.dropLast(1)
        val r = HelperProbe.run(company(), typo, listOf(base))
        assertFalse(r.ok)
        assertEquals(HelperFailure.KEY_REFUSED, r.failure)
        assertTrue(r.needsKey)
        val got = server.takeRequest()
        assertEquals("/v1/models", got.path)
        assertEquals("Bearer $typo", got.getHeader("Authorization"))
        assertEquals(1, server.requestCount)
    }

    // m30-1: a revoked key (the server answers 403): the same as on the base, ok.
    @Test fun aRevokedKeyIsRefused() = runBlocking {
        server.enqueue(refused(403))
        val r = HelperProbe.run(company(), key, listOf(base))
        assertFalse(r.ok)
        assertEquals(HelperFailure.KEY_REFUSED, r.failure)
        assertTrue(r.needsKey)
    }

    // m30-1: the model list alone (question = false) with a refused key: on the base line 107 returns ok.
    @Test fun theModelListAloneWithARefusedKeyIsRefused() = runBlocking {
        server.enqueue(refused())
        val r = HelperProbe.run(company(), key, listOf(base), question = false)
        assertFalse(r.ok)
        assertEquals(HelperFailure.KEY_REFUSED, r.failure)
        assertTrue(r.needsKey)
    }

    // m30-1: with a model chosen, the base fails too, but only after sending the question with the refused key, and with
    // needsKey false (no Add key button). The fix stops at the list's refusal and offers Add key.
    @Test fun aModelChosen_theRefusedKeyStopsAtTheList_andOffersAddKey() = runBlocking {
        server.enqueue(refused())
        server.enqueue(refused())
        val r = HelperProbe.run(company(model = "gpt-5-mini"), key, listOf(base))
        assertEquals(HelperFailure.KEY_REFUSED, r.failure)
        assertTrue(r.needsKey)
        assertEquals(1, server.requestCount)
    }

    // m30-1 guard (passes on the base): the right key lists the models, with no Add key. Also shows the TLS set-up works.
    @Test fun theRightKeyListsTheModels() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"object":"list","data":[{"id":"gpt-5-mini"},{"id":"gpt-5"}]}"""))
        val r = HelperProbe.run(company(), key, listOf(base), question = false)
        assertTrue(r.ok)
        assertFalse(r.needsKey)
        assertEquals(listOf("gpt-5-mini", "gpt-5"), r.models)
        assertEquals("Bearer $key", server.takeRequest().getHeader("Authorization"))
    }

    // m30-1 guard (passes on the base): no key yet (an empty one) keeps today's result: KEY_REFUSED with Add key, nothing sent.
    @Test fun noKeyYet_asksForOne() = runBlocking {
        server.enqueue(refused())
        val r = HelperProbe.run(company(), "", listOf(base))
        assertEquals(HelperFailure.KEY_REFUSED, r.failure)
        assertTrue(r.needsKey)
        assertNull(server.takeRequest().getHeader("Authorization"))
    }

    private companion object {
        const val PASS = "robot-probe-trust"
    }
}
