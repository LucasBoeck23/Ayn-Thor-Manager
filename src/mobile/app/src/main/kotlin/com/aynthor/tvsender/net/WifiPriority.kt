package com.aynthor.tvsender.net

import java.net.Socket

object WifiPriority {
    const val DSCP_AF41_TRAFFIC_CLASS = 0x88

    fun prioritizeAsVideo(connection: Socket) {
        runCatching { connection.trafficClass = DSCP_AF41_TRAFFIC_CLASS }
    }
}
