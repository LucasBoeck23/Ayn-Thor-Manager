package com.aynthor.tvsender.remote

data class HotspotCredentials(val ssid: String, val passphrase: String)

object TvCommands {
    const val PACKAGE = "com.aynthor.tvreceiver"
    const val INSTALLED_HASH = "sha256sum \$(pm path $PACKAGE | head -n 1 | cut -d: -f2) </dev/null"
    const val WAKE_AND_OPEN = "input keyevent KEYCODE_WAKEUP; am start -n $PACKAGE/.MainActivity"
    private const val JOIN_ATTEMPTS = 10
    private const val ATTEMPTS_WAITING_TO_SEE_IT = 6

    fun joinInBackground(credentials: HotspotCredentials, scanSeconds: Int = 4, joinSeconds: Int = 8): String =
        "setsid nohup sh -c ${quote(join(credentials, scanSeconds, joinSeconds))} </dev/null >/dev/null 2>&1 &"

    fun quote(text: String): String = "'" + text.replace("'", "'\\''") + "'"

    private fun join(credentials: HotspotCredentials, scanSeconds: Int, joinSeconds: Int): String {
        val ssid = quote(credentials.ssid)
        val connected = quote("connected to \"${credentials.ssid}\"")
        return "tries=0; left=0; while [ \$tries -lt $JOIN_ATTEMPTS ]; do " +
            "cmd wifi start-scan; sleep $scanSeconds; " +
            "if [ \$tries -ge $ATTEMPTS_WAITING_TO_SEE_IT ] || cmd wifi list-scan-results | grep -qF $ssid; then " +
            "left=1; cmd wifi connect-network $ssid wpa2 ${quote(credentials.passphrase)}; sleep $joinSeconds; " +
            "if cmd wifi status | grep -qF $connected; then exit 0; fi; fi; " +
            "tries=\$((tries+1)); done; " +
            "if [ \$left = 1 ]; then cmd wifi set-wifi-enabled disabled; sleep 1; cmd wifi set-wifi-enabled enabled; fi"
    }
}
