package rs.ruffle.saves

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.IdentityHashMap

/** Thrown when a save uses AMF3 features that cannot be written back safely. */
class LsoUnsupportedException(message: String) : Exception(message)

/** Thrown when the bytes are not a readable LSO. */
class LsoFormatException(message: String) : Exception(message)

/** One named value: a variable of the save or a member of an object. */
class LsoElement(var name: String, var value: AmfValue)

/** A parsed Local Shared Object (.sol). */
class LsoFile(
    var name: String,
    var formatVersion: Int,
    val elements: MutableList<LsoElement> = ArrayList(),
)

/**
 * The subset of AMF3 that Flash games store in a save. Objects are kept in a
 * form close to the wire format so unknown members survive a round trip.
 */
sealed class AmfValue {
    class AmfInt(var value: Int) : AmfValue()
    class AmfDouble(var value: Double) : AmfValue()
    class AmfString(var value: String) : AmfValue()
    class AmfBool(var value: Boolean) : AmfValue()
    data object AmfNull : AmfValue()
    data object AmfUndefined : AmfValue()
    class AmfDate(var millis: Double) : AmfValue()
    class AmfBytes(var value: ByteArray) : AmfValue()
    class AmfArray(
        val items: MutableList<AmfValue> = ArrayList(),
        val assoc: LinkedHashMap<String, AmfValue> = LinkedHashMap(),
    ) : AmfValue()

    class AmfObject(
        var className: String = "",
        var isDynamic: Boolean = true,
        val sealed: MutableList<LsoElement> = ArrayList(),
        val dynamic: LinkedHashMap<String, AmfValue> = LinkedHashMap(),
    ) : AmfValue()
}

private const val MAX_DEPTH = 64
private const val MAX_VALUES = 200_000

private val LSO_SIGNATURE = byteArrayOf(
    0x54, 0x43, 0x53, 0x4F, // "TCSO"
    0x00, 0x04, 0x00, 0x00, 0x00, 0x00,
)

/**
 * Reads and writes Flash Local Shared Objects. Flash writes these as an AMF3
 * body inside a small binary header; games like the pet RPGs keep every
 * variable in one document, so editing a value means re-encoding the whole
 * body. Values this editor cannot represent are rejected instead of being
 * dropped, and the writer always emits inline strings/traits so it never has
 * to reproduce Flash's reference tables byte for byte.
 */
object LsoCodec {

    const val FORMAT_AMF3 = 3

    fun parse(bytes: ByteArray): LsoFile = LsoReader(bytes).read()

    fun serialize(file: LsoFile): ByteArray = LsoWriter(file).write()
}

private class LsoReader(private val data: ByteArray) {

    private var pos = 0
    private val strings = ArrayList<String>()
    private val objects = ArrayList<AmfValue>()
    private val traits = ArrayList<Traits>()
    private var values = 0

    private class Traits(
        val className: String,
        val dynamic: Boolean,
        val sealedNames: List<String>,
    )

    fun read(): LsoFile {
        if (data.size < 23) throw LsoFormatException("文件太短，不是有效的存档")
        if (data[0] != 0x00.toByte() || data[1] != 0xBF.toByte()) {
            throw LsoFormatException("不是 Flash 存档文件")
        }
        for (i in LSO_SIGNATURE.indices) {
            if (data[6 + i] != LSO_SIGNATURE[i]) throw LsoFormatException("不是 Flash 存档文件")
        }
        pos = 16
        val nameLength = readU16()
        val name = readUtf8(nameLength)
        repeat(3) { if (readU8() != 0) throw LsoFormatException("存档头部损坏") }
        val version = readU8()
        if (version != LsoCodec.FORMAT_AMF3) {
            throw LsoUnsupportedException(
                if (version == 0) "这是旧版 AMF0 存档，暂不支持编辑"
                else "不支持的存档版本 $version"
            )
        }

        val elements = ArrayList<LsoElement>()
        while (pos < data.size) {
            // The body is a run of name/value pairs separated by a zero byte.
            if (peekU8() == 0) {
                pos++
                break
            }
            val elementName = readString()
            val value = readValue(0)
            elements.add(LsoElement(elementName, value))
            if (pos >= data.size) break
            if (readU8() != 0) throw LsoFormatException("存档结构损坏")
        }
        if (pos < data.size) throw LsoFormatException("存档尾部有多余内容")
        return LsoFile(name, version, elements)
    }

