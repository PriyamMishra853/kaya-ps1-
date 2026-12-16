package com.kaya.scamshield.benchmark

import com.kaya.scamshield.asr.ScriptedUtterance
import java.io.InputStream

/**
 * Loads assets/demo_audio/demo_scenarios.json cleanly without Android org.json stubs,
 * enabling identical loading in both Android runtime and JVM integration tests.
 */
object DemoScenarioRepository {

    @Suppress("UNCHECKED_CAST")
    fun loadFromStream(inputStream: InputStream): List<DemoScenario> {
        val text = inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val rawList = parseArray(text) as List<Map<String, Any?>>

        return rawList.map { item ->
            val triggersRaw = item["triggers"] as? List<Map<String, Any?>> ?: emptyList()
            val triggers = triggersRaw.map { t ->
                TriggerMarker(
                    id = t["id"] as? String ?: "trigger",
                    spokenAtMs = (t["spokenAtMs"] as? Number)?.toLong() ?: 0L,
                    expectedCategory = t["expectedCategory"] as? String ?: "",
                    phraseHint = t["phraseHint"] as? String ?: ""
                )
            }

            val utterancesRaw = item["scriptedUtterances"] as? List<Map<String, Any?>> ?: emptyList()
            val utterances = utterancesRaw.map { u ->
                ScriptedUtterance(
                    startMs = (u["startMs"] as? Number)?.toLong() ?: 0L,
                    endMs = (u["endMs"] as? Number)?.toLong() ?: 0L,
                    text = u["text"] as? String ?: ""
                )
            }

            DemoScenario(
                id = item["id"] as? String ?: "",
                title = item["title"] as? String ?: "",
                description = item["description"] as? String ?: "",
                assetWavPath = item["assetWavPath"] as? String ?: "",
                expectAlert = item["expectAlert"] as? Boolean ?: false,
                triggers = triggers,
                scriptedUtterances = utterances
            )
        }
    }

    private fun parseArray(json: String): List<Any?> {
        val reader = JsonArrayReader(json)
        @Suppress("UNCHECKED_CAST")
        return reader.readValue() as List<Any?>
    }

    private class JsonArrayReader(private val src: String) {
        private var pos = 0

        fun readValue(): Any? {
            skipWs()
            if (pos >= src.length) error("Unexpected EOF")
            return when (src[pos]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> readString()
                't', 'f' -> readBool()
                'n' -> readNull()
                '-', in '0'..'9' -> readNumber()
                else -> error("Unexpected char '${src[pos]}' at $pos")
            }
        }

        private fun readObject(): Map<String, Any?> {
            pos++
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (pos < src.length && src[pos] == '}') {
                pos++
                return map
            }
            while (true) {
                skipWs()
                val key = readString()
                skipWs()
                requireChar(':')
                map[key] = readValue()
                skipWs()
                if (pos < src.length && src[pos] == ',') pos++ else {
                    requireChar('}')
                    break
                }
            }
            return map
        }

        private fun readArray(): List<Any?> {
            pos++
            val list = ArrayList<Any?>()
            skipWs()
            if (pos < src.length && src[pos] == ']') {
                pos++
                return list
            }
            while (true) {
                list.add(readValue())
                skipWs()
                if (pos < src.length && src[pos] == ',') pos++ else {
                    requireChar(']')
                    break
                }
            }
            return list
        }

        private fun readString(): String {
            requireChar('"')
            val sb = StringBuilder()
            while (pos < src.length) {
                val c = src[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        val esc = src[pos++]
                        when (esc) {
                            '"', '\\', '/' -> sb.append(esc)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                sb.append(src.substring(pos, pos + 4).toInt(16).toChar())
                                pos += 4
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(c)
                }
            }
            error("Unterminated string")
        }

        private fun readBool(): Boolean {
            return if (src.startsWith("true", pos)) {
                pos += 4; true
            } else {
                pos += 5; false
            }
        }

        private fun readNull(): Any? {
            pos += 4
            return null
        }

        private fun readNumber(): Double {
            val start = pos
            if (src[pos] == '-') pos++
            while (pos < src.length && (src[pos].isDigit() || src[pos] in ".eE+-")) pos++
            return src.substring(start, pos).toDouble()
        }

        private fun requireChar(c: Char) {
            skipWs()
            if (pos >= src.length || src[pos] != c) error("Expected '$c' at $pos")
            pos++
        }

        private fun skipWs() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }
    }
}
