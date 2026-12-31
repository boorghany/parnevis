import CTinyAsr
import Foundation

/// Offline dictation with Telegram's tinyasr (Apache-2.0, INT4 Zipformer on the CPU): the same interface the app
/// used for Google's `ContinuousRecognizer` (start / send / finish / cancel; interim, final and end callbacks), but
/// the audio never leaves the Mac.
///
/// One live session per dictation. tinyasr's end-of-turn head ends a sentence at a pause and commits its words
/// ("commit" → `onFinal`); the words still open come as "partial" (→ `onInterim`). The model is loaded once and kept.
/// Public methods are called on the main thread; recognition runs on a serial queue; callbacks come on the main thread.
final class TinyAsrRecognizer {
    var onInterim: ((String) -> Void)?
    var onFinal: ((String) -> Void)?
    var onEnd: ((Error?) -> Void)?
    var log: (String) -> Void = { DiagnosticsLog.write($0) }
    var verbose = false

    private let language: String
    private var session: OpaquePointer?
    private var done = false
    private var audioBytes = 0
    private var busy: TimeInterval = 0
    /// The model's mark that ended the last sentence, held back (see `holdMark`).
    private var heldMark = ""

    /// `language`: the app's setting ("fa-IR"); tinyasr takes the plain code ("fa").
    init(language: String) {
        self.language = String(language.split(separator: "-").first ?? "fa").lowercased()
    }

    func start() {
        Self.queue.async { [self] in
            guard !done, session == nil else { return }
            do {
                let models = try Self.models(log: log)
                var err = [CChar](repeating: 0, count: 512)
                guard let s = tinyasr_session_new(models, language, nil, 0, 0, &err, err.count) else {
                    throw Self.error("tinyasr: " + String(cString: err))
                }
                session = s
            } catch {
                log("tinyasr start failed: \(error.localizedDescription)")
                end(error)
            }
        }
    }

    /// 16 kHz / 16-bit little-endian / mono PCM.
    func send(_ pcm: Data) {
        Self.queue.async { [self] in
            guard !done, let session else { return }
            let samples = pcm.withUnsafeBytes { raw in
                raw.bindMemory(to: Int16.self).map { Float(Int16(littleEndian: $0)) / 32768 }
            }
            let t = Date()
            let events = samples.withUnsafeBufferPointer { tinyasr_session_push(session, $0.baseAddress, $0.count) }
            let json = events.map { String(cString: $0) }
            busy += Date().timeIntervalSince(t)
            audioBytes += pcm.count
            handle(json)
        }
    }

    /// No more audio: commit what is still open, then `onEnd`.
    func finish() {
        Self.queue.async { [self] in
            guard !done else { return }
            if let session { handle(tinyasr_session_finish(session).map { String(cString: $0) }) }
            if !heldMark.isEmpty {
                let mark = heldMark
                heldMark = ""
                DispatchQueue.main.async { self.onFinal?(mark) }
            }
            let seconds = Double(audioBytes) / 32_000
            log(String(format: "tinyasr done: %.1f s of audio, %.2f s of CPU (%.0fx realtime)",
                       seconds, busy, busy > 0 ? seconds / busy : 0))
            end(nil)
        }
    }

    func cancel() {
        Self.queue.async { [self] in
            guard !done else { return }
            done = true
            freeSession()
        }
    }

    // MARK: Private (on `queue`)

    private func end(_ error: Error?) {
        done = true
        freeSession()
        DispatchQueue.main.async { self.onEnd?(error) }
    }

    private func freeSession() {
        if let session { tinyasr_session_free(session) }
        session = nil
    }

    private func handle(_ json: String?) {
        guard let json, json != "[]", let data = json.data(using: .utf8),
              let events = try? JSONSerialization.jsonObject(with: data) as? [[String: Any]] else { return }
        for e in events {
            switch e["type"] as? String {
            case "commit":
                let text = holdMark(Self.besideCommands(Self.words(e["words"])))
                if verbose { log("final: \(text)") }
                if !text.trimmingCharacters(in: .whitespaces).isEmpty {
                    DispatchQueue.main.async { self.onFinal?(text) }
                }
            case "partial":
                var text = [Self.words(e["open"]), Self.words(e["tail"])].filter { !$0.isEmpty }.joined(separator: " ")
                if text.hasSuffix("...") { text = String(text.dropLast(3)) }
                text = Self.besideCommands(text)
                if verbose { log("interim: \(text)") }
                DispatchQueue.main.async { self.onInterim?(text) }
            default:
                break
            }
        }
    }

