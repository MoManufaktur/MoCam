package com.momanufaktur.mocam

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.util.Log
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.channels.FileChannel
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Wo ein Objekt im Gesicht sitzt. */
enum class Anchor(val label: String) {
    EYES("Augen"), HEAD("Kopf"), HAIR("Haar seitlich"), NOSE("Nase"), MOUTH("Über dem Mund"),
    LIPS("Mund"), CHEEK("Wange"), CHIN("Kinn"), EARS("Ohren"), NECK("Hals"), ABOVE("Über dem Kopf")
}

/**
 * Ein Objekt aus der Sammlung. [width] = Breite relativ zur Gesichtsbreite,
 * [px]/[py] = Punkt im Bild (0..1), der auf dem Ankerpunkt sitzt.
 */
data class StickerDef(
    val id: String, val name: String, val asset: String?, val file: String?,
    val anchor: Anchor, val width: Float, val px: Float, val py: Float, val group: Int
)

/** Ein aktives Objekt mit eigener Größe, Verschiebung und Auslöser. */
data class FaceItem(
    val id: String, var scale: Float = 1f, var dx: Float = 0f, var dy: Float = 0f, var trigger: Int = 0
)

data class BubbleCfg(
    var on: Boolean = false, var text: String = "Moin!", var side: Int = 0,
    var size: Float = 1f, var dy: Float = 0f, var trigger: Int = 0
)

/**
 * Gesichts-Effekte: MediaPipe Face Landmarker (468 Punkte + Mimik) und 2D-Objekte, die an
 * Augen, Kopf, Nase, Mund … verankert werden. Läuft auf dem kleinen aufrechten Bild, das auch die
 * Hintergrund-Erkennung nutzt; die Objekte werden in eine Ebene im selben Koordinatensystem gezeichnet,
 * die der Shader wie die Personen-Maske über das Bild legt (Vorschau und Video).
 */
object Faces {
    private const val TAG = "MoCam"
    private const val MODEL_URL =
        "https://storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/latest/face_landmarker.task"

    val TRIGGERS = listOf("Immer", "😊 Lächeln", "😮 Mund auf", "🤨 Brauen hoch", "😉 Zwinkern")
    private const val HOLD_MS = 2000L

    /** Gruppen-Index = StickerDef.group: 0 gezeichnet, 1 Emoji, 2 Feiertage, 3 eigene */
    val GROUPS = listOf("✏️ Gezeichnet", "😀 Emoji", "🎉 Feiertage", "📁 Eigene")
    const val GROUP_OWN = 3

