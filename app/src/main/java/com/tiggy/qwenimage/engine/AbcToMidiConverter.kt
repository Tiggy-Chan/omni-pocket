package com.tiggy.qwenimage.engine

import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Pure-Kotlin ABC notation -> Standard MIDI File (SMF Type 1 `.mid`) converter.
 * Zero external dependencies and zero APK bloat. Designed so melodies and chords emitted by
 * YuE2 / CoT music models can be dropped directly into DAWs (Ableton, FL Studio, Logic, MuseScore).
 */
object AbcToMidiConverter {
    private const val TPQN = 480
    private const val DEFAULT_VELOCITY = 92

    data class MidiConversionResult(
        val bytes: ByteArray,
        val noteCount: Int,
        val trackCount: Int,
        val bpm: Int
    )

    private data class NoteEvent(
        val startTick: Long,
        val durationTicks: Long,
        val midiPitch: Int,
        val velocity: Int = DEFAULT_VELOCITY
    )

    private data class KeyInfo(
        val sharpsFlats: Int, // -7..+7
        val isMinor: Boolean,
        val accidentals: Map<Char, Int> // uppercase 'A'..'G' -> -1/0/+1
    )

    private data class VoiceState(
        val name: String,
        var cursorTick: Long = 0L,
        val events: MutableList<NoteEvent> = mutableListOf(),
        val measureAccidentals: MutableMap<String, Int> = mutableMapOf(),
        var pendingTiePitches: MutableSet<Int> = mutableSetOf(),
        var brokenRatio: Double = 1.0,
        var tupletRemaining: Int = 0,
        var tupletFactor: Double = 1.0
    )

    fun convert(abcText: String, fallbackBpm: Int = 120): MidiConversionResult {
        val normalized = abcText.replace("\r\n", "\n").replace('\r', '\n')
        var title = "Omni Pocket Score"
        var meterNum = 4
        var meterDen = 4
        var unitNum = 1
        var unitDen = 8
        var explicitUnit = false
        var bpm = fallbackBpm.coerceIn(30, 300)
        var key = parseKey("C")

        val voices = LinkedHashMap<String, VoiceState>()
        fun voice(id: String): VoiceState = voices.getOrPut(id) { VoiceState(id) }
        var activeVoiceId = "1"
        var inBody = false

        for (rawLine in normalized.lineSequence()) {
            val line = stripComment(rawLine).trim()
            if (line.isEmpty()) continue

            // Ignore aligned lyrics / text directives
            if (line.startsWith("w:", ignoreCase = true) || line.startsWith("%%")) continue

            if (line.length >= 2 && line[1] == ':' && line[0].isLetter()) {
                val field = line[0]
                val value = line.substring(2).trim()
                when (field) {
                    'T' -> if (value.isNotBlank() && title == "Omni Pocket Score") title = value
                    'M' -> {
                        val parsed = parseMeter(value)
                        meterNum = parsed.first
                        meterDen = parsed.second
                        if (!explicitUnit) {
                            unitNum = 1
                            unitDen = if (meterNum.toDouble() / meterDen.toDouble() < 0.75) 16 else 8
                        }
                    }
                    'L' -> {
                        val parsed = parseFraction(value)
                        if (parsed != null && parsed.first > 0 && parsed.second > 0) {
                            unitNum = parsed.first
                            unitDen = parsed.second
                            explicitUnit = true
                        }
                    }
                    'Q' -> {
                        parseTempo(value, unitNum, unitDen)?.let { bpm = it.coerceIn(30, 300) }
                    }
                    'K' -> {
                        key = parseKey(value)
                        inBody = true
                    }
                    'V' -> {
                        val vid = value.substringBefore(' ').trim().ifEmpty { "1" }
                        activeVoiceId = vid
                        voice(vid)
                    }
                    else -> {
                        // Other metadata headers (X:, C:, R:, S:, N:, etc.)
                    }
                }
                continue
            }

            // Even if a score lacks an explicit K: line, parse body lines containing music tokens.
            if (!inBody && !looksLikeMusicLine(line)) continue
            inBody = true

            val v = voice(activeVoiceId)
            parseMusicLine(
                line = line,
                voice = v,
                key = key,
                unitQuarterRatio = (unitNum.toDouble() / unitDen.toDouble()) * 4.0,
                onInlineField = { f, valStr ->
                    when (f) {
                        'K' -> key = parseKey(valStr)
                        'L' -> parseFraction(valStr)?.let { (n, d) ->
                            if (n > 0 && d > 0) {
                                unitNum = n; unitDen = d; explicitUnit = true
                            }
                        }
                        'M' -> {
                            val parsed = parseMeter(valStr)
                            meterNum = parsed.first; meterDen = parsed.second
                        }
                        'Q' -> parseTempo(valStr, unitNum, unitDen)?.let { bpm = it.coerceIn(30, 300) }
                        'V' -> {
                            val vid = valStr.substringBefore(' ').trim().ifEmpty { "1" }
                            activeVoiceId = vid
                            voice(vid)
                        }
                    }
                }
            )
        }

        val populatedVoices = voices.values.filter { it.events.isNotEmpty() }
        require(populatedVoices.isNotEmpty()) { "ABC 乐谱中未解析到可导出的音符" }

        val smf = buildSmf(
            title = title,
            bpm = bpm,
            meterNum = meterNum,
            meterDen = meterDen,
            key = key,
            voices = populatedVoices
        )
        return MidiConversionResult(
            bytes = smf,
            noteCount = populatedVoices.sumOf { it.events.size },
            trackCount = populatedVoices.size + 1,
            bpm = bpm
        )
    }