    private fun readValue(depth: Int): AmfValue {
        if (depth > MAX_DEPTH) throw LsoUnsupportedException("存档嵌套层数过多，暂不支持编辑")
        if (++values > MAX_VALUES) throw LsoUnsupportedException("存档内容过多，暂不支持编辑")
        val marker = readU8()
        return when (marker) {
            0x00 -> AmfValue.AmfUndefined
            0x01 -> AmfValue.AmfNull
            0x02 -> AmfValue.AmfBool(false)
            0x03 -> AmfValue.AmfBool(true)
            0x04 -> AmfValue.AmfInt(readInt29())
            0x05 -> AmfValue.AmfDouble(readDouble())
            0x06 -> AmfValue.AmfString(readString())
            0x07, 0x0B -> throw LsoUnsupportedException("存档包含 XML 数据，暂不支持编辑")
            0x08 -> readDate()
            0x09 -> readArray(depth)
            0x0A -> readObject(depth)
            0x0C -> readBytes()
            in 0x0D..0x11 -> throw LsoUnsupportedException("存档包含 Vector / Dictionary 数据，暂不支持编辑")
            else -> throw LsoFormatException("未知的数据类型 0x" + marker.toString(16))
        }
    }

    private fun readDate(): AmfValue {
        val head = readU29()
        if (head and 1 == 0) return reference(head ushr 1)
        val date = AmfValue.AmfDate(readDouble())
        objects.add(date)
        return date
    }

    private fun readArray(depth: Int): AmfValue {
        val head = readU29()
        if (head and 1 == 0) return reference(head ushr 1)
        val count = head ushr 1
        if (count > data.size) throw LsoFormatException("数组长度异常")
        val array = AmfValue.AmfArray()
        objects.add(array)
        while (true) {
            val key = readString()
            if (key.isEmpty()) break
            array.assoc[key] = readValue(depth + 1)
        }
        repeat(count) { array.items.add(readValue(depth + 1)) }
        return array
    }

    private fun readObject(depth: Int): AmfValue {
        val head = readU29()
        if (head and 1 == 0) return reference(head ushr 1)

        val inlineOrRef = head ushr 1
        val definition = if (inlineOrRef and 1 == 0) {
            val index = inlineOrRef ushr 1
            if (index >= traits.size) throw LsoFormatException("对象定义引用越界")
            traits[index]
        } else {
            val bits = inlineOrRef ushr 1
            val externalizable = bits and 1 == 1
            val dynamic = bits and 2 == 2
            val count = bits ushr 2
            if (count > data.size) throw LsoFormatException("对象成员数量异常")
            val className = readString()
            if (externalizable) {
                val hint = if (className.isEmpty()) "" else "（$className）"
                throw LsoUnsupportedException("存档包含 Flash 自定义对象$hint，暂不支持编辑")
            }
            val names = ArrayList<String>(count)
            repeat(count) { names.add(readString()) }
            Traits(className, dynamic, names).also { traits.add(it) }
        }

        val obj = AmfValue.AmfObject(definition.className, definition.dynamic)
        objects.add(obj)
        definition.sealedNames.forEach { member ->
            obj.sealed.add(LsoElement(member, readValue(depth + 1)))
        }
        if (definition.dynamic) {
            while (true) {
                val key = readString()
                if (key.isEmpty()) break
                obj.dynamic[key] = readValue(depth + 1)
            }
        }
        return obj
    }

    private fun readBytes(): AmfValue {
        val head = readU29()
        if (head and 1 == 0) return reference(head ushr 1)
        val length = head ushr 1
        need(length)
        val bytes = data.copyOfRange(pos, pos + length)
        pos += length
        val value = AmfValue.AmfBytes(bytes)
        objects.add(value)
        return value
    }

    private fun reference(index: Int): AmfValue {
        if (index < 0 || index >= objects.size) throw LsoFormatException("对象引用越界")
        return objects[index]
    }

