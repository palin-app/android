package org.persiansms.app.sms

import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.URISyntaxException
import java.util.Locale

internal data class MmsPart(val type: String, val bytes: ByteArray)

internal object MmsPdu {
    fun send(address: String, text: String, image: ByteArray, transaction: String): ByteArray =
        ByteArrayOutputStream().apply {
            write(byteArrayOf(0x8c.toByte(), 0x80.toByte(), 0x98.toByte()))
            textValue(transaction)
            write(byteArrayOf(0x8d.toByte(), 0x92.toByte(), 0x89.toByte(), 1, 0x81.toByte(), 0x97.toByte()))
            textValue("$address/TYPE=PLMN")
            write(0x84)
            textValue("application/vnd.wap.multipart.mixed")
            write(if (text.isEmpty()) 1 else 2)
            if (text.isNotEmpty()) part("text/plain", "text.txt", text.toByteArray(Charsets.UTF_8), utf8 = true)
            part("image/jpeg", "photo.jpg", image)
        }.toByteArray()

    fun parts(pdu: ByteArray): List<MmsPart> = try {
        val reader = Reader(pdu)
        var type: String? = null
        while (type == null && reader.remaining > 0) {
            when (reader.header()) {
                0x84 -> type = reader.contentType()
                else -> reader.skipValue()
            }
        }
        when (type) {
            "application/vnd.wap.multipart.mixed", "application/vnd.wap.multipart.related",
            "application/vnd.wap.multipart.alternative" -> {
                val count = reader.uint()
                require(count <= 64)
                buildList {
                    repeat(count) {
                        val headerLength = reader.uint()
                        val size = reader.uint()
                        val headers = Reader(reader.take(headerLength))
                        val mime = headers.contentType()
                        if (supported(mime)) add(MmsPart(mime, reader.take(size)))
                        else reader.skip(size)
                    }
                }
            }
            null -> emptyList()
            else -> if (supported(type)) listOf(MmsPart(type, reader.take(reader.remaining))) else emptyList()
        }
    } catch (_: IllegalArgumentException) {
        emptyList()
    }

    fun contentLocation(payload: ByteArray): String? {
        if (payload.size < 3 || payload.octet(0) != 0x8c || payload.octet(1) != 0x82) return null
        var index = 2
        while (index < payload.size) {
            val header = payload.octet(index++)
            if (header < 128) return null
            if (header == 0x83) {
                if (index < payload.size && payload.octet(index) == 0x7f) index++
                val start = index
                while (index < payload.size && payload[index] != 0.toByte() && index - start <= 2048) index++
                if (index == payload.size || payload[index] != 0.toByte()) return null
                val raw = payload.decodeToString(start, index)
                val uri = try { URI(raw) } catch (_: URISyntaxException) { return null }
                return raw.takeIf {
                    uri.scheme?.lowercase(Locale.ROOT) in setOf("http", "https") &&
                        uri.host != null && uri.userInfo == null && uri.fragment == null
                }
            }
            if (index >= payload.size) return null
            when (val first = payload.octet(index++)) {
                in 0..30 -> index += first
                31 -> {
                    var length = 0
                    var count = 0
                    var octet: Int
                    do {
                        if (index >= payload.size || count++ >= 4) return null
                        octet = payload.octet(index++)
                        length = (length shl 7) or (octet and 0x7f)
                    } while ((octet and 0x80) != 0)
                    index += length
                }
                in 32..127 -> {
                    while (index < payload.size && payload.octet(index) != 0) index++
                    index++
                }
            }
        }
        return null
    }

    private fun ByteArray.octet(index: Int): Int = this[index].toInt() and 0xff

    fun responseAccepted(pdu: ByteArray): Boolean = try {
        val reader = Reader(pdu)
        var status: Int? = null
        while (reader.remaining > 0 && status == null) {
            when (reader.header()) {
                0x92 -> status = reader.byte()
                else -> reader.skipValue()
            }
        }
        status == 0x80
    } catch (_: IllegalArgumentException) {
        false
    }

    private fun supported(mime: String) = mime == "text/plain" || mime in setOf("image/jpeg", "image/png", "image/gif", "image/webp", "image/bmp")

    private fun ByteArrayOutputStream.part(mime: String, name: String, data: ByteArray, utf8: Boolean = false) {
        val content = ByteArrayOutputStream().apply {
            textValue(mime)
            write(0x85)
            textValue(name)
            if (utf8) {
                write(0x81)
                write(0xea)
            }
        }.toByteArray()
        val headers = ByteArrayOutputStream().apply {
            valueLength(content.size)
            write(content)
            write(0x8e)
            textValue(name)
        }.toByteArray()
        uint(headers.size)
        uint(data.size)
        write(headers)
        write(data)
    }

    private fun ByteArrayOutputStream.valueLength(value: Int) {
        if (value <= 30) write(value) else {
            write(31)
            uint(value)
        }
    }

    private fun ByteArrayOutputStream.uint(value: Int) {
        var shift = (31 - Integer.numberOfLeadingZeros(value)).coerceAtLeast(0) / 7 * 7
        while (shift > 0) {
            write(((value shr shift) and 127) or 128)
            shift -= 7
        }
        write(value and 127)
    }

    private fun ByteArrayOutputStream.textValue(value: String) {
        write(value.toByteArray(Charsets.UTF_8))
        write(0)
    }

    private class Reader(private val data: ByteArray) {
        private var position = 0
        val remaining: Int get() = data.size - position

        fun byte(): Int {
            require(remaining > 0)
            return data[position++].toInt() and 255
        }

        fun uint(): Int {
            var value = 0
            repeat(4) {
                val next = byte()
                value = (value shl 7) or (next and 127)
                if (next < 128) return value
            }
            throw IllegalArgumentException()
        }

        fun skip(count: Int) {
            require(count in 0..remaining)
            position += count
        }

        fun take(count: Int): ByteArray {
            val start = position
            skip(count)
            return data.copyOfRange(start, position)
        }

        fun header(): Int {
            val first = byte()
            if (first < 128) text(first)
            return first
        }

        fun skipValue() {
            when (val first = byte()) {
                in 0..30 -> skip(first)
                31 -> skip(uint())
                in 32..127 -> text(first)
            }
        }

        fun contentType(): String {
            val first = byte()
            return if (first <= 31) {
                val value = Reader(take(if (first == 31) uint() else first))
                value.mime(value.byte())
            } else mime(first)
        }

        private fun mime(first: Int): String =
            if (first < 128) text(first).lowercase(Locale.ROOT) else mimeCodes[first and 127].orEmpty()

        private fun text(first: Int): String {
            if (first == 0) return ""
            val begin = if (first == 127) position else position - 1
            while (position < data.size && data[position] != 0.toByte()) position++
            require(position < data.size)
            position++
            return data.decodeToString(begin, position - 1)
        }
    }

    private val mimeCodes = mapOf(
        3 to "text/plain",
        27 to "image/bmp",
        29 to "image/gif",
        30 to "image/jpeg",
        32 to "image/png",
        35 to "application/vnd.wap.multipart.mixed",
        38 to "application/vnd.wap.multipart.alternative",
        51 to "application/vnd.wap.multipart.related",
    )
}
