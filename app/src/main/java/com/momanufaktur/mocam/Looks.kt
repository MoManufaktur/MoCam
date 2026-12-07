package com.momanufaktur.mocam

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.opengl.GLUtils
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/** Ein Baustein eines Looks (an/aus im Menü). Index = Position im Shader-Array uF[]. */
enum class LookPart(val idx: Int, val label: String) {
    GRAIN(0, "Körnung"), SCRATCH(1, "Kratzer & Staub"), FLICKER(2, "Flackern"), WEAVE(3, "Bildwackeln"),
    LEAKS(4, "Lichtlecks"), CORNERS(5, "Runde Ecken"), BARS(6, "Kino-Balken"), GLITCH(7, "Bandstörungen"),
    LINES(8, "Bildzeilen"), STAMP(9, "▶ PLAY + Datum"), SHIFT(10, "Farbversatz"), CURVE(11, "Gewölbter Bildschirm"),
    FRAME(12, "Polaroid-Rahmen"), GBGREEN(13, "Game-Boy-Grün"), DOTS(14, "Rasterpunkte"), OUTLINE(15, "Konturen"),
    PARTICLES(16, "Partikel"), BEHIND(17, "Partikel hinter mir"), RAYS(18, "Sonnenstrahlen"), FROST(19, "Frost am Rand"),
    GLOW(20, "Leuchten"), GRADIENT(21, "Sonnenuntergang"), RAIN(22, "Code-Regen"), CEL(23, "Flächige Farben"),
    SPRITES(24, "Schwebende Motive"), CONFETTI(25, "Konfetti"), FIREWORK(26, "Feuerwerk"), BOKEH(27, "Lichter"),
    FOG(28, "Nebel"), STREAMERS(29, "Luftschlangen"), GREETING(30, "Grußtext"), DECOR(31, "Deko am Rand"),
    SNOW(32, "Schneefall"),
    WIND(33, "Windböen"), LEAVES(34, "Blätter im Wind"), CAUSTIC(35, "Lichtspiel"), RIPPLE(36, "Wellen"), BUBBLES(37, "Luftperlen"), FLOW(38, "Strömung"),
    DOF(39, "Hintergrund-Unschärfe"), HILITES(40, "Bokeh-Lichter"), FILMCURVE(41, "Filmkurve"), SOFT(42, "Weniger Nachschärfen"),
    FPS25(43, "25 Bilder/s (Kino, nur Video)")
}

/**
 * Feiertags-Look: Farbstimmung, Motiv-Partikel aus dem Feiertags-Atlas, Lichterfarben, Deko am Rand und Grußtext.
 * Atlas-Index: 0 ✨ 1 🎈 2 🌸 3 🌷 4 ❤ 5 💖 6 💘 7 🦇 8 🌟 9 🍀 10 ☘ 11 🌹 12 🏮 13 🍬 14 ❄ 15 🎉
 */
data class Holiday(
    val mul: FloatArray, val add: FloatArray, val sat: Float, val con: Float, val vig: Float,
    /** Tempo (+ fällt, − steigt), Dichte 0..1, Größe 0..1, Schwanken */
    val part: FloatArray = floatArrayOf(0.05f, 0.3f, 0.4f, 0.3f),
    /** Drehen, seitliche Drift, erster Atlas-Index, Anzahl */
    val part2: FloatArray = floatArrayOf(1f, 0f, 0f, 1f),
    val bokeh1: FloatArray = floatArrayOf(1f, 0.8f, 0.4f), val bokeh2: FloatArray = floatArrayOf(1f, 0.3f, 0.3f),
    val greeting: String, val font: String, val textColor: Int, val strokeColor: Int,
    /** Deko: Emoji-Code, x (0..1), y (0..1 Unterkante), Größe (Anteil der Breite) */
    val deco: List<Triple<String, Float, Pair<Float, Float>>> = emptyList()
)

/** Feinregler eines Looks (Wert 0..1, im Shader uP[idx]). */
data class LookTune(val idx: Int, val label: String, val def: Float, val low: String = "", val high: String = "")

/** Ein Look: Farbstimmung + Bausteine + optionales Geräusch + Feinregler. */
data class LookDef(
    val id: Int, val name: String, val cat: Int,
    val parts: List<LookPart>, val defaults: Set<LookPart>, val sound: Int = 0, val strength: Float = 0.7f,
    val tunes: List<LookTune> = emptyList(),
    val holiday: Holiday? = null
)

object Looks {
    val CATS = listOf("🎞 Kino", "📼 Retro", "🍂 Jahreszeiten", "🌆 Stil", "🎉 Feiertage")
    /** 0 = aus, 1 = Projektor, 2 = Bandrauschen */
    val SOUNDS = listOf("🔇 Aus", "🎞 Projektor", "📼 Bandrauschen", "🌬 Wind", "💧 Wasser")
    val SOUND_FILES = listOf(null, "projector.wav", "tape.wav", "wind.wav", "water.wav")
    val VOLUMES = listOf("Leise" to 0.35f, "Mittel" to 0.7f, "Laut" to 1.1f)

    private val P = LookPart.values()
    private fun s(vararg p: LookPart) = p.toSet()

    val ALL: List<LookDef> = listOf(
        LookDef(1, "Stummfilm 1920", 0, listOf(LookPart.GRAIN, LookPart.SCRATCH, LookPart.FLICKER, LookPart.WEAVE),
            s(LookPart.GRAIN, LookPart.SCRATCH, LookPart.FLICKER, LookPart.WEAVE), 1, 0.8f),
        LookDef(2, "Super 8 · 70er", 0, listOf(LookPart.GRAIN, LookPart.LEAKS, LookPart.WEAVE, LookPart.CORNERS, LookPart.SCRATCH),
            s(LookPart.GRAIN, LookPart.LEAKS, LookPart.WEAVE, LookPart.CORNERS), 1, 0.7f),
        LookDef(3, "Technicolor 50er", 0, listOf(LookPart.GRAIN), s(LookPart.GRAIN), 0, 0.6f),
        LookDef(4, "Blockbuster", 0, listOf(LookPart.BARS, LookPart.GRAIN), s(LookPart.BARS, LookPart.GRAIN), 0, 0.7f),
        LookDef(5, "Western", 0, listOf(LookPart.GRAIN, LookPart.SCRATCH, LookPart.FLICKER), s(LookPart.GRAIN, LookPart.SCRATCH), 1, 0.7f),
        LookDef(6, "VHS 80er/90er", 1, listOf(LookPart.GLITCH, LookPart.LINES, LookPart.SHIFT, LookPart.STAMP, LookPart.GRAIN),
            s(LookPart.GLITCH, LookPart.LINES, LookPart.SHIFT, LookPart.STAMP), 2, 0.7f),
        LookDef(7, "Röhrenfernseher", 1, listOf(LookPart.CURVE, LookPart.LINES, LookPart.GLITCH),
            s(LookPart.CURVE, LookPart.LINES), 2, 0.7f),
        LookDef(8, "Polaroid", 1, listOf(LookPart.FRAME, LookPart.GRAIN), s(LookPart.FRAME, LookPart.GRAIN), 0, 0.7f),
        LookDef(9, "8-Bit", 1, listOf(LookPart.GBGREEN), emptySet(), 0, 0.5f),
        LookDef(10, "Pop-Art", 1, listOf(LookPart.DOTS, LookPart.OUTLINE), s(LookPart.DOTS, LookPart.OUTLINE), 0, 0.7f),
        LookDef(11, "Frühling", 2, listOf(LookPart.PARTICLES, LookPart.BEHIND), s(LookPart.PARTICLES), 0, 0.6f),
        LookDef(12, "Sommer", 2, listOf(LookPart.RAYS, LookPart.PARTICLES, LookPart.BEHIND), s(LookPart.RAYS, LookPart.PARTICLES), 0, 0.6f),
        LookDef(13, "Herbst", 2, listOf(LookPart.PARTICLES, LookPart.BEHIND), s(LookPart.PARTICLES), 0, 0.65f),
        LookDef(14, "Winter", 2, listOf(LookPart.PARTICLES, LookPart.BEHIND, LookPart.FROST), s(LookPart.PARTICLES, LookPart.FROST), 0, 0.65f),
        LookDef(15, "Neon City", 3, listOf(LookPart.GLOW, LookPart.GRADIENT, LookPart.GRAIN), s(LookPart.GLOW, LookPart.GRADIENT), 0, 0.7f),
        LookDef(16, "Matrix", 3, listOf(LookPart.RAIN, LookPart.BEHIND, LookPart.GLOW, LookPart.LINES, LookPart.GRAIN),
            s(LookPart.RAIN, LookPart.GLOW), 0, 0.75f),
        LookDef(17, "Comic", 3, listOf(LookPart.OUTLINE, LookPart.CEL, LookPart.DOTS, LookPart.SHIFT),
            s(LookPart.OUTLINE, LookPart.CEL, LookPart.DOTS), 0, 0.75f, listOf(
                LookTune(0, "Konturen – Stärke", 0.45f, "fein", "dick"),
                LookTune(1, "Konturen – Details", 0.6f, "nur Umrisse", "viele Linien"),
                LookTune(2, "Rasterpunkte – Menge", 0.5f, "wenige", "viele"),
                LookTune(3, "Rasterpunkte – Größe", 0.3f, "klein", "groß"),
                LookTune(4, "Farbintensität", 0.5f, "blass", "knallig"),
                LookTune(5, "Farbstufen", 0.5f, "wenige (plakativ)", "viele (weich)"),
                LookTune(6, "Helligkeit", 0.5f, "dunkler", "heller")
            )),
        LookDef(34, "Spiegelreflex", 0,
            listOf(LookPart.DOF, LookPart.HILITES, LookPart.FILMCURVE, LookPart.GRAIN, LookPart.SOFT, LookPart.FPS25),
            s(LookPart.DOF, LookPart.HILITES, LookPart.FILMCURVE, LookPart.GRAIN, LookPart.SOFT, LookPart.FPS25), 0, 0.8f,
            listOf(
                LookTune(0, "Unschärfe", 0.5f, "wenig", "stark"),
                LookTune(1, "Bokeh-Lichter", 0.5f, "dezent", "kräftig"),
                LookTune(2, "Körnung", 0.35f, "fein", "kräftig"),
                LookTune(3, "Farbe", 0.5f, "kühl", "warm")
            ),
            holiday = Holiday(floatArrayOf(1f, 1f, 1f), floatArrayOf(0f, 0f, 0f), 1f, 1f, 0.28f,
                greeting = "", font = "lobster", textColor = 0, strokeColor = 0)),
        LookDef(32, "Wind", 3, listOf(LookPart.WIND, LookPart.LEAVES, LookPart.BEHIND), s(LookPart.WIND, LookPart.LEAVES), 3, 0.7f,
            holiday = Holiday(floatArrayOf(0.97f, 1.02f, 1.06f), floatArrayOf(0.01f, 0.02f, 0.03f), 1.1f, 1.08f, 0.2f,
                greeting = "", font = "lobster", textColor = 0, strokeColor = 0)),
        LookDef(33, "Fließender Bach", 3, listOf(LookPart.FLOW, LookPart.CAUSTIC, LookPart.RIPPLE, LookPart.BUBBLES, LookPart.RAYS, LookPart.BEHIND),
            s(LookPart.FLOW, LookPart.CAUSTIC, LookPart.RIPPLE), 4, 0.7f,
            holiday = Holiday(floatArrayOf(0.9f, 1.02f, 1.1f), floatArrayOf(0.0f, 0.03f, 0.06f), 1.1f, 1.02f, 0.25f,
                greeting = "", font = "lobster", textColor = 0, strokeColor = 0))
    )


