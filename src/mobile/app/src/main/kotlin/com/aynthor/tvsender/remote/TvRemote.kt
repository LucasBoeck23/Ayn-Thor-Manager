package com.aynthor.tvsender.remote

import dadb.AdbKeyPair
import dadb.AdbShellResponse
import dadb.Dadb
import dadb.InstallResult
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import okio.Buffer

class TvRemote(host: String, keyFolder: File) : PlayOnTv.Tv {
    private val adb = Dadb.create(
        host,
        ADB_PORT,
        keyPairIn(keyFolder),
        connectTimeout = CONNECT_TIMEOUT_MILLIS,
        socketTimeout = APPROVAL_TIMEOUT_MILLIS,
    )

    override fun waitForApproval() {
        run("true")
    }

    override fun hasApp(apk: ByteArray): Boolean = adb.shell(TvCommands.INSTALLED_HASH).output.startsWith(sha256(apk))

    override fun install(apk: ByteArray) {
        val result = adb.install(Buffer().write(apk), apk.size.toLong(), "-r")
        if (result is InstallResult.Failure) throw IOException("a TV recusou a instalacao: ${result.reason.trim()}")
    }

    override fun openApp() {
        run(TvCommands.WAKE_AND_OPEN)
    }

    override fun join(credentials: HotspotCredentials) {
        run(TvCommands.joinInBackground(credentials))
    }

    override fun close() = adb.close()

    private fun run(command: String): AdbShellResponse {
        val response = adb.shell(command)
        if (response.exitCode != 0) throw IOException("a TV recusou um comando: ${response.allOutput.trim()}")
        return response
    }

    companion object {
        const val ADB_PORT = 5555
        private const val CONNECT_TIMEOUT_MILLIS = 3_000
        private const val APPROVAL_TIMEOUT_MILLIS = 60_000

        fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        @Synchronized
        private fun keyPairIn(folder: File): AdbKeyPair {
            val privateKey = File(folder, "adbkey")
            val publicKey = File(folder, "adbkey.pub")
            if (!privateKey.exists() || !publicKey.exists()) AdbKeyPair.generate(privateKey, publicKey)
            return AdbKeyPair.read(privateKey, publicKey)
        }
    }
}
