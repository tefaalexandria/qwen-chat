package com.tefaalexandria.qwenchat

/** Small base64 codec so the store works the same on Android and on a plain JVM. */
object Base64Codec {

    private const val CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    fun encode(text: String): String {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val sb = StringBuilder((bytes.size + 2) / 3 * 4)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val b1 = if (i + 1 < bytes.size) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (i + 2 < bytes.size) bytes[i + 2].toInt() and 0xFF else 0
            val triple = (b0 shl 16) or (b1 shl 8) or b2
            sb.append(CHARS[(triple shr 18) and 0x3F])
            sb.append(CHARS[(triple shr 12) and 0x3F])
            sb.append(if (i + 1 < bytes.size) CHARS[(triple shr 6) and 0x3F] else '=')
            sb.append(if (i + 2 < bytes.size) CHARS[triple and 0x3F] else '=')
            i += 3
        }
        return sb.toString()
    }

    fun decode(text: String): String {
        val out = java.io.ByteArrayOutputStream(text.length)
        var buffer = 0
        var bits = 0
        for (c in text) {
            val value = when (c) {
                in 'A'..'Z' -> c - 'A'
                in 'a'..'z' -> c - 'a' + 26
                in '0'..'9' -> c - '0' + 52
                '+' -> 62
                '/' -> 63
                else -> -1
            }
            if (value < 0) continue
            buffer = (buffer shl 6) or value
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((buffer shr bits) and 0xFF)
            }
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }
}
