package uback.rodvieirasilva.github.io

import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uback.rodvieirasilva.github.io.schedule.HomeNetworkProbe

class HomeNetworkProbeTest {
    @Test
    fun `reachability succeeds against a local listener`() {
        ServerSocket(0).use { server ->
            val accepted = CompletableFuture<Socket>()
            val thread = Thread { runCatching { accepted.complete(server.accept()) } }
            thread.start()
            assertTrue(HomeNetworkProbe.canReach("127.0.0.1", server.localPort, 1000))
            accepted.get(2, TimeUnit.SECONDS)?.close()
            thread.join(1000)
        }
    }

    @Test
    fun `reachability fails on a closed port`() {
        val socket = ServerSocket(0)
        val port = socket.localPort
        socket.close()
        assertFalse(HomeNetworkProbe.canReach("127.0.0.1", port, 300))
    }

    @Test
    fun `blank host is never reachable`() {
        assertFalse(HomeNetworkProbe.canReach("", 445))
    }
}
