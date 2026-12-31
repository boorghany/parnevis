package local.voice2text.persiandictation

import android.content.Context
import java.io.File
import java.util.concurrent.Executors

/**
 * Telegram's tinyasr (Apache-2.0), on-device speech recognition on the CPU: JNI calls and the loaded model.
 * Every call runs on [thread], the one thread pinned to the phone's big cores, so the model is loaded once and
 * stays loaded while the keyboard process lives.
 */
object TinyAsr {
    const val LANGUAGE = "fa"
    private const val MODEL = "fa.tzf"
    private const val VAD = "silero_vad.onnx"

    init { System.loadLibrary("tinyasr_jni") }

    @JvmStatic external fun pinToBigCores(): Int
    @JvmStatic external fun load(asrPath: String, vadPath: String, threads: Int): Long
    @JvmStatic external fun free(models: Long)
    @JvmStatic external fun sessionNew(models: Long, lang: String, beam: Int): Long
    @JvmStatic external fun sessionPush(session: Long, pcm: ByteArray, length: Int): String?
    @JvmStatic external fun sessionFinish(session: Long): String?
    @JvmStatic external fun sessionFree(session: Long)

    val thread = Executors.newSingleThreadExecutor { r -> Thread(r, "tinyasr").apply { isDaemon = true } }
    private var models = 0L

    /** The loaded model; loads it the first time (copying it out of the APK once). Call on [thread] only. */
    fun models(context: Context, log: (String) -> Unit): Long {
        if (models != 0L) return models
        val start = System.nanoTime()
        val dir = File(context.noBackupFilesDir, "tinyasr").apply { mkdirs() }
        val asr = extract(context, MODEL, dir)
        val vad = extract(context, VAD, dir)
        val big = pinToBigCores()
        models = load(asr.path, vad.path, if (big > 0) big else 1)
        log("tinyasr model loaded in ${(System.nanoTime() - start) / 1_000_000} ms, threads=${if (big > 0) big else 1}")
        return models
    }

    /** Copies an asset out of the APK unless the same size is already there (the APK's update time changes it). */
    private fun extract(context: Context, name: String, dir: File): File {
        val out = File(dir, name)
        val stamp = File(dir, "$name.stamp")
        val version = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString()
        if (out.exists() && stamp.exists() && stamp.readText() == version) return out
        val tmp = File(dir, "$name.tmp")
        context.assets.open("tinyasr/$name").use { input -> tmp.outputStream().use { input.copyTo(it, 1 shl 16) } }
        if (!tmp.renameTo(out)) throw IllegalStateException("could not save $name")
        stamp.writeText(version)
        return out
    }
}
