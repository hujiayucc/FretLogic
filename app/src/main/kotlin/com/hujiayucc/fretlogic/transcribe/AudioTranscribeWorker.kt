package com.hujiayucc.fretlogic.transcribe

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.theory.codec.ScoreDocumentCodec
import com.hujiayucc.fretlogic.core.theory.codec.TablatureDraftMetadata
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionConfig
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionEditHistory
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionStage
import com.hujiayucc.fretlogic.core.transcribe.decode.AudioTooLongException
import com.hujiayucc.fretlogic.core.transcribe.inference.BasicPitchOnnxTranscriber
import java.io.File
import java.util.UUID
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class AudioTranscribeWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo = createForegroundInfo(0)

    override suspend fun doWork(): Result {
        val audioUri = inputData.getString(KEY_AUDIO_URI) ?: return Result.failure()
        val configJson = inputData.getString(KEY_CONFIG_JSON) ?: return Result.failure()
        val tuningId = inputData.getString(KEY_TUNING_ID) ?: "STANDARD"
        val config = Json.decodeFromString<TranscriptionConfig>(configJson)

        setForeground(createForegroundInfo(0))

        val transcriber = BasicPitchOnnxTranscriber(applicationContext)
        val separator = TranscribePipelineFactory.createSeparator(applicationContext)
        val draftDir = TranscribePipelineFactory.draftsDir(applicationContext).apply { mkdirs() }
        val pipeline = TranscribePipelineFactory.createFullWorkerPipeline(
            context = applicationContext,
            transcriber = transcriber,
            separator = separator
        )
        val separatingEnabled = config.enableStemSeparation && separator.isModelAvailable()

        var outputData: Data? = null
        var failureMessage: String? = null
        var failureCode: String? = null
        var failureDurationSec: Double? = null
        var failureMaxDurationSec: Double? = null

        try {
            pipeline.transcribe(audioUri, config).collect { stage ->
                when (stage) {
                    is TranscriptionStage.Decoding -> {
                        val endPct = if (separatingEnabled) 15f else 25f
                        reportProgress(STAGE_DECODING, (stage.progress * endPct).toInt())
                    }
                    is TranscriptionStage.Separating -> {
                        reportProgress(STAGE_SEPARATING, 15 + (stage.progress * 40f).toInt())
                    }
                    is TranscriptionStage.Transcribing -> {
                        val basePct = if (separatingEnabled) 55 else 25
                        val spanPct = if (separatingEnabled) 37f else 67f
                        reportProgress(STAGE_TRANSCRIBING, basePct + (stage.progress * spanPct).toInt())
                    }
                    TranscriptionStage.QuantizingAndMapping -> reportProgress(STAGE_MAPPING, 94)
                    is TranscriptionStage.Completed -> {
                        val res = stage.result
                        val effectiveConfig = if (config.gridOffsetSec == 0.0) {
                            config.copy(gridOffsetSec = res.raw.suggestedOffsetSec)
                        } else {
                            config
                        }
                        val editHistoryId = UUID.randomUUID().toString()
                        val hasHistory = try {
                            TranscribePipelineFactory.createEditHistoryStore(applicationContext).save(
                                res.raw.cacheId, editHistoryId,
                                TranscriptionEditHistory(config = effectiveConfig, score = res.score, origins = res.origins)
                            )
                            true
                        } catch (_: java.io.IOException) {
                            false
                        }
                        val encoded = ScoreDocumentCodec.encodeTablature(
                            tab = res.score,
                            tuningId = tuningId,
                            openMidiNotes = effectiveConfig.tuningMidi,
                            capo = effectiveConfig.capoFret,
                            bpm = res.score.bpm,
                            draftMetadata = TablatureDraftMetadata(
                                isAiDraft = true,
                                sourceAudioUri = audioUri,
                                transcribeCacheId = res.raw.cacheId,
                                transcribeEditHistoryId = editHistoryId.takeIf { hasHistory }
                            )
                        )
                        val draftFile = File(draftDir, "${res.raw.cacheId}.fretlogic.json")
                        draftFile.writeText(encoded)
                        outputData = workDataOf(
                            KEY_DRAFT_FILE_PATH to draftFile.absolutePath,
                            KEY_CACHE_ID to res.raw.cacheId,
                            KEY_EDIT_HISTORY_ID to editHistoryId.takeIf { hasHistory }.orEmpty(),
                            KEY_CONFIG_JSON to Json.encodeToString(effectiveConfig)
                        )
                    }
                    is TranscriptionStage.Failed -> {
                        val err = stage.error
                        failureMessage = err.message ?: err::class.java.simpleName
                        if (err is AudioTooLongException) {
                            failureCode = ERROR_CODE_AUDIO_TOO_LONG
                            failureDurationSec = err.durationSec
                            failureMaxDurationSec = err.maxDurationSec
                        }
                    }
                }
            }
        } finally {
            transcriber.close()
            separator.close()
        }

        return when {
            outputData != null -> Result.success(outputData)
            failureCode == ERROR_CODE_AUDIO_TOO_LONG -> Result.failure(
                workDataOf(
                    KEY_ERROR_MESSAGE to (failureMessage ?: "Audio too long"),
                    KEY_ERROR_CODE to ERROR_CODE_AUDIO_TOO_LONG,
                    KEY_AUDIO_DURATION_SEC to (failureDurationSec ?: 0.0),
                    KEY_MAX_DURATION_SEC to (failureMaxDurationSec ?: 600.0)
                )
            )
            else -> Result.failure(workDataOf(KEY_ERROR_MESSAGE to (failureMessage ?: "Unknown error")))
        }
    }

    private suspend fun reportProgress(stageName: String, percent: Int) {
        val clamped = percent.coerceIn(0, 100)
        setProgress(workDataOf(KEY_STAGE to stageName, KEY_PROGRESS to clamped))
        setForeground(createForegroundInfo(clamped))
    }

    private fun createForegroundInfo(percent: Int): ForegroundInfo {
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            applicationContext.getString(R.string.transcribe_notification_channel),
            NotificationManager.IMPORTANCE_LOW
        )
        nm.createNotificationChannel(channel)

        val cancelIntent = WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(applicationContext.getString(R.string.transcribe_notification_title))
            .setProgress(100, percent, percent == 0)
            .setOngoing(true)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                applicationContext.getString(R.string.transcribe_cancel),
                cancelIntent
            )
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "fretlogic_offline_audio_transcribe"
        const val KEY_AUDIO_URI = "audio_uri"
        const val KEY_CONFIG_JSON = "config_json"
        const val KEY_TUNING_ID = "tuning_id"
        const val KEY_STAGE = "stage"
        const val KEY_PROGRESS = "progress"
        const val KEY_DRAFT_FILE_PATH = "draft_file_path"
        const val KEY_CACHE_ID = "cache_id"
        const val KEY_EDIT_HISTORY_ID = "edit_history_id"
        const val KEY_ERROR_MESSAGE = "error_message"
        const val KEY_ERROR_CODE = "error_code"
        const val KEY_AUDIO_DURATION_SEC = "audio_duration_sec"
        const val KEY_MAX_DURATION_SEC = "max_duration_sec"
        const val ERROR_CODE_AUDIO_TOO_LONG = "audio_too_long"

        const val STAGE_DECODING = "decoding"
        const val STAGE_SEPARATING = "separating"
        const val STAGE_TRANSCRIBING = "transcribing"
        const val STAGE_MAPPING = "mapping"

        private const val CHANNEL_ID = "fretlogic_transcribe"
        private const val NOTIFICATION_ID = 4102

        fun buildInput(audioUri: String, tuningId: String, config: TranscriptionConfig): Data = workDataOf(
            KEY_AUDIO_URI to audioUri,
            KEY_TUNING_ID to tuningId,
            KEY_CONFIG_JSON to Json.encodeToString(config)
        )
    }
}