    private fun parseMusicLine(
        line: String,
        voice: VoiceState,
        key: KeyInfo,
        unitQuarterRatio: Double,
        onInlineField: (Char, String) -> Unit
    ) {
        var i = 0
        val n = line.length
        while (i < n) {
            val ch = line[i]
            when {
                ch.isWhitespace() || ch == '\\' || ch == ')' || ch == '`' -> {
                    i++
                }
                ch == '"' -> {
                    // Chord symbol or annotation string — skip to closing quote
                    i++
                    while (i < n && line[i] != '"') i++
                    if (i < n) i++
                }
                ch == '!' || ch == '+' -> {
                    // Decoration e.g. !trill! or +fermata+
                    val delim = ch
                    i++
                    while (i < n && line[i] != delim) i++
                    if (i < n) i++
                }
                ch == '{' -> {
                    // Grace notes — skip to closing brace
                    i++
                    while (i < n && line[i] != '}') i++
                    if (i < n) i++
                }
                ch == '|' || ch == ':' -> {
                    if (ch == '|') voice.measureAccidentals.clear()
                    i++
                }
                ch == '(' -> {
                    // Tuplet e.g. (3 or slur (
                    if (i + 1 < n && line[i + 1].isDigit()) {
                        val p = line[i + 1] - '0'
                        voice.tupletRemaining = p
                        voice.tupletFactor = when (p) {
                            2 -> 3.0 / 2.0
                            3 -> 2.0 / 3.0
                            4 -> 3.0 / 4.0
                            5 -> 4.0 / 5.0
                            6 -> 4.0 / 6.0
                            7 -> 4.0 / 7.0
                            else -> 2.0 / p.coerceAtLeast(2).toDouble()
                        }
                        i += 2
                    } else {
                        i++
                    }
                }
                ch == '[' -> {
                    // Inline field [K:G], [M:3/4], [L:1/16], [V:2] vs chord [CEG]2
                    if (i + 2 < n && line[i + 1].isLetter() && line[i + 2] == ':') {
                        val closeIdx = line.indexOf(']', i + 3)
                        if (closeIdx > i) {
                            onInlineField(line[i + 1], line.substring(i + 3, closeIdx).trim())
                            i = closeIdx + 1
                        } else {
                            i++
                        }
                    } else {
                        val closeIdx = line.indexOf(']', i + 1)
                        if (closeIdx > i) {
                            val chordBody = line.substring(i + 1, closeIdx)
                            i = closeIdx + 1
                            val (durMult, nextIdx) = parseDurationMultiplier(line, i)
                            i = nextIdx
                            val (brokenApplied, nextBroken, afterBrokenIdx) = consumeBrokenRhythm(line, i)
                            i = afterBrokenIdx
                            val hasTie = i < n && line[i] == '-'
                            if (hasTie) i++

                            val chordPitches = parseChordPitches(chordBody, voice, key)
                            val ticks = computeTicks(unitQuarterRatio, durMult, voice, brokenApplied)
                            voice.brokenRatio = nextBroken
                            if (chordPitches.isNotEmpty() && ticks > 0L) {
                                emitNotes(voice, chordPitches, ticks, hasTie)
                            }
                            voice.cursorTick += ticks
                        } else {
                            i++
                        }
                    }
                }
                ch == 'z' || ch == 'Z' || ch == 'x' -> {
                    i++
                    val (durMult, nextIdx) = parseDurationMultiplier(line, i)
                    i = nextIdx
                    val (brokenApplied, nextBroken, afterBrokenIdx) = consumeBrokenRhythm(line, i)
                    i = afterBrokenIdx
                    val base = if (ch == 'Z') 4.0 else unitQuarterRatio
                    val ticks = computeTicks(base, durMult, voice, brokenApplied)
                    voice.brokenRatio = nextBroken
                    voice.pendingTiePitches.clear()
                    voice.cursorTick += ticks
                }
                ch == '^' || ch == '_' || ch == '=' || ch in 'A'..'G' || ch in 'a'..'g' -> {
                    val parsed = parseSinglePitch(line, i, voice, key)
                    if (parsed == null) {
                        i++
                    } else {
                        val (pitch, afterPitchIdx) = parsed
                        i = afterPitchIdx
                        val (durMult, nextIdx) = parseDurationMultiplier(line, i)
                        i = nextIdx
                        val (brokenApplied, nextBroken, afterBrokenIdx) = consumeBrokenRhythm(line, i)
                        i = afterBrokenIdx
                        val hasTie = i < n && line[i] == '-'
                        if (hasTie) i++

                        val ticks = computeTicks(unitQuarterRatio, durMult, voice, brokenApplied)
                        voice.brokenRatio = nextBroken
                        if (ticks > 0L) {
                            emitNotes(voice, listOf(pitch), ticks, hasTie)
                        }
                        voice.cursorTick += ticks
                    }
                }
                else -> i++
            }
        }
    }

