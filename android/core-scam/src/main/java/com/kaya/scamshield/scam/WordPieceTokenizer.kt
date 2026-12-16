package com.kaya.scamshield.scam

import java.io.InputStream

/**
 * Pure-Kotlin greedy WordPiece tokenizer matching Python `GreedyWordPieceTokenizer`
 * bit-for-bit (< 1 ms per utterance, zero native C++ dependency).
 */
class WordPieceTokenizer(
    tokens: List<String>,
    val maxLen: Int = 128
) {
    private val vocab: HashMap<String, Int> = HashMap<String, Int>(tokens.size * 2).apply {
        tokens.forEachIndexed { idx, piece -> put(piece, idx) }
    }

    val padId: Int = vocab["[PAD]"] ?: 0
    val unkId: Int = vocab["[UNK]"] ?: 1
    val clsId: Int = vocab["[CLS]"] ?: 2
    val sepId: Int = vocab["[SEP]"] ?: 3

    fun encodePair(
        latestTurn: String,
        contextWindowText: String = "",
        limit: Int = maxLen
    ): Pair<LongArray, LongArray> {
        val aRaw = encodeText(latestTurn)
        val bRaw = if (contextWindowText.isBlank()) emptyList() else encodeText(contextWindowText)

        val maxA = minOf(aRaw.size, if (bRaw.isNotEmpty()) 64 else limit - 2)
        val aIds = if (aRaw.size > maxA) aRaw.subList(0, maxA) else aRaw
        val rem = if (bRaw.isNotEmpty()) limit - 3 - aIds.size else 0

        val seq = ArrayList<Int>(limit)
        seq.add(clsId)
        seq.addAll(aIds)
        seq.add(sepId)
        if (bRaw.isNotEmpty() && rem > 0) {
            val startIdx = (bRaw.size - rem).coerceAtLeast(0)
            for (i in startIdx until bRaw.size) {
                seq.add(bRaw[i])
            }
            seq.add(sepId)
        }

        val inputIds = LongArray(limit) { padId.toLong() }
        val attentionMask = LongArray(limit) { 0L }
        val activeLen = minOf(seq.size, limit)
        for (i in 0 until activeLen) {
            inputIds[i] = seq[i].toLong()
            attentionMask[i] = 1L
        }
        return inputIds to attentionMask
    }

    internal fun encodeText(text: String): List<Int> {
        val cleaned = text.trim().lowercase()
        if (cleaned.isEmpty()) return emptyList()
        val ids = ArrayList<Int>(32)
        for (word in cleaned.split(WHITESPACE)) {
            if (word.isNotEmpty()) {
                tokenizeWord(word, ids)
            }
        }
        return ids
    }

    private fun tokenizeWord(word: String, out: MutableList<Int>) {
        if (word.length > 64) {
            out.add(unkId)
            return
        }
        vocab[word]?.let {
            out.add(it)
            return
        }

        val subIds = ArrayList<Int>(4)
        var start = 0
        val n = word.length
        while (start < n) {
            var end = n
            var matched: Int? = null
            while (start < end) {
                val slice = word.substring(start, end)
                val piece = if (start == 0) slice else "##$slice"
                val id = vocab[piece]
                if (id != null) {
                    matched = id
                    break
                }
                end--
            }
            if (matched == null) {
                out.add(unkId)
                return
            }
            subIds.add(matched)
            start = end
        }
        out.addAll(subIds)
    }

    companion object {
        private val WHITESPACE = Regex("""\s+""")

        @Suppress("UNCHECKED_CAST")
        fun fromJsonStream(inputStream: InputStream): WordPieceTokenizer {
            val json = inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = SimpleJsonParser.parseObject(json)
            val maxLen = (root["max_len"] as? Number)?.toInt() ?: 128
            val tokens = (root["tokens"] as List<Any?>).map { it.toString() }
            return WordPieceTokenizer(tokens = tokens, maxLen = maxLen)
        }
    }
}
