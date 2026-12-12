package com.winzone.companion.capture

import com.winzone.companion.data.auth.SessionStore
import com.winzone.companion.util.Constants
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.rpc
import io.github.jan.supabase.storage.storage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import timber.log.Timber
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class VideoUploadManager @Inject constructor(
    private val supabase: SupabaseClient,
    private val sessionStore: SessionStore,
    private val captureController: CaptureController
) {
    private val uploadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun uploadMatchVideo(matchId: String, file: File, durationMs: Long) {
        captureController.updateRecordingState(RecordingState.Uploading)

        uploadScope.launch {
            try {
                val userId = sessionStore.currentSession.value?.userId ?: "unknown"
                val storagePath = "$matchId/${userId}_${System.currentTimeMillis()}.mp4"
                val bytes = file.readBytes()

                Timber.i("Uploading match video (%d bytes) to %s/%s", bytes.size, Constants.MATCH_VIDEOS_BUCKET, storagePath)
                supabase.storage.from(Constants.MATCH_VIDEOS_BUCKET).upload(
                    path = storagePath,
                    data = bytes,
                    upsert = true
                )

                registerRecordingInDatabase(
                    matchId = matchId,
                    userId = userId,
                    storagePath = storagePath,
                    fileSizeBytes = bytes.size.toLong(),
                    durationMs = durationMs
                )

                captureController.updateRecordingState(RecordingState.Uploaded(storagePath))
                Timber.i("Match video uploaded and registered: %s", storagePath)

                if (file.exists()) {
                    file.delete()
                }
            } catch (e: Exception) {
                Timber.e(e, "Failed to upload match video for match %s", matchId)
                captureController.updateRecordingState(
                    RecordingState.UploadFailed(e.message ?: "Video upload failed")
                )
            }
        }
    }

    private suspend fun registerRecordingInDatabase(
        matchId: String,
        userId: String,
        storagePath: String,
        fileSizeBytes: Long,
        durationMs: Long
    ) {
        val rpcParams = buildJsonObject {
            put("p_match_id", matchId)
            put("p_storage_path", storagePath)
            put("p_bucket", Constants.MATCH_VIDEOS_BUCKET)
            put("p_file_size_bytes", fileSizeBytes)
            put("p_duration_ms", durationMs)
        }

        try {
            supabase.postgrest.rpc("register_match_recording", rpcParams)
        } catch (rpcError: Exception) {
            Timber.w(rpcError, "register_match_recording RPC failed, falling back to match_recordings table insert")
            val row = buildJsonObject {
                put("match_id", matchId)
                put("user_id", userId)
                put("bucket", Constants.MATCH_VIDEOS_BUCKET)
                put("storage_path", storagePath)
                put("file_size_bytes", fileSizeBytes)
                put("duration_ms", durationMs)
                put("status", "uploaded")
            }
            supabase.postgrest["match_recordings"].insert(row)
        }
    }
}
