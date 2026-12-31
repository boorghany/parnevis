package local.voice2text.windows

import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.Executors
import local.voice2text.core.WavRecorder

/**
 * Telegram's tinyasr (Apache-2.0), on-device speech recognition on the CPU. It runs in the helper process
 * `tinyasr-host.exe` (windows/native/tinyasr_host.c, see there why not a DLL), started on first use and kept, so the
 * model is loaded once. Every call runs on [thread]. The helper and the model files sit in the app's `app\tinyasr`
 * folder (jpackage copies its input there).
 */
object TinyAsr {
    private const val HOST = "tinyasr-host.exe"
    private const val MODEL = "fa.tzf"

    val thread = Executors.newSingleThreadExecutor { r -> Thread(r, "tinyasr").apply { isDaemon = true } }
    private var process: Process? = null
    private var toHost: OutputStream? = null
    private var fromHost: BufferedReader? = null

    /** Starts the helper and loads the model, unless it is already running. Call on [thread] only. */
    fun ensureStarted(log: (String) -> Unit) {
        if (process?.isAlive == true) return
        stop()
        val dir = directory() ?: throw IllegalStateException("tinyasr files not found (app\\tinyasr)")
        val start = System.nanoTime()
        val threads = threads()
        val p = ProcessBuilder(File(dir, HOST).path, threads.toString())
            .directory(dir)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        process = p
        toHost = p.outputStream.buffered(1 shl 16)
        fromHost = p.inputStream.bufferedReader(Charsets.UTF_8)
        val first = readReply()
        if (first != "OK") {
            stop()
            throw IllegalStateException("tinyasr could not load the model: ${first.removePrefix("ERR ")}")
        }
        log("tinyasr model loaded in ${(System.nanoTime() - start) / 1_000_000} ms, threads=$threads")
    }

    fun sessionNew(language: String) = check(request('N', language.toByteArray()))
    fun sessionPush(pcm: ByteArray): String = request('P', pcm)
    fun sessionFinish(): String = request('F', ByteArray(0))
    fun sessionFree() { if (process?.isAlive == true) runCatching { request('X', ByteArray(0)) } }

    /** Quitting: end the helper (it would also end by itself when our end of its input closes). */
    fun stop() {
        runCatching { toHost?.close() }
        process?.destroy()
        process = null
        toHost = null
        fromHost = null
    }

    private fun check(reply: String) {
        if (reply != "OK") throw IllegalStateException("tinyasr: ${reply.removePrefix("ERR ")}")
    }

    private fun request(command: Char, data: ByteArray): String {
        val out = toHost ?: throw IOException("tinyasr is not running")
        try {
            val n = data.size
            out.write(byteArrayOf(command.code.toByte(), n.toByte(), (n shr 8).toByte(), (n shr 16).toByte(), (n shr 24).toByte()))
            out.write(data)
            out.flush()
            return readReply()
        } catch (e: IOException) {
            stop() // started again by the next dictation
            throw IOException("the tinyasr helper stopped (${e.message})", e)
        }
    }

    private fun readReply(): String =
        fromHost?.readLine() ?: run {
            val code = process?.let { runCatching { it.waitFor(); it.exitValue() }.getOrNull() }
            stop()
            throw IOException("the tinyasr helper ended (exit code $code)")
        }

    /**
     * Physical cores, at most 4 (tinyasr's advice: more threads than fast cores slow it down). Java only knows logical
     * processors; with SMT that is twice the cores, so half of them.
     */
    private fun threads(): Int = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)

    /** `tinyasr` beside the app's jar (installed: `<app>\app\tinyasr`), else windows/build/native/tinyasr (development). */
    private fun directory(): File? {
        val candidates = mutableListOf<File>()
        val jar = runCatching { File(TinyAsr::class.java.protectionDomain.codeSource.location.toURI()) }.getOrNull()
        var dir = jar?.parentFile
        repeat(5) {
            val d = dir ?: return@repeat
            candidates += File(d, "tinyasr")
            candidates += File(d, "build/native/tinyasr")
            dir = d.parentFile
        }
        return candidates.firstOrNull { File(it, MODEL).isFile && File(it, HOST).isFile }
    }
}

/**
 * Dictation with tinyasr on the PC: the same interface the app used for Google's ContinuousRecognizer
 * (start / send / finish / cancel; interim, final and end callbacks), but the audio never leaves the computer.
 * Port of the Mac `TinyAsrRecognizer` and the Android one.
 *
 * One live session for the whole dictation. tinyasr's end-of-turn head ends a sentence at a pause and commits its
 * words ("commit" event → [onFinal]); the words still open come as "partial" (→ [onInterim]). It punctuates by
 * itself, so the app applies only the line-break / Enter commands (SpokenPunctuation marks = false).
 * Public methods may be called from any thread; callbacks arrive on [TinyAsr.thread].
 */
class TinyAsrRecognizer(language: String) {
    var onInterim: ((String) -> Unit)? = null
    var onFinal: ((String) -> Unit)? = null
    var onEnd: ((Throwable?) -> Unit)? = null
    var log: (String) -> Unit = {}
    var verbose = false
    /** Development mode: the dictation's audio is saved here (a WAV, as heard by the recognizer). */
    var recordingFile: File? = null