    private fun readString(): String {
        val head = readU29()
        if (head and 1 == 0) {
            val index = head ushr 1
            if (index >= strings.size) throw LsoFormatException("字符串引用越界")
            return strings[index]
        }
        val length = head ushr 1
        if (length == 0) return ""
        val value = readUtf8(length)
        strings.add(value)
        return value
    }

    private fun readInt29(): Int {
        val raw = readU29()
        return if (raw and 0x10000000 != 0) raw - 0x20000000 else raw
    }

    private fun readU29(): Int {
        val b1 = readU8()
        if (b1 and 0x80 == 0) return b1
        val b2 = readU8()
        if (b2 and 0x80 == 0) return ((b1 and 0x7F) shl 7) or b2
        val b3 = readU8()
        if (b3 and 0x80 == 0) return ((b1 and 0x7F) shl 14) or ((b2 and 0x7F) shl 7) or b3
        val b4 = readU8()
        return ((b1 and 0x7F) shl 22) or ((b2 and 0x7F) shl 15) or
            ((b3 and 0x7F) shl 8) or b4
    }

    private fun readU8(): Int {
        need(1)
        return data[pos++].toInt() and 0xFF
    }

    private fun peekU8(): Int {
        need(1)
        return data[pos].toInt() and 0xFF
    }

    private fun readU16(): Int {
        need(2)
        val value = ((data[pos].toInt() and 0xFF) shl 8) or (data[pos + 1].toInt() and 0xFF)
        pos += 2
        return value
    }

    private fun readDouble(): Double {
        need(8)
        val value = ByteBuffer.wrap(data, pos, 8).order(ByteOrder.BIG_ENDIAN).double
        pos += 8
        return value
    }

    private fun readUtf8(length: Int): String {
        need(length)
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        val value = try {
            decoder.decode(ByteBuffer.wrap(data, pos, length)).toString()
        } catch (e: CharacterCodingException) {
            throw LsoUnsupportedException("存档包含无法识别的文字编码")
        }
        pos += length
        return value
    }

    private fun need(count: Int) {
        if (count < 0 || pos + count > data.size) throw LsoFormatException("存档内容不完整")
    }
}

private class LsoWriter(private val file: LsoFile) {

    private val body = ByteArrayOutputStream()
    private val objectIds = IdentityHashMap<AmfValue, Int>()
    private var nextObjectId = 0

    fun write(): ByteArray {
        file.elements.forEach { element ->
            writeString(element.name)
            writeValue(element.value, 0)
            body.write(0)
        }

        val nameBytes = file.name.toByteArray(Charsets.UTF_8)
        if (nameBytes.size > 0xFFFF) throw LsoUnsupportedException("存档名过长")
        val out = ByteArrayOutputStream(body.size() + nameBytes.size + 31)
        out.write(0x00)
        out.write(0xBF)
        // Length field counts everything after itself.
        writeU32(out, 16 + nameBytes.size + body.size())
        out.write(LSO_SIGNATURE)
        writeU16(out, nameBytes.size)
        out.write(nameBytes)
        out.write(byteArrayOf(0, 0, 0))
        out.write(file.formatVersion)
        body.writeTo(out)
        return out.toByteArray()
    }

    private fun writeValue(value: AmfValue, depth: Int) {
        if (depth > MAX_DEPTH) throw LsoUnsupportedException("存档嵌套层数过多，暂不支持编辑")
        when (value) {
            is AmfValue.AmfUndefined -> body.write(0x00)
            is AmfValue.AmfNull -> body.write(0x01)
            is AmfValue.AmfBool -> body.write(if (value.value) 0x03 else 0x02)
            is AmfValue.AmfInt -> {
                // AMF3 integers are signed 29-bit; anything wider becomes a double.
                if (value.value < -0x10000000 || value.value > 0x0FFFFFFF) {
                    body.write(0x05)
                    writeDouble(value.value.toDouble())
                } else {
                    body.write(0x04)
                    writeU29(value.value and 0x1FFFFFFF)
                }
            }
            is AmfValue.AmfDouble -> {
                body.write(0x05)
                writeDouble(value.value)
            }
            is AmfValue.AmfString -> {
                body.write(0x06)
                writeString(value.value)
            }
            is AmfValue.AmfDate -> {
                val id = objectIds[value]
                body.write(0x08)
                if (id != null) {
                    writeU29(id shl 1)
                } else {
                    objectIds[value] = nextObjectId++
                    writeU29(1)
                    writeDouble(value.millis)
                }
            }
            is AmfValue.AmfBytes -> {
                val id = objectIds[value]
                body.write(0x0C)
                if (id != null) {
                    writeU29(id shl 1)
                } else {
                    objectIds[value] = nextObjectId++
                    writeU29((value.value.size shl 1) or 1)
                    body.write(value.value)
                }
            }
            is AmfValue.AmfArray -> writeArray(value, depth)
            is AmfValue.AmfObject -> writeObject(value, depth)
        }
    }

