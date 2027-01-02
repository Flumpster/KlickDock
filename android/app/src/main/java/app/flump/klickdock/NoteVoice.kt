package app.flump.klickdock

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Base64
import org.json.JSONObject
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * A recording for a note, as a small m4a. From Android 13 the same sound also goes to the device's speech recogniser, which
 * writes down what is said. When there is none, or it gives up, the recording simply goes on without words.
 * secret: for a private note. Then only a recogniser that works on the device itself is used, never one that may send the sound away.
 * tell gets what the library page's __rec is given: {l: how loud, 0 to 1}, {t: the words so far}, {words:false}, {err:..} and at the end {b: the file, d: seconds, text}.
 */
class NoteVoice(private val act: Activity, private val secret: Boolean, private val tell: (String) -> Unit) {
    private val rate = 16000
    private val most = 40 * 60   // seconds, which stays under the 10 MB a note's file may have
    private val main = Handler(Looper.getMainLooper())
    private val out = File(act.cacheDir, "note-voice-" + System.nanoTime() + ".m4a")
    private var mic: AudioRecord? = null
    private var thread: Thread? = null
    @Volatile private var running = false
    @Volatile private var keep = false
    private var gone = false

    /** Whether the words are being written down too. */
    var hears = false
        private set

    @SuppressLint("MissingPermission")   // asked for just before
    fun start(): Boolean {
        val least = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (least <= 0) return false
        val r = try { AudioRecord(MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(least * 2, rate)) } catch (e: Exception) { return false }
        if (r.state != AudioRecord.STATE_INITIALIZED) { r.release(); return false }
        try { r.startRecording() } catch (e: Exception) { r.release(); return false }
        if (r.recordingState != AudioRecord.RECORDSTATE_RECORDING) { r.release(); return false }
        mic = r
        running = true
        if (Build.VERSION.SDK_INT >= 33) hears = try { listen() } catch (e: Exception) { false }
        thread = Thread({ record(r) }, "note-voice").also { it.start() }
        return true
    }

    fun stop(keepIt: Boolean) {
        if (gone) return
        gone = true
        keep = keepIt
        running = false
        if (!keepIt) quiet()
    }

    // ---------- the recording ----------