    private fun computeTicks(
        unitQuarterRatio: Double,
        durMult: Double,
        voice: VoiceState,
        brokenApplied: Double
    ): Long {
        var factor = unitQuarterRatio * durMult * voice.brokenRatio * brokenApplied
        if (voice.tupletRemaining > 0) {
            factor *= voice.tupletFactor
            voice.tupletRemaining--
            if (voice.tupletRemaining == 0) voice.tupletFactor = 1.0
        }
        return (factor * TPQN).roundToInt().coerceAtLeast(1).toLong()
    }

    private fun emitNotes(voice: VoiceState, pitches: List<Int>, ticks: Long, tieToNext: Boolean) {
        val nextTies = mutableSetOf<Int>()
        for (pitch in pitches) {
            if (pitch in voice.pendingTiePitches) {
                val prevIdx = voice.events.indexOfLast { it.midiPitch == pitch }
                if (prevIdx >= 0) {
                    val prev = voice.events[prevIdx]
                    voice.events[prevIdx] = prev.copy(durationTicks = prev.durationTicks + ticks)
                } else {
                    voice.events += NoteEvent(voice.cursorTick, ticks, pitch)
                }
            } else {
                voice.events += NoteEvent(voice.cursorTick, ticks, pitch)
            }
            if (tieToNext) nextTies += pitch
        }
        voice.pendingTiePitches = nextTies
    }

    private fun parseChordPitches(body: String, voice: VoiceState, key: KeyInfo): List<Int> {
        val out = mutableListOf<Int>()
        var idx = 0
        while (idx < body.length) {
            val c = body[idx]
            if (c == '^' || c == '_' || c == '=' || c in 'A'..'G' || c in 'a'..'g') {
                val res = parseSinglePitch(body, idx, voice, key)
                if (res != null) {
                    out += res.first
                    idx = res.second
                    // Skip any per-note duration inside a chord
                    val (_, afterDur) = parseDurationMultiplier(body, idx)
                    idx = afterDur
                    continue
                }
            }
            idx++
        }
        return out.distinct()
    }

