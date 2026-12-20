package com.kkabi.comicviewer.core.backup

/**
 * 백업 파일용 아주 작은 JSON 읽기·쓰기.
 *
 * 단위 테스트(`testDebugUnitTest`)의 `org.json`은 안드로이드 껍데기라 호출하면 예외가 난다.
 * 백업은 우리가 쓴 JSON만 다시 읽으면 되므로, 객체·배열·문자열·숫자·true/false/null만 다루는
 * 순수 Kotlin 구현을 둔다(`NovelJson`과 같은 이유, 백업 형식이 바뀌어도 서로 영향받지 않게 따로 둠).
 */
internal object BackupJson {

    private const val MAX_DEPTH = 32

    /** JSON 문자열 하나를 따옴표로 감싼다. */
    fun quote(value: String): String {
        val out = StringBuilder(value.length + 2)
        out.append('"')
        for (c in value) {
            when (c) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                else -> if (c < ' ') out.append("\\u%04x".format(c.code)) else out.append(c)
            }
        }
        out.append('"')
        return out.toString()
    }

    /** 객체·배열·문자열·정수·실수·불리언·null을 JSON 텍스트로 쓴다. 맵 순서를 그대로 지킨다. */
    fun stringify(value: Any?): String = StringBuilder().also { write(out = it, value = value) }.toString()

    private fun write(out: StringBuilder, value: Any?) {
        when (value) {
            null -> out.append("null")
            is String -> out.append(quote(value))
            is Boolean -> out.append(if (value) "true" else "false")
            is Int, is Long -> out.append(value.toString())
            is Float -> {
                if (!value.isFinite()) throw IllegalArgumentException("JSON에 무한대나 NaN은 쓸 수 없어요.")
                out.append(value.toString())
            }
            is Double -> {
                if (!value.isFinite()) throw IllegalArgumentException("JSON에 무한대나 NaN은 쓸 수 없어요.")
                out.append(value.toString())
            }
            is Map<*, *> -> {
                out.append('{')
                var first = true
                for ((k, v) in value) {
                    if (!first) out.append(',')
                    first = false
                    out.append(quote(k.toString()))
                    out.append(':')
                    write(out, v)
                }
                out.append('}')
            }
            is Iterable<*> -> {
                out.append('[')
                var first = true
                for (item in value) {
                    if (!first) out.append(',')
                    first = false
                    write(out, item)
                }
                out.append(']')
            }
            else -> throw IllegalArgumentException("JSON으로 쓸 수 없는 값이에요: ${value::class.simpleName}")
        }
    }

    /**
     * JSON 텍스트를 값으로 읽는다.
     * 객체는 `LinkedHashMap<String, Any?>`, 배열은 `List<Any?>`, 정수는 [Long], 실수는 [Double]이 된다.
     * 형식이 틀리면 [IllegalArgumentException].
     */
    fun parse(text: String): Any? {
        val parser = Parser(text)
        val value = parser.value(0)
        parser.skipWhitespace()
        if (!parser.atEnd()) throw IllegalArgumentException("JSON 뒤에 읽지 못한 내용이 있어요.")
        return value
    }

    private class Parser(private val text: String) {
        private var index = 0

        fun atEnd(): Boolean = index >= text.length

        fun skipWhitespace() {
            while (index < text.length && text[index].isWhitespace()) index++
        }

        fun value(depth: Int): Any? {
            if (depth > MAX_DEPTH) throw IllegalArgumentException("JSON이 너무 깊이 중첩돼 있어요.")
            skipWhitespace()
            if (index >= text.length) throw IllegalArgumentException("JSON이 비어 있어요.")
            return when (val c = text[index]) {
                '{' -> readObject(depth + 1)
                '[' -> readArray(depth + 1)
                '"' -> readString()
                't' -> {
                    expectWord("true")
                    true
                }
                'f' -> {
                    expectWord("false")
                    false
                }
                'n' -> {
                    expectWord("null")
                    null
                }
                else -> {
                    if (c == '-' || c.isDigit()) readNumber()
                    else throw IllegalArgumentException("JSON 형식이 아니에요: $c")
                }
            }
        }

        private fun readObject(depth: Int): Map<String, Any?> {
            expect('{')
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (peek() == '}') {
                index++
                return map
            }
            while (true) {
                skipWhitespace()
                val key = readString()
                if (map.containsKey(key)) throw IllegalArgumentException("JSON 객체에 같은 키가 두 번 있어요.")
                skipWhitespace()
                expect(':')
                map[key] = value(depth)
                skipWhitespace()
                when (val c = next()) {
                    ',' -> continue
                    '}' -> return map
                    else -> throw IllegalArgumentException("JSON 객체가 닫히지 않았어요: $c")
                }
            }
        }

        private fun readArray(depth: Int): List<Any?> {
            expect('[')
            val list = ArrayList<Any?>()
            skipWhitespace()
            if (peek() == ']') {
                index++
                return list
            }
            while (true) {
                list.add(value(depth))
                skipWhitespace()
                when (val c = next()) {
                    ',' -> continue
                    ']' -> return list
                    else -> throw IllegalArgumentException("JSON 배열이 닫히지 않았어요: $c")
                }
            }
        }

        private fun readString(): String {
            expect('"')
            val out = StringBuilder()
            while (true) {
                if (index >= text.length) throw IllegalArgumentException("JSON 문자열이 닫히지 않았어요.")
                when (val c = text[index++]) {
                    '"' -> return out.toString()
                    '\\' -> {
                        if (index >= text.length) throw IllegalArgumentException("JSON 이스케이프가 잘렸어요.")
                        when (val escaped = text[index++]) {
                            '"' -> out.append('"')
                            '\\' -> out.append('\\')
                            '/' -> out.append('/')
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                if (index + 4 > text.length) {
                                    throw IllegalArgumentException("JSON 유니코드가 잘렸어요.")
                                }
                                val hex = text.substring(index, index + 4)
                                val code = hex.toIntOrNull(16)
                                    ?: throw IllegalArgumentException("JSON 유니코드가 잘못됐어요.")
                                index += 4
                                out.append(code.toChar())
                            }
                            else -> throw IllegalArgumentException("모르는 JSON 이스케이프: $escaped")
                        }
                    }
                    else -> {
                        if (c < ' ') throw IllegalArgumentException("JSON 문자열에 제어 문자가 있어요.")
                        out.append(c)
                    }
                }
            }
        }

        private fun readNumber(): Number {
            val start = index
            if (peek() == '-') index++
            val digitsStart = index
            while (index < text.length && text[index].isDigit()) index++
            if (index == digitsStart) throw IllegalArgumentException("JSON 숫자가 잘못됐어요.")
            var isFloat = false
            if (index < text.length && text[index] == '.') {
                isFloat = true
                index++
                val fracStart = index
                while (index < text.length && text[index].isDigit()) index++
                if (index == fracStart) throw IllegalArgumentException("JSON 소수점 뒤에 숫자가 없어요.")
            }
            if (index < text.length && (text[index] == 'e' || text[index] == 'E')) {
                isFloat = true
                index++
                if (index < text.length && (text[index] == '+' || text[index] == '-')) index++
                val expStart = index
                while (index < text.length && text[index].isDigit()) index++
                if (index == expStart) throw IllegalArgumentException("JSON 지수에 숫자가 없어요.")
            }
            val raw = text.substring(start, index)
            return if (isFloat) {
                raw.toDoubleOrNull() ?: throw IllegalArgumentException("JSON 숫자가 범위를 벗어났어요.")
            } else {
                raw.toLongOrNull() ?: throw IllegalArgumentException("JSON 정수가 범위를 벗어났어요.")
            }
        }

        private fun expectWord(word: String) {
            if (!text.startsWith(word, index)) throw IllegalArgumentException("JSON 값이 아니에요: $word")
            index += word.length
        }

        private fun expect(c: Char) {
            skipWhitespace()
            if (index >= text.length || text[index] != c) {
                throw IllegalArgumentException("JSON에서 '$c'를 기대했어요.")
            }
            index++
        }

        private fun next(): Char {
            if (index >= text.length) throw IllegalArgumentException("JSON이 일찍 끝났어요.")
            return text[index++]
        }

        private fun peek(): Char? = if (index < text.length) text[index] else null
    }
}