    private val BUILTIN: List<StickerDef> = listOf(
        d("sunglasses", "Sonnenbrille", Anchor.EYES, 1.05f, .5f, .45f),
        d("aviator", "Pilotenbrille", Anchor.EYES, 1.05f, .5f, .42f),
        d("nerd", "Nerd-Brille", Anchor.EYES, 1.05f, .5f, .55f),
        d("heartglasses", "Herzbrille", Anchor.EYES, 1.1f, .5f, .45f),
        d("eyepatch", "Augenklappe", Anchor.EYES, 1.15f, .5f, .45f),
        d("basecap", "Basecap", Anchor.HEAD, 1.25f, .5f, .70f),
        d("fedora", "Hut", Anchor.HEAD, 1.55f, .5f, .83f),
        d("tophat", "Zylinder", Anchor.HEAD, 1.15f, .5f, .85f),
        d("crown", "Krone", Anchor.HEAD, .95f, .5f, .9f),
        d("hardhat", "Bauhelm", Anchor.HEAD, 1.35f, .5f, .8f),
        d("mustache", "Schnurrbart", Anchor.MOUTH, .62f, .5f, .4f),
        d("beard", "Vollbart", Anchor.LIPS, 1.05f, .5f, .33f),
        d("clownnose", "Clownsnase", Anchor.NOSE, .26f, .5f, .5f),
        e("1f576", "🕶 Sonnenbrille", Anchor.EYES, 1.15f, .5f, .5f),
        e("1f453", "👓 Brille", Anchor.EYES, 1.15f, .5f, .5f),
        e("1f97d", "🥽 Schutzbrille", Anchor.EYES, 1.25f, .5f, .52f),
        e("1f3a9", "🎩 Zylinder", Anchor.HEAD, 1.3f, .5f, .78f),
        e("1f9e2", "🧢 Cap", Anchor.HEAD, 1.4f, .45f, .72f),
        e("1f452", "👒 Sonnenhut", Anchor.HEAD, 1.6f, .5f, .72f),
        e("1f451", "👑 Krone", Anchor.HEAD, 1.0f, .5f, .85f),
        e("1f393", "🎓 Doktorhut", Anchor.HEAD, 1.4f, .5f, .62f),
        e("26d1", "⛑ Helm", Anchor.HEAD, 1.35f, .5f, .72f),
        e("1fa96", "🪖 Stahlhelm", Anchor.HEAD, 1.45f, .5f, .7f),
        e("1f380", "🎀 Schleife", Anchor.HAIR, .5f, .5f, .5f),
        e("1f338", "🌸 Blüte", Anchor.HAIR, .4f, .5f, .5f),
        e("1f43d", "🐽 Schweinenase", Anchor.NOSE, .42f, .5f, .5f),
        e("1f48b", "💋 Kuss", Anchor.CHEEK, .32f, .5f, .5f),
        e("1f496", "💖 Herz", Anchor.ABOVE, .45f, .5f, .5f),
        e("1f525", "🔥 Feuer", Anchor.ABOVE, .5f, .5f, .7f),
        e("1f4a1", "💡 Idee", Anchor.ABOVE, .45f, .5f, .6f),
        e("2b50", "⭐ Stern", Anchor.ABOVE, .4f, .5f, .5f),
        e("1f3a7", "🎧 Kopfhörer", Anchor.EARS, 1.45f, .5f, .7f),
        e("1f9e3", "🧣 Schal", Anchor.NECK, 1.15f, .5f, .25f),
        // ---- Feiertage ----
        h("partyhat", "Partyhut", Anchor.HEAD, .9f, .5f, .967f),
        h("nyglasses", "Silvesterbrille", Anchor.EYES, 1.2f, .5f, .62f),
        h("partyhorn", "Tröte", Anchor.LIPS, .95f, .06f, .5f),
        h("santahat", "Weihnachtsmütze", Anchor.HEAD, 1.35f, .5f, .79f),
        h("antlers", "Rentiergeweih", Anchor.HEAD, 1.5f, .5f, .864f),
        h("mitre", "Nikolaus-Mitra", Anchor.HEAD, .95f, .5f, .926f),
        h("whitebeard", "Rauschebart", Anchor.LIPS, 1.2f, .5f, .26f),
        h("bunnyears", "Hasenohren", Anchor.HEAD, 1.2f, .5f, .888f),
        h("bunnynose", "Hasennase", Anchor.NOSE, .75f, .5f, .35f),
        h("witchhat", "Hexenhut", Anchor.HEAD, 1.7f, .5f, .84f),
        h("vampire", "Vampirzähne", Anchor.LIPS, .45f, .5f, .4f),
        h("devilhorns", "Teufelshörner", Anchor.HEAD, 1.15f, .5f, .833f),
        h("heartbopper", "Herzchen-Haarreif", Anchor.HEAD, 1.15f, .5f, .887f),
        h("venetian", "Venezianische Maske", Anchor.EYES, 1.3f, .5f, .5f),
        he("1f389", "🎉 Konfetti", Anchor.ABOVE, .5f), he("1f388", "🎈 Ballon", Anchor.HAIR, .45f),
        he("1f382", "🎂 Torte", Anchor.ABOVE, .5f), he("1f381", "🎁 Geschenk", Anchor.ABOVE, .45f),
        he("1f942", "🥂 Sekt", Anchor.ABOVE, .45f), he("1f384", "🎄 Tanne", Anchor.HAIR, .45f),
        he("1f514", "🔔 Glocke", Anchor.HAIR, .4f), he("2744", "❄ Flocke", Anchor.HAIR, .35f),
        he("1f385", "🎅 Weihnachtsmann", Anchor.ABOVE, .5f), he("1f98c", "🦌 Rentier", Anchor.ABOVE, .5f),
        he("1f423", "🐣 Küken", Anchor.HAIR, .4f), he("1f95a", "🥚 Ei", Anchor.ABOVE, .35f),
        he("1f430", "🐰 Hase", Anchor.ABOVE, .5f), he("1f498", "💘 Amor-Herz", Anchor.ABOVE, .45f),
        he("1f383", "🎃 Kürbis", Anchor.ABOVE, .5f), he("1f987", "🦇 Fledermaus", Anchor.HAIR, .45f),
        he("1f47b", "👻 Geist", Anchor.ABOVE, .5f), he("1f3ad", "🎭 Masken", Anchor.HAIR, .45f),
        he("1fa85", "🪅 Piñata", Anchor.ABOVE, .5f), he("1f973", "🥳 Party", Anchor.ABOVE, .5f)
    )

