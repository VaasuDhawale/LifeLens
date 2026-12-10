package com.vaasudhawale.lifelens.embeddings

import org.json.JSONObject
import java.io.File
import java.text.Normalizer

data class TokenizedBatch(
    val inputIds: Array<LongArray>,
    val attentionMask: Array<LongArray>,
    val seqLength: Int,
)

/**
 * Pure-Kotlin SentencePiece Unigram (Viterbi) tokenizer reading HuggingFace tokenizer.json.
 * Compatible with XLM-RoBERTa / intfloat/multilingual-e5-small without native C++ JNI bindings.
 */
class TokenizerService(tokenizerJsonFile: File) {
    private val pieceToId = HashMap<String, Int>(260_000)
    private val pieceScores = HashMap<String, Double>(260_000)
    private val maxPieceLen: Int
    private val bosId: Int
    private val padId: Int
    private val eosId: Int
    private val unkId: Int

    init {
        val root = JSONObject(tokenizerJsonFile.readText(Charsets.UTF_8))
        val model = root.getJSONObject("model")
        val vocab = model.getJSONArray("vocab")
        var longest = 1
        for (i in 0 until vocab.length()) {
            val pair = vocab.getJSONArray(i)
            val piece = pair.getString(0)
            val score = pair.getDouble(1)
            pieceToId[piece] = i
            pieceScores[piece] = score
            if (piece.length > longest) longest = piece.length
        }
        val added = root.optJSONArray("added_tokens")
        if (added != null) {
            for (i in 0 until added.length()) {
                val tok = added.getJSONObject(i)
                pieceToId[tok.getString("content")] = tok.getInt("id")
            }
        }
        maxPieceLen = longest.coerceAtMost(32)
        bosId = pieceToId["<s>"] ?: 0
        padId = pieceToId["<pad>"] ?: 1
        eosId = pieceToId["</s>"] ?: 2
        unkId = pieceToId["<unk>"] ?: model.optInt("unk_id", 3)
    }

    fun tokenize(text: String, maxLength: Int = 256): IntArray {
        val normalized = Normalizer.normalize(text.trim(), Normalizer.Form.NFKC)
            .replace(Regex("\\s+"), " ")
        if (normalized.isEmpty()) return intArrayOf(bosId, eosId)

        val prefixed = "▁" + normalized.replace(" ", "▁")
        val contentBudget = (maxLength - 2).coerceAtLeast(1)
        val ids = ArrayList<Int>(minOf(prefixed.length + 2, maxLength))
        ids.add(bosId)
        for (piece in viterbiSegment(prefixed)) {
            if (ids.size - 1 >= contentBudget) break
            ids.add(pieceToId[piece] ?: unkId)
        }
        ids.add(eosId)
        return ids.toIntArray()
    }

    fun countTokens(text: String): Int = tokenize(text, maxLength = 4096).size

    fun encodeBatch(texts: List<String>, maxLength: Int = 256): TokenizedBatch {
        val tokenized = texts.map { tokenize(it, maxLength) }
        val seqLen = (tokenized.maxOfOrNull { it.size } ?: 2).coerceIn(2, maxLength)
        val batchIds = Array(tokenized.size) { row ->
            LongArray(seqLen) { col ->
                if (col < tokenized[row].size) tokenized[row][col].toLong() else padId.toLong()
            }
        }
        val batchMask = Array(tokenized.size) { row ->
            LongArray(seqLen) { col ->
                if (col < tokenized[row].size) 1L else 0L
            }
        }
        return TokenizedBatch(batchIds, batchMask, seqLen)
    }

    private fun viterbiSegment(text: String): List<String> {
        val n = text.length
        val bestScore = DoubleArray(n + 1) { Double.NEGATIVE_INFINITY }
        val bestBack = IntArray(n + 1) { 0 }
        bestScore[0] = 0.0

        for (i in 0 until n) {
            if (bestScore[i] == Double.NEGATIVE_INFINITY) continue
            val limit = minOf(n, i + maxPieceLen)
            var matched = false
            for (j in (i + 1)..limit) {
                val sub = text.substring(i, j)
                val sc = pieceScores[sub]
                if (sc != null) {
                    matched = true
                    val candidate = bestScore[i] + sc
                    if (candidate > bestScore[j]) {
                        bestScore[j] = candidate
                        bestBack[j] = i
                    }
                }
            }
            if (!matched) {
                val next = (i + 1).coerceAtMost(n)
                val candidate = bestScore[i] - 20.0
                if (candidate > bestScore[next]) {
                    bestScore[next] = candidate
                    bestBack[next] = i
                }
            }
        }

        val pieces = ArrayList<String>()
        var idx = n
        while (idx > 0) {
            val prev = bestBack[idx]
            pieces.add(text.substring(prev, idx))
            idx = prev
        }
        pieces.reverse()
        return pieces
    }
}
