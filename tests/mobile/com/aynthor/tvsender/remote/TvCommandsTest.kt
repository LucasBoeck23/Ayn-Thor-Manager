package com.aynthor.tvsender.remote

import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TvCommandsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val credentials = HotspotCredentials("Thor do \"Zé\" \$HOME", "se'nha; reboot `id`")

    private fun runOnFakeTv(scansUntilVisible: Int = 1, joinsUntilConnected: Int = 1): List<String> {
        val calls = File(folder.root, "calls").apply { createNewFile() }
        File(folder.root, "ssid").writeText(credentials.ssid)
        val finished = File(folder.root, "finished")
        File(folder.root, "cmd").apply {
            writeText(
                """
                #!/bin/sh
                count() { grep -c "^wifi|${'$'}1" ${calls.path}; }
                case "${'$'}2" in
                  status)
                    if [ "${'$'}(count connect-network)" -ge $joinsUntilConnected ]; then
                      echo "Wifi is connected to \"${'$'}(cat ${folder.root.path}/ssid)\""
                      touch ${finished.path}
                    else
                      echo "Wifi is connected to \"Casa\""
                    fi
                    exit;;
                  list-scan-results)
                    echo "Casa"
                    [ "${'$'}(count start-scan)" -ge $scansUntilVisible ] && cat ${folder.root.path}/ssid
                    exit;;
                esac
                for argument in "${'$'}@"; do printf '%s|' "${'$'}argument"; done >> ${calls.path}
                echo >> ${calls.path}
                [ "${'$'}3" = enabled ] && touch ${finished.path}
                exit 0
                """.trimIndent() + "\n",
            )
            setExecutable(true)
        }
        val process = ProcessBuilder("sh", "-c", TvCommands.joinInBackground(credentials, scanSeconds = 0, joinSeconds = 0))
            .apply { environment()["PATH"] = "${folder.root.path}:${System.getenv("PATH")}" }
            .start()
        assertTrue("o comando prendeu a conexao", process.waitFor(900, TimeUnit.MILLISECONDS))
        val deadline = System.currentTimeMillis() + 8_000
        while (!finished.exists()) {
            assertTrue("a TV nunca terminou", System.currentTimeMillis() < deadline)
            Thread.sleep(20)
        }
        Thread.sleep(200)
        return calls.readLines()
    }

    private val scan = "wifi|start-scan|"
    private val join = "wifi|connect-network|Thor do \"Zé\" \$HOME|wpa2|se'nha; reboot `id`|"

    @Test
    fun joinsInTheBackgroundAndSurvivesAwkwardCharacters() {
        assertEquals(listOf(scan, join), runOnFakeTv())
    }

    @Test
    fun staysOnTheHomeWifiUntilTheHotspotIsVisible() {
        assertEquals(listOf(scan, scan, scan, join), runOnFakeTv(scansUntilVisible = 3))
    }

    @Test
    fun keepsTryingAfterAFailedJoin() {
        assertEquals(listOf(scan, join, scan, join), runOnFakeTv(joinsUntilConnected = 2))
    }

    @Test
    fun goesBackToTheHomeWifiWhenItCannotJoin() {
        val calls = runOnFakeTv(joinsUntilConnected = 99)

        assertEquals(10, calls.count { it == join })
        assertEquals(listOf("wifi|set-wifi-enabled|disabled|", "wifi|set-wifi-enabled|enabled|"), calls.takeLast(2))
    }
}
