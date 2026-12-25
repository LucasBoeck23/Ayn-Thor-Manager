package com.aynthor.core

object H264 {
    private const val NAL_TYPE_MASK = 0x1F
    private const val NAL_SPS = 7
    private const val NAL_PPS = 8
    private val START_CODE = byteArrayOf(0, 0, 0, 1)

    class ParameterSets(val sps: ByteArray, val pps: ByteArray)

    fun parameterSets(annexB: ByteArray): ParameterSets? {
        val nals = split(annexB)
        val sps = nals.firstOrNull { typeOf(it) == NAL_SPS } ?: return null
        val pps = nals.firstOrNull { typeOf(it) == NAL_PPS } ?: return null
        return ParameterSets(START_CODE + sps, START_CODE + pps)
    }

    private fun typeOf(nal: ByteArray): Int = nal[0].toInt() and NAL_TYPE_MASK

    private fun split(bytes: ByteArray): List<ByteArray> {
        val markers = (0..bytes.size - 3).filter { isStartCode(bytes, it) }
        return markers.mapIndexedNotNull { index, marker ->
            val begin = marker + 3
            var end = markers.getOrElse(index + 1) { bytes.size }
            while (end > begin && bytes[end - 1] == 0.toByte()) end--
            if (end > begin) bytes.copyOfRange(begin, end) else null
        }
    }

    private fun isStartCode(bytes: ByteArray, at: Int): Boolean =
        bytes[at] == 0.toByte() && bytes[at + 1] == 0.toByte() && bytes[at + 2] == 1.toByte()
}