    private fun writeArray(value: AmfValue.AmfArray, depth: Int) {
        val id = objectIds[value]
        body.write(0x09)
        if (id != null) {
            writeU29(id shl 1)
            return
        }
        objectIds[value] = nextObjectId++
        writeU29((value.items.size shl 1) or 1)
        value.assoc.forEach { (key, item) ->
            writeString(key)
            writeValue(item, depth + 1)
        }
        writeString("")
        value.items.forEach { writeValue(it, depth + 1) }
    }

    private fun writeObject(value: AmfValue.AmfObject, depth: Int) {
        val id = objectIds[value]
        body.write(0x0A)
        if (id != null) {
            writeU29(id shl 1)
            return
        }
        objectIds[value] = nextObjectId++
        // Encoding bits: 1 externalizable, 2 dynamic, the rest is the sealed count.
        val bits = (value.sealed.size shl 2) or (if (value.isDynamic) 2 else 0)
        // Inline object with inline traits.
        writeU29((bits shl 2) or 0x03)
        writeString(value.className)
        value.sealed.forEach { writeString(it.name) }
        value.sealed.forEach { writeValue(it.value, depth + 1) }
        if (value.isDynamic) {
            value.dynamic.forEach { (key, item) ->
                writeString(key)
                writeValue(item, depth + 1)
            }
            writeString("")
        }
    }

    private fun writeString(value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        if (bytes.size > 0x0FFFFFFF) throw LsoUnsupportedException("文本过长，暂不支持编辑")
        writeU29((bytes.size shl 1) or 1)
        body.write(bytes)
    }

    private fun writeU29(value: Int) {
        when {
            value < 0x80 -> body.write(value)
            value < 0x4000 -> {
                body.write(0x80 or (value ushr 7))
                body.write(value and 0x7F)
            }
            value < 0x200000 -> {
                body.write(0x80 or (value ushr 14))
                body.write(0x80 or ((value ushr 7) and 0x7F))
                body.write(value and 0x7F)
            }
            else -> {
                body.write(0x80 or (value ushr 22))
                body.write(0x80 or ((value ushr 15) and 0x7F))
                body.write(0x80 or ((value ushr 8) and 0x7F))
                body.write(value and 0xFF)
            }
        }
    }

    private fun writeDouble(value: Double) {
        val bits = java.lang.Double.doubleToLongBits(value)
        body.write(((bits ushr 56).toInt()) and 0xFF)
        body.write(((bits ushr 48).toInt()) and 0xFF)
        body.write(((bits ushr 40).toInt()) and 0xFF)
        body.write(((bits ushr 32).toInt()) and 0xFF)
        body.write(((bits ushr 24).toInt()) and 0xFF)
        body.write(((bits ushr 16).toInt()) and 0xFF)
        body.write(((bits ushr 8).toInt()) and 0xFF)
        body.write(bits.toInt() and 0xFF)
    }
}

private fun writeU32(out: ByteArrayOutputStream, value: Int) {
    out.write((value ushr 24) and 0xFF)
    out.write((value ushr 16) and 0xFF)
    out.write((value ushr 8) and 0xFF)
    out.write(value and 0xFF)
}

private fun writeU16(out: ByteArrayOutputStream, value: Int) {
    out.write((value ushr 8) and 0xFF)
    out.write(value and 0xFF)
}
