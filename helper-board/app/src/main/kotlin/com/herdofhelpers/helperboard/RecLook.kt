package com.herdofhelpers.helperboard

import android.content.Context

/**
 * The 🎙 recording look's numbers you can tune in Settings (Team Creative HQ-0478 v7 FINAL, TUNING-SECTION.md).
 * Defaults = raven575's save on Creative's tuning page, 21:38:41 UTC 12-10. Every number is read by [RecKeyLook] on
 * every frame, so a change shows on the next frame. Saved on the phone only (pref "recLook", key=value lines).
 */
object RecLook {
    /** One control: [key] as in Creative's guide, its part, label, range, step and default. */
    class Spec(val key: String, val part: String, val label: String, val min: Float, val max: Float, val step: Float, val def: Float, val unit: String = "")

    private const val BREATH = "Breath and red outline"; private const val LINE = "Time line"; private const val LIGHTS = "5-second lights"
    private const val TICKS = "1-second ticks"; private const val CARD = "Cardinal dots (N, E, S, W)"; private const val COUNTER = "Counter button colour"
    private const val LCD = "Digits and LCD screen"; private const val LED = "Recording light"; private const val RELIEF = "Mic relief behind the screen"
    private const val SIDE = "Side mic (wide key only)"; private const val START = "Start animation (touch)"; private const val READY = "Ready key mic (not recording)"
    private const val FACE = "Clock face place and size"; private const val LEDPLACE = "Recording light place"; private const val STOP = "Stop animation"

