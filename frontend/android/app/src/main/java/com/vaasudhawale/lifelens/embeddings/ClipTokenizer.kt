package com.vaasudhawale.lifelens.embeddings

import org.json.JSONObject
import java.io.File
import java.util.Locale

data class ClipEncodedInput(
    val inputIds: LongArray,
    val attentionMask: LongArray,
)

/**
 * Pure-Kotlin CLIP BPE tokenizer reading HuggingFace `tokenizer.json`.
 */
class ClipTokenizer private constructor(
    private val vocab: Map<String, Int>,
    private val bpeRanks: Map<Pair<String, String>, Int>,
    private val sotId: Int,
    private val eotId: Int,
    private val maxLength: Int,
) {
    private val byteEncoder: Map<Int, Char> = buildByteEncoder()
    private val cache = HashMap<String, List<String>>()
    private val pattern = Regex("""'s|'t|'re|'ve|'m|'ll|'d|[\p{L}]+|[\p{N}]|[^\s\p{L}\p{N}]+""")

    fun encode(text: String, maxSeqLength: Int = maxLength): ClipEncodedInput {
        val cleaned = text.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)
        val tokens = ArrayList<Int>(maxSeqLength)
        tokens.add(sotId)

        if (cleaned.isNotEmpty()) {
            for (match in pattern.findAll(cleaned)) {
                val wordBytes = match.value.toByteArray(Charsets.UTF_8)
                val encodedWord = buildString(wordBytes.size) {
                    for (b in wordBytes) {
                        append(byteEncoder[b.toInt() and 0xFF] ?: '?')
                    }
                }
                for (bpeToken in bpe(encodedWord)) {
                    val id = vocab[bpeToken] ?: vocab["<|endoftext|>"] ?: eotId
                    if (tokens.size < maxSeqLength - 1) {
                        tokens.add(id)
                    } else {
                        break
                    }
                }
                if (tokens.size >= maxSeqLength - 1) break
            }
        }
        tokens.add(eotId)

        val ids = LongArray(maxSeqLength) { eotId.toLong() }
        val mask = LongArray(maxSeqLength) { 0L }
        val count = tokens.size.coerceAtMost(maxSeqLength)
        for (i in 0 until count) {
            ids[i] = tokens[i].toLong()
            mask[i] = 1L
        }
        return ClipEncodedInput(ids, mask)
    }

    private fun bpe(token: String): List<String> {
        cache[token]?.let { return it }
        if (token.isEmpty()) return emptyList()

        val word = MutableList(token.length) { i ->
            if (i == token.length - 1) "${token[i]}</w>" else token[i].toString()
        }
        if (word.size == 1) {
            cache[token] = word
            return word
        }

        while (true) {
            var bestPair: Pair<String, String>? = null
            var bestRank = Int.MAX_VALUE
            for (i in 0 until word.size - 1) {
                val pair = word[i] to word[i + 1]
                val rank = bpeRanks[pair] ?: Int.MAX_VALUE
                if (rank < bestRank) {
                    bestRank = rank
                    bestPair = pair
                }
            }
            if (bestPair == null || bestRank == Int.MAX_VALUE) break

            val (first, second) = bestPair
            val next = ArrayList<String>(word.size)
            var i = 0
            while (i < word.size) {
                if (i < word.size - 1 && word[i] == first && word[i + 1] == second) {
                    next.add(first + second)
                    i += 2
                } else {
                    next.add(word[i])
                    i += 1
                }
            }
            word.clear()
            word.addAll(next)
            if (word.size == 1) break
        }
        cache[token] = word
        return word
    }

    companion object {
        fun fromFile(tokenizerJsonFile: File, maxLength: Int = 77): ClipTokenizer {
            val root = JSONObject(tokenizerJsonFile.readText(Charsets.UTF_8))
            val model = root.getJSONObject("model")
            val vocabObj = model.getJSONObject("vocab")
            val vocab = HashMap<String, Int>(vocabObj.length() * 2)
            val keys = vocabObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                vocab[k] = vocabObj.getInt(k)
            }

            val addedArr = root.optJSONArray("added_tokens")
            if (addedArr != null) {
                for (i in 0 until addedArr.length()) {
                    val obj = addedArr.getJSONObject(i)
                    vocab[obj.getString("content")] = obj.getInt("id")
                }
            }

            val mergesArr = model.getJSONArray("merges")
            val bpeRanks = HashMap<Pair<String, String>, Int>(mergesArr.length() * 2)
            for (i in 0 until mergesArr.length()) {
                val item = mergesArr.get(i)
                val parts = when (item) {
                    is String -> item.split(" ")
                    is org.json.JSONArray -> listOf(item.getString(0), item.getString(1))
                    else -> emptyList()
                }
                if (parts.size == 2) {
                    bpeRanks[parts[0] to parts[1]] = i
                }
            }

            val sotId = vocab["<|startoftext|>"] ?: 49406
            val eotId = vocab["<|endoftext|>"] ?: 49407
            return ClipTokenizer(vocab, bpeRanks, sotId, eotId, maxLength)
        }

        private fun buildByteEncoder(): Map<Int, Char> {
            val bs = ArrayList<Int>()
            for (b in 33..126) bs.add(b)
            for (b in 161..172) bs.add(b)
            for (b in 174..255) bs.add(b)
            val cs = ArrayList<Int>(bs)
            var n = 0
            for (b in 0..255) {
                if (b !in bs) {
                    bs.add(b)
                    cs.add(256 + n)
                    n++
                }
            }
            val map = HashMap<Int, Char>(256)
            for (i in bs.indices) {
                map[bs[i]] = cs[i].toChar()
            }
            return map
        }
    }
}
