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
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.theory.codec.ScoreDocumentCodec
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionConfig
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionPipeline
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionStage
import com.hujiayucc.fretlogic.core.transcribe.cache.FileRawTranscriptionCache
import com.hujiayucc.fretlogic.core.transcribe.decode.MediaCodecAudioDecoder
import com.hujiayucc.fretlogic.core.transcribe.inference.BasicPitchOnnxTranscriber
import com.hujiayucc.fretlogic.core.transcribe.mapping.ViterbiTabMapper
import com.hujiayucc.fretlogic.core.transcribe.postprocess.DefaultGuitarNoteCleaner
import com.hujiayucc.fretlogic.core.transcribe.rhythm.DefaultRhythmQuantizer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class AudioTranscribeWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val audioUri = inputData.getString(KEY_AUDIO_URI) ?: return Result.failure()
        val configJson = inputData.getString(KEY_CONFIG_JSON) ?: return Result.failure()
        val tuningId = inputData.getString(KEY_TUNING_ID) ?: "STANDARD"
        val config = Json.decodeFromString<TranscriptionConfig>(configJson)

        setForeground(createForegroundInfo(0))

        val transcriber = BasicPitchOnnxTranscriber(applicationContext)
        val cacheDir = File(applicationContext.cacheDir, "transcribe_raw")
        val draftDir = File(applicationContext.cacheDir, "transcribe_drafts").apply { mkdirs() }

        val pipeline = TranscriptionPipeline(
            decoder = MediaCodecAudioDecoder(applicationContext),
            transcriber = transcriber,
            cleaner = DefaultGuitarNoteCleaner(),
            quantizer = DefaultRhythmQuantizer(),
            tabMapper = ViterbiTabMapper(),
            cache = FileRawTranscriptionCache(cacheDir)
        )

        var outputData: Data? = null
        var failureMessage: String? = null

        try {
            pipeline.transcribe(audioUri, config).collect { stage ->
                when (stage) {
                    is TranscriptionStage.Decoding -> reportProgress(STAGE_DECODING, (stage.progress * 25f).toInt())
                    is TranscriptionStage.Separating -> reportProgress(STAGE_SEPARATING, 25 + (stage.progress * 25f).toInt())
                    is TranscriptionStage.Transcribing -> reportProgress(STAGE_TRANSCRIBING, 50 + (stage.progress * 40f).toInt())
                    TranscriptionStage.QuantizingAndMapping -> reportProgress(STAGE_MAPPING, 92)
                    is TranscriptionStage.Completed -> {
                        val res = stage.result
                        val encoded = ScoreDocumentCodec.encodeTablature(
                            tab = res.score,
                            tuningId = tuningId,
                            openMidiNotes = config.tuningMidi,
                            capo = config.capoFret,
                            bpm = res.score.bpm
                        )
                        val draftFile = File(draftDir, "${res.raw.cacheId}.fretlogic.json")
                        draftFile.writeText(encoded)
                        outputData = workDataOf(
                            KEY_DRAFT_FILE_PATH to draftFile.absolutePath,
                            KEY_CACHE_ID to res.raw.cacheId
                        )
                    }
                    is TranscriptionStage.Failed -> {
                        failureMessage = stage.error.message ?: stage.error::class.java.simpleName
                    }
                }
            }
        } finally {
            transcriber.close()
        }

        return when {
            outputData != null -> Result.success(outputData!!)
            else -> Result.failure(workDataOf(KEY_ERROR_MESSAGE to (failureMessage ?: "Unknown error")))
        }
    }

    private suspend fun reportProgress(stageName: String, percent: Int) {
        setProgress(workDataOf(KEY_STAGE to stageName, KEY_PROGRESS to percent))
        setForeground(createForegroundInfo(percent))
    }

    private fun createForegroundInfo(percent: Int): ForegroundInfo {
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            applicationContext.getString(R.string.transcribe_notification_channel),
            NotificationManager.IMPORTANCE_LOW
        )
        nm.createNotificationChannel(channel)

        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(applicationContext.getString(R.string.transcribe_notification_title))
            .setProgress(100, percent, percent == 0)
            .setOngoing(true)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val KEY_AUDIO_URI = "audio_uri"
        const val KEY_CONFIG_JSON = "config_json"
        const val KEY_TUNING_ID = "tuning_id"
        const val KEY_STAGE = "stage"
        const val KEY_PROGRESS = "progress"
        const val KEY_DRAFT_FILE_PATH = "draft_file_path"
        const val KEY_CACHE_ID = "cache_id"
        const val KEY_ERROR_MESSAGE = "error_message"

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
