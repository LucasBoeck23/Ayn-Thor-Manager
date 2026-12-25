package com.aynthor.tvsender.net

import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import org.junit.Assert.assertEquals
import org.junit.Test

class WifiPriorityTest {
    @Test
    fun anAcceptedConnectionIsMarkedAsVideoTraffic() {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            Socket(server.inetAddress, server.localPort).use {
                server.accept().use { accepted ->
                    WifiPriority.prioritizeAsVideo(accepted)

                    assertEquals(WifiPriority.DSCP_AF41_TRAFFIC_CLASS, accepted.trafficClass)
                }
            }
        }
    }

    @Test
    fun aClosedConnectionDoesNotThrow() {
        val socket = Socket()
        socket.close()

        WifiPriority.prioritizeAsVideo(socket)
    }
}