    val SPECS = listOf(
        Spec("breath", BREATH, "Breath (one full breath)", 1f, 7f, 0.01f, 5.1f, "s"),
        Spec("outHi", BREATH, "Red outline strongest", 0f, 1f, 0.01f, 0.8f),
        Spec("outLo", BREATH, "Red outline weakest", 0f, 1f, 0.01f, 0.62f),
        Spec("outW", BREATH, "Red outline thickness", 0.2f, 4f, 0.01f, 0.62f, "dp"),
        Spec("lineFade", LINE, "Old minute line fade-out", 0.1f, 3f, 0.01f, 0.84f, "s"),
        Spec("ignite", LIGHTS, "Light warm-up", 0.2f, 4f, 0.01f, 1.6f, "s"),
        Spec("hold", LIGHTS, "Light stays fully lit until", 2f, 40f, 0.01f, 15f, "s"),
        Spec("dead", LIGHTS, "Light fully dark at", 20f, 59.99f, 0.01f, 57f, "s"),
        Spec("tickA", TICKS, "1-second ticks: darkness", 0f, 1f, 0.01f, 0.5f),
        Spec("tickW", TICKS, "1-second ticks: width", 0.1f, 1.5f, 0.01f, 0.38f, "dp"),
        Spec("tickL", TICKS, "1-second ticks: length", 0.2f, 2.5f, 0.01f, 1.02f, "dp"),
        Spec("glowPeak", CARD, "Cardinal glow-on strength", 0f, 1f, 0.01f, 0.4f),
        Spec("glowTime", CARD, "Cardinal glow-on time", 0.2f, 3f, 0.01f, 0.85f, "s"),
        Spec("counterFade", COUNTER, "Counter colour change time", 0.2f, 5f, 0.01f, 3.14f, "s"),
        Spec("digitGlow", LCD, "Digit glow strength", 0f, 1f, 0.01f, 0.5f),
        Spec("digitSwing", LCD, "Digit glow drift (how much it changes)", 0f, 0.4f, 0.01f, 0.14f),
        Spec("digitGlowTime", LCD, "Digit glow drift time", 1f, 10f, 0.01f, 3.7f, "s"),
        Spec("segOut", LCD, "Old digit lines fade out over", 0.1f, 4f, 0.01f, 1.7f, "s"),
        Spec("segInDelay", LCD, "New digit lines start fading in at", 0f, 4f, 0.01f, 1.55f, "s"),
        Spec("segIn", LCD, "New digit lines fade in over", 0.1f, 4f, 0.01f, 2f, "s"),
        Spec("lcdNoise", LCD, "LCD screen grain", 0f, 1f, 0.01f, 0.8f),
        Spec("recDot", LED, "Red recording light, one slow pulse", 1f, 8f, 0.01f, 2.58f, "s"),
        Spec("recLow", LED, "Red light at its dimmest", 0f, 1f, 0.01f, 0.62f),
        Spec("recHigh", LED, "Red light at its brightest", 0f, 1f, 0.01f, 0.92f),
        Spec("relief", RELIEF, "Mic relief behind the screen (strength)", 0f, 1f, 0.01f, 0f),
        Spec("relX", RELIEF, "Mic relief: left / right", -8f, 8f, 0.01f, 0f, "dp"),
        Spec("relY", RELIEF, "Mic relief: up / down", -8f, 8f, 0.01f, 2.2f, "dp"),
        Spec("relS", RELIEF, "Mic relief: size", 0.3f, 2f, 0.01f, 0.88f, "×"),
        Spec("relR", RELIEF, "Mic relief: turn", -180f, 180f, 0.5f, 0f, "°"),
        Spec("sideX", SIDE, "Side mic: left / right", -15f, 15f, 0.01f, -0.34f, "dp"),
        Spec("sideY", SIDE, "Side mic: up / down", -10f, 10f, 0.01f, -1.14f, "dp"),
        Spec("sideS", SIDE, "Side mic: size", 0.3f, 2f, 0.01f, 1.28f, "×"),
        Spec("sideR", SIDE, "Side mic: turn", -180f, 180f, 0.5f, 0f, "°"),
        Spec("sideD", SIDE, "Side mic relief depth", 0f, 2f, 0.01f, 0.83f, "dp"),
        Spec("sideSh", SIDE, "Side mic relief shadow", 0f, 1f, 0.01f, 0.55f),
        Spec("sideHi", SIDE, "Side mic relief highlight", 0f, 4f, 0.01f, 0.85f, "×"),
        Spec("sideOW", SIDE, "Side mic outline thickness (0 = none)", 0f, 1.5f, 0.01f, 0.4f, "dp"),
        Spec("sideOA", SIDE, "Side mic outline strength", 0f, 1f, 0.01f, 0.2f),
        Spec("sideOT", SIDE, "Side mic outline colour (0 dark, 1 light)", 0f, 1f, 0.01f, 0f),
        Spec("stMicIn", START, "Start: mic pushes in over", 0.1f, 3f, 0.01f, 0.6f, "s"),
        Spec("stCol", START, "Start: ready colour turns red over", 0.1f, 3f, 0.01f, 0.8f, "s"),
        Spec("stBits", START, "Start: timer parts fade in over", 0.1f, 3f, 0.01f, 0.9f, "s"),
        Spec("stBitsFrom", START, "Start: timer parts start at size", 0.5f, 1.2f, 0.01f, 0.94f, "×"),
        Spec("stBitsPk", START, "Start: timer parts overshoot size", 0.9f, 1.2f, 0.01f, 1.02f, "×"),
        Spec("rmX", READY, "Ready mic: left / right", -15f, 15f, 0.01f, 0f, "dp"),
        Spec("rmY", READY, "Ready mic: up / down", -10f, 10f, 0.01f, 0f, "dp"),
        Spec("rmS", READY, "Ready mic: size", 0.3f, 2f, 0.01f, 1.4f, "×"),
        Spec("rmR", READY, "Ready mic: turn", -180f, 180f, 0.5f, 0f, "°"),
        Spec("rmA", READY, "Ready mic: opacity", 0f, 1f, 0.01f, 0.88f),
        Spec("shAng", READY, "Ready mic inner shadow: light angle", 0f, 360f, 1f, 120f, "°"),
        Spec("shDist", READY, "Ready mic inner shadow: distance", 0f, 2f, 0.01f, 0.5f, "dp"),
        Spec("shA", READY, "Ready mic inner shadow: strength", 0f, 1f, 0.01f, 0.55f),
        Spec("shTone", READY, "Ready mic inner shadow: colour (0 black, 1 white)", 0f, 1f, 0.01f, 0.78f),
        Spec("shBlur", READY, "Ready mic inner shadow: softness", 0f, 1.5f, 0.01f, 0.25f, "dp"),
        Spec("lcdX", FACE, "Clock face: left / right", -8f, 8f, 0.01f, 0f, "dp"),
        Spec("lcdY", FACE, "Clock face: up / down", -8f, 8f, 0.01f, 0.46f, "dp"),
        Spec("lcdS", FACE, "Clock face: size", 0.5f, 1.6f, 0.01f, 0.96f, "×"),
        Spec("recX", LEDPLACE, "Recording light: left / right", -8f, 8f, 0.01f, 0f, "dp"),
        Spec("recY", LEDPLACE, "Recording light: up / down", -6f, 10f, 0.01f, -0.25f, "dp"),
        Spec("stHold", STOP, "Stop: freeze for", 0f, 3f, 0.01f, 1f, "s"),
        Spec("stPlain", STOP, "Stop: timer parts fade out over", 0.1f, 3f, 0.01f, 0.9f, "s"),
        Spec("stReady", STOP, "Stop: red turns to the ready colour over", 0.1f, 3f, 0.01f, 0.9f, "s"),
        Spec("stMic", STOP, "Stop: mic pushes up over", 0.1f, 3f, 0.01f, 0.7f, "s"),
        Spec("stMicPk", STOP, "Stop: mic peak opacity", 0f, 1f, 0.01f, 0.95f),
        Spec("stMicFrom", STOP, "Stop: mic starts at size", 0.5f, 1.2f, 0.01f, 0.9f, "×"),
        Spec("stMicPkK", STOP, "Stop: mic overshoot size", 0.9f, 1.3f, 0.01f, 1.03f, "×"),
    )
    val PARTS: List<String> = SPECS.map { it.part }.distinct()
    private val BY_KEY = SPECS.associateBy { it.key }

