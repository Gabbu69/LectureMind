package com.lecturemind.app.ai

import android.app.*
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.*
import com.lecturemind.app.LectureMindApp
import com.lecturemind.app.R
import kotlinx.coroutines.*
import java.io.File
import androidx.room.withTransaction

class StudyWorker(context: Context, parameters: WorkerParameters): CoroutineWorker(context,parameters) {
    private val app get() = applicationContext as LectureMindApp
    override suspend fun doWork(): Result {
        val lectureId=inputData.getString("lectureId") ?: return Result.failure()
        val dao=app.database.dao()
        val lecture=dao.lecture(lectureId) ?: return Result.success()
        val providerName=inputData.getString("provider") ?: return Result.failure()
        val language=inputData.getString("language") ?: "English"
        val count=inputData.getInt("count",10)
        try {
            require(lecture.status !in listOf("recording","paused","stopping")) { "Save the recording before generating notes." }
            val provider=AiProvider.create(providerName,app.settings.key(providerName), inputData.getString("model")!!)
            val stored=dao.audio(lectureId).filter { it.finalized && (it.durationMs > 0 || it.transcript.isNotBlank()) }
            val parts = if (stored.all { it.transcript.isBlank() || it.transcript == "[]" })
                stored.map { it.copy(transcript = "") } else stored
            var previous = ""
            val spoken = inputData.getString("spoken").orEmpty()
            val vocabulary = inputData.getString("vocabulary").orEmpty()
            check(parts.isNotEmpty()) { "This lecture has no audio. Record a lecture before generating notes." }
            setForeground(foreground("Preparing your lecture…"))
            val sources=TranscriptPipeline.collect(parts,beforePart={ index ->
                ensureActive()
                dao.status(lectureId,"processing","Transcribing section ${index+1} of ${parts.size}")
                setProgress(workDataOf("progress" to ((index*70)/parts.size)))
            },transcribe={ part ->
                    check(File(part.path).exists()) { "An audio section is missing. Your other saved content has been retained." }
                    // Do not upload completely silent PCM; this also prevents common transcription hallucinations.
                    provider.transcribe(part, LectureLanguages.speechPrompt(spoken, vocabulary, previous))
            },checkpoint={ part,segments -> dao.putAudio(part.copy(transcript=ContentCodec.speechJson(segments),transcriptionProvider=providerName)) },
                onContext = { previous = it })
            check(sources.isNotEmpty()) { "No speech was detected. Your audio is saved." }
            if (inputData.getBoolean("transcriptOnly", false)) {
                dao.status(lectureId, if (lecture.notes.isBlank()) "saved" else "ready", "Transcript saved. Check the wording before building your reviewer.")
                return Result.success()
            }
            check(sources.sumOf { it.text.length } >= 80) { "There is not enough clear speech to make study materials. Your audio is saved; try a clearer or longer recording." }
            dao.status(lectureId,"processing","Creating notes, reviewer and practice questions…")
            setForeground(foreground("Creating your study materials…"))
            // Keep the original sources. Per-20-segment summaries spent free quota and could lose evidence.
            check(sources.sumOf { it.text.length } <= 200000) { "This lecture exceeds one study set. Use the offline reviewer or paste a shorter selection." }
            val content=provider.notesAndReviewerAndQuiz(sources,language,count,lecture.title)
            ensureActive()
            check(!content.insufficient) { content.reason.ifBlank { "There is not enough clear educational content. Your transcript is saved." } }
            // Avoid overwriting user edits that occurred during the network job.
            app.database.withTransaction {
                check(dao.lecture(lectureId)?.contentRevision == lecture.contentRevision) { "Your notes changed while AI was processing. Your edits were kept; retry when you are ready to replace them." }
                dao.materials(lectureId,content.notesText(),content.reviewerText(),ContentCodec.quizJson(content.questions),providerName,language)
                if(content.reason.isNotBlank()) dao.status(lectureId,"ready",content.reason)
            }
            return Result.success()
        } catch(e: CancellationException) {
            withContext(NonCancellable) { if(dao.lecture(lectureId)!=null) dao.status(lectureId,if(lecture.notes.isBlank()) "saved" else "ready","AI processing cancelled. Completed transcript sections have been kept.") }
            throw e
        } catch(e: Exception) {
            dao.status(lectureId,"error", when(e) { is IllegalArgumentException -> e.message?.take(200) ?: "The provider returned invalid study content. Retry generation."; else -> e.message?.take(250) ?: "AI processing failed. Your audio is safe; retry when ready." })
            return Result.failure()
        }
    }
    private fun ensureActive() { if(isStopped) throw CancellationException("Stopped") }
    private fun foreground(message: String): ForegroundInfo {
        applicationContext.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("processing","AI processing",NotificationManager.IMPORTANCE_LOW))
        val cancel=WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)
        val notification=NotificationCompat.Builder(applicationContext,"processing").setSmallIcon(R.drawable.ic_notification).setContentTitle("LectureMind · Preparing study materials").setContentText(message).setOngoing(true).addAction(0,"Cancel",cancel).build()
        return if(Build.VERSION.SDK_INT>=29) ForegroundInfo(42,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(42,notification)
    }
    companion object {
        fun enqueue(context: Context, id: String, provider: String, model: String, language: String, count: Int, spoken: String, vocabulary: String, transcriptOnly: Boolean) {
            require(count in listOf(10,20,30))
            val request=OneTimeWorkRequestBuilder<StudyWorker>().setInputData(workDataOf("lectureId" to id,"provider" to provider,"model" to model,"language" to language,"count" to count,
                "spoken" to spoken, "vocabulary" to vocabulary.take(300), "transcriptOnly" to transcriptOnly))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).addTag("lecture-$id").build()
            WorkManager.getInstance(context).enqueueUniqueWork("lecture-$id",ExistingWorkPolicy.KEEP,request)
        }
    }
}
