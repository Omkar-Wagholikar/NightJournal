package com.example.nightjournal.ai

import android.content.Context
import android.util.Log
import com.example.nightjournal.utils.AiPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

object ModelDownloadManager {

    private const val TAG = "ModelDownloadManager"

    data class Progress(
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val error: Throwable? = null
    ) {
        val fraction: Float
            get() = if (totalBytes > 0) (bytesDownloaded.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
        val isDone: Boolean
            get() = error == null && totalBytes > 0 && bytesDownloaded >= totalBytes
        val mbDownloaded: String
            get() = "%.1f MB".format(bytesDownloaded / 1_048_576f)
        val mbTotal: String
            get() = "%.0f MB".format(totalBytes / 1_048_576f)
    }

    /**
     * Downloads [model] to [Context.filesDir]. Emits [Progress] updates.
     * Pass [hfToken] to authenticate with HuggingFace for gated models.
     * A temp file is used during download; on completion it is renamed to the final filename.
     * Cleans up the temp file on cancellation or error.
     */
    fun downloadModel(
        context: Context,
        model: AiPreferences.ModelDef,
        hfToken: String? = null
    ): Flow<Progress> = flow {
        val url = if (hfToken != null && model.hfTokenUrl != null) model.hfTokenUrl
                  else requireNotNull(model.downloadUrl ?: model.hfTokenUrl) {
                      "No download URL for ${model.displayName}"
                  }
        val dest = File(context.filesDir, model.filename)
        val temp = File(context.filesDir, "${model.filename}.tmp")

        Log.d(TAG, "Starting download of ${model.displayName} → ${dest.absolutePath}")

        try {
            Log.d(TAG, "Requesting URL: $url  auth=${if (hfToken != null) "Bearer ***" else "none"}")
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 15_000
            conn.readTimeout = 60_000
            conn.instanceFollowRedirects = true
            if (hfToken != null) {
                conn.setRequestProperty("Authorization", "Bearer $hfToken")
            }
            conn.connect()

            val code = conn.responseCode
            if (code == 401 || code == 403) {
                throw java.io.IOException(
                    if (hfToken != null)
                        "HuggingFace token rejected (HTTP $code). Check the token has 'read' access to this model."
                    else
                        "This model requires a HuggingFace token. Add your token in the AI Model section and try again."
                )
            }
            if (code !in 200..299) {
                Log.d(TAG, "The code is: $hfToken");
                throw java.io.IOException("HTTP $code from ${url.substringAfter("://").substringBefore('/')}")
            }

            val total = conn.contentLengthLong
            var downloaded = 0L

            conn.inputStream.use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        output.write(buffer, 0, read)
                        downloaded += read
                        emit(Progress(downloaded, total))
                    }
                }
            }

            temp.renameTo(dest)
            Log.d(TAG, "Download complete: ${dest.length()} bytes")
            emit(Progress(downloaded, downloaded)) // final 100%
        } catch (e: CancellationException) {
            temp.delete()
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Download failed", e)
            temp.delete()
            emit(Progress(0L, 0L, error = e))
        }
    }.flowOn(Dispatchers.IO)
}