    /** One dropdown option: the numbers that change the same thing (dial playground, raven575 16:26 UTC 12-11). */
    class Option(val name: String, val keys: List<String>)
    /** A kind of setting (a chip) with its dropdown of options. Every one of the 66 numbers is in exactly one option. */
    class Group(val name: String, val pick: String, val options: List<Option>)
    val GROUPS = listOf(
        Group("🎬 Animations", "Animation", listOf(
            Option("Start (tap to record)", listOf("stMicIn", "stCol", "stBits", "stBitsFrom", "stBitsPk")),
            Option("Stop: timing", listOf("stHold", "stPlain", "stReady", "stMic")),
            Option("Stop: mic bounce", listOf("stMicPk", "stMicFrom", "stMicPkK")),
            Option("Breath and red outline", listOf("breath", "outHi", "outLo", "outW")),
            Option("Recording light pulse", listOf("recDot", "recLow", "recHigh")),
            Option("Digits changing each minute", listOf("digitGlow", "digitSwing", "digitGlowTime", "segOut", "segInDelay", "segIn")),
            Option("5-second lights and time line", listOf("ignite", "hold", "dead", "lineFade")),
            Option("Cardinal dots and counter colour", listOf("glowPeak", "glowTime", "counterFade")))),
        Group("📍 Place", "Place", listOf(
            Option("Ready mic", listOf("rmX", "rmY", "rmS", "rmR", "rmA")),
            Option("Clock face and recording light", listOf("lcdX", "lcdY", "lcdS", "recX", "recY")),
            Option("Side mic (wide key)", listOf("sideX", "sideY", "sideS", "sideR")),
            Option("Mic relief behind the screen", listOf("relief", "relX", "relY", "relS", "relR")))),
        Group("✨ Detail", "Detail", listOf(
            Option("Ready mic inner shadow", listOf("shAng", "shDist", "shA", "shTone", "shBlur")),
            Option("Side mic relief and outline", listOf("sideD", "sideSh", "sideHi", "sideOW", "sideOA", "sideOT")),
            Option("1-second ticks and screen grain", listOf("tickA", "tickW", "tickL", "lcdNoise")))),
    )
    fun spec(key: String): Spec? = BY_KEY[key]
    /** The label without what the dropdown already says ("Ready mic: size" -> "size", capitalised). */
    fun shortLabel(s: Spec): String = s.label.substringAfterLast(": ").replaceFirstChar { it.uppercase() }
    fun resetKeys(keys: List<String>) { keys.forEach { values.remove(it) }; version++ }

