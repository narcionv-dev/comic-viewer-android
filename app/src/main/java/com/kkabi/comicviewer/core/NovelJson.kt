package com.kkabi.comicviewer.core

/**
 * `org.json`을 쓰지 않는 아주 작은 JSON 읽기·쓰기.
 *
 * 단위 테스트(`testDebugUnitTest`)에서는 안드로이드의 `org.json`이 껍데기라 호출하면 예외가 난다.
 * 소설 저장 파일은 우리가 쓴 것만 다시 읽으면 되므로, 객체·배열·문자열·숫자·true/false/null만
 * 다루는 최소 구현을 두어 JVM 테스트에서도 그대로 돌게 한다.
 */
internal object NovelJson {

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

    /** 비어 있는 값은 JSON null로 쓴다. */
    fun quoteOrNull(value: String?): String = if (value.isNullOrBlank()) "null" else quote(value)

    /** 문자열 목록을 JSON 배열로 쓴다. */
    fun quoteList(values: List<String>): String = values.joinToString(", ", "[", "]") { quote(it) }

    /** JSON 문자열을 값으로 읽는다. 형식이 틀리면 [IllegalArgumentException]. */
    fun parse(text: String): Any? = Parser(text).value()

    private class Parser(private val text: String) {
        private var index = 0

        fun value(): Any? {
            skipWhitespace()
            if (index >= text.length) throw IllegalArgumentException("JSON이 비어 있어요.")
            return when (val c = text[index]) {
                '{' -> readObject()
                '[' -> readArray()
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

        private fun readObject(): Map<String, Any?> {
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
                skipWhitespace()
                expect(':')
                map[key] = value()
                skipWhitespace()
                when (val c = next()) {
                    ',' -> continue
                    '}' -> return map
                    else -> throw IllegalArgumentException("JSON 객체가 닫히지 않았어요: $c")
                }
            }
        }

        private fun readArray(): List<Any?> {
            expect('[')
            val list = ArrayList<Any?>()
            skipWhitespace()
            if (peek() == ']') {
                index++
                return list
            }
            while (true) {
                list.add(value())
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
                                index += 4
                                out.append(hex.toInt(16).toChar())
                            }
                            else -> throw IllegalArgumentException("모르는 JSON 이스케이프: $escaped")
                        }
                    }
                    else -> out.append(c)
                }
            }
        }

        private fun readNumber(): Number {
            val start = index
            if (peek() == '-') index++
            while (index < text.length && text[index].isDigit()) index++
            var isFloat = false
            if (index < text.length && text[index] == '.') {
                isFloat = true
                index++
                while (index < text.length && text[index].isDigit()) index++
            }
            if (index < text.length && (text[index] == 'e' || text[index] == 'E')) {
                isFloat = true
                index++
                if (index < text.length && (text[index] == '+' || text[index] == '-')) index++
                while (index < text.length && text[index].isDigit()) index++
            }
            val raw = text.substring(start, index)
            return if (isFloat) raw.toDouble() else raw.toLong()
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

        private fun skipWhitespace() {
            while (index < text.length && text[index].isWhitespace()) index++
        }
    }
}