    private fun f(vararg v: Float) = v
    private fun d(code: String, x: Float, y: Float, size: Float) = Triple(code, x, y to size)
    private fun hd(id: Int, name: String, parts: List<LookPart>, def: Set<LookPart>, h: Holiday) =
        LookDef(id, name, 4, parts + listOf(LookPart.GREETING, LookPart.DECOR).filter { it !in parts }, def, 0, 0.75f, holiday = h)
    private val W = 0xFFFFFFFF.toInt()

    private val HOLIDAYS = listOf(
        hd(18, "Silvester / Neujahr", listOf(LookPart.FIREWORK, LookPart.SPRITES, LookPart.BEHIND),
            s(LookPart.FIREWORK, LookPart.SPRITES, LookPart.GREETING),
            Holiday(f(0.75f, 0.8f, 1.05f), f(0f, 0f, 0.03f), 0.8f, 1.1f, 0.6f,
                part = f(0.01f, 0.18f, 0.3f, 0.2f), part2 = f(0.5f, 0f, 0f, 1f),
                greeting = "Frohes Neues {Jahr}!", font = "pacifico", textColor = 0xFFFFD75A.toInt(), strokeColor = 0xFF462800.toInt())),
        hd(19, "Geburtstag", listOf(LookPart.CONFETTI, LookPart.SPRITES, LookPart.BEHIND),
            s(LookPart.CONFETTI, LookPart.SPRITES, LookPart.GREETING),
            Holiday(f(1.08f, 1.02f, 0.95f), f(0.03f, 0.02f, 0f), 1.25f, 1.05f, 0.15f,
                part = f(-0.05f, 0.2f, 0.95f, 0.25f), part2 = f(0.25f, 0f, 1f, 1f),
                greeting = "Happy Birthday!", font = "lobster", textColor = W, strokeColor = 0xFFDC2864.toInt())),
        hd(20, "Ostern", listOf(LookPart.SPRITES, LookPart.BEHIND),
            s(LookPart.SPRITES, LookPart.GREETING, LookPart.DECOR),
            Holiday(f(1.05f, 1.05f, 1.0f), f(0.06f, 0.06f, 0.06f), 0.85f, 0.9f, 0.15f,
                part = f(0.04f, 0.3f, 0.35f, 0.35f), part2 = f(1f, 0f, 2f, 1f),
                greeting = "Frohe Ostern", font = "pacifico", textColor = W, strokeColor = 0xFF78AA3C.toInt(),
                deco = listOf(d("1f337", 0.02f, 1f, 0.19f), d("1f95a", 0.18f, 1f, 0.13f), d("1f95a", 0.42f, 1f, 0.12f),
                    d("1f337", 0.66f, 1f, 0.16f), d("1f423", 0.8f, 1f, 0.18f)))),
        hd(21, "Weihnachten", listOf(LookPart.BOKEH, LookPart.SNOW, LookPart.BEHIND),
            s(LookPart.BOKEH, LookPart.SNOW, LookPart.GREETING, LookPart.DECOR),
            Holiday(f(1.1f, 0.98f, 0.85f), f(0.04f, 0.01f, 0f), 1.05f, 1.05f, 0.5f,
                bokeh1 = f(1f, 0.78f, 0.35f), bokeh2 = f(1f, 0.3f, 0.3f),
                greeting = "Frohe Weihnachten", font = "lobster", textColor = W, strokeColor = 0xFFAA141E.toInt(),
                deco = listOf(d("1f384", 0.74f, 1f, 0.25f)))),
        hd(22, "Nikolaus", listOf(LookPart.SNOW, LookPart.SPRITES, LookPart.BEHIND),
            s(LookPart.SNOW, LookPart.SPRITES, LookPart.GREETING, LookPart.DECOR),
            Holiday(f(0.95f, 0.98f, 1.08f), f(0.03f, 0.04f, 0.06f), 0.85f, 1.0f, 0.3f,
                part = f(0.015f, 0.15f, 0.3f, 0.15f), part2 = f(0.3f, 0f, 8f, 1f),
                greeting = "Schönen Nikolaustag", font = "lobster", textColor = W, strokeColor = 0xFFAA141E.toInt(),
                deco = listOf(d("1f36c", 0.02f, 1f, 0.14f), d("1f36a", 0.18f, 1f, 0.12f), d("1f381", 0.78f, 1f, 0.18f)))),
        hd(23, "Valentinstag", listOf(LookPart.SPRITES, LookPart.BOKEH, LookPart.BEHIND),
            s(LookPart.SPRITES, LookPart.BOKEH, LookPart.GREETING),
            Holiday(f(1.1f, 0.9f, 1.0f), f(0.08f, 0f, 0.04f), 1.05f, 0.95f, 0.25f,
                part = f(-0.035f, 0.3f, 0.35f, 0.3f), part2 = f(0.4f, 0f, 4f, 3f),
                bokeh1 = f(1f, 0.47f, 0.67f), bokeh2 = f(1f, 0.7f, 0.82f),
                greeting = "Happy Valentine's", font = "pacifico", textColor = W, strokeColor = 0xFFC81E5A.toInt())),
        hd(24, "Halloween", listOf(LookPart.FOG, LookPart.SPRITES),
            s(LookPart.FOG, LookPart.SPRITES, LookPart.GREETING, LookPart.DECOR),
            Holiday(f(1.05f, 0.75f, 0.9f), f(0.02f, 0f, 0.06f), 0.9f, 1.25f, 0.75f,
                part = f(0.0f, 0.15f, 0.5f, 0.6f), part2 = f(0.2f, 0.06f, 7f, 1f),
                greeting = "Happy Halloween", font = "creepster", textColor = 0xFFFF8C14.toInt(), strokeColor = 0xFF1E0028.toInt(),
                deco = listOf(d("1f383", 0.01f, 1f, 0.22f), d("1f47b", 0.8f, 0.93f, 0.17f)))),
        hd(25, "Karneval / Fasching", listOf(LookPart.CONFETTI, LookPart.STREAMERS, LookPart.BEHIND),
            s(LookPart.CONFETTI, LookPart.STREAMERS, LookPart.GREETING, LookPart.DECOR),
            Holiday(f(1.05f, 1.0f, 1.0f), f(0f, 0f, 0f), 1.45f, 1.1f, 0.15f,
                greeting = "Helau & Alaaf!", font = "lobster", textColor = W, strokeColor = 0xFF1E1E8C.toInt(),
                deco = listOf(d("1f3ad", 0.76f, 1f, 0.22f)))),
        hd(26, "Muttertag", listOf(LookPart.SPRITES, LookPart.BOKEH, LookPart.BEHIND),
            s(LookPart.SPRITES, LookPart.BOKEH, LookPart.GREETING, LookPart.DECOR),
            Holiday(f(1.06f, 0.98f, 1.0f), f(0.06f, 0.03f, 0.04f), 1.05f, 0.92f, 0.2f,
                part = f(0.035f, 0.25f, 0.35f, 0.35f), part2 = f(1f, 0f, 2f, 2f),
                bokeh1 = f(1f, 0.75f, 0.85f), bokeh2 = f(1f, 0.92f, 0.75f),
                greeting = "Danke, Mama!", font = "pacifico", textColor = W, strokeColor = 0xFFC8507A.toInt(),
                deco = listOf(d("1f490", 0.74f, 1f, 0.25f), d("1f337", 0.02f, 1f, 0.16f)))),
        hd(27, "Vatertag", listOf(LookPart.RAYS, LookPart.SPRITES),
            s(LookPart.RAYS, LookPart.GREETING, LookPart.DECOR),
            Holiday(f(1.1f, 1.02f, 0.88f), f(0.04f, 0.02f, 0f), 1.2f, 1.1f, 0.3f,
                part = f(-0.03f, 0.15f, 0.3f, 0.2f), part2 = f(0.5f, 0f, 8f, 1f),
                greeting = "Danke, Papa!", font = "lobster", textColor = W, strokeColor = 0xFF1E5096.toInt(),
                deco = listOf(d("1f3c6", 0.02f, 1f, 0.18f), d("1f37b", 0.78f, 1f, 0.19f)))),
        hd(28, "Sankt Martin", listOf(LookPart.SPRITES, LookPart.BOKEH, LookPart.BEHIND),
            s(LookPart.SPRITES, LookPart.BOKEH, LookPart.GREETING, LookPart.DECOR),
            Holiday(f(1.02f, 0.85f, 0.75f), f(0.02f, 0f, 0f), 0.95f, 1.15f, 0.7f,
                part = f(-0.012f, 0.15f, 0.45f, 0.2f), part2 = f(0.15f, 0f, 12f, 1f),
                bokeh1 = f(1f, 0.6f, 0.2f), bokeh2 = f(1f, 0.85f, 0.4f),
                greeting = "Schönen Martinstag", font = "lobster", textColor = 0xFFFFE6A0.toInt(), strokeColor = 0xFF5A2800.toInt(),
                deco = listOf(d("1f3ee", 0.04f, 1f, 0.15f), d("1f3ee", 0.42f, 1f, 0.13f), d("1f3ee", 0.8f, 1f, 0.15f)))),
        hd(29, "Advent", listOf(LookPart.BOKEH, LookPart.SNOW, LookPart.BEHIND),
            s(LookPart.BOKEH, LookPart.GREETING, LookPart.DECOR),
            Holiday(f(1.1f, 0.95f, 0.8f), f(0.03f, 0.01f, 0f), 1.0f, 1.05f, 0.55f,
                bokeh1 = f(1f, 0.75f, 0.3f), bokeh2 = f(1f, 0.55f, 0.25f),
                greeting = "Schönen Advent", font = "lobster", textColor = 0xFFFFF0C8.toInt(), strokeColor = 0xFF7A1010.toInt(),
                deco = listOf(d("1f332", 0.0f, 1f, 0.17f), d("1f56f", 0.2f, 1f, 0.12f), d("1f56f", 0.36f, 1f, 0.12f),
                    d("1f56f", 0.52f, 1f, 0.12f), d("1f56f", 0.68f, 1f, 0.12f), d("1f332", 0.83f, 1f, 0.17f)))),
        hd(30, "Hochzeit / Jahrestag", listOf(LookPart.SPRITES, LookPart.BOKEH, LookPart.BEHIND),
            s(LookPart.SPRITES, LookPart.BOKEH, LookPart.GREETING, LookPart.DECOR),
            Holiday(f(1.04f, 1.0f, 0.97f), f(0.07f, 0.06f, 0.06f), 0.9f, 0.88f, 0.15f,
                part = f(0.03f, 0.22f, 0.3f, 0.35f), part2 = f(1f, 0f, 11f, 1f),
                bokeh1 = f(1f, 0.97f, 0.9f), bokeh2 = f(1f, 0.85f, 0.75f),
                greeting = "Alles Liebe!", font = "pacifico", textColor = W, strokeColor = 0xFFB4646E.toInt(),
                deco = listOf(d("1f48d", 0.03f, 1f, 0.15f), d("1f490", 0.76f, 1f, 0.22f)))),
        hd(31, "St. Patrick's Day", listOf(LookPart.SPRITES, LookPart.BEHIND),
            s(LookPart.SPRITES, LookPart.GREETING, LookPart.DECOR),
            Holiday(f(0.92f, 1.1f, 0.9f), f(0f, 0.04f, 0f), 1.2f, 1.05f, 0.3f,
                part = f(0.04f, 0.28f, 0.35f, 0.35f), part2 = f(1f, 0f, 9f, 2f),
                greeting = "Happy St. Patrick's Day", font = "lobster", textColor = W, strokeColor = 0xFF14782D.toInt(),
                deco = listOf(d("1f308", 0.7f, 1f, 0.28f), d("1f340", 0.03f, 1f, 0.15f))))
    )