    /** Colours per theme: key (the red), digits, time line, recording light, red outline. */
    class Colour(val key: String, val label: String, val dark: Int, val light: Int)
    private fun c(hex: String) = (0xFF000000 or hex.removePrefix("#").toLong(16)).toInt()
    val COLOURS = listOf(
        Colour("cKey", "Key colour (the red)", c("#5e1d1f"), c("#5d1410")),
        Colour("cDigit", "Digit colour", c("#ffb37a"), c("#ffc08a")),
        Colour("cLine", "Time line colour", c("#ff8a80"), c("#ffb4ab")),
        Colour("cLed", "Recording light colour", c("#ff2e1f"), c("#ff2e1f")),
        Colour("cOut", "Red outline colour", c("#ff4a3d"), c("#e0352b")),
    )

    /**
     * Ready-made looks (a few numbers each over the defaults), so most people never open Advanced.
     * "Saved look" is raven575's own save; "Calm" slows and softens the motion; "Bright" lifts the glow and outline.
     */
    val LOOKS: List<Pair<String, Map<String, Float>>> = listOf(
        "Saved look" to emptyMap(),
        "Calm" to mapOf("breath" to 7f, "outHi" to 0.5f, "outLo" to 0.4f, "digitSwing" to 0.05f, "recDot" to 4.5f, "recLow" to 0.7f, "recHigh" to 0.85f, "lcdNoise" to 0.4f),
        "Bright" to mapOf("outHi" to 1f, "outLo" to 0.8f, "outW" to 1.1f, "digitGlow" to 0.75f, "glowPeak" to 0.7f, "recLow" to 0.75f, "recHigh" to 1f),
    )

    private val values = HashMap<String, Float>()
    /** Colour overrides: "cKey.dark" etc. */
    private val colours = HashMap<String, Int>()
    /** Bumped on every change, so a key on screen redraws once even with animations off. */
    @Volatile var version = 0; private set
    private var loadedFrom: String? = null

    operator fun get(key: String): Float = values[key] ?: BY_KEY[key]?.def ?: 0f
    fun colour(key: String, dark: Boolean): Int = colours["$key.${if (dark) "dark" else "light"}"]
        ?: COLOURS.first { it.key == key }.let { if (dark) it.dark else it.light }
    fun colourChanged(key: String, dark: Boolean) = colours.containsKey("$key.${if (dark) "dark" else "light"}")

    fun set(key: String, v: Float) { val s = BY_KEY[key] ?: return; values[key] = v.coerceIn(s.min, s.max); version++ }
    fun setColour(key: String, dark: Boolean, v: Int) { colours["$key.${if (dark) "dark" else "light"}"] = v or 0xFF000000.toInt(); version++ }
    fun resetPart(part: String) { SPECS.filter { it.part == part }.forEach { values.remove(it.key) }; version++ }
    fun resetAll() { values.clear(); colours.clear(); version++ }
    fun applyLook(look: Map<String, Float>) { values.clear(); look.forEach { (k, v) -> set(k, v) }; version++ }
    /** Which ready-made look the numbers match now (null = your own mix). */
    fun currentLook(): String? = LOOKS.firstOrNull { (_, m) ->
        SPECS.all { s -> kotlin.math.abs(get(s.key) - (m[s.key] ?: s.def)) < 1e-4f }
    }?.first

    fun encode(): String = (values.map { (k, v) -> "$k=$v" } + colours.map { (k, v) -> "$k=#%06x".format(v and 0xFFFFFF) }).sorted().joinToString("\n")
    fun decode(text: String) {
        values.clear(); colours.clear()
        for (line in text.lines()) {
            val (k, v) = line.split('=', limit = 2).takeIf { it.size == 2 } ?: continue
            if (v.startsWith("#")) runCatching { colours[k] = c(v) } else v.toFloatOrNull()?.let { f -> BY_KEY[k]?.let { values[k] = f.coerceIn(it.min, it.max) } }
        }
        version++
    }

    /** Reads the saved numbers once (and again whenever Settings saved new ones). */
    fun load(ctx: Context) {
        val now = Prefs(ctx).recLook
        if (now != loadedFrom) { decode(now); loadedFrom = now }
    }
    fun save(ctx: Context) { val e = encode(); Prefs(ctx).recLook = e; loadedFrom = e }
}
