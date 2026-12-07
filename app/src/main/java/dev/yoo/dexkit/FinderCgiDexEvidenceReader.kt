package dev.yoo.dexkit

import dev.yoo.compat.DynamicFeatureContracts
import dev.yoo.compat.FinderDetailContract
import dev.yoo.utils.KavaReflector
import java.io.File
import java.io.InputStream
import java.io.ByteArrayOutputStream
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.util.zip.ZipFile

/**
 * A bounded certificate for one already located Finder native caller, not a bytecode executor.
 * Only moves/constants/new/invokes in the straight-line prefix are understood. Every other opcode
 * before the constructor/run pair rejects the candidate. No host method is invoked for discovery.
 */
internal object FinderCgiDexEvidenceReader {
    private const val MAX_DEX_BYTES = 96 * 1024 * 1024
    private const val MAX_TOTAL_BYTES = 512L * 1024 * 1024
    private val dexEntry = Regex("classes(?:[2-9]|[1-9][0-9]+)?\\.dex")
    private val nativeStrings = setOf("tryGetFinderObject ", "requestFinderObject wait ", "requestFinderObject notify ")

    fun prove(caller: Method, constructor: Constructor<*>, dispatch: Method, contract: FinderDetailContract): Boolean = try {
        if (!contract.usesCgi) false else {
            val sources = loadedSources(caller.declaringClass.classLoader)
            var definitions = 0
            var valid = true
            var total = 0L
            var dexFiles = 0
            fun inspect(bytes: ByteArray) {
                total += bytes.size
                check(++dexFiles <= 64 && total <= MAX_TOTAL_BYTES)
                proveBytes(bytes, descriptor(caller), descriptor(constructor), descriptor(dispatch))?.let {
                    definitions++
                    valid = valid && it
                }
            }
            for (file in sources) {
                check(file.isFile)
                if (file.extension.equals("dex", true)) {
                    check(file.length() in 1..MAX_DEX_BYTES.toLong())
                    inspect(file.inputStream().use(::readBounded))
                } else {
                    check(file.extension.lowercase() in setOf("apk", "jar", "zip"))
                    ZipFile(file).use { archive ->
                        val entries = archive.entries()
                        while (entries.hasMoreElements()) {
                            val entry = entries.nextElement()
                            if (!entry.isDirectory && dexEntry.matches(entry.name)) {
                                check(entry.size in 1..MAX_DEX_BYTES.toLong())
                                val bytes = archive.getInputStream(entry).use(::readBounded)
                                check(bytes.size <= MAX_DEX_BYTES && bytes.size.toLong() == entry.size)
                                inspect(bytes)
                            }
                        }
                    }
                }
            }
            // Duplicate patch/base definitions cannot establish which bytecode the loader executes.
            definitions == 1 && valid
        }
    } catch (failure: Throwable) {
        DynamicFeatureContracts.rethrowCancellation(failure)
        false
    }

