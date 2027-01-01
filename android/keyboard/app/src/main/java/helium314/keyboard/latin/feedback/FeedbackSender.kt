// SPDX-License-Identifier: GPL-3.0-only
// Parnevis: posts one feedback item to the feedback collector (plain HttpURLConnection, no extra library).
package helium314.keyboard.latin.feedback

import android.os.Build
import helium314.keyboard.latin.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object FeedbackSender {
    enum class Kind(val wire: String) { BUG("bug"), IDEA("idea"), OTHER("other") }

    sealed interface Result {
        data object Ok : Result
        data class Http(val code: Int) : Result
        data class Failed(val error: Throwable) : Result
    }

    const val MAX_MESSAGE = 4000
    private const val TIMEOUT_MS = 20_000
    private const val ORIGIN = "https://parnevis.boorghany.ir"

    /** Always https://parnevis.boorghany.ir/feedback/v1/feedback, except in test builds (see build.gradle.kts). */
    private val endpoint: String get() = BuildConfig.FEEDBACK_URL

    /** The collector's bot check: [formMs] = milliseconds from opening the form to tapping send. */
    fun body(kind: Kind, message: String, email: String?, formMs: Long): String = JSONObject().apply {
        put("kind", kind.wire)
        put("message", message)
        if (!email.isNullOrBlank()) put("userEmail", email)
        put("appVersion", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        put("locale", "fa")
        put("meta", JSONObject().apply {
            put("platform", "android")
            put("android", Build.VERSION.RELEASE)
            put("sdk", Build.VERSION.SDK_INT)
            put("device", "${Build.MANUFACTURER} ${Build.MODEL}")
        })
        put("form", JSONObject().apply { put("ms", formMs) })
    }.toString()

    suspend fun send(kind: Kind, message: String, email: String?, formMs: Long): Result = withContext(Dispatchers.IO) {
        val bytes = body(kind, message.take(MAX_MESSAGE), email, formMs).toByteArray(Charsets.UTF_8)
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                doOutput = true
                useCaches = false
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Origin", ORIGIN) // the collector quarantines posts without it
                setFixedLengthStreamingMode(bytes.size)
            }
            connection.outputStream.use { it.write(bytes) }
            val code = connection.responseCode
            runCatching { (if (code < 400) connection.inputStream else connection.errorStream)?.use { it.readBytes() } }
            if (code in 200..299) Result.Ok else Result.Http(code)
        } catch (e: Exception) {
            Result.Failed(e)
        } finally {
            connection?.disconnect()
        }
    }
}
