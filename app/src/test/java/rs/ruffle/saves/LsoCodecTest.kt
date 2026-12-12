package rs.ruffle.saves

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LsoCodecTest {

    @Test
    fun `round trips a game like save`() {
        val pet = AmfValue.AmfObject().apply {
            dynamic["pk"] = AmfValue.AmfString("1")
            dynamic["pExp"] = AmfValue.AmfInt(18)
            dynamic["pLv"] = AmfValue.AmfInt(30)
            dynamic["pName"] = AmfValue.AmfString("p1_3")
        }
        val player = AmfValue.AmfObject().apply {
            dynamic["roleName"] = AmfValue.AmfString("1")
            dynamic["roleLevel"] = AmfValue.AmfInt(40)
            dynamic["roleExp"] = AmfValue.AmfDouble(1.5)
            dynamic["alive"] = AmfValue.AmfBool(true)
            dynamic["rolePet"] = AmfValue.AmfArray(mutableListOf(pet))
            dynamic["nothing"] = AmfValue.AmfNull
            dynamic["missing"] = AmfValue.AmfUndefined
            dynamic["stamp"] = AmfValue.AmfDate(1_700_000_000_000.0)
            dynamic["blob"] = AmfValue.AmfBytes(byteArrayOf(1, 2, 3))
        }
        val file = LsoFile(
            "SavedData",
            LsoCodec.FORMAT_AMF3,
            mutableListOf(
                LsoElement("p1DateObj", player),
                LsoElement(
                    "mapArray",
                    AmfValue.AmfArray(
                        mutableListOf(AmfValue.AmfString("1"), AmfValue.AmfString("2")),
                    ),
                ),
            ),
        )

        val bytes = LsoCodec.serialize(file)
        assertEquals("TCSO", String(bytes, 6, 4, Charsets.US_ASCII))
        assertEquals("SavedData", String(bytes, 18, 9, Charsets.US_ASCII))
        assertEquals(bytes.size - 6, ByteBuffer.wrap(bytes, 2, 4).int)

        val parsed = LsoCodec.parse(bytes)
        assertEquals("SavedData", parsed.name)
        assertEquals(LsoCodec.FORMAT_AMF3, parsed.formatVersion)
        assertEquals(2, parsed.elements.size)
        assertValueEquals(file.elements[0].value, parsed.elements[0].value)
        assertValueEquals(file.elements[1].value, parsed.elements[1].value)

        val parsedPet = (
            ((parsed.elements[0].value as AmfValue.AmfObject).dynamic["rolePet"]
                as AmfValue.AmfArray).items[0] as AmfValue.AmfObject
            )
        assertEquals("p1_3", (parsedPet.dynamic["pName"] as AmfValue.AmfString).value)

        val reparsed = LsoCodec.serialize(parsed)
        assertArrayEquals(bytes, reparsed)
    }

    @Test
    fun `keeps shared objects by reference`() {
        val shared = AmfValue.AmfObject().apply {
            dynamic["name"] = AmfValue.AmfString("pet")
        }
        val root = AmfValue.AmfArray(mutableListOf(shared, shared))
        val bytes = LsoCodec.serialize(
            LsoFile("t", LsoCodec.FORMAT_AMF3, mutableListOf(LsoElement("a", root))),
        )

        val parsed = LsoCodec.parse(bytes)
        val array = parsed.elements[0].value as AmfValue.AmfArray
        assertSame(array.items[0], array.items[1])
    }

    @Test
    fun `round trips a self reference`() {
        val objectValue = AmfValue.AmfObject()
        objectValue.dynamic["self"] = objectValue
        val bytes = LsoCodec.serialize(
            LsoFile("t", LsoCodec.FORMAT_AMF3, mutableListOf(LsoElement("a", objectValue))),
        )

        val parsed = LsoCodec.parse(bytes)
        val value = parsed.elements[0].value as AmfValue.AmfObject
        assertSame(value, value.dynamic["self"])
    }

    @Test
    fun `reads flash string references`() {
        val body = byteArrayOf(
            0x07, 'o'.code.toByte(), 'b'.code.toByte(), 'j'.code.toByte(),
            0x0A, 0x0B, 0x01,
            0x03, 'x'.code.toByte(),
            0x04, 0x01,
            0x02,
            0x04, 0x02,
            0x01,
            0x00,
        )

        val parsed = LsoCodec.parse(buildLso("refs", body, version = LsoCodec.FORMAT_AMF3))
        val objectValue = parsed.elements[0].value as AmfValue.AmfObject
        assertEquals(1, objectValue.dynamic.size)
        assertEquals(2, (objectValue.dynamic["x"] as AmfValue.AmfInt).value)
    }

    @Test
    fun `rejects amf0 saves`() {
        val bytes = buildLso("legacy", byteArrayOf(0x00), version = 0)
        try {
            LsoCodec.parse(bytes)
            fail("AMF0 should be unsupported")
        } catch (expected: LsoUnsupportedException) {
            assertTrue(expected.message!!.contains("AMF0"))
        }
    }

    @Test
    fun `rejects vector values instead of losing them`() {
        val body = byteArrayOf(0x03, 'v'.code.toByte(), 0x0D, 0x00)
        try {
            LsoCodec.parse(buildLso("vectors", body, version = LsoCodec.FORMAT_AMF3))
            fail("Vectors should be unsupported")
        } catch (expected: LsoUnsupportedException) {
            assertTrue(expected.message!!.contains("Vector"))
        }
    }

    @Test
    fun `round trips integer boundaries`() {
        val values = listOf(-268435456, -1, 0, 1, 268435455)
        val array = AmfValue.AmfArray(
            values.map { AmfValue.AmfInt(it) as AmfValue }.toMutableList(),
        )
        val parsed = LsoCodec.parse(
            LsoCodec.serialize(
                LsoFile("t", LsoCodec.FORMAT_AMF3, mutableListOf(LsoElement("a", array))),
            ),
        )
        val result = (parsed.elements[0].value as AmfValue.AmfArray).items
            .map { (it as AmfValue.AmfInt).value }
        assertEquals(values, result)
    }

    @Test
    fun `keeps sealed object members`() {
        val value = AmfValue.AmfObject(className = "Sprite", isDynamic = false).apply {
            sealed.add(LsoElement("x", AmfValue.AmfInt(7)))
            sealed.add(LsoElement("label", AmfValue.AmfString("hero")))
        }
        val parsed = LsoCodec.parse(
            LsoCodec.serialize(
                LsoFile("t", LsoCodec.FORMAT_AMF3, mutableListOf(LsoElement("s", value))),
            ),
        )
        assertValueEquals(value, parsed.elements[0].value)
    }

    private fun buildLso(name: String, body: ByteArray, version: Int): ByteArray {
        val nameBytes = name.toByteArray(Charsets.UTF_8)
        val out = ByteArrayOutputStream()
        out.write(0x00)
        out.write(0xBF)
        val length = 16 + nameBytes.size + body.size
        out.write((length ushr 24) and 0xFF)
        out.write((length ushr 16) and 0xFF)
        out.write((length ushr 8) and 0xFF)
        out.write(length and 0xFF)
        out.write("TCSO".toByteArray(Charsets.US_ASCII))
        out.write(byteArrayOf(0x00, 0x04, 0x00, 0x00, 0x00, 0x00))
        out.write((nameBytes.size ushr 8) and 0xFF)
        out.write(nameBytes.size and 0xFF)
        out.write(nameBytes)
        out.write(byteArrayOf(0x00, 0x00, 0x00))
        out.write(version)
        out.write(body)
        return out.toByteArray()
    }

    private fun assertValueEquals(expected: AmfValue, actual: AmfValue) {
        when (expected) {
            is AmfValue.AmfInt -> assertEquals(expected.value, (actual as AmfValue.AmfInt).value)
            is AmfValue.AmfDouble ->
                assertEquals(expected.value, (actual as AmfValue.AmfDouble).value, 0.0)
            is AmfValue.AmfString ->
                assertEquals(expected.value, (actual as AmfValue.AmfString).value)
            is AmfValue.AmfBool ->
                assertEquals(expected.value, (actual as AmfValue.AmfBool).value)
            is AmfValue.AmfNull -> assertSame(AmfValue.AmfNull, actual)
            is AmfValue.AmfUndefined -> assertSame(AmfValue.AmfUndefined, actual)
            is AmfValue.AmfDate ->
                assertEquals(expected.millis, (actual as AmfValue.AmfDate).millis, 0.0)
            is AmfValue.AmfBytes ->
                assertArrayEquals(expected.value, (actual as AmfValue.AmfBytes).value)
            is AmfValue.AmfArray -> {
                val array = actual as AmfValue.AmfArray
                assertEquals(expected.items.size, array.items.size)
                assertEquals(expected.assoc.keys, array.assoc.keys)
                expected.items.forEachIndexed { index, item ->
                    assertValueEquals(item, array.items[index])
                }
                expected.assoc.forEach { (key, value) ->
                    assertValueEquals(value, array.assoc.getValue(key))
                }
            }
            is AmfValue.AmfObject -> {
                val objectValue = actual as AmfValue.AmfObject
                assertEquals(expected.className, objectValue.className)
                assertEquals(expected.isDynamic, objectValue.isDynamic)
                assertEquals(expected.sealed.map { it.name }, objectValue.sealed.map { it.name })
                expected.sealed.forEachIndexed { index, member ->
                    assertValueEquals(member.value, objectValue.sealed[index].value)
                }
                assertEquals(expected.dynamic.keys, objectValue.dynamic.keys)
                expected.dynamic.forEach { (key, value) ->
                    assertValueEquals(value, objectValue.dynamic.getValue(key))
                }
            }
        }
    }
}