    /** The app's setting ("fa-IR"); tinyasr takes the plain code ("fa"). */
    private val language = language.substringBefore('-').lowercase()
    private var session = false
    private var done = false
    private var audioBytes = 0L
    private var busyNanos = 0L
    private var recorder: WavRecorder? = null

    fun start() = TinyAsr.thread.execute {
        if (done || session) return@execute
        recorder = recordingFile?.let { f -> runCatching { WavRecorder(f) }.onFailure { log("recording failed: $it") }.getOrNull() }
        try {
            TinyAsr.ensureStarted(log)
            TinyAsr.sessionNew(language)
            session = true
        } catch (e: Throwable) {
            log("tinyasr start failed: $e")
            end(e)
        }
    }

    /** 16 kHz / 16-bit little-endian / mono PCM. */
    fun send(pcm: ByteArray) = TinyAsr.thread.execute {
        if (done || !session) return@execute
        recorder?.append(pcm)
        val t = System.nanoTime()
        val events = try {
            TinyAsr.sessionPush(pcm)
        } catch (e: Exception) {
            log("tinyasr failed: $e")
            session = false
            end(e)
            return@execute
        }
        busyNanos += System.nanoTime() - t
        audioBytes += pcm.size
        handle(events)
    }

    /** No more audio: commit what is still open, then [onEnd]. */
    fun finish() = TinyAsr.thread.execute {
        if (done) return@execute
        if (session) {
            try {
                handle(TinyAsr.sessionFinish())
            } catch (e: Exception) {
                log("tinyasr failed: $e")
                session = false
                end(e)
                return@execute
            }
        }
        val seconds = audioBytes / 32_000.0
        log(
            "tinyasr done: %.1f s of audio, %.2f s of CPU (%.0fx realtime)".format(
                java.util.Locale.US, seconds, busyNanos / 1e9, if (busyNanos > 0) seconds * 1e9 / busyNanos else 0.0,
            ),
        )
        end(null)
    }

    fun cancel() = TinyAsr.thread.execute {
        if (done) return@execute
        done = true
        freeSession()
    }

    private fun end(error: Throwable?) {
        done = true
        freeSession()
        onEnd?.invoke(error)
    }

    private fun freeSession() {
        if (session) TinyAsr.sessionFree()
        session = false
        recorder?.close()
        recorder = null
    }

    private fun handle(json: String) {
        if (json.isEmpty() || json == "[]") return
        if (json.startsWith("ERR ")) { log("tinyasr: ${json.drop(4)}"); return }
        val events = Json.parse(json) as? List<*> ?: return
        for (e in events) {
            val event = e as? Map<*, *> ?: continue
            when (event["type"]) {
                "commit" -> {
                    val text = words(event["words"])
                    if (verbose) log("final: $text")
                    if (text.isNotBlank()) onFinal?.invoke(text)
                }
                "partial" -> {
                    val text = listOf(words(event["open"]), words(event["tail"])).filter { it.isNotBlank() }
                        .joinToString(" ").removeSuffix("...").trim()
                    if (verbose) log("interim: $text")
                    onInterim?.invoke(text)
                }
            }
        }
    }

    /** Joins tinyasr's words: a space between them, except before a word marked "join". */
    private fun words(value: Any?): String {
        val array = value as? List<*> ?: return ""
        val out = StringBuilder()
        for (item in array) {
            val w = item as? Map<*, *> ?: continue
            if (out.isNotEmpty() && w["join"] != true) out.append(' ')
            out.append(w["text"] as? String ?: "")
        }
        return out.toString().trim()
    }
}

/** A minimal JSON reader for tinyasr's events (objects → Map, arrays → List, numbers → Double). */
internal object Json {
    fun parse(s: String): Any? = Reader(s).run { value().also { skipSpace() } }

    private class Reader(val s: String) {
        var i = 0

        fun skipSpace() { while (i < s.length && s[i].isWhitespace()) i++ }

        fun value(): Any? {
            skipSpace()
            return when (val c = s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> { i += 4; true }
                'f' -> { i += 5; false }
                'n' -> { i += 4; null }
                else -> if (c == '-' || c.isDigit()) num() else throw IllegalArgumentException("bad JSON at $i")
            }
        }

        fun obj(): Map<String, Any?> {
            val m = LinkedHashMap<String, Any?>()
            i++
            skipSpace()
            if (s[i] == '}') { i++; return m }
            while (true) {
                skipSpace()
                val k = str()
                skipSpace()
                i++ // ':'
                m[k] = value()
                skipSpace()
                if (s[i++] == '}') return m
            }
        }

        fun arr(): List<Any?> {
            val l = ArrayList<Any?>()
            i++
            skipSpace()
            if (s[i] == ']') { i++; return l }
            while (true) {
                l += value()
                skipSpace()
                if (s[i++] == ']') return l
            }
        }

        fun str(): String {
            val b = StringBuilder()
            i++ // opening quote
            while (true) {
                val c = s[i++]
                when (c) {
                    '"' -> return b.toString()
                    '\\' -> when (val e = s[i++]) {
                        'n' -> b.append('\n'); 't' -> b.append('\t'); 'r' -> b.append('\r')
                        'b' -> b.append('\b'); 'f' -> b.append('\u000C')
                        'u' -> { b.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                        else -> b.append(e)
                    }
                    else -> b.append(c)
                }
            }
        }

        fun num(): Double {
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
            return s.substring(start, i).toDouble()
        }
    }
}
