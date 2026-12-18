// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.core.muse

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * A spoken turn with Muse, as the SDK's gadgets take one: a voice note goes up with `POST /chat/stream`, and
 * Muse's replies come back as rows of `POST /chat/subscribe`. Muse answers gadgets in text.
 */
object MuseVoiceNote {
    const val RATE = 16000

    /**
     * What `message` always says. The screen context itself travels as a text attachment (see [body]); this
     * instruction is the second chance if the attachment is dropped on the way, and it closes the voice→action
     * gap: a spoken request to DO something on the phone must be executed with the gadget tools, not answered
     * with "I can only see". It also carries the owner's name for the assistant ("Tars", often transcribed as
     * "Taurus") and the safety rules. The app itself enforces blocked apps; the instruction restates them so
     * the agent does not even try.
     */
    const val ACTION_INSTRUCTION =
        "[Instrução automática do TarsDive: o usuário está falando por voz com o avatar flutuante no " +
            "celular dele. O nome do assistente é Tars (a transcrição pode escrever Taurus, Társ ou " +
            "parecido — é sempre Tars). Junto desta nota pode ir um anexo de texto (tela-atual.txt) com " +
            "os textos visíveis na tela quando ele tocou no avatar; leia o anexo para saber o que ele está " +
            "vendo, e se o anexo não chegar, chame a leitura de tela do gadget (phone.screen) antes de " +
            "responder sobre a tela. IMPORTANTE: se o pedido for uma AÇÃO no celular (abrir app, tocar, " +
            "digitar, rolar, voltar, procurar algo), EXECUTE usando as ferramentas do gadget deste " +
            "celular (phone.open, phone.tap, phone.type, phone.swipe, phone.back, phone.home, " +
            "phone.screen) em vez de apenas descrever a tela ou dizer que só enxerga. Depois de agir, " +
            "confirme o resultado lendo a tela e responda curto, em português brasileiro, o que foi feito. " +
            "Segurança: nunca leia nem aja em apps bloqueados pelo usuário (banco, autenticadores, " +
            "gerenciadores de senha); antes de qualquer ação irreversível ou sensível (enviar mensagem, " +
            "comprar, pagar, apagar, ligar), pare e peça confirmação por voz; campos de senha nunca são " +
            "lidos nem digitados.]"

    /**
     * The `/chat/stream` body. `mcu-wearable` asks for the short plain replies the SDK's voice gadgets get.
     * [screenContext] is what the owner was looking at when they pressed Talk. It rides as a second file item
     * (`text/plain`, same schema as the audio) with [ACTION_INSTRUCTION] in `message`: carrying the context in
     * `message` alone did not survive the trip (the note that comes back is rebuilt from the transcription),
     * so the attachment is the main channel and the instruction is the fallback. The instruction rides even
     * with empty context (e.g. a blocked app in front), so voice→action still works; only the attachment
     * is omitted then.
     */
    fun body(nodeId: String, pcm16k: ShortArray, screenContext: String = ""): ByteArray {
        val dataBytes = pcm16k.size * 2
        val wav = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        wav.put("RIFF".encodeToByteArray()).putInt(36 + dataBytes)
        wav.put("WAVEfmt ".encodeToByteArray()).putInt(16).putShort(1).putShort(1)
        wav.putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16)
        wav.put("data".encodeToByteArray()).putInt(dataBytes)
        pcm16k.forEach { wav.putShort(it) }
        val item = buildJsonObject {
            put("type", JsonPrimitive("file"))
            put("mime_type", JsonPrimitive("audio/wav"))
            put("filename", JsonPrimitive("voice_note.wav"))
            put("data_base64", JsonPrimitive(Base64.getEncoder().encodeToString(wav.array())))
        }
        val items = if (screenContext.isEmpty()) listOf(item) else listOf(item, buildJsonObject {
            put("type", JsonPrimitive("file"))
            put("mime_type", JsonPrimitive("text/plain"))
            put("filename", JsonPrimitive("tela-atual.txt"))
            put("data_base64", JsonPrimitive(Base64.getEncoder().encodeToString(screenContext.encodeToByteArray())))
        })
        val body = buildJsonObject {
            put("node_id", JsonPrimitive(nodeId))
            put("message", JsonPrimitive(ACTION_INSTRUCTION))
            put("output_modality", JsonPrimitive("text"))
            put("device", JsonPrimitive("mcu-wearable"))
            put("items", JsonArray(items))
        }
        return MuseJson.sorted(body).encodeToByteArray()
    }
}

/** Muse's answer to the note: the note's own message id, and the message it continues. */
data class MuseChatAck(val noteId: String, val parentId: String) {
    companion object {
        fun parse(data: ByteArray): MuseChatAck? {
            val root = MuseJson.parseObject(data) ?: return null
            val fields = root.obj("result") ?: root
            val id = fields.string("message_id")?.takeIf { it.isNotEmpty() } ?: return null
            return MuseChatAck(id, fields.string("reply_to_message_id") ?: "")
        }
    }
}