    private fun h(n: String, name: String, a: Anchor, w: Float, px: Float, py: Float) =
        StickerDef("d_$n", name, "face/drawn/$n.png", null, a, w, px, py, 2)
    private fun he(c: String, name: String, a: Anchor, w: Float) =
        StickerDef("e_$c", name, "face/emoji/$c.png", null, a, w, .5f, .5f, 2)

    /** Kommendes Jahr (ab Juli schon das nächste) – für Silvester-Brille und Neujahrs-Gruß. */
    fun partyYear(): Int {
        val c = java.util.Calendar.getInstance()
        return c.get(java.util.Calendar.YEAR) + if (c.get(java.util.Calendar.MONTH) >= 6) 1 else 0
    }

    /** Silvesterbrille: Jahreszahl wird zur Laufzeit in Gold darübergeschrieben. */
    private fun withYear(base: Bitmap): Bitmap {
        val out = base.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(out)
        val y = partyYear().toString()
        val sz = out.height * 0.4f
        val shader = android.graphics.LinearGradient(0f, out.height * 0.05f, 0f, out.height * 0.42f,
            intArrayOf(Color.rgb(255, 241, 168), Color.rgb(245, 192, 51), Color.rgb(185, 120, 27)), null,
            android.graphics.Shader.TileMode.CLAMP)
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = sz; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD
            style = Paint.Style.STROKE; strokeWidth = sz * 0.05f; color = Color.rgb(138, 90, 16)
        }
        val fill = Paint(stroke).apply { style = Paint.Style.FILL; this.shader = shader }
        c.drawText(y, out.width / 2f, out.height * 0.39f, stroke)
        c.drawText(y, out.width / 2f, out.height * 0.39f, fill)
        return out
    }

    private fun d(n: String, name: String, a: Anchor, w: Float, px: Float, py: Float) =
        StickerDef("d_$n", name, "face/drawn/$n.png", null, a, w, px, py, 0)
    private fun e(c: String, name: String, a: Anchor, w: Float, px: Float, py: Float) =
        StickerDef("e_$c", name, "face/emoji/$c.png", null, a, w, px, py, 1)

    // ---------------- Zustand (von der Activity gesetzt) ----------------

    private lateinit var appCtx: Context
    @Volatile var items: List<FaceItem> = emptyList()
    @Volatile var bubble = BubbleCfg()
    @Volatile var own: List<StickerDef> = emptyList()

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
        val p = appCtx.getSharedPreferences("mocam", Context.MODE_PRIVATE)
        rotK[0] = p.getInt("faceRotB", 0); rotK[1] = p.getInt("faceRotF", 3)
    }

    /**
     * Drehung (Vierteldrehungen im Uhrzeigersinn) vom Erkennungsbild ins aufrechte Bild, je Kamera
     * (0 = Rück, 1 = Front). Wird automatisch am Gesicht gelernt (Augen oben, Mund unten).
     */
    private val rotK = intArrayOf(0, 3)
    fun rotFor(front: Boolean) = rotK[if (front) 1 else 0]
    private var rotVote = 0
    private var rotVotes = 0

    private fun learnRotation(cam: Int, extra: Int) {
        if (extra == 0) { rotVotes = 0; return }
        if (extra == rotVote) rotVotes++ else { rotVote = extra; rotVotes = 1 }
        if (rotVotes >= 3) {
            rotK[cam] = (rotK[cam] + extra) % 4
            rotVotes = 0
            smooth.fill(null)
            if (::appCtx.isInitialized) appCtx.getSharedPreferences("mocam", Context.MODE_PRIVATE).edit()
                .putInt(if (cam == 1) "faceRotF" else "faceRotB", rotK[cam]).apply()
        }
    }

    /** Wie viele Vierteldrehungen fehlen noch, damit „Augen → Mund“ nach unten zeigt? */
    private fun missingTurns(g: Geo): Int {
        val p = g.pts
        val l = p[33] ?: return 0; val r = p[263] ?: return 0; val m = p[13] ?: return 0
        val dx = m[0] - (l[0] + r[0]) / 2f; val dy = m[1] - (l[1] + r[1]) / 2f
        return if (abs(dy) >= abs(dx)) { if (dy > 0) 0 else 2 } else { if (dx > 0) 1 else 3 }
    }

    fun catalog(): List<StickerDef> = BUILTIN + own
    fun def(id: String): StickerDef? = catalog().firstOrNull { it.id == id }

    // ---------------- Modell ----------------

    private fun modelFile(ctx: Context) = File(ctx.filesDir, "face/face_landmarker.task").apply { parentFile?.mkdirs() }
    fun modelReady(ctx: Context) = modelFile(ctx).length() > 1_000_000L
    fun downloadModel(ctx: Context, onProgress: (Int) -> Unit) =
        Subtitles.download(MODEL_URL, modelFile(ctx), 1_000_000L, onProgress)

    private val exec = Executors.newSingleThreadExecutor()
    @Volatile private var lm: FaceLandmarker? = null
    private var lmFailed = false

    private fun landmarker(): FaceLandmarker? {
        lm?.let { return it }
        if (lmFailed || !::appCtx.isInitialized || !modelReady(appCtx)) return null
        return try {
            val buf = java.io.FileInputStream(modelFile(appCtx)).channel.use {
                it.map(FileChannel.MapMode.READ_ONLY, 0, it.size())
            }
            val opts = FaceLandmarker.FaceLandmarkerOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetBuffer(buf).build())
                .setRunningMode(RunningMode.IMAGE)
                .setNumFaces(2)
                .setOutputFaceBlendshapes(true)
                .setMinFaceDetectionConfidence(0.5f)
                .setMinFacePresenceConfidence(0.5f)
                .build()
            FaceLandmarker.createFromOptions(appCtx, opts).also { lm = it }
        } catch (e: Throwable) {
            Log.w(TAG, "FaceLandmarker-Start", e); lmFailed = true; null
        }
    }

    fun resetModel() { exec.execute { try { lm?.close() } catch (_: Throwable) {}; lm = null; lmFailed = false } }

    // ---------------- Bilder ----------------

    private val bmpCache = HashMap<String, Bitmap?>()

    fun bitmap(def: StickerDef): Bitmap? = synchronized(bmpCache) {
        bmpCache.getOrPut(def.id) {
            try {
                if (def.asset != null) appCtx.assets.open(def.asset).use { BitmapFactory.decodeStream(it) }
                    ?.let { if (def.id == "d_nyglasses") withYear(it) else it }
                else def.file?.let { BitmapFactory.decodeFile(it) }
            } catch (e: Exception) { null }
        }
    }

    fun forget(id: String) = synchronized(bmpCache) { bmpCache.remove(id) }

    fun ownDir(ctx: Context) = File(ctx.filesDir, "stickers").apply { mkdirs() }

    // ---------------- Speichern / Laden (JSON in den Einstellungen) ----------------

    fun itemsToJson(l: List<FaceItem>): String = JSONArray().apply {
        l.forEach { put(JSONObject().put("id", it.id).put("s", it.scale.toDouble()).put("dx", it.dx.toDouble())
            .put("dy", it.dy.toDouble()).put("t", it.trigger)) }
    }.toString()

    fun itemsFromJson(s: String): List<FaceItem> = try {
        val a = JSONArray(s)
        (0 until a.length()).map { i -> a.getJSONObject(i).let {
            FaceItem(it.getString("id"), it.optDouble("s", 1.0).toFloat(), it.optDouble("dx", 0.0).toFloat(),
                it.optDouble("dy", 0.0).toFloat(), it.optInt("t", 0))
        } }
    } catch (e: Exception) { emptyList() }

    fun bubbleToJson(b: BubbleCfg): String = JSONObject().put("on", b.on).put("text", b.text).put("side", b.side)
        .put("size", b.size.toDouble()).put("dy", b.dy.toDouble()).put("t", b.trigger).toString()

    fun bubbleFromJson(s: String): BubbleCfg = try {
        JSONObject(s).let { BubbleCfg(it.optBoolean("on"), it.optString("text", "Moin!"), it.optInt("side"),
            it.optDouble("size", 1.0).toFloat(), it.optDouble("dy", 0.0).toFloat(), it.optInt("t")) }
    } catch (e: Exception) { BubbleCfg() }

    fun ownToJson(l: List<StickerDef>): String = JSONArray().apply {
        l.forEach { put(JSONObject().put("id", it.id).put("name", it.name).put("file", File(it.file ?: "").name)
            .put("a", it.anchor.name)) }
    }.toString()

    fun ownFromJson(ctx: Context, s: String): List<StickerDef> = try {
        val a = JSONArray(s)
        (0 until a.length()).mapNotNull { i -> a.getJSONObject(i).let {
            val f = File(ownDir(ctx), it.getString("file"))
            if (!f.exists()) null else {
                val anchor = try { Anchor.valueOf(it.getString("a")) } catch (e: Exception) { Anchor.EYES }
                ownDef(it.getString("id"), it.optString("name", "Eigenes"), f, anchor)
            }
        } }
    } catch (e: Exception) { emptyList() }

    /** Standard-Größe und Drehpunkt für eigene Bilder je nach Anker. */
    fun ownDef(id: String, name: String, f: File, a: Anchor): StickerDef {
        val (w, py) = when (a) {
            Anchor.EYES -> 1.1f to .5f; Anchor.HEAD -> 1.3f to .8f; Anchor.HAIR -> .45f to .5f
            Anchor.NOSE -> .35f to .5f; Anchor.MOUTH -> .6f to .4f; Anchor.LIPS -> .5f to .5f
            Anchor.CHEEK -> .32f to .5f; Anchor.CHIN -> 1.0f to .5f; Anchor.EARS -> 1.45f to .7f
            Anchor.NECK -> 1.15f to .25f; Anchor.ABOVE -> .5f to .6f
        }
        return StickerDef(id, name, null, f.path, a, w, .5f, py, GROUP_OWN)
    }

    // ---------------- Mimik ----------------

    private val lastSeen = LongArray(TRIGGERS.size)

    /** Aktiv: „Immer“ oder der Ausdruck wurde in den letzten 2 s erkannt. */
    fun triggerOn(t: Int, now: Long = SystemClock.uptimeMillis()) =
        t <= 0 || t >= TRIGGERS.size || (lastSeen[t] > 0 && now - lastSeen[t] < HOLD_MS)

    private fun expressions(scores: Map<String, Float>): BooleanArray {
        fun s(n: String) = scores[n] ?: 0f
        val bl = s("eyeBlinkLeft"); val br = s("eyeBlinkRight")
        return booleanArrayOf(
            true,
            (s("mouthSmileLeft") + s("mouthSmileRight")) / 2f > 0.5f,
            s("jawOpen") > 0.45f,
            s("browInnerUp") > 0.5f,
            max(bl, br) > 0.55f && min(bl, br) < 0.3f
        )
    }

    // ---------------- Gesichts-Geometrie ----------------

    private val KEY = intArrayOf(1, 0, 2, 10, 13, 14, 33, 152, 234, 263, 280, 454)

    private class Geo(val pts: HashMap<Int, FloatArray>)

    /** Geglättete Punkte je Gesicht (gegen Zittern). */
    private val smooth = arrayOfNulls<Geo>(2)

    private fun geo(lms: List<NormalizedLandmark>, w: Float, h: Float, slot: Int, smoothIt: Boolean): Geo {
        val m = HashMap<Int, FloatArray>()
        for (i in KEY) if (i < lms.size) m[i] = floatArrayOf(lms[i].x() * w, lms[i].y() * h)
        val prev = if (smoothIt) smooth.getOrNull(slot) else null
        if (prev != null) {
            val fw = dist(m[234]!!, m[454]!!).coerceAtLeast(1f)
            for (i in KEY) {
                val p = prev.pts[i] ?: continue
                val c = m[i] ?: continue
                val move = dist(p, c) / fw
                val a = if (move > 0.12f) 0.9f else 0.55f   // große Bewegung: sofort folgen, kleine: glätten
                c[0] = p[0] + (c[0] - p[0]) * a
                c[1] = p[1] + (c[1] - p[1]) * a
            }
        }
        val g = Geo(m)
        if (smoothIt && slot < smooth.size) smooth[slot] = g
        return g
    }

    private fun dist(a: FloatArray, b: FloatArray) = hypot(a[0] - b[0], a[1] - b[1])

    /** Zeichnet alle aktiven Objekte für ein Gesicht. */
    private fun drawFace(c: Canvas, g: Geo, list: List<FaceItem>, now: Long, photoExpr: BooleanArray?) {
        val p = g.pts
        val eyeL = p[33] ?: return; val eyeR = p[263] ?: return
        val cheekL = p[234] ?: return; val cheekR = p[454] ?: return
        val fw = dist(cheekL, cheekR)
        if (fw < 8f) return
        var vx = eyeR[0] - eyeL[0]; var vy = eyeR[1] - eyeL[1]
        if (vx < 0) { vx = -vx; vy = -vy }   // gespiegeltes Bild: Richtung trotzdem „nach rechts“
        val ang = atan2(vy, vx)
        val ux = kotlin.math.cos(ang); val uy = kotlin.math.sin(ang)
        val nx = -uy; val ny = ux   // „nach unten“ im Gesicht
        // Kopfdrehung (links/rechts) → Objekt seitlich stauchen
        val nose = p[1] ?: return
        val dl = dist(nose, cheekL); val dr = dist(nose, cheekR)
        val yaw = (dl - dr) / (dl + dr).coerceAtLeast(1f)
        val sx = (1f - 0.7f * abs(yaw)).coerceIn(0.55f, 1f)
        fun mid(a: FloatArray, b: FloatArray) = floatArrayOf((a[0] + b[0]) / 2f, (a[1] + b[1]) / 2f)
        fun off(a: FloatArray, along: Float, down: Float) =
            floatArrayOf(a[0] + (ux * along + nx * down) * fw, a[1] + (uy * along + ny * down) * fw)
        val top = p[10] ?: return
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        for (it in list) {
            val on = if (photoExpr != null) (it.trigger == 0 || photoExpr.getOrElse(it.trigger) { false } || triggerOn(it.trigger, now))
                     else triggerOn(it.trigger, now)
            if (!on) continue
            val d = def(it.id) ?: continue
            val bmp = bitmap(d) ?: continue
            val a: FloatArray = when (d.anchor) {
                Anchor.EYES -> mid(eyeL, eyeR)
                Anchor.HEAD -> top
                Anchor.HAIR -> off(top, 0.36f, 0.06f)
                Anchor.NOSE -> nose
                Anchor.MOUTH -> mid(p[2] ?: nose, p[0] ?: nose)
                Anchor.LIPS -> mid(p[13] ?: nose, p[14] ?: nose)
                Anchor.CHEEK -> p[280] ?: nose
                Anchor.CHIN -> p[152] ?: nose
                Anchor.EARS -> mid(cheekL, cheekR)
                Anchor.NECK -> off(p[152] ?: nose, 0f, 0.15f)
                Anchor.ABOVE -> off(top, 0f, -0.55f)
            }
            val pos = off(a, it.dx, it.dy)
            val w = d.width * it.scale * fw
            val h = w * bmp.height / bmp.width
            c.save()
            c.translate(pos[0], pos[1])
            c.rotate(Math.toDegrees(ang.toDouble()).toFloat())
            c.scale(sx, 1f)
            c.drawBitmap(bmp, null, RectF(-d.px * w, -d.py * h, (1 - d.px) * w, (1 - d.py) * h), paint)
            c.restore()
        }
    }

    /** Ort der Sprechblase (Anker = Kopfoberkante seitlich). Rückgabe: x, y (unten am Schwanz), Breite. */
    private fun bubbleSpot(g: Geo, cfg: BubbleCfg): FloatArray? {
        val p = g.pts
        val top = p[10] ?: return null
        val fw = dist(p[234] ?: return null, p[454] ?: return null)
        val side = if (cfg.side == 0) 1f else -1f
        return floatArrayOf(top[0] + side * 0.42f * fw, top[1] - (0.12f - cfg.dy) * fw, 1.3f * cfg.size * fw)
    }

    // ---------------- Sprechblase zeichnen ----------------

    private var bubbleKey = ""
    private var bubbleBmp: Bitmap? = null

    /** Blase als Bild: oben normal, unten mit gespiegeltem Text (für gespiegelte Ausgaben). */
    @Synchronized
    fun bubbleBitmap(cfg: BubbleCfg): Bitmap? {
        val key = "${cfg.text}|${cfg.side}"
        if (key == bubbleKey && bubbleBmp != null) return bubbleBmp
        if (cfg.text.isBlank()) return null
        val one = renderBubble(cfg.text, cfg.side, false)
        val two = renderBubble(cfg.text, cfg.side, true)
        val out = Bitmap.createBitmap(one.width, one.height * 2, Bitmap.Config.ARGB_8888)
        Canvas(out).apply { drawBitmap(one, 0f, 0f, null); drawBitmap(two, 0f, one.height.toFloat(), null) }
        one.recycle(); two.recycle()
        bubbleKey = key; bubbleBmp = out
        return out
    }

    /** Comic-Sprechblase mit Schwanz unten zur Gesichtsseite. side 0 = Blase rechts vom Kopf. */
    fun renderBubble(text: String, side: Int, mirrorText: Boolean): Bitmap {
        val W = 600
        val tp = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            typeface = Typeface.create("casual", Typeface.BOLD)
            textSize = 64f
        }
        val maxTextW = W - 90
        fun layout(): android.text.StaticLayout =
            android.text.StaticLayout.Builder.obtain(text, 0, text.length, tp, maxTextW)
                .setAlignment(android.text.Layout.Alignment.ALIGN_CENTER).setLineSpacing(0f, 0.95f).build()
        var sl = layout()
        while ((sl.lineCount > 4 || sl.height > 330) && tp.textSize > 26f) { tp.textSize *= 0.9f; sl = layout() }
        val bodyH = sl.height + 70
        val tail = 70
        val H = bodyH + tail + 12
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val body = RectF(8f, 8f, W - 8f, bodyH.toFloat())
        val path = Path().apply {
            addRoundRect(body, 70f, 70f, Path.Direction.CW)
            val bx = if (side == 0) 90f else W - 90f
            val tipX = if (side == 0) 20f else W - 20f
            val t = Path().apply {
                moveTo(bx - 34f, bodyH - 30f); lineTo(tipX, (bodyH + tail).toFloat()); lineTo(bx + 34f, bodyH - 30f); close()
            }
            op(t, Path.Op.UNION)
        }
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = 10f; strokeJoin = Paint.Join.ROUND
        })
        c.save()
        if (mirrorText) c.scale(-1f, 1f, W / 2f, 0f)
        c.translate(45f, (bodyH - sl.height) / 2f + 4f)
        sl.draw(c)
        c.restore()
        return bmp
    }

    // ---------------- Live (Vorschau + Video) ----------------

    private val layers = arrayOfNulls<Bitmap>(3)
    private var layerIdx = 0
    private var lastFaceMs = 0L

    /** Vom GL-Thread: kleines aufrechtes Bild → Ebene mit Objekten + Blasen-Position in [state]. */
    fun processLive(bmp: Bitmap, state: FxState) {
        exec.execute {
            try {
                val det = landmarker()
                if (det == null) { bmp.recycle(); return@execute }
                val cam = if (state.isFront) 1 else 0
                val k = rotK[cam]
                val img = if (k == 0) bmp else Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height,
                    Matrix().apply { postRotate(90f * k) }, false).also { bmp.recycle() }
                val res = det.detect(BitmapImageBuilder(img).build())
                val now = SystemClock.uptimeMillis()
                val faces = res.faceLandmarks()
                // Mimik merken (alle Gesichter)
                res.faceBlendshapes().orElse(null)?.forEach { cats ->
                    val ex = expressions(cats.associate { it.categoryName() to it.score() })
                    for (i in 1 until ex.size) if (ex[i]) lastSeen[i] = now
                }
                val lw = 720
                val lh = (lw.toFloat() * img.height / img.width).roundToInt()
                img.recycle()
                if (faces.isEmpty()) {
                    if (now - lastFaceMs > 400) {
                        smooth.fill(null)
                        state.faceLayerOn = false
                        state.bubbleOn = false
                    }
                    return@execute
                }
                lastFaceMs = now
                layerIdx = (layerIdx + 1) % layers.size
                var layer = layers[layerIdx]
                if (layer == null || layer.width != lw || layer.height != lh) {
                    layer = Bitmap.createBitmap(lw, lh, Bitmap.Config.ARGB_8888); layers[layerIdx] = layer
                }
                layer!!.eraseColor(Color.TRANSPARENT)
                val c = Canvas(layer)
                val list = items
                var firstGeo: Geo? = null
                faces.take(2).forEachIndexed { i, f ->
                    val g = geo(f, lw.toFloat(), lh.toFloat(), i, true)
                    if (i == 0) { firstGeo = g; learnRotation(cam, missingTurns(g)) }
                    drawFace(c, g, list, now, null)
                }
                state.faceRot = k
                state.upRotBack = rotK[0]; state.upRotFront = rotK[1]
                state.faceLayer = layer
                state.faceLayerGen++
                state.faceLayerOn = list.isNotEmpty()
                // Sprechblase (erstes Gesicht)
                val b = bubble
                val g0 = firstGeo
                val bb = if (b.on && triggerOn(b.trigger, now)) bubbleBitmap(b) else null
                val spot = if (bb != null && g0 != null) bubbleSpot(g0, b) else null
                if (bb != null && spot != null) {
                    if (state.bubbleBmp !== bb) { state.bubbleBmp = bb; state.bubbleGen++ }
                    val bw = spot[2]
                    val bh = bw * (bb.height / 2f) / bb.width
                    val left = if (b.side == 0) spot[0] else spot[0] - bw
                    val topY = spot[1] - bh
                    state.bubbleRect = floatArrayOf(left / lw, topY / lh, bw / lw, bh / lh)
                    state.bubbleOn = true
                } else state.bubbleOn = false
            } catch (e: Throwable) {
                Log.w(TAG, "Gesichtserkennung", e)
            } finally {
                state.faceTime = SystemClock.uptimeMillis()
                state.faceBusy.set(false)
            }
        }
    }

    // ---------------- Foto ----------------

    /** Objekte und Sprechblase ins fertige (aufrechte) Foto zeichnen. */
    fun applyToPhoto(photo: Bitmap): Bitmap {
        val list = items
        val b = bubble
        if (list.isEmpty() && !b.on) return photo
        return try {
            exec.submit<Bitmap> {
                val det = landmarker() ?: return@submit photo
                val scale = min(1f, 1024f / max(photo.width, photo.height))
                val small = if (scale < 1f) Bitmap.createScaledBitmap(photo,
                    (photo.width * scale).roundToInt(), (photo.height * scale).roundToInt(), true) else photo
                val res = det.detect(BitmapImageBuilder(small).build())
                if (small !== photo) small.recycle()
                val faces = res.faceLandmarks()
                if (faces.isEmpty()) return@submit photo
                val out = if (photo.isMutable) photo else photo.copy(Bitmap.Config.ARGB_8888, true)
                val c = Canvas(out)
                val now = SystemClock.uptimeMillis()
                val shapes = res.faceBlendshapes().orElse(null)
                var g0: Geo? = null
                faces.take(2).forEachIndexed { i, f ->
                    val ex = shapes?.getOrNull(i)?.let { cats -> expressions(cats.associate { it.categoryName() to it.score() }) }
                    val g = geo(f, out.width.toFloat(), out.height.toFloat(), i, false)
                    if (i == 0) g0 = g
                    drawFace(c, g, list, now, ex ?: BooleanArray(TRIGGERS.size))
                }
                val ex0 = shapes?.getOrNull(0)?.let { cats -> expressions(cats.associate { it.categoryName() to it.score() }) }
                if (b.on && b.text.isNotBlank() && (b.trigger == 0 || ex0?.getOrNull(b.trigger) == true || triggerOn(b.trigger, now))) {
                    g0?.let { g ->
                        bubbleSpot(g, b)?.let { s ->
                            val bb = renderBubble(b.text, b.side, false)
                            val bw = s[2]; val bh = bw * bb.height / bb.width
                            val left = if (b.side == 0) s[0] else s[0] - bw
                            c.drawBitmap(bb, null, RectF(left, s[1] - bh, left + bw, s[1]),
                                Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
                            bb.recycle()
                        }
                    }
                }
                out
            }.get()
        } catch (e: Exception) {
            Log.w(TAG, "Gesichts-Effekte im Foto", e); photo
        }
    }

    /** Vorschaubild für die Auswahl im Menü. */
    fun thumb(def: StickerDef, size: Int): Bitmap? {
        val b = bitmap(def) ?: return null
        val s = size.toFloat() / max(b.width, b.height)
        val m = Matrix().apply { postScale(s, s) }
        return Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
    }
}