    private fun parseSinglePitch(text: String, start: Int, voice: VoiceState, key: KeyInfo): Pair<Int, Int>? {
        var i = start
        val n = text.length
        var explicitAcc: Int? = null
        when {
            i + 1 < n && text[i] == '^' && text[i + 1] == '^' -> { explicitAcc = 2; i += 2 }
            i < n && text[i] == '^' -> { explicitAcc = 1; i++ }
            i + 1 < n && text[i] == '_' && text[i + 1] == '_' -> { explicitAcc = -2; i += 2 }
            i < n && text[i] == '_' -> { explicitAcc = -1; i++ }
            i < n && text[i] == '=' -> { explicitAcc = 0; i++ }
        }
        if (i >= n) return null
        val letter = text[i]
        val upper = letter.uppercaseChar()
        val semitone = when (upper) {
            'C' -> 0
            'D' -> 2
            'E' -> 4
            'F' -> 5
            'G' -> 7
            'A' -> 9
            'B' -> 11
            else -> return null
        }
        i++
        var octave = if (letter.isLowerCase()) 5 else 4
        while (i < n && (text[i] == '\'' || text[i] == ',')) {
            if (text[i] == '\'') octave++ else octave--
            i++
        }
        val pitchKey = "$upper$octave"
        val accidental = if (explicitAcc != null) {
            voice.measureAccidentals[pitchKey] = explicitAcc
            explicitAcc
        } else {
            voice.measureAccidentals[pitchKey] ?: key.accidentals[upper] ?: 0
        }
        val midi = ((octave + 1) * 12 + semitone + accidental).coerceIn(0, 127)
        return midi to i
    }

    private fun parseDurationMultiplier(text: String, start: Int): Pair<Double, Int> {
        var i = start
        val n = text.length
        var num = 0
        var hasNum = false
        while (i < n && text[i].isDigit()) {
            num = num * 10 + (text[i] - '0')
            hasNum = true
            i++
        }
        var mult = if (hasNum) num.toDouble() else 1.0
        while (i < n && text[i] == '/') {
            i++
            var den = 0
            var hasDen = false
            while (i < n && text[i].isDigit()) {
                den = den * 10 + (text[i] - '0')
                hasDen = true
                i++
            }
            mult /= if (hasDen && den > 0) den.toDouble() else 2.0
        }
        return mult.coerceIn(0.03125, 32.0) to i
    }

    private fun consumeBrokenRhythm(text: String, start: Int): Triple<Double, Double, Int> {
        var i = start
        var count = 0
        val dir = if (i < text.length && (text[i] == '>' || text[i] == '<')) text[i] else return Triple(1.0, 1.0, i)
        while (i < text.length && text[i] == dir) {
            count++
            i++
        }
        // Standard ABC broken rhythm: '>' -> 1.5 / 0.5, '>>' -> 1.75 / 0.25
        val delta = 1.0 - (1.0 / (1 shl count.coerceAtMost(3)))
        return if (dir == '>') {
            Triple(1.0 + delta, 1.0 - delta, i)
        } else {
            Triple(1.0 - delta, 1.0 + delta, i)
        }
    }

    private fun stripComment(line: String): String {
        if (line.startsWith("%%")) return line
        val idx = line.indexOf('%')
        return if (idx >= 0) line.substring(0, idx) else line
    }

    private fun looksLikeMusicLine(line: String): Boolean =
        line.contains('|') || Regex("""[A-Ga-g][,']?[0-9/]*""").containsMatchIn(line)

    private fun parseMeter(raw: String): Pair<Int, Int> {
        val t = raw.trim()
        if (t.equals("C", ignoreCase = true)) return 4 to 4
        if (t == "C|") return 2 to 2
        val frac = parseFraction(t)
        return if (frac != null && frac.first in 1..32 && frac.second in listOf(1, 2, 4, 8, 16, 32)) {
            frac
        } else 4 to 4
    }

