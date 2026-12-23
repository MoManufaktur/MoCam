package com.momanufaktur.mocam

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.sqrt

/**
 * Tonquelle wählen: Handy, Bluetooth (HFP/SCO, z. B. Razer Seiren BT), USB/Kabel.
 *
 * Bluetooth-Mikrofone laufen über den SCO-Kanal, den die App selbst öffnen muss. CameraX nimmt mit der
 * Quelle CAMCORDER auf, die Android nie auf Bluetooth legt – deshalb wird der Ton in diesen Fällen von
 * [ExtAudioRecorder] (AudioRecord, Quelle MIC/VOICE_COMMUNICATION, bevorzugtes Gerät) als WAV mitgeschnitten
 * und in der Nachbearbeitung unter das Video gelegt.
 */
class MicRouter(private val ctx: Context) {
    private val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val main = Handler(Looper.getMainLooper())

    fun inputs(): List<AudioDeviceInfo> = am.getDevices(AudioManager.GET_DEVICES_INPUTS).toList()

    fun btInput(): AudioDeviceInfo? = inputs().firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }

    private fun isBtType(t: Int) = t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
        t == 26 /* TYPE_BLE_HEADSET */ || t == 27 /* TYPE_BLE_SPEAKER */

    /**
     * Irgendein Bluetooth-Audiogerät ist verbunden. Manche Geräte (z. B. Huawei) melden den Sprachkanal (SCO)
     * erst, wenn er geöffnet ist – deshalb zählen auch A2DP und das verbundene Headset-Profil.
     */
    fun btAvailable(): Boolean = btInput() != null ||
        am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { isBtType(it.type) } ||
        am.getDevices(AudioManager.GET_DEVICES_INPUTS).any { isBtType(it.type) } ||
        headsetProfileConnected() == true

    /** Bluetooth-Headset-Profil (HFP) verbunden? null = unbekannt (keine Berechtigung). */
    @SuppressLint("MissingPermission")
    fun headsetProfileConnected(): Boolean? = try {
        @Suppress("DEPRECATION")
        val a = android.bluetooth.BluetoothAdapter.getDefaultAdapter()
        a?.getProfileConnectionState(android.bluetooth.BluetoothProfile.HEADSET) == android.bluetooth.BluetoothProfile.STATE_CONNECTED
    } catch (e: SecurityException) { null } catch (e: Exception) { null }

    /** Kurzer Zustand für das Protokoll (alle 2 s während Test/Aufnahme). */
    @Suppress("DEPRECATION")
    fun stateLine(level: Float, routed: AudioDeviceInfo?): String =
        "Pegel ${(level * 100).toInt()} % · über ${routed?.productName} (Typ ${routed?.type}) · SCO an=${am.isBluetoothScoOn} · Modus=${am.mode}"

    /** Alles, was Android meldet – zum Abfotografieren, wenn etwas nicht klappt. */
    @Suppress("DEPRECATION")
    fun diagnose(): String {
        fun t(d: AudioDeviceInfo) = "${typeName(d.type)} „${d.productName}“"
        val ins = inputs().joinToString("\n  ") { t(it) }
        val outs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).joinToString("\n  ") { t(it) }
        val hfp = when (headsetProfileConnected()) { true -> "verbunden"; false -> "nicht verbunden"; null -> "unbekannt" }
        return "Eingänge:\n  $ins\nAusgänge:\n  $outs\nHeadset-Profil (HFP): $hfp\n" +
            "SCO außerhalb von Anrufen möglich: ${am.isBluetoothScoAvailableOffCall}\nAndroid ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n" +
            "Protokoll:\n" + events()
    }

    private fun typeName(t: Int) = when (t) {
        AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Handy-Mikro"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Lautsprecher"
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "Hörmuschel"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "BT-Sprache (SCO)"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "BT-Musik (A2DP)"
        26 -> "BT LE Headset"; 27 -> "BT LE Lautsprecher"
        AudioDeviceInfo.TYPE_USB_DEVICE -> "USB"; AudioDeviceInfo.TYPE_USB_HEADSET -> "USB-Headset"
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Kabel-Headset"; AudioDeviceInfo.TYPE_TELEPHONY -> "Telefonie"
        else -> "Typ $t"
    }

    fun usbInput(): AudioDeviceInfo? = inputs().firstOrNull {
        it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET
    }

    fun builtinInput(): AudioDeviceInfo? = inputs().firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }

    /** Gerätename des Bluetooth-Mikrofons (z. B. „Razer Seiren BT“). */
    fun btName(): String {
        val n = btInput()?.productName?.toString()?.takeIf { it.isNotBlank() }
            ?: am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { isBtType(it.type) }?.productName?.toString()
        return n?.takeIf { it.isNotBlank() } ?: "Bluetooth"
    }

    fun nameOf(d: AudioDeviceInfo?): String = when (d?.type) {
        null -> "?"
        AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Handy-Mikrofon"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> d.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Bluetooth"
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET ->
            d.productName?.toString()?.takeIf { it.isNotBlank() } ?: "USB-Mikrofon"
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Kabel-Mikrofon"
        else -> d.productName?.toString() ?: "Mikrofon"
    }

    // ---------------- Protokoll (für die Diagnose) ----------------
    companion object {
        const val TAG = "MoCamMic"
        private val events = ArrayDeque<String>()
        private val fmt = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.GERMANY)
        fun log(msg: String) {
            Log.i(TAG, msg)
            synchronized(events) {
                events.addLast(fmt.format(java.util.Date()) + "  " + msg)
                while (events.size > 40) events.removeFirst()
            }
        }
        fun events(): String = synchronized(events) { if (events.isEmpty()) "–" else events.joinToString("\n") }
    }

    // ---------------- Bluetooth-Kanal (SCO) ----------------

    @Volatile var btConnected = false; private set
    private var prevMode = AudioManager.MODE_NORMAL
    private var scoReceiver: BroadcastReceiver? = null
    private var commListener: Any? = null
    private var timeout: Runnable? = null
    private var active = false
    /** Bluetooth während der Aufnahme weg (oder wieder da). */
    var onBtLost: (() -> Unit)? = null

    /**
     * SCO-Kanal öffnen und warten, bis er steht. [done] kommt auf dem Hauptthread:
     * true = verbunden, false = nach [timeoutMs] nicht verbunden (Kanal ist dann wieder zu).
     */
    @Suppress("DEPRECATION")
    @SuppressLint("NewApi")
    fun connectBt(timeoutMs: Long = 5000, done: (Boolean) -> Unit) {
        release()
        active = true
        btConnected = false
        prevMode = am.mode
        var answered = false
        fun answer(ok: Boolean) {
            if (answered) return
            answered = true
            timeout?.let { main.removeCallbacks(it) }
            if (!ok) release()
            done(ok)
        }
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                val dev = am.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == 26 }
                if (dev == null) { answer(false); return }
                val l = AudioManager.OnCommunicationDeviceChangedListener { d ->
                    val on = d?.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || d?.type == 26
                    log("Kommunikationsgerät: ${d?.productName} (Typ ${d?.type})")
                    if (on) { btConnected = true; answer(true) }
                    else if (btConnected) { btConnected = false; onBtLost?.invoke() }
                }
                am.addOnCommunicationDeviceChangedListener(ctx.mainExecutor, l)
                commListener = l
                am.mode = AudioManager.MODE_IN_COMMUNICATION
                if (!am.setCommunicationDevice(dev)) { answer(false); return }
                if (am.communicationDevice?.type == dev.type) { btConnected = true; answer(true) }
            } else {
                val r = object : BroadcastReceiver() {
                    override fun onReceive(c: Context, i: Intent) {
                        val st = i.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, -1)
                        log("SCO-Status: " + when (st) { 1 -> "verbunden"; 0 -> "getrennt"; 2 -> "verbindet …"; else -> "Fehler ($st)" })
                        when (st) {
                            AudioManager.SCO_AUDIO_STATE_CONNECTED -> { btConnected = true; answer(true) }
                            AudioManager.SCO_AUDIO_STATE_DISCONNECTED -> if (btConnected) {
                                btConnected = false; onBtLost?.invoke()
                            }
                        }
                    }
                }
                ctx.registerReceiver(r, IntentFilter(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED))
                scoReceiver = r
                am.mode = AudioManager.MODE_IN_COMMUNICATION
                log("Verbinde Bluetooth (SCO), offCall=${am.isBluetoothScoAvailableOffCall}")
                am.startBluetoothSco()
                am.isBluetoothScoOn = true
                // Schon verbunden (z. B. noch offen)? Dann kommt evtl. kein neues Ereignis
                if (am.isBluetoothScoOn && btInput() != null && Build.VERSION.SDK_INT >= 23) {
                    main.postDelayed({ if (!btConnected && btInput() != null) { btConnected = true; answer(true) } }, 1500)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "SCO", e)
            answer(false)
            return
        }
        val t = Runnable { if (!btConnected) log("Keine Verbindung nach ${timeoutMs / 1000} s"); answer(btConnected) }
        timeout = t
        main.postDelayed(t, timeoutMs)
        startWatchdog()
    }

    /**
     * Wächter: Setzt eine andere App (z. B. eine Streaming-App) den Audiomodus zurück oder schaltet den
     * Bluetooth-Kanal ab, holt MoCam ihn zurück und schreibt es ins Protokoll.
     */
    private val watchdog = object : Runnable {
        @Suppress("DEPRECATION")
        override fun run() {
            if (!active) return
            try {
                if (am.mode != AudioManager.MODE_IN_COMMUNICATION) {
                    log("Audiomodus wurde von außen auf ${am.mode} gesetzt – zurückgeholt")
                    am.mode = AudioManager.MODE_IN_COMMUNICATION
                }
                if (Build.VERSION.SDK_INT < 31 && btConnected && !am.isBluetoothScoOn) {
                    log("Bluetooth-Kanal wurde von außen abgeschaltet – neu geöffnet")
                    am.startBluetoothSco(); am.isBluetoothScoOn = true
                }
            } catch (e: Exception) { log("Wächter: ${e.message}") }
            main.postDelayed(this, 1000)
        }
    }

    private fun startWatchdog() { main.removeCallbacks(watchdog); main.postDelayed(watchdog, 1000) }

    /** Kanal schließen, Modus zurücksetzen, Empfänger abmelden – sonst hängt die Tonausgabe am Headset. */
    @Suppress("DEPRECATION")
    @SuppressLint("NewApi")
    fun release() {
        timeout?.let { main.removeCallbacks(it) }
        timeout = null
        main.removeCallbacks(watchdog)
        if (!active) return
        log("Bluetooth-Kanal freigegeben")
        active = false
        btConnected = false
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                (commListener as? AudioManager.OnCommunicationDeviceChangedListener)?.let {
                    am.removeOnCommunicationDeviceChangedListener(it)
                }
                am.clearCommunicationDevice()
            } else {
                am.isBluetoothScoOn = false
                am.stopBluetoothSco()
            }
        } catch (e: Exception) { Log.w(TAG, "SCO aus", e) }
        commListener = null
        scoReceiver?.let { try { ctx.unregisterReceiver(it) } catch (_: Exception) { } }
        scoReceiver = null
        try { am.mode = prevMode } catch (_: Exception) { }
    }

}