    private fun readBounded(input: InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(32 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            check(output.size().toLong() + count <= MAX_DEX_BYTES)
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun loadedSources(loader: ClassLoader?): Set<File> {
        val files = linkedSetOf<File>()
        val seen = mutableSetOf<ClassLoader>()
        var current = loader
        while (current != null && seen.add(current)) {
            check(seen.size <= 32)
            val pathList = KavaReflector.readField(current, "pathList")
            if (pathList != null) {
                val elements = KavaReflector.readField(pathList, "dexElements") as? Array<*> ?: error("unreadable DEX elements")
                for (element in elements) {
                    if (element == null) continue
                    val dex = KavaReflector.readField(element, "dexFile") ?: continue
                    val name = KavaReflector.invokeMethod(dex, "getName") as? String
                    // In-memory DEX, inaccessible loader elements and unreadable patches fail closed.
                    check(!name.isNullOrBlank())
                    files += File(name.substringBefore('!')).canonicalFile
                }
            }
            current = current.parent
        }
        check(files.isNotEmpty() && files.size <= 32)
        return files
    }

    internal fun descriptor(method: Method): String = type(method.declaringClass) + "->" + method.name +
        method.parameterTypes.joinToString("", "(", ")") { type(it) } + type(method.returnType)
    internal fun descriptor(constructor: Constructor<*>): String = type(constructor.declaringClass) + "-><init>" +
        constructor.parameterTypes.joinToString("", "(", ")V") { type(it) }
    private fun type(type: Class<*>): String = when {
        type.isArray -> type.name.replace('.', '/')
        !type.isPrimitive -> "L${type.name.replace('.', '/')};"
        type == java.lang.Long.TYPE -> "J"
        type == Integer.TYPE -> "I"
        type == java.lang.Boolean.TYPE -> "Z"
        type == Void.TYPE -> "V"
        type == java.lang.Byte.TYPE -> "B"
        type == java.lang.Short.TYPE -> "S"
        type == java.lang.Character.TYPE -> "C"
        type == java.lang.Float.TYPE -> "F"
        type == java.lang.Double.TYPE -> "D"
        else -> error("unknown primitive")
    }

    /** null means the selected owner is not defined; a shadowing owner/missing method returns false. */
    internal fun proveBytes(bytes: ByteArray, caller: String, constructor: String, dispatch: String): Boolean? {
        val dex = Dex(bytes)
        val definition = dex.definition(caller) ?: return null
        return dex.certificate(definition.first, definition.second, caller, constructor, dispatch)
    }

    private data class ArgumentWord(val index: Int)
    private data class Allocation(val owner: String, val pc: Int)
    private object Unknown

    /** Only indexes needed by the selected owner/method are decoded; no complete method graph is built. */
    private class Dex(private val bytes: ByteArray) {
        init {
            check(bytes.size in 112..MAX_DEX_BYTES && bytes.copyOfRange(0, 4).contentEquals(byteArrayOf(100, 101, 120, 10)))
            check(i32(32) == bytes.size && i32(36) == 112 && i32(40) == 0x12345678)
            for (offset in intArrayOf(56, 64, 72, 80, 88, 96)) {
                val count = i32(offset)
                val start = i32(offset + 4)
                val width = when (offset) { 72 -> 12; 80, 88 -> 8; 96 -> 32; else -> 4 }
                check(count >= 0 && start >= 0 && start.toLong() + count.toLong() * width <= bytes.size)
            }
        }
        private fun u16(at: Int): Int { check(at >= 0 && at.toLong() + 2 <= bytes.size); return (bytes[at].toInt() and 255) or ((bytes[at + 1].toInt() and 255) shl 8) }
        private fun i32(at: Int): Int = u16(at) or (u16(at + 2) shl 16)
        private fun uleb(at: Int): Pair<Int, Int> {
            var cursor = at
            var value = 0
            for (shift in 0..28 step 7) {
                check(cursor in bytes.indices)
                val b = bytes[cursor++].toInt() and 255
                check(shift != 28 || b and 0xf0 == 0)
                value = value or ((b and 127) shl shift)
                if (b < 128) return value to cursor
            }
            error("invalid ULEB")
        }
        private fun string(index: Int): String {
            check(index in 0 until i32(56))
            val start = uleb(i32(i32(60) + index * 4)).second
            var end = start
            while (end in bytes.indices && bytes[end].toInt() != 0) { check(end - start < 65536); end++ }
            check(end in bytes.indices)
            return bytes.copyOfRange(start, end).toString(Charsets.UTF_8)
        }
        private fun type(index: Int): String { check(index in 0 until i32(64)); return string(i32(i32(68) + index * 4)) }
        private fun proto(index: Int): String {
            check(index in 0 until i32(72))
            val start = i32(76) + index * 12
            val params = i32(start + 8)
            val args = if (params == 0) emptyList() else {
                val count = i32(params); check(count in 0..256)
                (0 until count).map { type(u16(params + 4 + it * 2)) }
            }
            return args.joinToString("", "(", ")") + type(i32(start + 4))
        }
        private fun method(index: Int): String {
            check(index in 0 until i32(88))
            val start = i32(92) + index * 8
            return type(u16(start)) + "->" + string(i32(start + 4)) + proto(u16(start + 2))
        }
        fun definition(signature: String): Pair<Int, Int>? {
            val owner = signature.substringBefore("->")
            var low = 0
            var high = i32(64) - 1
            var ownerIndex = -1
            while (low <= high) {
                val middle = (low + high) ushr 1
                val comparison = type(middle).compareTo(owner)
                if (comparison < 0) low = middle + 1 else if (comparison > 0) high = middle - 1 else {
                    ownerIndex = middle; break
                }
            }
            if (ownerIndex < 0) return null
            // The supplied APKs have sorted type_ids but segmented, non-sorted class_defs.
            // Scan only fixed-width class indexes; never decode unrelated classData/methods.
            var definition = -1
            for (index in 0 until i32(96)) {
                val start = i32(100) + index * 32
                if (i32(start) == ownerIndex) { check(definition < 0); definition = start }
            }
            if (definition < 0) return null
            var cursor = i32(definition + 24)
            if (cursor == 0) return 0 to 0
            val counts = IntArray(4) { val read = uleb(cursor); cursor = read.second; read.first }
            check(counts.all { it in 0..65536 })
            repeat(counts[0] + counts[1]) { repeat(2) { cursor = uleb(cursor).second } }
            for (count in counts.drop(2)) {
                var index = 0
                repeat(count) {
                    val delta = uleb(cursor); index += delta.first; cursor = delta.second
                    val access = uleb(cursor); cursor = access.second
                    val code = uleb(cursor); cursor = code.second
                    if (method(index) == signature) return access.first to code.first
                }
            }
            // A loaded patch defining the owner without this method must not fall through to base.
            return 0 to 0
        }
        fun certificate(access: Int, code: Int, caller: String, constructor: String, dispatch: String): Boolean {
            if (code == 0 || access and (0x8 or 0x100 or 0x400) != 0 || !caller.substringAfter('(').startsWith("JLjava/lang/String;I)")) return false
            val size = u16(code)
            val incoming = u16(code + 2)
            val count = i32(code + 12)
            if (size !in 5..512 || incoming != 5 || count !in 1..65536 || code.toLong() + 16 + count * 2L > bytes.size) return false
            val registers = Array<Any>(size) { Unknown }
            val first = size - incoming
            for (index in 0..3) registers[first + 1 + index] = ArgumentWord(index)
            val expected = expectedWords(constructor)
            var request: Allocation? = null
            val strings = mutableSetOf<String>()
            var pc = 0
            var steps = 0
            fun word(offset: Int): Int { check(pc + offset < count); return u16(code + 16 + (pc + offset) * 2) }
            fun set(register: Int, value: Any) { check(register in registers.indices); registers[register] = value }
            fun move(to: Int, from: Int, wide: Boolean) {
                check(from in registers.indices)
                val value = registers[from]
                val next = if (wide) registers.getOrNull(from + 1) ?: error("wide source") else Unknown
                set(to, value); if (wide) set(to + 1, next)
            }
            while (pc < count && ++steps <= 1024) {
                val value = word(0)
                val op = value and 255
                val a = value ushr 8
                val width: Int
                when (op) {
                    0x00 -> { check(value == 0); width = 1 }
                    0x01, 0x04, 0x07 -> { move(a and 15, a ushr 4, op == 0x04); width = 1 }
                    0x02, 0x05, 0x08 -> { move(a, word(1), op == 0x05); width = 2 }
                    0x03, 0x06, 0x09 -> { move(word(1), word(2), op == 0x06); width = 3 }
                    0x0a, 0x0b, 0x0c -> { set(a, Unknown); if (op == 0x0b) set(a + 1, Unknown); width = 1 }
                    0x12 -> { set(a and 15, (value.toShort().toInt() shr 12)); width = 1 }
                    0x13, 0x14, 0x15 -> {
                        val number = when (op) { 0x13 -> word(1).toShort().toInt(); 0x14 -> word(1) or (word(2) shl 16); else -> word(1) shl 16 }
                        set(a, number); width = if (op == 0x14) 3 else 2
                    }
                    0x16, 0x17, 0x18, 0x19 -> {
                        val number = when (op) {
                            0x16 -> word(1).toShort().toLong()
                            0x17 -> (word(1) or (word(2) shl 16)).toLong()
                            0x18 -> word(1).toLong() or (word(2).toLong() shl 16) or (word(3).toLong() shl 32) or (word(4).toLong() shl 48)
                            else -> word(1).toLong() shl 48
                        }
                        set(a, number.toInt()); set(a + 1, (number shr 32).toInt())
                        width = when (op) { 0x17 -> 3; 0x18 -> 5; else -> 2 }
                    }
                    0x1a, 0x1b -> {
                        val index = if (op == 0x1a) word(1) else word(1) or (word(2) shl 16)
                        val text = string(index); strings += text; set(a, text); width = if (op == 0x1a) 2 else 3
                    }
                    0x22 -> { set(a, Allocation(type(word(1)), pc)); width = 2 }
                    in 0x6e..0x72, in 0x74..0x78 -> {
                        val target = method(word(1))
                        val args = if (op in 0x74..0x78) (word(2) until word(2) + a).toList() else {
                            val packed = word(2)
                            listOf(packed and 15, (packed ushr 4) and 15, (packed ushr 8) and 15, packed ushr 12, a and 15).take(a ushr 4)
                        }
                        check(args.all { it in registers.indices })
                        if (request != null) {
                            return op in setOf(0x6e, 0x74) && target == dispatch && args.size == 1 && registers[args[0]] == request
                        }
                        if (target == constructor) {
                            if (op !in setOf(0x70, 0x76) || args.size != expected.size + 1 || !strings.containsAll(nativeStrings)) return false
                            val allocation = registers[args[0]] as? Allocation ?: return false
                            if (allocation.owner != constructor.substringBefore("->") || args.drop(1).map { registers[it] } != expected) return false
                            request = allocation
                        }
                        width = 3
                    }
                    else -> return false
                }
                pc += width
            }
            return false
        }
        private fun expectedWords(constructor: String): List<Any> {
            val parameters = Regex("\\[*L[^;]+;|\\[*[ZBSCIJFD]").findAll(constructor.substringAfter('(').substringBefore(')')).map { it.value }.toList()
            check(parameters.size == 34 && parameters.take(6) == listOf("J", "Ljava/lang/String;", "I", "I", "Ljava/lang/String;", "Z"))
            val result = mutableListOf<Any>()
            parameters.forEachIndexed { index, parameter ->
                when (index) {
                    0 -> { result += ArgumentWord(0); result += ArgumentWord(1) }
                    1 -> result += ArgumentWord(2)
                    2 -> result += ArgumentWord(3)
                    3 -> result += 2
                    4 -> result += ""
                    5 -> result += 1
                    32 -> result += FinderDetailContract.CGI_DEFAULT_MASK
                    else -> { result += 0; if (parameter == "J" || parameter == "D") result += 0 }
                }
            }
            return result
        }
    }
}
