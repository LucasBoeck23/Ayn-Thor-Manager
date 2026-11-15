package com.aynthor.tvsender.net

import android.content.res.AssetManager
import java.io.FileNotFoundException

class AssetManagerSource(private val assets: AssetManager) : StreamServer.AssetSource {
    override fun read(path: String): StreamServer.Asset? {
        if (path.contains("..")) return null
        return try {
            val bytes = assets.open(path).use { it.readBytes() }
            StreamServer.Asset(bytes, ContentTypes.forPath(path))
        } catch (_: FileNotFoundException) {
            null
        }
    }
}