    fun def(id: Int) = ALL.firstOrNull { it.id == id } ?: HOLIDAYS.firstOrNull { it.id == id }
    fun all() = ALL + HOLIDAYS

    // ---------------- gemeinsamer Zustand (Activity → GL) ----------------

    @Volatile var atlas: Bitmap? = null
    /** 16 Zeichen für den Matrix-Code-Regen (weiß auf transparent, gespiegelt wie im Film) */
    @Volatile var glyphs: Bitmap? = null
    @Volatile var stamp: Bitmap? = null
    @Volatile var stampGen = 0

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
        if (holiAtlas == null) holiAtlas = try {
            ctx.assets.open("looks/holiday.png").use { BitmapFactory.decodeStream(it) }
        } catch (e: Exception) { null }
        if (atlas == null) atlas = try {
            ctx.assets.open("looks/particles.png").use { BitmapFactory.decodeStream(it) }
        } catch (e: Exception) { null }
        if (stamp == null) refreshStamp()
        if (glyphs == null) glyphs = makeGlyphs()
    }

    private fun makeGlyphs(): Bitmap {
        val chars = "ﾊﾐﾋｰｳｼﾅﾓﾆｻﾜﾂｵﾘ01"
        val cell = 64
        val bmp = Bitmap.createBitmap(cell * 16, cell, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textSize = 52f; textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        chars.forEachIndexed { i, ch ->
            c.save()
            val cx = i * cell + cell / 2f
            c.scale(-1f, 1f, cx, 0f)
            c.drawText(ch.toString(), cx, cell * 0.78f, p)
            c.restore()
        }
        return bmp
    }

    /** „▶ PLAY“ und Datum/Uhrzeit im Camcorder-Stil (oben Zeile 1, unten Zeile 2). */
    fun refreshStamp(date: Date = Date()) {
        val w = 640; val h = 96
        val bmp = Bitmap.createBitmap(w, h * 2, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 64f; color = Color.WHITE
            setShadowLayer(5f, 3f, 3f, Color.argb(200, 0, 0, 0))
        }
        c.drawText("▶ PLAY", 8f, h * 0.72f, p)
        val df = SimpleDateFormat("MMM.dd yyyy  HH:mm", Locale.GERMAN)
        c.drawText(df.format(date).uppercase(Locale.GERMAN).replace("..", "."), 8f, h + h * 0.72f, p)
        stamp = bmp
        stampGen++
    }

    const val STAMP_ASPECT = 96f / 640f

    // ---------------- Feiertage: Atlas, Deko + Grußtext ----------------

    @Volatile var holiAtlas: Bitmap? = null
    @Volatile var deco: Bitmap? = null
    @Volatile var decoGen = 0
    private var appCtx: Context? = null
    private val fonts = HashMap<String, Typeface>()

    private fun font(name: String): Typeface = fonts.getOrPut(name) {
        val file = when (name) { "pacifico" -> "Pacifico-Regular.ttf"; "creepster" -> "Creepster-Regular.ttf"; else -> "Lobster-Regular.ttf" }
        try { Typeface.createFromAsset(appCtx!!.assets, "fonts/$file") } catch (e: Exception) { Typeface.DEFAULT_BOLD }
    }

    private fun decoEmoji(code: String): Bitmap? = try {
        appCtx?.assets?.open("looks/deco/$code.png")?.use { BitmapFactory.decodeStream(it) }
    } catch (e: Exception) { null }

    /** Grußtext mit Platzhalter {Jahr} */
    fun greetingText(raw: String): String = raw.replace("{Jahr}", Faces.partyYear().toString())

    /**
     * Deko am Rand + Grußtext als ein Bild im Seitenverhältnis [aspect] (Breite/Höhe) des aufrechten Bildes.
     * @param top Grußtext oben statt unten
     */
    fun makeDeco(def: LookDef, text: String?, top: Boolean, showDeco: Boolean, aspect: Float): Bitmap? {
        val h = def.holiday ?: return null
        if (text.isNullOrBlank() && (!showDeco || h.deco.isEmpty())) return null
        val w = 720
        val hgt = (w / aspect.coerceIn(0.3f, 3f)).roundToInt()
        val bmp = Bitmap.createBitmap(w, hgt, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        if (showDeco) h.deco.forEach { (code, x, ys) ->
            val e = decoEmoji(code) ?: return@forEach
            val size = ys.second * w
            val bottom = ys.first * hgt
            c.drawBitmap(e, null, android.graphics.RectF(x * w, bottom - size, x * w + size, bottom),
                Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        }
        if (!text.isNullOrBlank()) {
            val tf = font(h.font)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = tf; textAlign = Paint.Align.CENTER; textSize = w * 0.1f }
            while (p.measureText(text) > w * 0.9f && p.textSize > 20f) p.textSize *= 0.93f
            val y = if (top) hgt * 0.1f + p.textSize else hgt * (if (showDeco && h.deco.isNotEmpty()) 0.8f else 0.86f)
            val glow = Paint(p).apply { color = h.textColor; maskFilter = android.graphics.BlurMaskFilter(p.textSize * 0.25f, android.graphics.BlurMaskFilter.Blur.NORMAL); alpha = 110 }
            c.drawText(text, w / 2f, y, glow)
            val st = Paint(p).apply { style = Paint.Style.STROKE; strokeWidth = p.textSize * 0.09f; color = h.strokeColor; strokeJoin = Paint.Join.ROUND }
            c.drawText(text, w / 2f, y, st)
            c.drawText(text, w / 2f, y, Paint(p).apply { color = h.textColor })
        }
        return bmp
    }

    fun updateDeco(b: Bitmap?) { deco = b; decoGen++ }
    /** aktueller Grußtext (roh, mit {Jahr}) und Position – für Fotos */
    @Volatile var greetingRaw = ""
    @Volatile var greetingTop = false

    // ---------------- Shader ----------------

    const val VS = """
attribute vec4 aPos;
attribute vec2 aUv;
varying vec2 vUv;
void main() { gl_Position = aPos; vUv = aUv; }
"""

    /** Look-Pass: liest das fertige Bild (uScene) und legt den Look darüber. */
    const val LOOK_FS = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
varying vec2 vUv;
uniform sampler2D uScene;
uniform sampler2D uAtlas;
uniform sampler2D uStamp;
uniform sampler2D uMask;
uniform sampler2D uGlyph;
uniform mat2 uA;
uniform vec2 uB;
uniform mat2 uAi;
uniform mat2 uMA;
uniform vec2 uMB;
uniform float uMaskOn;
uniform vec2 uSize;
uniform float uTime;
uniform float uLook;
uniform float uStr;
uniform float uTextFlip;
uniform float uStampAsp;
uniform float uF[44];
uniform float uP[8];
uniform sampler2D uHoli;
uniform sampler2D uDeco;
uniform vec3 uGm;
uniform vec3 uGa;
uniform vec3 uGr;
uniform vec4 uPart;
uniform vec4 uPart2;
uniform vec3 uBok1;
uniform vec3 uBok2;

float h1(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
float h1f(float x) { return fract(sin(x * 91.345 + 0.123) * 47453.5453); }
float noise(vec2 p) {
    vec2 i = floor(p); vec2 f = fract(p); f = f * f * (3.0 - 2.0 * f);
    return mix(mix(h1(i), h1(i + vec2(1.0, 0.0)), f.x), mix(h1(i + vec2(0.0, 1.0)), h1(i + vec2(1.0, 1.0)), f.x), f.y);
}
vec2 toUv(vec2 t) { return uAi * (t - uB); }
vec3 scene(vec2 t) { return texture2D(uScene, toUv(t)).rgb; }
float lum(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }
vec3 sat(vec3 c, float s) { return mix(vec3(lum(c)), c, s); }
vec3 con(vec3 c, float k) { return (c - 0.5) * k + 0.5; }
bool inside(vec2 p) { return p.x >= 0.0 && p.x <= 1.0 && p.y >= 0.0 && p.y <= 1.0; }

vec4 sprite(float idx, vec2 lp) { return texture2D(uAtlas, vec2((idx + clamp(lp.x, 0.01, 0.99)) / 8.0, clamp(lp.y, 0.01, 0.99))); }

// ---- Wind: bewegte Windlinien (links → rechts) ----
float windStreaks(vec2 t, float asp, float time) {
    float acc = 0.0;
    for (int k = 0; k < 7; k++) {
        float fk = float(k);
        float y0 = 0.08 + 0.84 * h1f(fk * 3.7 + 1.0) + 0.04 * sin(time * 0.5 + fk);
        float y = y0 + 0.035 * sin(t.x * asp * 5.0 + time * 1.3 + fk * 2.1) + 0.012 * sin(t.x * asp * 13.0 - time * 2.0 + fk);
        float spd = 0.35 + 0.35 * h1f(fk * 5.1);
        float seg = fract(t.x * 0.9 - time * spd + h1f(fk * 9.3));
        float along = smoothstep(0.0, 0.08, seg) * smoothstep(0.38, 0.12, seg);
        float w = 0.002 + 0.0035 * along;
        float d = abs(t.y - y);
        acc += (smoothstep(w, 0.0, d) * 0.85 + smoothstep(w * 6.0, 0.0, d) * 0.22) * along;
    }
    return acc;
}

// ---- Wind: wirbelnde Blätter ----
vec4 windLeaves(vec2 t, float asp, float time) {
    vec4 acc = vec4(0.0);
    for (int L = 0; L < 2; L++) {
        float fl = float(L);
        float cells = 3.5 + fl * 2.5;
        vec2 p = vec2(t.x * asp, t.y) * cells;
        p.x -= time * cells * (0.42 + fl * 0.25);
        p.y += sin(time * 1.7 + fl * 2.0 + p.x * 0.7) * 0.35;
        vec2 cell = floor(p); vec2 f = fract(p);
        float r = h1(cell + fl * 13.0);
        if (r < 0.22) {
            vec2 d = f - vec2(0.5, 0.3 + 0.4 * h1(cell + 2.0));
            float ang = time * (2.0 + 3.0 * h1(cell + 5.0)) + r * 6.28;
            float cs = cos(ang); float sn = sin(ang);
            vec2 rd = vec2(cs * d.x - sn * d.y, sn * d.x * 0.6 + cs * d.y);
            vec2 lp = rd / (0.3 + 0.12 * h1(cell + 8.0)) + 0.5;
            if (inside(lp)) {
                float idx = 4.0;
                if (h1(cell + 6.6) > 0.7) idx = 1.0;
                vec4 sp = sprite(idx, lp);
                acc.rgb = acc.rgb * (1.0 - sp.a) + sp.rgb; acc.a = acc.a + sp.a * (1.0 - acc.a);
            }
        }
    }
    return acc;
}

// ---- Wasser: Lichtspiel wie auf dem Grund eines Bachs (bewegte Zellränder) ----
float caustic(vec2 p, float time) {
    vec2 i = floor(p); vec2 f = fract(p);
    float d1 = 8.0; float d2 = 8.0;
    for (int y = -1; y <= 1; y++) {
        for (int x = -1; x <= 1; x++) {
            vec2 g = vec2(float(x), float(y));
            vec2 o = vec2(h1(i + g), h1(i + g + 17.3));
            o = 0.5 + 0.45 * sin(time * 0.9 + 6.2831 * o);
            float d = length(g + o - f);
            if (d < d1) { d2 = d1; d1 = d; } else if (d < d2) { d2 = d; }
        }
    }
    return exp(-(d2 - d1) * 9.0);
}

// ---- Bach: Glitzer-Strömung, fließt von links nach rechts ----
float flowGlints(vec2 t, float asp, float time) {
    float acc = 0.0;
    for (int L = 0; L < 3; L++) {
        float fl = float(L);
        vec2 p = vec2(t.x * asp * (2.5 + fl * 1.2), t.y * (14.0 + fl * 7.0));
        p.y += 0.3 * sin(p.x * 1.3 + time * 1.4 + fl);
        p.x -= time * (1.1 + fl * 0.45);
        vec2 cell = floor(p); vec2 f = fract(p);
        float r = h1(cell + fl * 11.0);
        if (r < 0.16) {
            float len = 0.15 + 0.25 * h1(cell + 4.0);
            float cx = 0.2 + 0.5 * h1(cell + 9.0);
            float ax = smoothstep(cx - len * 0.5, cx, f.x) * smoothstep(cx + len * 0.5, cx, f.x);
            float ay = smoothstep(0.09, 0.0, abs(f.y - 0.5 - 0.06 * sin(f.x * 6.0)));
            float tw = 0.5 + 0.5 * sin(time * 5.0 + r * 60.0);
            acc += ax * ay * tw * tw * (0.6 - fl * 0.15);
        }
    }
    return acc;
}

// ---- Wasser: aufsteigende Luftperlen ----
vec4 bubbles(vec2 t, float asp, float time) {
    vec4 acc = vec4(0.0);
    for (int L = 0; L < 3; L++) {
        float fl = float(L);
        float cells = 5.0 + fl * 4.0;
        vec2 p = vec2(t.x * asp, t.y) * cells;
        p.y += time * cells * (0.06 + fl * 0.03);
        p.x += sin(time * 2.0 + p.y * 1.3 + fl) * 0.12;
        vec2 cell = floor(p); vec2 f = fract(p);
        float r = h1(cell + fl * 7.7);
        if (r < 0.28) {
            float rad = 0.12 + 0.16 * h1(cell + 3.3);
            float d = length(f - vec2(0.5, 0.5));
            float rim = smoothstep(rad, rad * 0.82, d) - smoothstep(rad * 0.82, rad * 0.55, d) * 0.75;
            float hl = smoothstep(rad * 0.3, 0.0, length(f - vec2(0.5 - rad * 0.35, 0.5 - rad * 0.35)));
            float a = clamp(rim * 0.55 + hl * 0.8 + smoothstep(rad, 0.0, d) * 0.08, 0.0, 1.0);
            acc.rgb = acc.rgb * (1.0 - a) + vec3(0.85, 0.97, 1.0) * a; acc.a = acc.a + a * (1.0 - acc.a);
        }
    }
    return acc;
}

// Partikel (Raster-Zellen, 3 Ebenen): 11 Blüten, 12 Lichtpunkte, 13 Blätter, 14 Schnee. Ergebnis vormultipliziert.
vec4 particles(vec2 t, float asp, float time, float kind) {
    vec4 acc = vec4(0.0);
    for (int L = 0; L < 3; L++) {
        float fl = float(L);
        float cells = 4.0 + fl * 2.5;
        if (kind > 13.5) cells = 7.0 + fl * 5.0;
        float speed = 0.05 * (1.0 + fl * 0.6);
        if (kind > 13.5) speed = 0.09 * (1.0 + fl * 0.5);
        if (kind > 11.5 && kind < 12.5) speed = -0.02 * (1.0 + fl * 0.4);
        vec2 p = vec2(t.x * asp, t.y) * cells;
        p.y -= time * speed * cells;
        p.x += sin(time * 0.7 + fl * 1.7 + p.y * 0.45) * 0.3;
        vec2 cell = floor(p); vec2 f = fract(p);
        float r = h1(cell + fl * 17.0);
        float dens = 0.3;
        if (kind > 13.5) dens = 0.7;
        if (kind > 11.5 && kind < 12.5) dens = 0.25;
        if (r < dens) {
            vec2 cen = vec2(0.3 + 0.4 * h1(cell + 3.1), 0.3 + 0.4 * h1(cell + 5.7));
            vec2 d = f - cen;
            if (kind > 13.5) {
                float rad = (0.05 + 0.07 * h1(cell + 9.2)) * (0.7 + fl * 0.2);
                float a = smoothstep(rad, rad * 0.35, length(d)) * (0.6 + 0.3 * fl);
                acc.rgb = acc.rgb * (1.0 - a) + vec3(a); acc.a = acc.a + a * (1.0 - acc.a);
            } else if (kind > 11.5 && kind < 12.5) {
                float rad = 0.12 + 0.1 * h1(cell + 9.2);
                float tw = 0.5 + 0.5 * sin(time * 2.0 + r * 30.0);
                float a = smoothstep(rad, 0.0, length(d)) * 0.45 * tw;
                acc.rgb = acc.rgb * (1.0 - a) + vec3(1.0, 0.85, 0.5) * a; acc.a = acc.a + a * (1.0 - acc.a);
            } else {
                float ang = time * (h1(cell + 2.2) - 0.5) * 3.0 + r * 6.28;
                float cs = cos(ang); float sn = sin(ang);
                vec2 rd = vec2(cs * d.x - sn * d.y, sn * d.x + cs * d.y);
                float size = 0.36 + 0.16 * h1(cell + 4.4);
                vec2 lp = rd / size + 0.5;
                if (inside(lp)) {
                    float idx = 2.0 + floor(h1(cell + 6.6) * 1.99);
                    if (kind > 12.5) idx = floor(h1(cell + 6.6) * 1.99);
                    vec4 sp = sprite(idx, lp);
                    acc.rgb = acc.rgb * (1.0 - sp.a) + sp.rgb; acc.a = acc.a + sp.a * (1.0 - acc.a);
                }
            }
        }
    }
    return acc;
}

// Feiertags-Motive aus dem Atlas (16 Bilder): uPart = Tempo, Dichte, Größe, Schwanken; uPart2 = Drehen, Drift, Start, Anzahl
vec4 sprites(vec2 t, float asp, float time) {
    vec4 acc = vec4(0.0);
    for (int L = 0; L < 3; L++) {
        float fl = float(L);
        float cells = 3.2 + fl * 2.2;
        vec2 p = vec2(t.x * asp, t.y) * cells;
        p.y -= time * uPart.x * cells * (1.0 + fl * 0.5);
        p.x -= time * uPart2.y * cells * (1.0 + fl * 0.3);
        p.x += sin(time * 0.8 + fl * 1.7 + p.y * 0.45) * uPart.w;
        vec2 cell = floor(p); vec2 f = fract(p);
        float r = h1(cell + fl * 23.0);
        if (r < uPart.y) {
            vec2 cen = vec2(0.3 + 0.4 * h1(cell + 3.1), 0.3 + 0.4 * h1(cell + 5.7));
            vec2 d = f - cen;
            float ang = sin(time * (0.6 + h1(cell + 2.2)) + r * 6.28) * uPart2.x;
            float cs = cos(ang); float sn = sin(ang);
            vec2 rd = vec2(cs * d.x - sn * d.y, sn * d.x + cs * d.y);
            float size = (0.2 + 0.5 * uPart.z) * (0.75 + 0.5 * h1(cell + 4.4));
            vec2 lp = rd / size + 0.5;
            if (inside(lp)) {
                float idx = uPart2.z + floor(h1(cell + 6.6) * (uPart2.w - 0.01));
                vec4 sp = texture2D(uHoli, vec2((idx + clamp(lp.x, 0.01, 0.99)) / 16.0, clamp(lp.y, 0.01, 0.99)));
                if (uPart.x == 0.0 && uPart2.y > 0.0) sp *= 0.6 + 0.4 * abs(sin(time * 9.0 + r * 20.0));
                acc.rgb = acc.rgb * (1.0 - sp.a) + sp.rgb; acc.a = acc.a + sp.a * (1.0 - acc.a);
            }
        }
    }
    return acc;
}

vec3 confColor(float h) {
    if (h < 0.2) return vec3(1.0, 0.31, 0.47);
    if (h < 0.4) return vec3(1.0, 0.82, 0.24);
    if (h < 0.6) return vec3(0.31, 0.78, 1.0);
    if (h < 0.8) return vec3(0.47, 0.9, 0.47);
    return vec3(0.78, 0.47, 1.0);
}

vec4 confetti(vec2 t, float asp, float time) {
    vec4 acc = vec4(0.0);
    for (int L = 0; L < 3; L++) {
        float fl = float(L);
        float cells = 9.0 + fl * 6.0;
        vec2 p = vec2(t.x * asp, t.y) * cells;
        p.y -= time * 0.12 * cells * (1.0 + fl * 0.4);
        p.x += sin(time * 1.3 + fl + p.y * 0.6) * 0.4;
        vec2 cell = floor(p); vec2 f = fract(p);
        float r = h1(cell + fl * 31.0);
        if (r < 0.55) {
            vec2 d = f - vec2(0.3 + 0.4 * h1(cell + 1.7), 0.3 + 0.4 * h1(cell + 8.3));
            float ang = time * (h1(cell + 2.9) - 0.5) * 6.0 + r * 6.28;
            float cs = cos(ang); float sn = sin(ang);
            vec2 rd = vec2(cs * d.x - sn * d.y, sn * d.x + cs * d.y);
            float fw = 0.07 * (0.3 + 0.7 * abs(sin(time * 5.0 + r * 40.0)));
            float a = step(abs(rd.x), fw) * step(abs(rd.y), 0.13);
            vec3 col = confColor(h1(cell + 4.1));
            acc.rgb = acc.rgb * (1.0 - a) + col * a; acc.a = max(acc.a, a);
        }
    }
    return acc;
}

vec3 fireworks(vec2 t, float asp, float time) {
    vec3 acc = vec3(0.0);
    for (int i = 0; i < 4; i++) {
        float fi = float(i);
        float period = 2.4 + fi * 0.37;
        float tt = time + fi * 0.9;
        float cyc = floor(tt / period);
        float ph = fract(tt / period);
        vec2 cen = vec2(0.15 + 0.7 * h1(vec2(cyc, fi)), 0.08 + 0.4 * h1(vec2(fi, cyc + 3.0)));
        vec2 d = (t - cen) * vec2(asp, 1.0);
        float dist = length(d);
        float rad = 0.22 * (1.0 - pow(1.0 - ph, 3.0)) * (0.7 + 0.5 * h1(vec2(cyc, fi + 9.0)));
        float ang = atan(d.y, d.x);
        float rays = pow(max(0.0, cos(ang * 13.0 + cyc)), 12.0);
        float ring = exp(-pow((dist - rad) / 0.018, 2.0)) * (0.35 + rays);
        float trail = smoothstep(rad, 0.0, dist) * rays * 0.35 * step(dist, rad);
        float fade = (1.0 - ph) * (1.0 - ph);
        vec3 col = confColor(h1(vec2(cyc, fi + 5.0)));
        acc += (col * 0.8 + 0.2) * (ring + trail) * fade * 1.4;
    }
    return acc;
}

vec3 bokeh(vec2 t, float asp, float time) {
    vec3 acc = vec3(0.0);
    for (int L = 0; L < 2; L++) {
        float fl = float(L);
        float cells = 4.0 + fl * 3.0;
        vec2 p = vec2(t.x * asp, t.y) * cells + vec2(time * 0.03 * (fl + 1.0), sin(time * 0.2 + fl) * 0.2);
        vec2 cell = floor(p); vec2 f = fract(p);
        float r = h1(cell + fl * 7.0);
        if (r < 0.6) {
            float rad = 0.22 + 0.2 * h1(cell + 2.0);
            float a = smoothstep(rad, rad * 0.75, length(f - vec2(0.5 + 0.2 * (h1(cell + 4.0) - 0.5), 0.5)));
            float tw = 0.6 + 0.4 * sin(time * (1.0 + r * 2.0) + r * 20.0);
            acc += mix(uBok1, uBok2, step(0.5, h1(cell + 9.0))) * a * 0.32 * tw;
        }
    }
    return acc * (1.0 - smoothstep(0.55, 0.95, t.y) * 0.6);
}

void main() {
    vec2 t = uA * vUv + uB;
    float asp = uSize.x / uSize.y;
    float time = uTime;
    float fr = floor(time * 24.0);
    float s = uStr;
    vec2 st = t;

    // ---- Geometrie (Wackeln, Wölbung, Rahmen, Pixel, Störungen) ----
    if (uF[3] > 0.5) st += vec2(sin(time * 11.0) * 0.0012 + (h1f(fr) - 0.5) * 0.0016,
                                cos(time * 7.0) * 0.0016 + (h1f(fr + 3.0) - 0.5) * 0.0022) * s;
    if (uF[36] > 0.5) st += vec2(0.6 * sin(t.x * 22.0 - time * 3.6 + sin(t.y * 9.0)),
                                 sin(t.x * 17.0 - time * 3.0 + t.y * 11.0) + 0.5 * sin(t.x * 41.0 - time * 5.2)) * 0.0013 * s;
    float outside = 0.0;
    if (uF[11] > 0.5) {
        vec2 q = st - 0.5;
        q *= 1.0 + 0.22 * s * dot(q, q);
        st = q + 0.5;
        if (!inside(st)) outside = 1.0;
    }
    float frame = 0.0;
    if (uF[12] > 0.5) {
        vec2 lo = vec2(0.05, 0.05 * asp);
        vec2 hi = vec2(0.95, 1.0 - 0.05 * asp * 3.6);
        if (t.x < lo.x || t.x > hi.x || t.y < lo.y || t.y > hi.y) frame = 1.0;
        float sc = hi.x - lo.x;
        st = vec2(0.5) + (st - (lo + hi) * 0.5) / sc;
    }
    if (uLook > 8.5 && uLook < 9.5) {
        float n = mix(150.0, 34.0, s);
        vec2 cells = vec2(n, n / asp);
        st = (floor(st * cells) + 0.5) / cells;
    }
    if (uF[7] > 0.5) {
        float band = fract(time * 0.11);
        if (abs(t.y - band) < 0.04) st.x += (h1(vec2(floor(t.y * 180.0), fr)) - 0.5) * 0.03 * s;
        if (h1f(fr * 1.7) > 0.96) st.x += (h1f(fr) - 0.5) * 0.02 * s;
    }

    vec3 c;
    if (uF[10] > 0.5) {
        float o = 0.004 * s;
        c = vec3(scene(st + vec2(o, 0.0)).r, scene(st).g, scene(st - vec2(o, 0.0)).b);
    } else c = scene(st);
    // ---- Spiegelreflex: Hintergrund unscharf (Person scharf), helle Stellen werden zu runden Bokeh-Scheiben ----
    float pmask = 1.0;
    if (uMaskOn > 0.5) pmask = smoothstep(0.3, 0.7, texture2D(uMask, uMA * t + uMB).r);
    if (uF[39] > 0.5 && uMaskOn > 0.5 && pmask < 0.98) {
        float R = mix(0.008, 0.034, uP[0]) * (0.6 + 0.4 * s) * (1.0 - pmask);
        float hk = uF[40] > 0.5 ? mix(2.0, 14.0, uP[1]) : 0.0;
        vec3 acc = vec3(0.0); float wsum = 0.0;
        for (int i = 0; i < 28; i++) {
            float fi = float(i);
            float r = sqrt((fi + 0.5) / 28.0);
            float a = fi * 2.39996;
            vec2 o = vec2(cos(a), sin(a) * asp) * r * R;
            vec3 sm = scene(st + o);
            float pm2 = smoothstep(0.3, 0.7, texture2D(uMask, uMA * (t + o) + uMB).r);
            float hl = smoothstep(0.82, 1.0, lum(sm));
            float w = (1.0 + hk * hl) * (1.0 - 0.92 * pm2);
            acc += sm * w; wsum += w;
        }
        if (wsum > 0.01) c = mix(c, acc / wsum, 1.0 - pmask);
    }
    // Weniger Nachschärfen: Handy-Überschärfung sanft zurücknehmen (vor allem auf der Person)
    if (uF[42] > 0.5) {
        vec2 px = vec2(1.0 / uSize.x, 1.0 / uSize.y) * 1.2;
        vec3 bl = (scene(st + vec2(px.x, 0.0)) + scene(st - vec2(px.x, 0.0)) + scene(st + vec2(0.0, px.y)) + scene(st - vec2(0.0, px.y))) * 0.25;
        c = mix(c, bl, 0.55 * pmask * s);
    }
    if (uLook > 5.5 && uLook < 6.5) c = (c * 2.0 + scene(st + vec2(0.003, 0.0)) + scene(st - vec2(0.003, 0.0))) * 0.25;

    // ---- Farbstimmung ----
    float L = lum(c);
    vec3 g = c;
    float edge = 0.0;
    if (uLook < 1.5) { g = con(vec3(L), 1.25) * vec3(1.0, 0.98, 0.92); }
    else if (uLook < 2.5) { g = sat(c, 0.75) * vec3(1.08, 0.98, 0.82) + vec3(0.06, 0.03, 0.0); g = con(g, 0.92); }
    else if (uLook < 3.5) { g = con(sat(c, 1.55), 1.12) * vec3(1.05, 1.0, 0.95); }
    else if (uLook < 4.5) {
        g = con(c, 1.15);
        vec3 tint = mix(vec3(0.0, 0.55, 0.65), vec3(1.25, 0.75, 0.35), smoothstep(0.2, 0.8, L));
        g = mix(g, g * tint * 1.3, 0.45);
    }
    else if (uLook < 5.5) { g = con(vec3(L) * vec3(1.15, 0.9, 0.6), 1.3); }
    else if (uLook < 6.5) { g = con(sat(c, 0.8) * vec3(1.05, 1.0, 0.95) + vec3(0.02, 0.0, 0.04), 0.9); }
    else if (uLook < 7.5) { g = con(sat(c, 1.1), 1.1); }
    else if (uLook < 8.5) {
        g = con(sat(c, 0.8), 0.85) + vec3(0.05, 0.06, 0.04);
        g = mix(g, g * vec3(0.9, 1.05, 1.02), 1.0 - smoothstep(0.0, 0.5, L));
        g = mix(g, g * vec3(1.08, 1.02, 0.9), smoothstep(0.5, 1.0, L));
    }
    else if (uLook < 9.5) {
        if (uF[13] > 0.5) {
            float q = floor(clamp(L, 0.0, 0.999) * 4.0);
            g = vec3(0.06, 0.22, 0.06);
            if (q > 0.5) g = vec3(0.19, 0.38, 0.19);
            if (q > 1.5) g = vec3(0.55, 0.67, 0.06);
            if (q > 2.5) g = vec3(0.70, 0.80, 0.30);
        } else g = floor(clamp(sat(c, 1.3), 0.0, 1.0) * 4.0 + 0.5) / 4.0;
    }
    else if (uLook < 10.5) {
        if (uF[15] > 0.5) {
            vec2 px = vec2(1.5 / uSize.x, 0.0); vec2 py = vec2(0.0, 1.5 / uSize.y);
            float e = abs(lum(scene(st + px)) - lum(scene(st - px))) + abs(lum(scene(st + py)) - lum(scene(st - py)));
            edge = smoothstep(0.06, 0.18, e);
        }
        vec3 poster = floor(clamp(sat(c, 1.5), 0.0, 1.0) * 4.0 + 0.5) / 4.0;
        g = poster;
        if (uF[14] > 0.5) {
            vec2 pp = vec2(t.x * uSize.x, t.y * uSize.y) / 9.0;
            pp = vec2(pp.x + pp.y, pp.y - pp.x) * 0.7071;
            vec2 cell = fract(pp) - 0.5;
            float rr = sqrt(clamp(1.0 - L, 0.0, 1.0)) * 0.55;
            float dt = smoothstep(rr + 0.06, rr - 0.06, length(cell));
            g = mix(poster, poster * 0.35, dt * 0.75);
        }
        g = mix(g, vec3(0.05), edge);
    }
    else if (uLook < 11.5) { g = sat(c, 1.25) * 1.05 + vec3(0.03, 0.02, 0.04); g *= vec3(1.0, 1.04, 1.0); }
    else if (uLook < 12.5) { g = sat(c * vec3(1.12, 1.02, 0.85) + vec3(0.04, 0.02, 0.0), 1.15); }
    else if (uLook < 13.5) {
        vec3 o = c; float gr = max(0.0, c.g - max(c.r, c.b));
        o.r += gr * 1.2; o.g -= gr * 0.4;
        g = sat(o, 1.1) * vec3(1.1, 0.95, 0.75);
    }
    else if (uLook < 14.5) { g = sat(c, 0.7) * vec3(0.88, 0.98, 1.15) + vec3(0.03, 0.05, 0.08); }
    else if (uLook < 15.5) {
        g = con(sat(c, 1.5), 1.2);
        g = mix(g, g * mix(vec3(0.3, 0.9, 1.15), vec3(1.3, 0.55, 1.1), smoothstep(0.25, 0.75, L)), 0.5);
    }
    else if (uLook < 16.5) {
        float m = pow(clamp(L, 0.0, 1.0), 1.25);
        g = vec3(m * 0.22, m * 1.15, m * 0.38);
        g = max(con(g, 1.45) - 0.03, 0.0);
        g += vec3(0.0, 0.025, 0.01);
    }
    else if (uLook < 17.5) {
        // Comic: Regler uP[0..6] (Konturen Stärke/Details, Punkte Menge/Größe, Farbe, Stufen, Helligkeit)
        float px1 = max(uSize.x, uSize.y) / 1920.0;
        float Lb = clamp(L + (uP[6] - 0.5) * 0.3, 0.0, 1.0);
        vec3 col = sat(c * (Lb / max(L, 0.02)), mix(0.8, 2.6, uP[4]));
        if (uF[23] > 0.5) {
            float n = floor(mix(3.0, 8.0, uP[5]) + 0.5) - 1.0;
            float lvl = floor(Lb * n + 0.55) / n;
            col = clamp(col * (max(lvl, 0.1) / max(Lb, 0.05)), 0.0, 1.0);
        }
        g = con(col, 1.15);
        if (uF[14] > 0.5) {
            float cellPx = mix(4.0, 16.0, uP[3]) * max(px1, 0.5);
            vec2 pp = vec2(t.x * uSize.x, t.y * uSize.y) / cellPx;
            pp = vec2(pp.x + pp.y, pp.y - pp.x) * 0.7071;
            vec2 cell = fract(pp) - 0.5;
            float cut = mix(0.25, 0.75, uP[2]);
            float rr = sqrt(clamp(cut - Lb, 0.0, 1.0)) * 0.8;
            g = mix(g, g * 0.2, smoothstep(rr + 0.05, rr - 0.05, length(cell)) * mix(0.5, 0.95, uP[2]));
        }
        if (uF[15] > 0.5) {
            float w = (1.0 + 3.5 * uP[0]) * max(px1, 0.5);
            vec2 px = vec2(w / uSize.x, 0.0); vec2 py = vec2(0.0, w / uSize.y);
            float e = abs(lum(scene(st + px)) - lum(scene(st - px))) + abs(lum(scene(st + py)) - lum(scene(st - py)));
            e += 0.5 * (abs(lum(scene(st + px + py)) - lum(scene(st - px - py))) + abs(lum(scene(st + px - py)) - lum(scene(st - px + py))));
            float lo = mix(0.16, 0.03, uP[1]);
            g = mix(g, vec3(0.03), smoothstep(lo, lo + 0.1, e) * mix(0.55, 1.0, uP[0]));
        }
        g *= vec3(1.02, 1.0, 0.94);
    }
    else if (uLook > 33.5 && uLook < 34.5) {
        g = c;
        if (uF[41] > 0.5) {
            // Filmkurve: weiche Lichter (kein Ausfressen), satte, leicht angehobene Schatten, Hauttöne schonen
            vec3 x = c * 0.92;
            x = (x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14);
            x = con(x * 1.06, 1.06);
            float Lx = lum(x);
            x = sat(x, mix(1.1, 0.95, smoothstep(0.6, 1.0, Lx)));
            vec3 warm = mix(vec3(0.95, 1.0, 1.06), vec3(1.05, 1.0, 0.92), uP[3]);
            x *= mix(vec3(1.0), warm, 0.8);
            x = mix(x, x * vec3(0.97, 1.0, 1.03), 1.0 - smoothstep(0.0, 0.35, Lx)); // kühle Schatten
            g = x;
        }
    }
    else {
        g = con(sat(c, uGr.x), uGr.y) * uGm + uGa;
    }
    c = mix(c, clamp(g, 0.0, 1.0), mix(0.45, 1.0, s));

    // ---- Effekte ----
    if (uF[20] > 0.5) {
        vec3 b = vec3(0.0);
        for (int i = 0; i < 8; i++) {
            float a = float(i) * 0.785;
            vec2 o = vec2(cos(a), sin(a) * asp) * 0.014;
            b += max(scene(st + o) - 0.55, 0.0);
        }
        vec3 gc = vec3(1.0, 0.6, 1.0);
        if (uLook > 15.5 && uLook < 16.5) gc = vec3(0.2, 1.0, 0.4);
        c += b * 0.45 * s * gc;
    }
    if (uF[21] > 0.5) {
        vec3 grad = mix(vec3(0.6, 0.2, 0.85), vec3(1.0, 0.5, 0.25), t.y);
        c = mix(c, c * grad * 1.6, 0.35 * s);
    }
    if (uF[18] > 0.5) {
        vec2 v = (t - vec2(0.88, -0.08)) * vec2(asp, 1.0);
        float ang = atan(v.y, v.x);
        float rays = pow(max(0.0, sin(ang * 14.0 + time * 0.4)), 6.0) * 0.6 + pow(max(0.0, sin(ang * 23.0 - time * 0.3)), 8.0) * 0.4;
        float fall = exp(-length(v) * 2.0);
        c += vec3(1.0, 0.85, 0.55) * (rays * 0.5 + 0.45) * fall * 0.6 * s;
    }
    if (uF[4] > 0.5) {
        vec2 p1 = vec2(0.08 + 0.1 * sin(time * 0.3), 0.3 + 0.2 * sin(time * 0.21));
        vec2 p2 = vec2(0.96, 0.75 + 0.15 * cos(time * 0.17));
        vec2 d1 = (t - p1) * vec2(asp, 1.0); vec2 d2 = (t - p2) * vec2(asp, 1.0);
        float l = exp(-dot(d1, d1) * 6.0) + exp(-dot(d2, d2) * 8.0);
        c += vec3(1.0, 0.45, 0.15) * l * 0.45 * (0.6 + 0.4 * sin(time * 0.9)) * s;
    }
    if (uF[19] > 0.5) {
        float e = min(min(t.x, 1.0 - t.x) * asp, min(t.y, 1.0 - t.y));
        vec2 np = t * vec2(asp, 1.0);
        float n = noise(np * 40.0) * 0.6 + noise(np * 120.0) * 0.4;
        float fz = smoothstep(0.07 * s + 0.015, 0.0, e - n * 0.05);
        c = mix(c, vec3(0.92, 0.97, 1.0), fz * 0.75);
    }
    if (uF[2] > 0.5) c *= 1.0 + (h1f(fr) - 0.5) * 0.16 * s;
    if (uF[0] > 0.5) {
        float gn = h1(t * uSize * 0.5 + vec2(fr * 1.31, fr * 2.17)) - 0.5;
        float k = 0.12;
        if (uLook < 1.5) k = 0.2;
        if (uLook > 33.5 && uLook < 34.5) k = mix(0.025, 0.11, uP[2]) * (1.2 - lum(c) * 0.6) / max(s, 0.2);
        c += gn * k * s;
    }
    if (uF[1] > 0.5) {
        for (int i = 0; i < 3; i++) {
            float fi = float(i);
            float on = step(0.55, h1f(fr * 0.37 + fi * 7.7));
            float x0 = h1f(floor(time * 3.0) + fi * 13.1) + (h1f(fr + fi) - 0.5) * 0.01;
            c = mix(c, vec3(0.9), on * smoothstep(0.0012, 0.0, abs(t.x - x0)) * 0.7 * s);
        }
        vec2 gp = t * vec2(60.0, 60.0 / asp);
        vec2 dg = floor(gp);
        if (h1(dg + fr * 0.13) > 0.996) {
            vec2 dc = fract(gp) - 0.5 + (h1(dg) - 0.5) * 0.3;
            c = mix(c, vec3(0.05), smoothstep(0.35, 0.1, length(dc)) * s);
        }
    }
    if (uF[8] > 0.5) {
        float sl = 0.5 + 0.5 * sin(t.y * uSize.y * 3.14159 / 1.5);
        c *= mix(1.0, 0.72 + 0.28 * sl, s);
    }
    if (uF[7] > 0.5) {
        float band = fract(time * 0.11);
        float nb = smoothstep(0.04, 0.0, abs(t.y - band));
        float nz = h1(floor(t * uSize * 0.5) + fr);
        c = mix(c, vec3(nz), nb * 0.35 * s);
    }
    if (uLook > 6.5 && uLook < 7.5) {
        float m = mod(floor(t.x * uSize.x), 3.0);
        vec3 mk = vec3(1.0, 0.75, 0.75);
        if (m > 0.5) mk = vec3(0.75, 1.0, 0.75);
        if (m > 1.5) mk = vec3(0.75, 0.75, 1.0);
        c *= mix(vec3(1.0), mk * 1.15, 0.6 * s);
    }
    float vig = 0.15;
    if (uLook < 2.5 || (uLook > 4.5 && uLook < 5.5) || (uLook > 6.5 && uLook < 8.5) || (uLook > 13.5 && uLook < 14.5)) vig = 0.55;
    if ((uLook > 3.5 && uLook < 4.5) || uLook > 14.5) vig = 0.35;
    if (uLook > 17.5) vig = uGr.z;
    c *= 1.0 - vig * s * smoothstep(0.3, 0.8, length(t - 0.5) * 1.25);

    if (uF[22] > 0.5) {
        float cols = 30.0 + 20.0 * (1.0 - s);
        float rows = cols / asp;
        vec2 p = vec2(t.x * cols, t.y * rows);
        float ci = floor(p.x);
        float spd = 0.5 + 1.1 * h1f(ci * 1.37);
        float len = 6.0 + 16.0 * h1f(ci * 3.3);
        float headPos = mod(time * spd * 7.0 + h1f(ci * 7.1) * 60.0, rows + len + 4.0);
        float cy = floor(p.y);
        float dist = headPos - cy;
        vec3 rain = vec3(0.0);
        if (dist > 0.0 && dist < len) {
            float gi = floor(h1(vec2(ci, cy) + floor(time * (2.0 + 6.0 * h1f(ci)))) * 15.99);
            vec2 f = fract(p);
            float a = texture2D(uGlyph, vec2((gi + clamp(f.x, 0.02, 0.98)) / 16.0, f.y)).a;
            float fade = 1.0 - dist / len;
            float hb = smoothstep(1.5, 0.0, dist);
            rain = mix(vec3(0.05, 0.95, 0.3), vec3(0.8, 1.0, 0.85), hb) * a * (0.15 + 0.85 * fade * fade);
        }
        float vis = 1.0;
        if (uF[17] > 0.5 && uMaskOn > 0.5) vis = 1.0 - smoothstep(0.35, 0.75, texture2D(uMask, uMA * t + uMB).r);
        c += rain * vis * (0.7 + 0.5 * s);
    }
    // ---- Feiertage ----
    float behindVis = 1.0;
    if (uF[17] > 0.5 && uMaskOn > 0.5) behindVis = 1.0 - smoothstep(0.35, 0.75, texture2D(uMask, uMA * t + uMB).r);
    if (uF[27] > 0.5) c += bokeh(t, asp, time) * mix(0.6, 1.2, s);
    if (uF[28] > 0.5) {
        vec2 np = vec2(t.x * asp * 3.0 + time * 0.05, t.y * 2.5);
        float fg = (noise(np) * 0.6 + noise(np * 2.3 - time * 0.04) * 0.4) * smoothstep(0.5, 1.0, t.y);
        c = mix(c, vec3(0.78, 0.76, 0.88), clamp(fg * 1.7 * s, 0.0, 0.85));
    }
    if (uF[26] > 0.5) c += fireworks(t, asp, time) * behindVis * mix(0.6, 1.2, s);
    if (uF[29] > 0.5) {
        for (int k = 0; k < 4; k++) {
            float fk = float(k);
            float y = 0.06 + fk * 0.08 + 0.02 * sin(t.x * asp * 11.0 + fk * 1.7 + time * 1.4);
            float a = smoothstep(0.006, 0.002, abs(t.y - y));
            c = mix(c, confColor(fract(fk * 0.23 + 0.1)), a);
        }
    }
    if (uF[32] > 0.5) {
        vec4 sn = particles(t, asp, time, 14.0);
        c = c * (1.0 - sn.a * behindVis) + sn.rgb * behindVis;
    }
    if (uF[35] > 0.5) {
        vec2 cp = vec2(t.x * asp * 2.6 - time * 0.45, t.y * 5.5);
        float ca = caustic(cp, time) * 0.65 + caustic(cp * 1.6 + vec2(3.1 - time * 0.3, 1.7), time * 1.3) * 0.35;
        ca = ca * ca;
        c += vec3(0.75, 0.95, 1.0) * ca * 0.26 * s * (0.6 + 0.4 * t.y);
    }
    if (uF[33] > 0.5) c = mix(c, vec3(1.0), clamp(windStreaks(t, asp, time) * (0.45 + 0.4 * s), 0.0, 0.9) * behindVis);
    if (uF[34] > 0.5) {
        vec4 lv = windLeaves(t, asp, time);
        c = c * (1.0 - lv.a * behindVis) + lv.rgb * behindVis;
    }
    if (uF[38] > 0.5) c = mix(c, vec3(0.9, 0.98, 1.0), clamp(flowGlints(t, asp, time) * (0.5 + 0.5 * s), 0.0, 0.7) * behindVis);
    if (uF[37] > 0.5) {
        vec4 bb = bubbles(t, asp, time);
        c = c * (1.0 - bb.a * behindVis) + bb.rgb * behindVis;
    }
    if (uF[24] > 0.5) {
        vec4 sp = sprites(t, asp, time);
        c = c * (1.0 - sp.a * behindVis) + sp.rgb * behindVis;
    }
    if (uF[25] > 0.5) {
        vec4 cf = confetti(t, asp, time);
        c = c * (1.0 - cf.a * behindVis) + cf.rgb * behindVis;
    }
    if (uF[16] > 0.5) {
        vec4 pa = particles(t, asp, time, uLook);
        float vis = 1.0;
        if (uF[17] > 0.5 && uMaskOn > 0.5) {
            float m = texture2D(uMask, uMA * t + uMB).r;
            vis = 1.0 - smoothstep(0.35, 0.75, m);
        }
        c = c * (1.0 - pa.a * vis) + pa.rgb * vis;
    }
    if (uF[6] > 0.5 && (t.y < 0.11 || t.y > 0.89)) c = vec3(0.0);
    if (uF[5] > 0.5) {
        vec2 q = abs(t - 0.5) * vec2(asp, 1.0);
        vec2 hb = vec2(0.5 * asp, 0.5) - 0.03;
        float dd = length(max(q - (hb - 0.06), 0.0)) - 0.06;
        c *= smoothstep(0.004, -0.004, dd);
    }
    if (outside > 0.5) c = vec3(0.0);
    if (frame > 0.5) c = vec3(0.96, 0.95, 0.92) * (0.97 + 0.03 * noise(t * uSize * 0.2));
    if (uF[30] > 0.5) {
        vec2 dt = t;
        if (uTextFlip > 0.5) dt.x = 1.0 - dt.x;
        vec4 dc = texture2D(uDeco, dt);
        c = c * (1.0 - dc.a) + dc.rgb;
    }
    if (uF[9] > 0.5) {
        float tx = t.x;
        if (uTextFlip > 0.5) tx = 1.0 - t.x;
        float ws = 0.42; float hs = ws * uStampAsp * asp;
        vec2 r1 = (vec2(tx, t.y) - vec2(0.06, 0.05)) / vec2(ws, hs);
        vec2 r2 = (vec2(tx, t.y) - vec2(0.06, 0.94 - hs)) / vec2(ws, hs);
        vec4 sp = vec4(0.0);
        if (inside(r1)) sp = texture2D(uStamp, vec2(r1.x, r1.y * 0.5));
        if (inside(r2)) sp = texture2D(uStamp, vec2(r2.x, 0.5 + r2.y * 0.5));
        c = c * (1.0 - sp.a) + sp.rgb;
    }
    gl_FragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
"""

    /** Logo und Bauchbinde nach dem Look darüberlegen (bleiben scharf). */
    const val OVERLAY_FS = """
precision mediump float;
varying vec2 vUv;
uniform sampler2D uLogo;
uniform float uHasLogo;
uniform vec4 uRect;
uniform float uAlpha;
uniform float uFix;
uniform sampler2D uLower;
uniform vec4 uLowerRect;
uniform float uLowerAlpha;
uniform float uTint;
uniform mat3 uColor;
uniform vec3 uOff;
vec2 dih(vec2 a, float k) {
    if (k > 3.5) a.x = 1.0 - a.x;
    float r = mod(k, 4.0);
    if (r > 0.5) a = vec2(1.0 - a.y, a.x);
    if (r > 1.5) a = vec2(1.0 - a.y, a.x);
    if (r > 2.5) a = vec2(1.0 - a.y, a.x);
    return a;
}
void main() {
    vec2 d = dih(vec2(vUv.x, 1.0 - vUv.y), uFix);
    vec4 o = vec4(0.0);
    if (uHasLogo > 0.5) {
        vec2 luv = (d - uRect.xy) / uRect.zw;
        if (luv.x >= 0.0 && luv.x <= 1.0 && luv.y >= 0.0 && luv.y <= 1.0) o = texture2D(uLogo, luv) * uAlpha;
    }
    if (uLowerAlpha > 0.0) {
        vec2 bu = (d - uLowerRect.xy) / uLowerRect.zw;
        if (bu.x >= 0.0 && bu.x <= 1.0 && bu.y >= 0.0 && bu.y <= 1.0) {
            vec4 b = texture2D(uLower, bu) * uLowerAlpha;
            o = o * (1.0 - b.a) + b;
        }
    }
    if (uTint > 0.5 && o.a > 0.0) o.rgb = clamp(uColor * o.rgb + uOff * o.a, 0.0, o.a);
    gl_FragColor = o;
}
"""

    fun compile(type: Int, src: String): Int {
        val sh = GLES20.glCreateShader(type)
        GLES20.glShaderSource(sh, src)
        GLES20.glCompileShader(sh)
        val ok = IntArray(1)
        GLES20.glGetShaderiv(sh, GLES20.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) {
            Log.e("MoCam", "Look-Shader: " + GLES20.glGetShaderInfoLog(sh))
            GLES20.glDeleteShader(sh); return 0
        }
        return sh
    }

    fun program(vs: String, fs: String): Int {
        val v = compile(GLES20.GL_VERTEX_SHADER, vs); if (v == 0) return 0
        val f = compile(GLES20.GL_FRAGMENT_SHADER, fs); if (f == 0) return 0
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, v); GLES20.glAttachShader(p, f)
        GLES20.glLinkProgram(p)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) { Log.e("MoCam", "Look-Link: " + GLES20.glGetProgramInfoLog(p)); GLES20.glDeleteProgram(p); return 0 }
        return p
    }

    fun tex2D(): Int {
        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        val px = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder())
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, 1, 1, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, px)
        return t[0]
    }

    fun fbuf(vararg v: Float): FloatBuffer =
        ByteBuffer.allocateDirect(v.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(v); position(0) }

    /** Werte eines Looks für den Shader. */
    class Params(
        val look: Int, val strength: Float, val parts: Set<LookPart>,
        /** Feinregler-Werte uP[0..7] */
        val tune: FloatArray = FloatArray(8) { 0.5f }
    ) {
        val flags = FloatArray(44).also { a ->
            parts.forEach { if (it.idx < a.size) a[it.idx] = 1f }
            // uF[30] = Deko-Bild aktiv (Grußtext und/oder Deko)
            a[31] = 0f
            a[30] = if (LookPart.GREETING in parts || LookPart.DECOR in parts) 1f else 0f
        }
        val holiday: Holiday? get() = def(look)?.holiday
        val needsMask get() = LookPart.DOF in parts || LookPart.BEHIND in parts && listOf(LookPart.PARTICLES, LookPart.RAIN, LookPart.SPRITES,
            LookPart.CONFETTI, LookPart.FIREWORK, LookPart.SNOW, LookPart.WIND, LookPart.LEAVES, LookPart.BUBBLES, LookPart.FLOW).any { it in parts }
    }
}

/**
 * Der Look-Pass im GL-Kontext eines Prozessors (oder für Fotos): Programm, Atlas-, Stempel- und
 * Masken-Texturen. Muss im GL-Thread mit aktivem Kontext benutzt werden.
 */
class LookProgram {
    var program = 0; private set
    private var overlay = 0
    private var atlasTex = 0
    private var stampTex = 0
    private var glyphTex = 0
    private var glyphUp = false
    private var holiTex = 0
    private var holiUp = false
    private var decoTex = 0
    private var decoGen = -1
    private var atlasUp = false
    private var stampGen = -1
    private val quadPos = Looks.fbuf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
    private val quadUv = Looks.fbuf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)
    private val loc = HashMap<String, Int>()
    private val oloc = HashMap<String, Int>()

    fun init(): Boolean {
        program = Looks.program(Looks.VS, Looks.LOOK_FS)
        overlay = Looks.program(Looks.VS, Looks.OVERLAY_FS)
        atlasTex = Looks.tex2D()
        stampTex = Looks.tex2D()
        glyphTex = Looks.tex2D()
        holiTex = Looks.tex2D()
        decoTex = Looks.tex2D()
        return program != 0
    }

    private fun u(name: String) = loc.getOrPut(name) { GLES20.glGetUniformLocation(program, name) }
    private fun ou(name: String) = oloc.getOrPut(name) { GLES20.glGetUniformLocation(overlay, name) }

    private fun uploadStatics() {
        if (!atlasUp) Looks.atlas?.let {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, atlasTex); GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, it, 0); atlasUp = true
        }
        if (!holiUp) Looks.holiAtlas?.let {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, holiTex); GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, it, 0); holiUp = true
        }
        if (!glyphUp) Looks.glyphs?.let {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, glyphTex); GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, it, 0); glyphUp = true
        }
        if (stampGen != Looks.stampGen) Looks.stamp?.let {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, stampTex); GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, it, 0); stampGen = Looks.stampGen
        }
    }

    private fun quad(p: Int) {
        val aPos = GLES20.glGetAttribLocation(p, "aPos")
        val aUv = GLES20.glGetAttribLocation(p, "aUv")
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, quadPos)
        GLES20.glEnableVertexAttribArray(aUv)
        GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, 0, quadUv)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aUv)
    }

    /**
     * @param a,b    Abbildung Ausgabe-uv → aufrechtes sichtbares Bild t (0..1, y nach unten): t = A·uv + b
     * @param size   Breite/Höhe des aufrechten Bildes in Pixeln
     * @param ma,mb  Abbildung t → Koordinate in der Personen-Maske
     */
    fun draw(sceneTex: Int, p: Looks.Params, a: FloatArray, b: FloatArray, size: FloatArray, time: Float,
             textFlip: Boolean, maskTex: Int, maskOn: Boolean, ma: FloatArray, mb: FloatArray, decoOverride: Bitmap? = null) {
        uploadStatics()
        if (decoOverride != null) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, decoTex); GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, decoOverride, 0); decoGen = -2
        } else if (decoGen != Looks.decoGen) {
            val d = Looks.deco
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, decoTex)
            if (d != null && !d.isRecycled) GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, d, 0)
            else GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, 1, 1, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE,
                ByteBuffer.allocateDirect(4))
            decoGen = Looks.decoGen
        }
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, sceneTex)
        GLES20.glUniform1i(u("uScene"), 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, atlasTex)
        GLES20.glUniform1i(u("uAtlas"), 1)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE2); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, stampTex)
        GLES20.glUniform1i(u("uStamp"), 2)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE3); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, maskTex)
        GLES20.glUniform1i(u("uMask"), 3)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE4); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, glyphTex)
        GLES20.glUniform1i(u("uGlyph"), 4)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE5); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, holiTex)
        GLES20.glUniform1i(u("uHoli"), 5)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE6); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, decoTex)
        GLES20.glUniform1i(u("uDeco"), 6)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        val h = p.holiday
        if (h != null) {
            GLES20.glUniform3f(u("uGm"), h.mul[0], h.mul[1], h.mul[2])
            GLES20.glUniform3f(u("uGa"), h.add[0], h.add[1], h.add[2])
            GLES20.glUniform3f(u("uGr"), h.sat, h.con, h.vig)
            GLES20.glUniform4f(u("uPart"), h.part[0], h.part[1], h.part[2], h.part[3])
            GLES20.glUniform4f(u("uPart2"), h.part2[0], h.part2[1], h.part2[2], h.part2[3])
            GLES20.glUniform3f(u("uBok1"), h.bokeh1[0], h.bokeh1[1], h.bokeh1[2])
            GLES20.glUniform3f(u("uBok2"), h.bokeh2[0], h.bokeh2[1], h.bokeh2[2])
        }
        GLES20.glUniformMatrix2fv(u("uA"), 1, false, a, 0)
        GLES20.glUniform2f(u("uB"), b[0], b[1])
        val det = a[0] * a[3] - a[2] * a[1]
        val inv = if (kotlin.math.abs(det) < 1e-6f) floatArrayOf(1f, 0f, 0f, 1f)
            else floatArrayOf(a[3] / det, -a[1] / det, -a[2] / det, a[0] / det)
        GLES20.glUniformMatrix2fv(u("uAi"), 1, false, inv, 0)
        GLES20.glUniformMatrix2fv(u("uMA"), 1, false, ma, 0)
        GLES20.glUniform2f(u("uMB"), mb[0], mb[1])
        GLES20.glUniform1f(u("uMaskOn"), if (maskOn) 1f else 0f)
        GLES20.glUniform2f(u("uSize"), size[0], size[1])
        GLES20.glUniform1f(u("uTime"), time)
        GLES20.glUniform1f(u("uLook"), p.look.toFloat())
        GLES20.glUniform1f(u("uStr"), p.strength)
        GLES20.glUniform1f(u("uTextFlip"), if (textFlip) 1f else 0f)
        GLES20.glUniform1f(u("uStampAsp"), Looks.STAMP_ASPECT)
        GLES20.glUniform1fv(u("uF"), p.flags.size, p.flags, 0)
        GLES20.glUniform1fv(u("uP"), p.tune.size, p.tune, 0)
        quad(program)
    }

    /** Logo/Bauchbinde nach dem Look (vormultipliziert überblenden). */
    fun drawOverlay(logoTex: Int, hasLogo: Boolean, rect: FloatArray, alpha: Float, fix: Int,
                    lowerTex: Int, lowerAlpha: Float, lowerRect: FloatArray, tint: Filter? = null) {
        if (overlay == 0 || (!hasLogo && lowerAlpha <= 0f)) return
        GLES20.glUseProgram(overlay)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, logoTex)
        GLES20.glUniform1i(ou("uLogo"), 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lowerTex)
        GLES20.glUniform1i(ou("uLower"), 1)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glUniform1f(ou("uHasLogo"), if (hasLogo) 1f else 0f)
        GLES20.glUniform4f(ou("uRect"), rect[0], rect[1], rect[2], rect[3])
        GLES20.glUniform1f(ou("uAlpha"), alpha)
        GLES20.glUniform1f(ou("uFix"), fix.toFloat())
        GLES20.glUniform1f(ou("uLowerAlpha"), lowerAlpha)
        GLES20.glUniform4f(ou("uLowerRect"), lowerRect[0], lowerRect[1], lowerRect[2], lowerRect[3])
        GLES20.glUniform1f(ou("uTint"), if (tint != null) 1f else 0f)
        if (tint != null) {
            val cm = FloatArray(9); tint.columnMajor(cm)
            GLES20.glUniformMatrix3fv(ou("uColor"), 1, false, cm, 0)
            GLES20.glUniform3f(ou("uOff"), tint.off[0], tint.off[1], tint.off[2])
        }
        quad(overlay)
        GLES20.glDisable(GLES20.GL_BLEND)
    }
}

/** Look auf ein fertiges Foto anwenden (eigener GL-Kontext im Hintergrund-Thread). */
object PhotoLook {
    fun apply(src: Bitmap, p: Looks.Params, mask: Triple<ByteBuffer, Int, Int>?): Bitmap {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val ver = IntArray(2)
        if (!EGL14.eglInitialize(display, ver, 0, ver, 1)) return src
        val attribs = intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE)
        val cfgs = arrayOfNulls<EGLConfig>(1); val n = IntArray(1)
        EGL14.eglChooseConfig(display, attribs, 0, cfgs, 0, 1, n, 0)
        val cfg = cfgs[0] ?: return src
        val ctx = EGL14.eglCreateContext(display, cfg, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        val surf = EGL14.eglCreatePbufferSurface(display, cfg, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        try {
            EGL14.eglMakeCurrent(display, surf, surf, ctx)
            val maxTex = IntArray(1); GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, maxTex, 0)
            val lim = minOf(4096, maxTex[0].coerceAtLeast(2048))
            val sc = minOf(1f, lim.toFloat() / max(src.width, src.height))
            val inp = if (sc < 1f) Bitmap.createScaledBitmap(src, (src.width * sc).roundToInt(), (src.height * sc).roundToInt(), true) else src
            val w = inp.width; val h = inp.height
            val lp = LookProgram()
            if (!lp.init()) return src
            val sceneTex = Looks.tex2D()
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, inp, 0)
            val maskTex = Looks.tex2D()
            if (mask != null) {
                GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
                mask.first.position(0)
                GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_LUMINANCE, mask.second, mask.third, 0,
                    GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, mask.first)
            }
            val outTex = Looks.tex2D()
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
            val fb = IntArray(1); GLES20.glGenFramebuffers(1, fb, 0)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fb[0])
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, outTex, 0)
            GLES20.glViewport(0, 0, w, h)
            // Bitmap-Zeile 0 = oben = Textur t=0 = vUv.y 0 → t = uv (keine Drehung)
            val id = floatArrayOf(1f, 0f, 0f, 1f); val zero = floatArrayOf(0f, 0f)
            val deco = if (p.flags[30] > 0.5f) Looks.def(p.look)?.let { d ->
                Looks.makeDeco(d, if (LookPart.GREETING in p.parts) Looks.greetingText(Looks.greetingRaw) else null,
                    Looks.greetingTop, LookPart.DECOR in p.parts, w.toFloat() / h.toFloat())
            } else null
            lp.draw(sceneTex, p, id, zero, floatArrayOf(w.toFloat(), h.toFloat()), (Math.random() * 100).toFloat(),
                false, maskTex, mask != null, id, zero, deco ?: Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888))
            val buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
            GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glDeleteFramebuffers(1, fb, 0)
            GLES20.glDeleteTextures(3, intArrayOf(sceneTex, maskTex, outTex), 0)
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            buf.position(0); out.copyPixelsFromBuffer(buf)
            if (inp !== src) inp.recycle()
            if (sc < 1f) {
                val big = Bitmap.createScaledBitmap(out, src.width, src.height, true)
                out.recycle(); return big
            }
            return out
        } catch (e: Throwable) {
            Log.w("MoCam", "Foto-Look", e); return src
        } finally {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, surf)
            EGL14.eglDestroyContext(display, ctx)
        }
    }
}