/**
 * Nimmt Ton mit AudioRecord als WAV (PCM 16 bit, mono) auf – für Bluetooth oder ein bestimmtes Mikrofon.
 * Merkt sich, wann das erste Sample ankam, damit es später zum Video passt. Pausen werden ausgelassen.
 */
class ExtAudioRecorder(
    private val device: AudioDeviceInfo?,
    private val bluetooth: Boolean,
    val file: File
) {
    @Volatile var level = 0f; private set
    @Volatile var paused = false
    /** Tatsächlich genutztes Gerät (nach dem Start). */
    @Volatile var routed: AudioDeviceInfo? = null; private set
    var onRouted: ((AudioDeviceInfo?) -> Unit)? = null
    var sampleRate = 0; private set
    /** System.nanoTime() des ersten aufgenommenen Samples */
    @Volatile var firstSampleNs = 0L; private set
    /** Monitor ohne Datei (Pegel testen) */
    var monitorOnly = false

    private var rec: AudioRecord? = null
    private var thread: Thread? = null
    @Volatile private var running = false
    private var bytes = 0L

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        val rates = if (bluetooth) intArrayOf(16000, 8000, 48000) else intArrayOf(48000, 44100, 16000)
        // Im Kommunikationsmodus legt Android VOICE_COMMUNICATION zuverlässig auf Bluetooth, MIC nicht auf jedem Gerät
        val sources = if (bluetooth) intArrayOf(MediaRecorder.AudioSource.VOICE_COMMUNICATION, MediaRecorder.AudioSource.MIC)
            else intArrayOf(MediaRecorder.AudioSource.MIC, MediaRecorder.AudioSource.CAMCORDER)
        var src = 0
        loop@ for (s0 in sources) for (sr in rates) {
            val min = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (min <= 0) continue
            val r = try {
                AudioRecord(s0, sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min * 4, sr / 5 * 2))
            } catch (e: Exception) { null } ?: continue
            if (r.state != AudioRecord.STATE_INITIALIZED) { r.release(); continue }
            device?.let { try { r.preferredDevice = it } catch (_: Exception) { } }
            try { r.startRecording() } catch (e: Exception) { r.release(); continue }
            if (r.recordingState != AudioRecord.RECORDSTATE_RECORDING) { r.release(); continue }
            rec = r; sampleRate = sr; src = s0
            break@loop
        }
        val r = rec ?: return false
        r.addOnRoutingChangedListener({ ar ->
            routed = ar.routedDevice
            MicRouter.log("Aufnahme läuft über: ${routed?.productName} (Typ ${routed?.type})")
            // Bluetooth gewählt, aber Android hat auf das Handy umgelegt: zurückfordern
            if (bluetooth && routed?.type != AudioDeviceInfo.TYPE_BLUETOOTH_SCO && device != null) {
                try { ar.preferredDevice = null; ar.preferredDevice = device } catch (_: Exception) { }
            }
            onRouted?.invoke(routed)
        }, Handler(Looper.getMainLooper()))
        routed = r.routedDevice
        MicRouter.log("Aufnahme gestartet: Quelle ${if (src == MediaRecorder.AudioSource.VOICE_COMMUNICATION) "VOICE_COMM" else "MIC/CAM"}, " +
            "$sampleRate Hz, über ${routed?.productName} (Typ ${routed?.type})")
        running = true
        thread = Thread({ loop(r) }, "MoCamExtAudio").apply { start() }
        return true
    }

    private fun loop(r: AudioRecord) {
        val raf = if (monitorOnly) null else RandomAccessFile(file, "rw").apply { setLength(0); write(ByteArray(44)) }
        val buf = ShortArray(sampleRate / 50)
        val bb = ByteArray(buf.size * 2)
        try {
            while (running) {
                val n = r.read(buf, 0, buf.size)
                if (n <= 0) continue
                if (firstSampleNs == 0L) firstSampleNs = System.nanoTime() - n * 1_000_000_000L / sampleRate
                var sum = 0.0
                for (i in 0 until n) { val v = buf[i] / 32768.0; sum += v * v }
                level = (sqrt(sum / n) * 3.2).toFloat().coerceIn(0f, 1f)
                if (raf == null || paused) continue
                for (i in 0 until n) { bb[2 * i] = (buf[i].toInt() and 0xff).toByte(); bb[2 * i + 1] = (buf[i].toInt() shr 8).toByte() }
                raf.write(bb, 0, n * 2)
                bytes += n * 2
            }
        } catch (e: Exception) {
            Log.e(MicRouter.TAG, "Aufnahme", e)
        } finally {
            raf?.let { writeHeader(it, bytes, sampleRate); it.close() }
        }
    }

    fun stop() {
        running = false
        try { rec?.stop() } catch (_: Exception) { }
        thread?.join(1500)
        try { rec?.release() } catch (_: Exception) { }
        rec = null
    }

    companion object {
        fun writeHeader(raf: RandomAccessFile, data: Long, sr: Int) {
            fun le32(v: Long) = byteArrayOf((v and 0xff).toByte(), (v shr 8 and 0xff).toByte(), (v shr 16 and 0xff).toByte(), (v shr 24 and 0xff).toByte())
            fun le16(v: Int) = byteArrayOf((v and 0xff).toByte(), (v shr 8 and 0xff).toByte())
            raf.seek(0)
            raf.write("RIFF".toByteArray()); raf.write(le32(36 + data)); raf.write("WAVEfmt ".toByteArray())
            raf.write(le32(16)); raf.write(le16(1)); raf.write(le16(1)); raf.write(le32(sr.toLong()))
            raf.write(le32(sr * 2L)); raf.write(le16(2)); raf.write(le16(16))
            raf.write("data".toByteArray()); raf.write(le32(data))
        }

        /**
         * WAV zum Video ausrichten: [shiftMs] > 0 schneidet vorne ab (Ton beginnt vor dem Bild),
         * < 0 setzt Stille davor. Ergebnis ist eine neue Datei.
         */
        fun align(src: File, sr: Int, shiftMs: Long, out: File): Boolean {
            if (!src.exists() || src.length() <= 44) return false
            val shiftBytes = (shiftMs * sr / 1000L) * 2
            RandomAccessFile(src, "r").use { ins ->
                val data = ins.length() - 44
                RandomAccessFile(out, "rw").use { o ->
                    o.setLength(0); o.write(ByteArray(44))
                    var written = 0L
                    if (shiftBytes < 0) {
                        val z = ByteArray(4096); var left = -shiftBytes
                        while (left > 0) { val k = minOf(left, z.size.toLong()).toInt(); o.write(z, 0, k); left -= k; written += k }
                        ins.seek(44)
                    } else ins.seek(44 + minOf(shiftBytes, data))
                    val buf = ByteArray(65536)
                    while (true) { val k = ins.read(buf); if (k <= 0) break; o.write(buf, 0, k); written += k }
                    writeHeader(o, written, sr)
                }
            }
            return true
        }
    }
}