/** One event row of the reply subscription (NDJSON), in the spellings the SDK accepts. */
data class MuseChatRow(
    val event: String = "",
    val messageId: String = "",
    val replyTo: String = "",
    val text: String = "",
    val ready: Boolean = true,
) {
    companion object {
        fun parse(line: String): MuseChatRow? {
            val root = MuseJson.parseObject(line) ?: return null
            if (root.string("type") != "event") return null
            val fields = root.obj("payload") ?: root
            // The event's name sits beside the payload (as the SDK reads it); some rows carry it inside.
            return MuseChatRow(
                event = root.string("event") ?: root.string("event_name")
                    ?: fields.string("event") ?: fields.string("event_name") ?: "",
                messageId = fields.string("message_id") ?: fields.string("id") ?: "",
                replyTo = fields.string("reply_to_message_id") ?: fields.string("parent_message_id") ?: "",
                text = fields.string("display_text") ?: fields.string("content") ?: fields.string("text") ?: "",
                ready = fields.boolean("display_text_ready") ?: true,
            )
        }
    }
}

/**
 * Which rows are this turn's replies: those to the note (or to the message it continues), and replies without a
 * parent once the note is acknowledged. A reply arrives whole (`message.assistant`, ready) or in pieces
 * (`delta.message_start`, `delta.text_append`..., `delta.message_done`); rows that come before the acknowledgement
 * wait for it. Each finished reply is handed out once.
 */
class MuseChatTurn {
    private class Piece(var replyTo: String = "", val text: StringBuilder = StringBuilder())

    var ack: MuseChatAck? = null
        private set
    var heard = ""
        private set
    private val _replies = mutableListOf<String>()
    val replies: List<String> get() = _replies
    private val spoken = HashSet<String>()
    private val early = ArrayDeque<MuseChatRow>()
    private val pieces = HashMap<String, Piece>()

    /** The replies that finished before the acknowledgement came. */
    fun acknowledged(ack: MuseChatAck): List<String> {
        this.ack = ack
        val waiting = early.toList()
        early.clear()
        return waiting.mapNotNull { accept(it) }
    }

    /** The reply's text when the row finishes one of this turn's replies. */
    fun accept(row: MuseChatRow): String? {
        val ack = this.ack ?: run {
            early.addLast(row)
            if (early.size > EARLY_ROWS) early.removeFirst()
            return null
        }
        fun ours(replyTo: String) = replyTo.isEmpty() || replyTo == ack.noteId || replyTo == ack.parentId
        when (row.event) {
            "message.user" -> {
                if (row.messageId == ack.noteId || row.messageId == ack.parentId) {
                    val words = row.text.split("\n[file:").first()
                    if (words.isNotEmpty() && words != "[Voice note]") heard = words
                }
                return null
            }
            "delta.message_start", "delta.text_append" -> {
                val piece = pieces.getOrPut(row.messageId) { Piece() }
                if (row.replyTo.isNotEmpty()) piece.replyTo = row.replyTo
                if (row.event == "delta.text_append") piece.text.append(row.text)
                return null
            }
            "delta.message_done", "message.assistant" -> {
                if (row.event == "message.assistant" && !row.ready) return null
                val piece = pieces[row.messageId]
                val text = row.text.ifEmpty { piece?.text?.toString() ?: "" }
                val replyTo = row.replyTo.ifEmpty { piece?.replyTo ?: "" }
                if (text.isEmpty() || !ours(replyTo) || row.messageId in spoken) return null
                spoken += row.messageId
                pieces.remove(row.messageId)
                _replies += text
                return text
            }
            else -> return null
        }
    }

    companion object {
        /** Rows kept while the acknowledgement is on its way; a busy conversation has more, and those are someone else's. */
        const val EARLY_ROWS = 64
    }
}

/** When a spoken turn is over: once speech has been heard and the room has gone quiet again, or at the length limit. */
class VoiceEndDetector(private val rate: Int) {
    var heardSpeech = false
        private set
    private var noise: Double? = null
    private var candidateSamples = 0
    private var quietSamples = 0
    private var totalSamples = 0

    fun feed(samples: ShortArray): Boolean {
        if (samples.isEmpty()) return false
        totalSamples += samples.size
        val level = samples.sumOf { kotlin.math.abs(it.toDouble()) } / samples.size
        val threshold = ((noise ?: 0.0) * 2.0).coerceIn(MIN_LEVEL, MAX_LEVEL)
        if (level >= threshold) {
            // One loud 100 ms block may just be the owner tapping the phone.
            candidateSamples += samples.size
            if (candidateSamples >= rate / 5) heardSpeech = true
            quietSamples = 0
        } else if (heardSpeech) {
            // Freeze the background estimate during speech so a pause cannot lower the threshold.
            quietSamples += samples.size
        } else {
            candidateSamples = 0
            // Only learn from quieter blocks, without a calibration delay before the first word.
            noise = noise?.let { it * 0.9 + level * 0.1 } ?: level
        }
        return totalSamples >= rate * MAX_SECONDS || quietSamples >= rate * QUIET_SECONDS
    }

    companion object {
        private const val MIN_LEVEL = 220.0
        private const val MAX_LEVEL = 700.0
        const val QUIET_SECONDS = 1.2
        const val MAX_SECONDS = 20.0
    }
}