    private fun parseFraction(raw: String): Pair<Int, Int>? {
        val parts = raw.trim().split('/')
        if (parts.size != 2) return null
        val n = parts[0].trim().toIntOrNull() ?: return null
        val d = parts[1].trim().toIntOrNull() ?: return null
        return n to d
    }

    private fun parseTempo(raw: String, unitNum: Int, unitDen: Int): Int? {
        val t = raw.trim().replace("\"", "")
        if (t.contains('=')) {
            val left = t.substringBefore('=').trim()
            val right = t.substringAfter('=').trim().takeWhile { it.isDigit() }.toIntOrNull() ?: return null
            val frac = parseFraction(left)
            if (frac != null && frac.first > 0 && frac.second > 0) {
                val quarterRatio = (frac.first.toDouble() / frac.second.toDouble()) * 4.0
                return (right * quarterRatio).roundToInt()
            }
            return right
        }
        val plain = t.takeWhile { it.isDigit() }.toIntOrNull() ?: return null
        val quarterRatio = (unitNum.toDouble() / unitDen.toDouble()) * 4.0
        return if (quarterRatio > 0.0 && plain in 20..400) plain else null
    }

    private fun parseKey(raw: String): KeyInfo {
        val token = raw.trim().split(Regex("\\s+")).firstOrNull().orEmpty()
        if (token.isEmpty() || token.equals("none", ignoreCase = true)) {
            return KeyInfo(0, false, emptyMap())
        }
        val tonic = token[0].uppercaseChar()
        var idx = 1
        var tonicAcc = ""
        if (idx < token.length && (token[idx] == '#' || token[idx] == 'b')) {
            tonicAcc = token[idx].toString()
            idx++
        }
        val modeRaw = token.substring(idx).lowercase(Locale.ROOT)
        val isMinor = modeRaw == "m" || modeRaw.startsWith("min") || modeRaw.startsWith("aeo")
        val modeShift = when {
            modeRaw.isEmpty() || modeRaw.startsWith("maj") || modeRaw.startsWith("ion") -> 0
            isMinor -> -3
            modeRaw.startsWith("dor") -> -2
            modeRaw.startsWith("phr") -> -4
            modeRaw.startsWith("lyd") -> +1
            modeRaw.startsWith("mix") -> -1
            modeRaw.startsWith("loc") -> -5
            else -> 0
        }
        val majorFifths = mapOf(
            "Cb" to -7, "Gb" to -6, "Db" to -5, "Ab" to -4, "Eb" to -3, "Bb" to -2, "F" to -1,
            "C" to 0, "G" to 1, "D" to 2, "A" to 3, "E" to 4, "B" to 5, "F#" to 6, "C#" to 7
        )
        val baseFifths = majorFifths["$tonic$tonicAcc"] ?: 0
        val sf = (baseFifths + modeShift).coerceIn(-7, 7)
        val sharpOrder = listOf('F', 'C', 'G', 'D', 'A', 'E', 'B')
        val flatOrder = listOf('B', 'E', 'A', 'D', 'G', 'C', 'F')
        val accMap = buildMap<Char, Int> {
            if (sf > 0) {
                for (k in 0 until sf) put(sharpOrder[k], 1)
            } else if (sf < 0) {
                for (k in 0 until -sf) put(flatOrder[k], -1)
            }
        }
        return KeyInfo(sf, isMinor, accMap)
    }

