package com.hujiayucc.fretlogic.core.score

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.nio.charset.StandardCharsets

internal fun DataInputStream.readAsciiLine(): String? {
    val bytes = ByteArrayOutputStream()
    while (true) {
        val value = try {
            readUnsignedByte()
        } catch (_: EOFException) {
            return bytes.toByteArray().takeIf { it.isNotEmpty() }
                ?.toString(StandardCharsets.US_ASCII)
        }
        if (value == '\n'.code) return bytes.toByteArray().toString(StandardCharsets.US_ASCII)
        if (value != '\r'.code) bytes.write(value)
    }
}
