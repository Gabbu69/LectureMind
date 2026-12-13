package com.lecturemind.app

import com.lecturemind.app.ai.*
import com.lecturemind.app.data.AudioPart
import com.lecturemind.app.recording.WavFile
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class StudyToolsTest {
    private val sample = """
        Ang chlorophyll naga-absorb sang light para sa photosynthesis.

        Ang tanom nagkinahanglan og tubig ug carbon dioxide. Ang oxygen ginapagwa sang tanom.

        The roots absorb minerals from the soil. [unclear] should be ignored.
    """.trimIndent()

    @Test fun quietSpeechGainsVolumeWithoutModifyingSavedAudio() {
        val wav = java.io.File.createTempFile("quiet-lecture", ".wav")
        try {
            val pcm = java.nio.ByteBuffer.allocate(32000).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            WavFile.create(wav).use { it.write(pcm.array()) }
            WavFile.repair(wav)
            assertNull(WavFile.speechUpload(wav))
            repeat(8000) { pcm.putShort(-110); pcm.putShort(110) }
            WavFile.create(wav).use { it.write(pcm.array()) }
            WavFile.repair(wav)
            val original = wav.readBytes()
            val upload = WavFile.speechUpload(wav)!!
            assertArrayEquals(original, wav.readBytes())
            assertArrayEquals(original.copyOf(44), upload.copyOf(44))
            val adjusted = java.nio.ByteBuffer.wrap(upload).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            assertEquals(-440, adjusted.getShort(44).toInt())
            assertEquals(440, adjusted.getShort(46).toInt())
            pcm.putShort(0, Short.MIN_VALUE)
            WavFile.create(wav).use { it.write(pcm.array()) }
            WavFile.repair(wav)
            assertArrayEquals(wav.readBytes(), WavFile.speechUpload(wav))
        } finally { wav.delete() }
    }

    @Test fun pastedTextRoundTripsWithoutFakeAudio() {
        val sources = StudyTools.pasted(sample)
        assertEquals(3, sources.size)
        assertTrue(sources.all { it.startMs == 0L && it.endMs == 0L })
        assertEquals(sample, ContentCodec.speech(ContentCodec.speechJson(sources)).joinToString("\n\n") { it.text })
        assertEquals("p0s2", sources.last().id)
    }

    @Test fun offlineReviewerUsesOnlySourceSentencesAndStableIds() {
        val sources = StudyTools.pasted(sample)
        val study = StudyTools.offline(sources)
        assertEquals(4, study.notes.size)
        assertEquals(study.notes, StudyTools.topics(study.notesText()))
        assertFalse(study.reviewerText().contains("[unclear]"))
        assertTrue(study.reviewerText().contains("_____"))
        assertTrue(study.questions.isNotEmpty())
        for (q in study.questions) {
            assertEquals(4, q.options.distinct().size)
            assertTrue(sources.single { it.id == q.sources.single() }.text.contains(q.explanation))
            assertTrue(q.explanation.contains(q.options[q.answer], true))
            assertFalse(q.prompt.contains(q.options[q.answer], true))
        }
        assertEquals(study.questions, ContentCodec.quiz(ContentCodec.quizJson(study.questions)))
    }

    @Test fun offlineReviewCoversTheEndOfLongLectures() {
        val lines = (0..119).map { Speech("p0s$it", 0, 0, "Lecture term$it describes the process.") }
        val notes = StudyTools.offline(lines).notes
        assertEquals(12, notes.size)
        assertTrue(notes.last().sources.single().removePrefix("p0s").toInt() >= 110)
    }

    @Test(expected = IllegalArgumentException::class)
    fun noOfflineClaimsFromUnclearAudio() { StudyTools.offline(StudyTools.pasted("[unclear] [unclear]")) }

    @Test fun copyRemovesOnlyMachineReferences() {
        assertEquals("Tubig\nSources: local text\nMga tanom",
            StudyTools.plainText("## Tubig\nSources: local text\nMga tanom\nSources: p0s1, p1s2"))
    }

    @Test fun geminiReadsOnlyFinalModelText() {
        val response = JSONObject("""{"status":"completed","steps":[
            {"type":"user_input","content":[{"type":"text","text":"wrong"}]},
            {"type":"model_output","content":[{"type":"text","text":"draft"}]},
            {"type":"thought","content":[{"type":"text","text":"ignore"}]},
            {"type":"model_output","content":[{"type":"text","text":"{\"ok\":"},{"type":"text","text":"true}"}]}
        ]}""")
        assertTrue(JSONObject(ContentCodec.geminiText(response)).getBoolean("ok"))
        assertEquals("direct", ContentCodec.geminiText(JSONObject().put("output_text","direct")))
        assertEquals("legacy", ContentCodec.geminiText(JSONObject("""{"outputs":[{"type":"text","text":"legacy"}]}""")))
        assertTrue(runCatching { ContentCodec.geminiText(response.put("status","failed")) }.isFailure)
    }

    @Test fun spokenAndStudyLanguagesAreIndependent() {
        val prompt = LectureLanguages.speechPrompt("ceb","Banga, Iloilo", "x".repeat(500) + " salamat")
        assertTrue(prompt.contains("main language is Bisaya (Cebuano)"))
        assertTrue(prompt.contains("Banga, Iloilo"))
        assertTrue(prompt.contains("salamat"))
        assertFalse(prompt.contains("x".repeat(241)))
        assertTrue(LectureLanguages.studyInstruction("hil").contains("Hiligaynon"))
        assertTrue(LectureLanguages.studyInstruction("waray").contains("Waray"))
        assertFalse(LectureLanguages.speechPrompt("Auto / mixed","","").contains("main language is"))
    }

    @Test fun imperfectTimingKeepsTextAtSectionStart() {
        val result = ContentCodec.timedSpeech("""{"segments":[{"text":"Maayong aga","startSeconds":2,"endSeconds":3},{"text":"Kamusta","startSeconds":1,"endSeconds":99}]}""",1,300000,4000)
        assertEquals(listOf("Maayong aga","Kamusta"), result.map { it.text })
        assertTrue(result.all { it.startMs == 300000L && it.endMs == 304000L })
        assertEquals("p1s1", result.last().id)
    }

    @Test fun preciseRelativeTimesConvertToLectureTimes() {
        val result = ContentCodec.timedSpeech("""{"segments":[{"text":"Tubig","startSeconds":1.25,"endSeconds":4.2}]}""",2,600000,4000)
        assertEquals(Speech("p2s0",601250,604000,"Tubig"),result.single())
        assertTrue(ContentCodec.timedSpeech("""{"segments":[]}""",0,0,1000).isEmpty())
    }

    @Test fun cachedCorrectionFeedsNextSectionAndStudyPrompt() = runBlocking {
        val first = Speech("p0s0",0,1000,"Tanom, corrected")
        val part = AudioPart("a","l",0,"",0,1000,true,ContentCodec.speechJson(listOf(first)))
        var context = ""
        val sources = TranscriptPipeline.collect(listOf(part,part.copy(position=1,transcript="")), {},
            { assertEquals(1,it.position); assertEquals(first.text,context); listOf(Speech("p1s0",1000,2000,"Tubig")) },
            { _,_ -> }, { context = it })
        val fake = object : AiProvider {
            override suspend fun testConnection() = Unit
            override suspend fun transcribe(part: AudioPart, guidance: String): List<Speech> = error("Unexpected upload")
            override suspend fun generate(prompt: String, schema: JSONObject): String {
                assertTrue(prompt.contains("Tanom, corrected"))
                assertTrue(prompt.contains("ordered topics"))
                assertTrue(prompt.contains("Hiligaynon"))
                return """{"notes":[],"reviewer":[],"questions":[],"insufficient":true,"reason":"Short sample"}"""
            }
        }
        assertTrue(fake.notesAndReviewerAndQuiz(sources,"hil",10,"Test").insufficient)
    }
}