    private fun record(r: AudioRecord) {
        var secs = 0.0
        var failed = false
        var codec: MediaCodec? = null
        var mux: MediaMuxer? = null
        try {
            val f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 1)
            f.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            f.setInteger(MediaFormat.KEY_BIT_RATE, 32000)
            f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 8192)
            val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            codec = c
            c.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            c.start()
            val m = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            mux = m
            val info = MediaCodec.BufferInfo()
            var track = -1
            var sent = 0L   // samples
            // takes out what is ready. At the end it waits for the last of it
            fun drain(end: Boolean) {
                var idle = 0
                while (true) {
                    val i = c.dequeueOutputBuffer(info, if (end) 10000L else 0L)
                    if (i == MediaCodec.INFO_TRY_AGAIN_LATER) { if (!end || ++idle > 100) return; continue }
                    if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track = m.addTrack(c.outputFormat); m.start(); continue }
                    if (i < 0) continue
                    val b = c.getOutputBuffer(i)
                    if (b != null && info.size > 0 && track >= 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) m.writeSampleData(track, b, info)
                    c.releaseOutputBuffer(i, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
            fun feed(a: ByteArray, n: Int, end: Boolean) {
                var at = 0
                while (at < n || end) {
                    val i = c.dequeueInputBuffer(10000L)
                    if (i < 0) { drain(false); continue }
                    val b = c.getInputBuffer(i) ?: continue
                    b.clear()
                    val k = minOf(n - at, b.remaining())
                    b.put(a, at, k)
                    c.queueInputBuffer(i, 0, k, sent * 1000000L / rate, if (end) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                    sent += k / 2
                    at += k
                    if (end) return
                }
            }
            val buf = ByteArray(rate / 10 * 2)   // a tenth of a second
            while (running) {
                var n = 0
                while (n < buf.size && running) {
                    val k = r.read(buf, n, buf.size - n)
                    if (k <= 0) { if (k < 0) running = false; break }
                    n += k
                }
                n -= n % 2
                if (n == 0) continue
                var sum = 0.0
                var i = 0
                while (i < n) { val v = (buf[i + 1].toInt() shl 8) or (buf[i].toInt() and 255); sum += v.toDouble() * v; i += 2 }
                val loud = (Math.sqrt(sum / (n / 2)) / 32768 * 6).coerceIn(0.0, 1.0)
                say(JSONObject().put("l", Math.round(loud * 100) / 100.0))
                feed(buf, n, false)
                drain(false)
                sound?.offer(buf.copyOf(n))   // dropped when the recogniser can't keep up
                if (sent / rate >= most) { keep = true; running = false }
            }
            feed(ByteArray(0), 0, true)
            drain(true)
            secs = sent.toDouble() / rate
        } catch (e: Exception) { failed = true }
        try { r.stop() } catch (e: Exception) { }
        r.release()
        try { codec?.stop() } catch (e: Exception) { }
        try { codec?.release() } catch (e: Exception) { }
        try { mux?.stop() } catch (e: Exception) { failed = true }
        try { mux?.release() } catch (e: Exception) { }
        mic = null
        sound?.offer(END)
        if (!keep && !failed && gone) { out.delete(); return }
        main.post { lastWords { finish(secs, failed) } }
    }

    private fun finish(secs: Double, failed: Boolean) {
        val bytes = try { if (failed) null else out.readBytes() } catch (e: Exception) { null }
        out.delete()
        quiet()
        gone = true
        if (bytes == null || bytes.isEmpty()) { say(JSONObject().put("err", "The recording couldn’t be saved")); return }
        say(JSONObject().put("b", Base64.encodeToString(bytes, Base64.NO_WRAP)).put("d", secs).put("text", words()))
    }

    private fun say(j: JSONObject) { tell(j.toString()) }

    // ---------- the words ----------

    private val END = ByteArray(0)
    @Volatile private var sound: LinkedBlockingQueue<ByteArray>? = null
    private var rec: SpeechRecognizer? = null
    private var pipe: Array<ParcelFileDescriptor>? = null
    private val sure = StringBuilder()
    private var maybe = ""
    private var tries = 0
    private var ended = false            // the recogniser has said all it is going to say
    private var waiting: (() -> Unit)? = null

    private fun words(): String = (sure.toString() + " " + maybe).trim().replace(Regex("\\s+"), " ")

    @androidx.annotation.RequiresApi(33)
    private fun listen(): Boolean {
        val own = SpeechRecognizer.isOnDeviceRecognitionAvailable(act)
        if (secret && !own || !own && !SpeechRecognizer.isRecognitionAvailable(act)) return false
        val r = if (secret) SpeechRecognizer.createOnDeviceSpeechRecognizer(act) else SpeechRecognizer.createSpeechRecognizer(act)
        val p = ParcelFileDescriptor.createPipe()
        val q = LinkedBlockingQueue<ByteArray>(300)
        rec = r; pipe = p; sound = q; ended = false
        r.setRecognitionListener(Ear(r))
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, java.util.Locale.getDefault().toLanguageTag())
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, act.packageName)
        i.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, p[0])
        i.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
        i.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
        i.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, rate)
        i.putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)   // it goes on until the sound ends
        i.putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY)
        r.startListening(i)
        Thread({
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(p[1]).use { o ->
                    while (true) {
                        val b = q.poll(3, TimeUnit.SECONDS)
                        if (b == null) { if (!running) break else continue }
                        if (b === END) break
                        o.write(b)
                    }
                }
            } catch (e: Exception) { }   // the recogniser has let go of it
        }, "note-words").start()
        return true
    }

    private fun show() { val t = words(); if (t.isNotEmpty()) say(JSONObject().put("t", t)) }

    private fun heard(b: Bundle?) {
        val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim() ?: ""
        if (t.isNotEmpty()) sure.append(if (sure.isEmpty()) "" else " ").append(t)
        maybe = ""
        show()
    }

    private inner class Ear(private val me: SpeechRecognizer) : RecognitionListener {
        private val on get() = rec === me
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
        override fun onPartialResults(partialResults: Bundle?) {
            if (!on) return
            maybe = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim() ?: ""
            show()
        }
        override fun onSegmentResults(segmentResults: Bundle) { if (on) heard(segmentResults) }
        override fun onEndOfSegmentedSession() { if (on) over(true) }
        // one that doesn't know sessions stops after a sentence, so it is started again
        override fun onResults(results: Bundle?) { if (on) { heard(results); tries = 0; over(true) } }
        override fun onError(error: Int) {
            if (!on) return
            if (maybe.isNotEmpty()) { sure.append(if (sure.isEmpty()) "" else " ").append(maybe); maybe = "" }
            over(error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
        }
    }

    private fun over(more: Boolean) {
        quiet()
        ended = true
        if (running && more && tries++ < 20 && Build.VERSION.SDK_INT >= 33 && try { listen() } catch (e: Exception) { false }) return
        if (running) { hears = false; say(JSONObject().put("words", false)) }
        waiting?.let { waiting = null; it() }
    }

    /** Gives the recogniser a moment for the last words once the sound has ended. */
    private fun lastWords(then: () -> Unit) {
        if (rec == null || ended) { then(); return }
        var did = false
        val go = { if (!did) { did = true; waiting = null; then() } }
        waiting = go
        main.postDelayed({ go() }, 3000)
    }

    private fun quiet() {
        val r = rec; rec = null
        sound?.let { it.clear(); it.offer(END) }
        sound = null
        try { r?.cancel(); r?.destroy() } catch (e: Exception) { }
        try { pipe?.get(0)?.close() } catch (e: Exception) { }
        pipe = null
    }
}
