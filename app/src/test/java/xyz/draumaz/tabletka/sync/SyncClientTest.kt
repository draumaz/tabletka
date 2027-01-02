package xyz.draumaz.tabletka.sync

import com.sun.net.httpserver.HttpServer
import org.junit.Assert.*
import org.junit.Test
import xyz.draumaz.tabletka.data.json.JsonCodec
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class SyncClientTest {
    private val secret = "t".repeat(40)
    private val journal = "0".repeat(32)
    private val response = """{"protocol":1,"journal":"$journal","revision":1,"time":2,"updated":1,"records":[]}"""

    @Test fun endpointKeepsProxyPrefixAndRestrictsHttpToPrivateNumericAddresses() {
        val remote = SyncEndpoint.parse(" https://sync.example.org:8443/tabletka// ")
        assertEquals("https://sync.example.org:8443/tabletka/", remote.base)
        assertFalse(remote.local)
        for (host in listOf("localhost", "127.0.0.1", "10.0.2.2", "172.16.0.1", "192.168.0.2", "100.64.8.1", "[::1]", "[fd00::1]")) {
            assertTrue(host, SyncEndpoint.parse("http://$host:8090/").local)
        }
        for (bad in listOf("", "server", "https:example.org", "file:///data", "ftp://localhost", "http://example.org",
            "http://localhost.example.org", "http://192.168.1.2.example.org", "http://10.0.0.256", "http://10.0.0.010",
            "http://172.32.0.1", "http://100.128.1.2", "http://8.8.8.8", "http://[2001:db8::1]",
            "https://secret@my.example", "https://server.example?token=test", "https://sync.example/#fragment",
            "http://localhost:0", "https://example.org:65536", "http://localhost/a/../b", "https://host/%2e%2e")) {
            issue(SyncIssue.ADDRESS) { SyncEndpoint.parse(bad) }
        }
    }

    @Test fun tokenValidationAndBoundJournal() {
        val endpoint = SyncEndpoint.parse("https://example.org")
        for (bad in listOf("short", "$secret a", "$secret\n", "a".repeat(257))) {
            issue(SyncIssue.TOKEN) { SyncClient(endpoint, bad) }
        }
        withServer { client, server ->
            val hits = AtomicInteger()
            server.createContext("/proxy/v1/sync") { request ->
                if (request.requestURI.rawQuery == "since=0" &&
                    request.requestHeaders.getFirst("Authorization") == "Bearer $secret") hits.incrementAndGet()
                request.sendResponseHeaders(200, response.length.toLong())
                request.responseBody.use { it.write(response.toByteArray()) }
            }
            assertEquals(1L, client.pull(journal, 0).revision)
            issue(SyncIssue.SERVER_CHANGED) { client.pull("1".repeat(32), 0) }
            assertEquals(2, hits.get())
        }
    }

    @Test fun noRedirectsAndConflictsAreRetriedOnlyForUploads() = withServer { client, server ->
        val redirected = AtomicInteger()
        val uploaded = AtomicReference<String>()
        server.createContext("/proxy/v1/ping") {
            it.responseHeaders.add("Location", "/redirected")
            it.sendResponseHeaders(302, -1)
            it.close()
        }
        server.createContext("/redirected") {
            redirected.incrementAndGet()
            it.sendResponseHeaders(200, -1)
            it.close()
        }
        server.createContext("/proxy/v1/sync") {
            if (it.requestMethod == "POST") uploaded.set(it.requestBody.bufferedReader().use { body -> body.readText() })
            it.sendResponseHeaders(409, -1)
            it.close()
        }
        issue(SyncIssue.SERVER) { client.ping() }
        assertEquals(0, redirected.get())
        issue(SyncIssue.BUSY) { client.push(JsonCodec.objOf()) }
        assertEquals("{}", uploaded.get())
        issue(SyncIssue.SERVER_CHANGED) { client.pull(journal, 9) }
    }

    private fun withServer(test: (SyncClient, HttpServer) -> Unit) {
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            s.start()
            test(SyncClient(SyncEndpoint.parse("http://127.0.0.1:${s.address.port}/proxy"), secret), s)
        } finally { s.stop(0) }
    }

    private fun issue(expected: SyncIssue, block: () -> Unit) {
        val ex = assertThrows(SyncException::class.java) { block() }
        assertEquals(expected, ex.issue)
    }
}