    private fun buildSmf(
        title: String,
        bpm: Int,
        meterNum: Int,
        meterDen: Int,
        key: KeyInfo,
        voices: List<VoiceState>
    ): ByteArray {
        val tracks = mutableListOf<ByteArray>()

        // Track 0: Conductor track (title, tempo, meter, key signature)
        val conductor = ByteArrayOutputStream()
        writeMetaText(conductor, 0L, 0x03, title)
        val usPerQuarter = (60_000_000L / bpm.coerceIn(30, 300)).toInt()
        writeVarLen(conductor, 0L)
        conductor.write(byteArrayOf(0xFF.toByte(), 0x51, 0x03, ((usPerQuarter shr 16) and 0xFF).toByte(), ((usPerQuarter shr 8) and 0xFF).toByte(), (usPerQuarter and 0xFF).toByte()))
        val denPow = when (meterDen) {
            1 -> 0; 2 -> 1; 4 -> 2; 8 -> 3; 16 -> 4; 32 -> 5; else -> 2
        }
        writeVarLen(conductor, 0L)
        conductor.write(byteArrayOf(0xFF.toByte(), 0x58, 0x04, meterNum.coerceIn(1, 32).toByte(), denPow.toByte(), 24, 8))
        writeVarLen(conductor, 0L)
        conductor.write(byteArrayOf(0xFF.toByte(), 0x59, 0x02, key.sharpsFlats.toByte(), if (key.isMinor) 1 else 0))
        writeEndOfTrack(conductor, 0L)
        tracks += conductor.toByteArray()

        // Track 1..N: One MIDI track per ABC voice (skipping drum channel 9)
        voices.forEachIndexed { idx, voice ->
            val channel = if (idx < 9) idx else (idx + 1).coerceAtMost(15)
            val trk = ByteArrayOutputStream()
            writeMetaText(trk, 0L, 0x03, if (voices.size == 1) title else "Voice ${voice.name}")
            // Acoustic Grand Piano program change (0)
            writeVarLen(trk, 0L)
            trk.write(byteArrayOf((0xC0 or channel).toByte(), 0x00))

            data class RawMsg(val tick: Long, val order: Int, val bytes: ByteArray)
            val rawEvents = ArrayList<RawMsg>(voice.events.size * 2)
            for (ev in voice.events) {
                val pitch = ev.midiPitch.coerceIn(0, 127).toByte()
                val vel = ev.velocity.coerceIn(1, 127).toByte()
                rawEvents += RawMsg(ev.startTick, 1, byteArrayOf((0x90 or channel).toByte(), pitch, vel))
                rawEvents += RawMsg(ev.startTick + ev.durationTicks, 0, byteArrayOf((0x80 or channel).toByte(), pitch, 0x00))
            }
            rawEvents.sortWith(compareBy<RawMsg> { it.tick }.thenBy { it.order })

            var lastTick = 0L
            for (msg in rawEvents) {
                val delta = (msg.tick - lastTick).coerceAtLeast(0L)
                writeVarLen(trk, delta)
                trk.write(msg.bytes)
                lastTick = msg.tick
            }
            writeEndOfTrack(trk, 0L)
            tracks += trk.toByteArray()
        }

        val out = ByteArrayOutputStream()
        // MThd header
        out.write("MThd".toByteArray(Charsets.US_ASCII))
        writeInt32BE(out, 6)
        writeInt16BE(out, 1) // SMF Format 1
        writeInt16BE(out, tracks.size)
        writeInt16BE(out, TPQN)

        for (trackData in tracks) {
            out.write("MTrk".toByteArray(Charsets.US_ASCII))
            writeInt32BE(out, trackData.size)
            out.write(trackData)
        }
        return out.toByteArray()
    }

    private fun writeMetaText(out: ByteArrayOutputStream, delta: Long, metaType: Int, text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        writeVarLen(out, delta)
        out.write(0xFF)
        out.write(metaType)
        writeVarLen(out, bytes.size.toLong())
        out.write(bytes)
    }

    private fun writeEndOfTrack(out: ByteArrayOutputStream, delta: Long) {
        writeVarLen(out, delta)
        out.write(byteArrayOf(0xFF.toByte(), 0x2F, 0x00))
    }

    private fun writeVarLen(out: ByteArrayOutputStream, value: Long) {
        var v = value.coerceAtLeast(0L)
        val buf = ByteArray(5)
        var pos = 0
        buf[pos++] = (v and 0x7F).toByte()
        v = v ushr 7
        while (v > 0L) {
            buf[pos++] = ((v and 0x7F) or 0x80).toByte()
            v = v ushr 7
        }
        for (i in pos - 1 downTo 0) {
            out.write(buf[i].toInt())
        }
    }

    private fun writeInt32BE(out: ByteArrayOutputStream, v: Int) {
        out.write((v ushr 24) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write(v and 0xFF)
    }

    private fun writeInt16BE(out: ByteArrayOutputStream, v: Int) {
        out.write((v ushr 8) and 0xFF)
        out.write(v and 0xFF)
    }
}
