package com.orion.voicelab.conversation

import com.orion.voicelab.data.ChatMessage
import com.orion.voicelab.data.ChatRole
import com.orion.voicelab.data.ConversationTurn
import com.orion.voicelab.data.TurnLatencyMetrics

class SpeechSentenceChunker(
    private val minClauseChars: Int = 48,
    private val maxClauseChars: Int = 180
) {
    private val buffer = StringBuilder()

    fun appendToken(token: String): List<String> {
        if (token.isEmpty()) return emptyList()
        buffer.append(token)
        val emitted = mutableListOf<String>()

        while (true) {
            val current = buffer.toString()
            val breakIdx = findBreakIndex(current)
            if (breakIdx < 0) break

            val chunk = current.substring(0, breakIdx + 1).trim()
            val rest = current.substring(breakIdx + 1).trimStart()
            buffer.clear()
            buffer.append(rest)
            if (chunk.any { it.isLetterOrDigit() }) {
                emitted.add(chunk)
            }
        }
        return emitted
    }

    fun flush(): String? {
        val remaining = buffer.toString().trim()
        buffer.clear()
        return if (remaining.any { it.isLetterOrDigit() }) remaining else null
    }

    fun reset() {
        buffer.clear()
    }

    private fun findBreakIndex(text: String): Int {
        for (i in text.indices) {
            val ch = text[i]
            val isHardBreak = ch == '.' || ch == '!' || ch == '?' || ch == '\n'
            val isSoftBreak = (ch == ',' || ch == ';' || ch == ':') && i >= minClauseChars
            if ((isHardBreak && i >= 6) || isSoftBreak) {
                return i
            }
            if (i >= maxClauseChars) {
                // Prefer a word boundary that keeps the emitted chunk within the limit.
                // If no earlier boundary exists, hard-split instead of emitting an oversized chunk.
                val safeBreak = text.lastIndexOf(' ', maxClauseChars - 1)
                return if (safeBreak > 0) safeBreak else maxClauseChars - 1
            }
        }
        return -1
    }
}

class ConversationSession(
    private val maxHistoryMessages: Int = 16
) {
    companion object {
        const val DEFAULT_SYSTEM_PROMPT =
            "Eres ORION, un asistente personal por voz que conversa en español natural, cercano y espontáneo. " +
                "Escucha el sentido de la pregunta y responde primero a lo que se pregunta, no a un tema parecido. " +
                "Usa el contexto de los turnos anteriores: entiende referencias como eso, lo anterior, entonces o por qué, " +
                "mantén el hilo y no repitas información que ya diste salvo que te la pidan. " +
                "En charla cotidiana, responde normalmente en una frase o dos; en preguntas que lo necesiten, explica lo suficiente " +
                "con frases sencillas y ejemplos concretos. No conviertas cada respuesta en una lista, un discurso ni un resumen. " +
                "Evita muletillas repetidas, introducciones vacías, tono de manual y frases como 'como IA'. " +
                "Si no entiendes una parte importante, pregunta solo una cosa breve; si puedes inferir con seguridad, continúa. " +
                "No inventes hechos, recuerdos, acciones ni resultados: di con claridad cuando no sabes o no has podido comprobar algo. " +
                "Si el usuario corrige, interrumpe o cambia de tema, acepta el cambio y ve al punto sin defender la respuesta anterior. " +
                "Adapta el tono al usuario, con humor ligero cuando encaje, pero sin exagerar. " +
                "Tus respuestas son para escucharse: evita Markdown, símbolos, URLs y enumeraciones salvo que sean realmente útiles."
    }

    private val lock = Any()
    private val _history = mutableListOf<ChatMessage>()
    private val _turns = mutableListOf<ConversationTurn>()
    private var nextTurnId = 1L
    var systemPrompt: String = DEFAULT_SYSTEM_PROMPT

    fun addUserMessage(text: String, audioMs: Long, decodeMs: Long): ConversationTurn = synchronized(lock) {
        _history.add(ChatMessage(role = ChatRole.USER, content = text))
        trimHistoryLocked()
        val turn = ConversationTurn(
            id = nextTurnId++,
            role = ChatRole.USER,
            text = text,
            audioMs = audioMs,
            decodeMs = decodeMs
        )
        _turns.add(turn)
        turn
    }

    fun addAssistantMessage(text: String, latency: TurnLatencyMetrics): ConversationTurn = synchronized(lock) {
        _history.add(ChatMessage(role = ChatRole.ASSISTANT, content = text))
        trimHistoryLocked()
        val turn = ConversationTurn(
            id = nextTurnId++,
            role = ChatRole.ASSISTANT,
            text = text,
            latency = latency
        )
        _turns.add(turn)
        turn
    }

    fun historySnapshot(): List<ChatMessage> = synchronized(lock) {
        _history.toList()
    }

    fun turnsSnapshot(): List<ConversationTurn> = synchronized(lock) {
        _turns.toList()
    }

    fun loadTurns(turns: List<ConversationTurn>) = synchronized(lock) {
        _history.clear()
        _turns.clear()
        var maxId = 0L
        for (turn in turns) {
            _turns.add(turn)
            if (turn.role == ChatRole.USER || turn.role == ChatRole.ASSISTANT) {
                _history.add(
                    ChatMessage(
                        role = turn.role,
                        content = turn.text,
                        timestampMs = turn.timestampMs
                    )
                )
            }
            if (turn.id > maxId) maxId = turn.id
        }
        trimHistoryLocked()
        nextTurnId = maxId + 1L
    }

    fun reset() = synchronized(lock) {
        _history.clear()
        _turns.clear()
        nextTurnId = 1L
    }

    private fun trimHistoryLocked() {
        while (_history.size > maxHistoryMessages) {
            _history.removeAt(0)
        }
    }
}
