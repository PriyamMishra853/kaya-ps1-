package com.kaya.scamshield.scam

import java.io.InputStream

object ScamOntologyLoader {

    fun load(inputStream: InputStream): ScamOntology {
        val text = inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        return parse(text)
    }

    @Suppress("UNCHECKED_CAST")
    fun parse(jsonText: String): ScamOntology {
        val root = SimpleJsonParser.parseObject(jsonText)
        val version = root["version"] as? String ?: "1.0.0"

        fun parseList(key: String): List<OntologyEntry> {
            val arr = root[key] as? List<Map<String, Any?>> ?: return emptyList()
            return arr.mapNotNull { item ->
                val phrase = item["phrase"] as? String ?: return@mapNotNull null
                val weight = (item["weight"] as? Number)?.toFloat() ?: 0.5f
                val label = item["label"] as? String ?: phrase
                OntologyEntry(phrase = phrase.lowercase(), weight = weight, label = label)
            }
        }

        return ScamOntology(
            version = version,
            impersonation = parseList("impersonation"),
            panicCoercion = parseList("panic_coercion"),
            exploitHook = parseList("exploit_hook"),
            benignAdvisory = parseList("benign_advisory")
        )
    }
}
