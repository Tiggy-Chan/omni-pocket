package com.tiggy.qwenimage.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AbcToMidiConverterTest {
    @Test
    fun convertsStandardMelodyWithKeyAccidentalsChordsAndTiesToValidSmf() {
        val abc = """
            X:1
            T:Morning Breeze
            M:4/4
            L:1/8
            Q:1/4=110
            K:G
            "G"[GBd]2 F2 G2 A2 | B4- B2 z2 | ^C2 =C2 _B,2 c'2 |]
        """.trimIndent()

        val result = AbcToMidiConverter.convert(abc)
        assertEquals(110, result.bpm)
        assertEquals(2, result.trackCount) // conductor + voice 1
        // 3 chord notes + F + G + A + B (tied merges into 1) + ^C + =C + _B, + c' = 11 notes
        assertEquals(11, result.noteCount)
        assertEquals("MThd", String(result.bytes, 0, 4, Charsets.US_ASCII))
        assertEquals(1, ((result.bytes[8].toInt() and 0xFF) shl 8) or (result.bytes[9].toInt() and 0xFF))
        assertEquals(2, ((result.bytes[10].toInt() and 0xFF) shl 8) or (result.bytes[11].toInt() and 0xFF))
        assertEquals(480, ((result.bytes[12].toInt() and 0xFF) shl 8) or (result.bytes[13].toInt() and 0xFF))
        // Verify F in key of G major became F#4 (MIDI 66)
        assertTrue(containsNoteOn(result.bytes, 66))
        // Verify _B, (Bb3 = MIDI 58) and c' (C6 = MIDI 84)
        assertTrue(containsNoteOn(result.bytes, 58))
        assertTrue(containsNoteOn(result.bytes, 84))
    }

    @Test
    fun splitsMultiVoiceAbcIntoSeparateMidiTracks() {
        val abc = """
            X:1
            T:Duet
            M:3/4
            L:1/4
            K:Am
            V:1
            A B c | d e f |
            V:2
            A,2 E, | D,2 A, |
        """.trimIndent()

        val result = AbcToMidiConverter.convert(abc, fallbackBpm = 96)
        assertEquals(96, result.bpm)
        assertEquals(3, result.trackCount) // conductor + V:1 + V:2
        assertEquals(10, result.noteCount)
    }

    @Test
    fun rejectsScoreWithNoPlayableNotes() {
        assertThrows(IllegalArgumentException::class.java) {
            AbcToMidiConverter.convert("X:1\nT:Empty\nK:C\n% only comments\n")
        }
    }

    private fun containsNoteOn(smf: ByteArray, pitch: Int): Boolean {
        for (i in 0 until smf.size - 2) {
            val status = smf[i].toInt() and 0xF0
            if (status == 0x90 && (smf[i + 1].toInt() and 0xFF) == pitch && (smf[i + 2].toInt() and 0xFF) > 0) {
                return true
            }
        }
        return false
    }
}