    /// tinyasr ends a sentence at a pause with its own mark ("نشون نده؟"); if the user then says the command
    /// («علامت سوال») as the next sentence, both would be pasted ("؟؟"). So a sentence's final mark is held back and
    /// pasted at the start of the next sentence, unless that one starts with a spoken command; flushed at finish.
    private func holdMark(_ text: String) -> String {
        var t = text
        if !heldMark.isEmpty && t.range(of: Self.startsWithCommand, options: .regularExpression) == nil {
            t = heldMark + " " + t
        }
        if let r = t.range(of: "\\s*[.؟?!،,]+$", options: .regularExpression) {
            heldMark = t[r].trimmingCharacters(in: .whitespaces)
            t = String(t[..<r.lowerBound])
        } else {
            heldMark = ""
        }
        return t
    }

    private static let startsWithCommand =
        "^\\s*(" + commands.map { $0.replacingOccurrences(of: " ", with: "\\s+") }.joined(separator: "|") +
        ")(?![\\p{L}\\p{M}\\u200C])"

    /// Joins tinyasr's words: a space between them, except before a word marked "join".
    private static func words(_ value: Any?) -> String {
        guard let array = value as? [[String: Any]] else { return "" }
        var out = ""
        for w in array {
            if !out.isEmpty && (w["join"] as? Bool) != true { out += " " }
            out += w["text"] as? String ?? ""
        }
        return out.trimmingCharacters(in: .whitespaces)
    }

    /// Spoken punctuation commands (see SpokenPunctuation), longer first.
    private static let commands = ["پاراگراف بعد", "پاراگراف بد", "علامت سوال", "علامت سؤال", "علامت تعجب", "خط بعد",
                                   "خط بد", "پرانتز باز", "پرانتز بسته", "دو نقطه", "دونقطه", "نقطه", "ویرگول", "اینتر"]
    private static let besideCommand = try! NSRegularExpression(pattern:
        "[،,.؟?!:؛]*\\s*(?<![\\p{L}\\p{M}\\u200C])(" +
        commands.map { $0.replacingOccurrences(of: " ", with: "\\s+") }.joined(separator: "|") +
        ")(?![\\p{L}\\p{M}\\u200C])\\s*[،,.؟?!:؛]*")

    /// tinyasr punctuates on its own, so "… دیکتیشن، علامت سوال، الان …" would become "…دیکتیشن،؟، الان".
    /// Where the user said a punctuation command, the model's own marks next to it are dropped.
    static func besideCommands(_ text: String) -> String {
        let range = NSRange(text.startIndex..., in: text)
        let replaced = besideCommand.stringByReplacingMatches(in: text, range: range, withTemplate: " $1 ")
        return replaced.replacingOccurrences(of: " {2,}", with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespaces)
    }

    // MARK: The model, shared

    private static let queue = DispatchQueue(label: "tinyasr", qos: .userInitiated)
    private static var loaded: OpaquePointer?

    private static func models(log: (String) -> Void) throws -> OpaquePointer {
        if let loaded { return loaded }
        guard let dir = modelsDirectory() else { throw error("tinyasr model not found (vendor/tinyasr/models)") }
        let start = Date()
        var err = [CChar](repeating: 0, count: 512)
        guard let m = tinyasr_load_file(dir.appendingPathComponent("fa.tzf").path,
                                        dir.appendingPathComponent("silero_vad.onnx").path, &err, err.count) else {
            throw error("tinyasr: " + String(cString: err))
        }
        let threads = performanceCores()
        if threads > 1 { tinyasr_set_threads(m, UInt32(threads)) }
        log(String(format: "tinyasr model loaded in %.0f ms, threads=%d", Date().timeIntervalSince(start) * 1000, threads))
        loaded = m
        return m
    }

    /// The app bundle's Resources/tinyasr, else vendor/tinyasr/models above the executable (`swift run`, --transcribe).
    private static func modelsDirectory() -> URL? {
        var candidates: [URL] = []
        if let res = Bundle.main.resourceURL { candidates.append(res.appendingPathComponent("tinyasr")) }
        var dir = URL(fileURLWithPath: CommandLine.arguments[0]).resolvingSymlinksInPath().deletingLastPathComponent()
        for _ in 0..<6 {
            candidates.append(dir.appendingPathComponent("vendor/tinyasr/models"))
            dir.deleteLastPathComponent()
        }
        return candidates.first { FileManager.default.fileExists(atPath: $0.appendingPathComponent("fa.tzf").path) }
    }

    /// The performance cores (tinyasr's advice: the fastest cluster only).
    private static func performanceCores() -> Int {
        var n: Int32 = 0
        var size = MemoryLayout<Int32>.size
        if sysctlbyname("hw.perflevel0.physicalcpu", &n, &size, nil, 0) == 0, n > 0 { return Int(min(n, 4)) }
        return 1
    }

    private static func error(_ message: String) -> NSError {
        NSError(domain: "tinyasr", code: 1, userInfo: [NSLocalizedDescriptionKey: message])
    }
}
