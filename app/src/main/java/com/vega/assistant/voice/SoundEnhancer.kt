package com.vega.assistant.voice

import com.vega.assistant.core.vegaRx

import android.content.Context
import android.content.Intent
import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.os.Build
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import android.provider.Settings
import android.util.Log

/**
 * 3D / spatial sound for music and videos.
 *
 * Real "Dolby Atmos" is licensed and built into the phone's own sound system, so an app cannot install it. This gives the
 * same kind of result with Android's built-in audio effects, applied to the whole phone output (and to any player that
 * announces its audio session): a virtual surround stage (Virtualizer), deep clean bass (BassBoost), a clarity / cinema
 * equaliser curve and a loudness lift. If the phone blocks global effects, the Sound settings screen (where Dolby Atmos /
 * Spatial audio lives on supported phones) can be opened with [openSystemSoundSettings].
 */
object SoundEnhancer {
    private const val TAG = "VegaSound"
    private const val PREFS = "vega_sound_v1"

    enum class Mode { OFF, AUTO, CINEMA, MUSIC, GAMING }

    /** Equaliser character, added on top of the automatic tuning. SIGNATURE = punchy bass, soft smooth vocals (the "branded earbuds" sound). */
    /** Centre frequencies of the 10-band equaliser (Hz). */
    private val EQ_HZ = floatArrayOf(40f, 80f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 12000f)

    /**
     * Sound character, added on top of the automatic tuning. [curve] is the gain in dB at [EQ_HZ]; the older 5-band numbers
     * (low, mid, pres, high, bass) are the fallback for phones that cannot run the 10-band equaliser.
     * JBL / SONY / BOAT are tuned in the style of those brands' well-known sound (bass-forward and punchy); they are not copies of
     * the earbuds' own processing, which lives inside the earbuds.
     */
    enum class Preset(val low: Int, val mid: Int, val pres: Int, val high: Int, val bass: Int, val label: String, val curve: FloatArray) {
        // BOUNCE = the flagship blend with a springy low end: the kick hits, pulls back and returns. Highs are kept soft.
        BOUNCE(3, 0, 0, 1, 150, "Bounce sound: springy beat with soft, smooth voices",
            floatArrayOf(2f, 5f, 6f, 1f, -1.5f, 0f, 0.5f, 0f, 1f, 1f)),
        // FLAGSHIP = the best of three: boAt's tight punchy low end, JBL's lively energy and forward voice, Sony's clean detail and air.
        // 250/500 Hz are trimmed a little so the bass stays tight (not muddy) the way expensive tuning does; 2 to 12 kHz gives clear
        // vocals and a smooth sparkle without the harsh 4 kHz spike cheap bass-boost presets have.
        FLAGSHIP(3, 0, 1, 2, 150, "Flagship sound: boAt punch, JBL energy and Sony clarity in one",
            floatArrayOf(4.5f, 5.5f, 3.5f, -1.5f, -0.5f, 1f, 1.5f, 2f, 2.5f, 2f)),
        SIGNATURE(2, 0, -1, 0, 100, "Signature sound: punchy beat with soft, smooth vocals",
            floatArrayOf(5f, 5f, 3f, 1f, 0f, 0f, -1f, -1f, 0f, 0f)),
        BOAT(4, -1, -1, 0, 250, "boAt style: deep, boomy bass with a warm, soft voice",
            floatArrayOf(6f, 6f, 4f, 1f, -1f, 0f, -1f, 0f, 1f, 1f)),
        JBL(3, 0, 1, 2, 200, "JBL style: punchy bass, forward mids and bright, lively highs",
            floatArrayOf(5f, 5f, 3f, 0f, -1f, 1f, 2f, 3f, 3f, 2f)),
        SONY(3, 0, 1, 2, 100, "Sony style: warm tight bass, clear detailed vocals and air",
            floatArrayOf(4f, 4f, 2f, 0f, 0f, 1f, 2f, 2f, 3f, 2f)),
        BASS(3, -1, -1, -1, 200, "Bass boost: deep, heavy beat",
            floatArrayOf(8f, 7f, 5f, 2f, 0f, -1f, -1f, -1f, 0f, 0f)),
        VOCAL(-1, 1, 1, 0, -100, "Vocal boost: soft, clear voices",
            floatArrayOf(-1f, -1f, 0f, 0f, 1f, 2f, 3f, 2f, 1f, 0f)),
        BALANCED(-2, 0, 0, 0, -100, "Balanced sound",
            floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)),
        TREBLE(0, 0, 1, 2, 0, "Treble boost: bright and detailed",
            floatArrayOf(-1f, 0f, 0f, 0f, 0f, 1f, 2f, 4f, 5f, 4f))
    }

    /** "Match my earbuds": the style of the connected earbuds' brand (Sony, boAt, JBL), otherwise the signature sound. */
    fun matchBrandOn(c: Context): Boolean = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("match_brand", false)

    private fun brandPreset(c: Context): Preset? {
        val n = connectedEarbudName(c).orEmpty().lowercase()
        return when {
            Regex("\\b(wf|wh|linkbuds)[- ]?\\w*|sony").containsMatchIn(n) -> Preset.SONY
            Regex("boat|airdopes|rockerz|nirvana|immortal|bassheads|stone").containsMatchIn(n) -> Preset.BOAT
            Regex("jbl|harman|tune|live |wave |endurance").containsMatchIn(n) -> Preset.JBL
            else -> null
        }
    }

    fun setMatchBrand(c: Context, on: Boolean) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("match_brand", on).apply()
        if (mode(c) == Mode.OFF || mode(c) == Mode.GAMING) setMode(c, Mode.AUTO) else { lastKey = ""; applyAll(c) }
    }

    fun preset(c: Context): Preset = runCatching {
        Preset.valueOf(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("preset_v2", Preset.BOUNCE.name)!!)
    }.getOrDefault(Preset.BOUNCE)

    fun setPreset(c: Context, p: Preset) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("preset_v2", p.name).putBoolean("match_brand", false).apply()
        if (mode(c) == Mode.OFF || mode(c) == Mode.GAMING) setMode(c, Mode.AUTO) else { lastKey = ""; applyAll(c) }
    }

    private class Chain(val session: Int) {
        var virt: Virtualizer? = null
        var bass: BassBoost? = null
        var loud: LoudnessEnhancer? = null
        var eq: Equalizer? = null
        var dp: DynamicsProcessing? = null
        @Volatile var eqInDp = false
        fun release() {
            runCatching { dp?.release() }; dp = null
            runCatching { virt?.release() }; runCatching { bass?.release() }
            runCatching { loud?.release() }; runCatching { eq?.release() }
            virt = null; bass = null; loud = null; eq = null
        }
    }

    /** Beat level 0..3 (default 1 = soft). Each step adds a little bass; the limiter keeps even level 3 from getting hard. */
    fun beat(c: Context): Int = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("beat", 1).coerceIn(0, 3)
    fun setBeat(c: Context, level: Int) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("beat", level.coerceIn(0, 3)).apply()
        lastKey = ""; applyAll(c)
    }

    private val chains = HashMap<Int, Chain>()   // audio session id -> effects (0 = whole phone output)

    fun mode(c: Context): Mode = runCatching {
        Mode.valueOf(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("mode", Mode.AUTO.name)!!)
    }.getOrDefault(Mode.AUTO)

    /** "Normal sound" on the comparison screen: a temporary preview, undone by [endPreview]. */
    fun previewNormal(c: Context) {
        setMode(c, Mode.OFF)
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("preview_normal", true).apply()
    }

    /** Brings Vega sound back after a preview. Does nothing if the user switched sound off by voice. */
    fun endPreview(c: Context) {
        if (c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("preview_normal", false)) setMode(c, Mode.AUTO)
    }

    fun setMode(c: Context, m: Mode) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("mode", m.name).putBoolean("preview_normal", false).apply()
        applyAll(c)
    }

    private class Profile(val virt: Int, val bass: Int, val liftDb: Float, val low: Int, val mid: Int, val presence: Int, val high: Int,
                          val fx: Boolean = true, val limitDb: Float = -3f, val eqCurve: FloatArray? = null,
                          val bounce: Float = 0f, val headphones: Boolean = false)   // low-band make-up gain in dB of the bounce compressor, 0 = off

    private val VIDEO_APPS = listOf("youtube", "netflix", "instagram", "facebook", "primevideo", "hotstar", "mxtech", "vlc",
        "tiktok", "sonyliv", "zee5", "jio", "video", "movie", "player", "snapchat", "whatsapp")
    private var lastKey = ""

    /** What is playing (video / music) and where it goes (speaker / earbuds), turned into one tuned profile. */
    private fun resolve(c: Context, m: Mode): Pair<Profile, String> {
        val route = runCatching { VoiceBoost.route(c) }.getOrDefault(VoiceBoost.Route.SPEAKER)
        val pkg = if (m == Mode.AUTO) runCatching {
            com.vega.assistant.service.VegaMediaNotificationListener.activePackage(c)
        }.getOrNull().orEmpty().lowercase() else ""
        val gaming = m == Mode.GAMING
        val video = when (m) {
            Mode.CINEMA -> true
            Mode.MUSIC, Mode.GAMING -> false
            else -> pkg.isNotEmpty() && VIDEO_APPS.any { pkg.contains(it) } && !pkg.contains("music")
        }
        val pr = (if (matchBrandOn(c)) brandPreset(c) else null) ?: preset(c)
        // base: video = clear dialogue + wide stage; music = warm low end, smooth mids, a little air; then the chosen preset on top
        var virt = if (video) 800 else 700
        val beat = beat(c)
        var bass = ((if (video) 200 else 300) + beat * 100 + pr.bass).coerceIn(0, 1000)
        var lift = 5f
        var low = ((if (video) 2 else 2) + beat + pr.low).coerceIn(-3, 7)   // warm 60 to 250 Hz
        val mid = pr.mid
        var presence = ((if (video) 2 else -1) + pr.pres).coerceIn(-3, 4)   // 2 to 5 kHz: voices clear in video, music stays smooth
        var high = ((if (video) 1 else 2) + pr.high).coerceIn(-3, 4)
        var limit = -3f
        when (route) {
            VoiceBoost.Route.SPEAKER -> { bass = bass * 6 / 10; low = (low - 1).coerceAtLeast(1); lift = 6f }   // a tiny speaker cannot play deep bass
            else -> {
                // earbuds: wide virtual stage so the sound sits around the head instead of drilling into the ears, a smaller lift,
                // eased 2 to 5 kHz and a lower limiter ceiling so peaks (the hard, tiring part of loud music) are caught early
                virt += if (pr == Preset.BOUNCE) 300 else 100; lift = 2.5f
                presence = presence.coerceAtMost(1); high = high.coerceAtMost(2)
                bass = bass.coerceAtMost(800); limit = -5f
            }
        }
        // gaming / low-latency: no virtualizer and no limiter (they add processing delay); only the light EQ and bass stay
        if (gaming) { virt = 0; lift = 0f }
        // 10-band curve: the preset's shape, the beat level on the three lowest bands, a smaller bass on a phone speaker,
        // and softer 2 to 8 kHz on earbuds (that is the part that sounds sharp and tiring in the ear)
        // small earbud drivers (boAt Airdopes, Rockerz...) cannot play the deepest bass: pushing 40 Hz only adds distortion, the punch is in 80 to 150 Hz
        val small = route != VoiceBoost.Route.SPEAKER &&
            vegaRx("airdopes|rockerz|bassheads|stone").containsMatchIn(connectedEarbudName(c).orEmpty().lowercase())
        val curve = FloatArray(EQ_HZ.size) { i ->
            var g = pr.curve[i]
            if (i <= 2) g += beat * 1.2f
            if (route == VoiceBoost.Route.SPEAKER && i <= 2) g *= 0.5f
            if (route != VoiceBoost.Route.SPEAKER && i in 6..8) g -= 1f
            if (video && i in 5..7) g += 1f   // film dialogue stays clear
            if (small) {
                if (i == 0) g = g.coerceAtMost(2f)
                if (i == 1) g = g.coerceAtMost(5f)
                if (i == 2) g = (g + 1f).coerceAtMost(5f)
                if (i == 9) g -= 1f
            }
            g.coerceIn(-6f, 9f)
        }
        return Profile(virt.coerceAtMost(1000), bass, lift, low.coerceAtMost(7), mid, presence, high, fx = !gaming, limitDb = limit, eqCurve = curve,
            bounce = if (route == VoiceBoost.Route.SPEAKER || pr == Preset.BALANCED || pr == Preset.VOCAL) 0f
                     else if (pr == Preset.BOUNCE) 4.5f else 1.5f,
            headphones = route != VoiceBoost.Route.SPEAKER) to "$video/$route/$beat/${pr.name}/$gaming/$small"
    }

    /** Building audio effects takes tens of milliseconds each, so it never runs on the caller's (often main) thread. */
    private val fxExec = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "vega-sound-fx").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 }
    }

    fun applyAll(c: Context) {
        val ctx = c.applicationContext
        fxExec.execute { runCatching { applyAllNow(ctx) }.onFailure { Log.w(TAG, "applyAll failed: ${it.message}") } }
    }

    @Synchronized
    private fun applyAllNow(c: Context) {
        val m = mode(c)
        if (m == Mode.OFF) { chains.values.forEach { it.release() }; lastKey = ""; return }   // sessions are kept for switching back
        if (!chains.containsKey(0)) chains[0] = Chain(0)
        val (p, key) = resolve(c, m)
        lastKey = key
        chains.values.forEach { configure(it, p) }
    }

    /** Cheap check, called now and then: re-tunes only when video/music or speaker/earbuds actually changed. */
    @Synchronized
    fun refreshIfChanged(c: Context) {
        if (chains.isEmpty()) return   // no player attached: nothing to retune, skip the audio-route / media queries (battery)
        val m = mode(c)
        if (m != Mode.AUTO) return
        val (p, key) = resolve(c, m)
        if (key == lastKey) return
        lastKey = key
        chains.values.forEach { configure(it, p) }
    }

    /** Called when a player announces its audio session (OPEN_AUDIO_EFFECT_CONTROL_SESSION). */
    fun attachSession(c: Context, session: Int) {
        val ctx = c.applicationContext
        fxExec.execute { runCatching { attachSessionNow(ctx, session) } }
    }

    @Synchronized
    private fun attachSessionNow(c: Context, session: Int) {
        if (session <= 0) return
        val ch = chains.getOrPut(session) { Chain(session) }
        if (mode(c) == Mode.OFF) return
        configure(ch, resolve(c, mode(c)).first)
    }

    fun detachSession(session: Int) { fxExec.execute { runCatching { detachSessionNow(session) } } }

    @Synchronized
    private fun detachSessionNow(session: Int) { if (session > 0) chains.remove(session)?.release() }

    /**
     * "Earbuds + Atmos" feel: wide virtual stage, round soft low end, smooth mids, and HIGH volume without hardness.
     * Loud AND soft is only possible with a limiter: the volume is lifted about +5 dB, then a limiter (DynamicsProcessing,
     * Android 9+) catches the peaks before they clip, so the beat stays smooth instead of harsh. Older phones fall back
     * to a small loudness boost.
     */
    private fun configure(ch: Chain, p: Profile) {
        val virtStrength = p.virt; val bassStrength = p.bass; val liftDb = p.liftDb
        val low = p.low; val mid = p.mid; val high = p.high
        runCatching {
            if (!p.fx) { ch.virt?.release(); ch.virt = null; return@runCatching }
            if (ch.virt == null) ch.virt = Virtualizer(0, ch.session)
            ch.virt?.let {
                if (it.strengthSupported) it.setStrength(virtStrength.toShort())
                it.enabled = true
                // earbuds: request headphone (binaural) 3D rendering; speaker: let the phone choose. Unsupported phones ignore it.
                runCatching {
                    it.forceVirtualizationMode(if (p.headphones) Virtualizer.VIRTUALIZATION_MODE_BINAURAL else Virtualizer.VIRTUALIZATION_MODE_AUTO)
                }
            }
        }.onFailure { Log.w(TAG, "virtualizer(${ch.session}) unavailable") }
        runCatching {
            if (ch.bass == null) ch.bass = BassBoost(0, ch.session)
            ch.bass?.let { if (it.strengthSupported) it.setStrength(bassStrength.toShort()); it.enabled = true }
        }.onFailure { Log.w(TAG, "bassboost(${ch.session}) unavailable") }
        runCatching {
            if (ch.eq == null) ch.eq = Equalizer(0, ch.session)
            ch.eq?.let { eq ->
                val range = eq.bandLevelRange   // millibel
                val bands = eq.numberOfBands.toInt()
                for (b in 0 until bands) {
                    val centerHz = eq.getCenterFreq(b.toShort()) / 1000
                    // tuned curve: warm lows, flat mids, 2-5 kHz clear for video voices or eased for smooth music
                    val db = when { centerHz < 250 -> low; centerHz < 2000 -> mid; centerHz < 5000 -> p.presence; else -> high }
                    eq.setBandLevel(b.toShort(), (db * 100).coerceIn(range[0].toInt(), range[1].toInt()).toShort())
                }
                eq.enabled = true
            }
        }.onFailure { Log.w(TAG, "equalizer(${ch.session}) unavailable") }
        // Volume lift + limiter = loud but soft
        var limiterOn = false
        var eqInDp = false
        if (!p.fx) {
            runCatching { ch.dp?.release() }; ch.dp = null
        } else if (Build.VERSION.SDK_INT >= 28) {
            limiterOn = runCatching {
                if (ch.dp == null) {
                    // the equaliser + limiter use the time-resolution variant (lower delay, less CPU and battery); if a phone refuses the
                    // 10-band equaliser, the limiter alone is still created, so the sound is never left without peak protection
                    fun build(withEq: Boolean, withMbc: Boolean) = DynamicsProcessing(0, ch.session, DynamicsProcessing.Config.Builder(
                        DynamicsProcessing.VARIANT_FAVOR_TIME_RESOLUTION, 2, withEq, if (withEq) EQ_HZ.size else 0,
                        withMbc, if (withMbc) 3 else 0, false, 0, true
                    ).build())
                    ch.dp = runCatching { build(true, true) }
                        .getOrElse { runCatching { build(true, false) }.getOrElse { build(false, false) } }
                }
                ch.dp?.let { dp ->
                    val curve = p.eqCurve
                    if (curve != null) {
                        eqInDp = runCatching {
                            for (c in 0 until 2) {
                                val eq = DynamicsProcessing.Eq(true, true, EQ_HZ.size)
                                for (b in EQ_HZ.indices) eq.setBand(b, DynamicsProcessing.EqBand(true, EQ_HZ[b], curve[b]))
                                dp.setPreEqByChannelIndex(c, eq)
                            }
                            true
                        }.getOrDefault(false)
                    }
                    // Bounce (3 bands). Low: the 30 ms attack lets the kick through, then it dips and springs back in 140 ms.
                    // Mid: gentle glue for voices. High: fast and firm, so sharp "s" and cymbal peaks do not poke the ear.
                    val on = p.bounce > 0f
                    val bounced = runCatching {
                        val bands = arrayOf(
                            DynamicsProcessing.MbcBand(on, 180f, 35f, 120f, 3.2f, -26f, 6f, -90f, 1f, 0f, p.bounce),
                            DynamicsProcessing.MbcBand(on, 3000f, 15f, 150f, 1.5f, -18f, 8f, -90f, 1f, 0f, 0.5f),
                            DynamicsProcessing.MbcBand(on, 20000f, 3f, 80f, 3f, -26f, 8f, -90f, 1f, 0f, 0f))
                        for (c in 0 until 2) {
                            val mbc = DynamicsProcessing.Mbc(true, on, bands.size)
                            bands.forEachIndexed { i, band -> mbc.setBand(i, band) }
                            dp.setMbcByChannelIndex(c, mbc)
                        }
                        on
                    }.getOrDefault(false)
                    // with big bass gains the signal needs head-room first, or the limiter has to work too hard and pumps
                    val room = if (eqInDp) (curve?.maxOrNull() ?: 0f).coerceAtLeast(0f) * 0.5f else 0f
                    val bounceRoom = if (bounced) p.bounce * 0.5f else 0f
                    val inGain = (liftDb - room - bounceRoom).coerceAtLeast(-3f)
                    for (c in 0 until 2) {
                        dp.setInputGainbyChannel(c, inGain)
                        dp.setLimiterByChannelIndex(c, DynamicsProcessing.Limiter(true, true, 0, 4f, 120f, 12f, p.limitDb, 0f))
                    }
                    dp.enabled = true
                }
                true
            }.onFailure { Log.w(TAG, "limiter(${ch.session}) unavailable") }.getOrDefault(false)
        }
        ch.eqInDp = eqInDp
        if (eqInDp) runCatching {
            // the 10-band equaliser does the shaping now: the phone's own 5-band one goes flat (no double boost) and the extra bass eases
            ch.eq?.let { eq ->
                val r = eq.bandLevelRange
                for (b in 0 until eq.numberOfBands.toInt()) eq.setBandLevel(b.toShort(), 0.coerceIn(r[0].toInt(), r[1].toInt()).toShort())
                eq.enabled = false   // a flat equaliser still costs CPU on every audio buffer; the 10-band one in the limiter does the shaping
            }
            ch.bass?.let { if (it.strengthSupported) it.setStrength((p.bass * 6 / 10).toShort()) }
        }
        runCatching {
            if (!p.fx) { ch.loud?.release(); ch.loud = null }
            else if (!limiterOn) {   // fallback: small boost only, no limiter to protect the peaks
                if (ch.loud == null) ch.loud = LoudnessEnhancer(ch.session)
                ch.loud?.let { it.setTargetGain(300); it.enabled = true }
            } else { ch.loud?.release(); ch.loud = null }
        }.onFailure { Log.w(TAG, "loudness(${ch.session}) unavailable") }
    }

    /** Is the phone's OWN spatial audio (Dolby Atmos / Spatial audio) available and on? Apps cannot switch it on, only the user can. */
    fun systemSpatialStatus(c: Context): String {
        if (Build.VERSION.SDK_INT < 32) return "This phone has no system spatial audio. Vega's own 3D sound is doing the work."
        return runCatching {
            val sp = (c.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager).spatializer
            when {
                !sp.isAvailable -> "Your phone has no system spatial audio. Vega's own 3D sound is doing the work."
                sp.isEnabled -> "Your phone's spatial audio is on, and Vega's 3D sound adds to it."
                else -> "Your phone supports spatial audio but it is off. Turn it on in Sound settings."
            }
        }.getOrDefault("I could not read the phone's spatial audio status.")
    }

    fun openSystemSoundSettings(c: Context) {
        runCatching {
            c.startActivity(Intent(Settings.ACTION_SOUND_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /**
     * Voice control: "3D sound on/off", "spatial audio", "surround", "dolby", "cinema mode", "music mode", "bass boost".
     * Returns the spoken reply, or null if the sentence is not about sound effects.
     */
    /**
     * Earbud-app features a phone app cannot reach: ANC / transparency strength, ear-tip fit test, tap-gesture remapping and
     * firmware updates live inside the earbuds' own app and are sent over the maker's private Bluetooth protocol. Vega opens
     * that app (or Bluetooth settings) and says so plainly.
     */
    private val EARBUD_APP_WORDS = listOf("hearables", "boat", "sound connect", "headphones connect", "sony", "jbl", "harman", "soundcore",
        "jabra", "sennheiser", "bose", "realme link", "heymelody", "nothing x", "wearable", "noise", "mivi", "buds")

    /** Product name of the Bluetooth earbuds / headphones the sound goes to right now ("WF-1000XM5", "JBL Tune 230NC"), or null. */
    fun connectedEarbudName(c: Context): String? = runCatching {
        val am = c.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS).firstOrNull {
            it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == 26
        }?.productName?.toString()?.takeIf { it.isNotBlank() }
    }.getOrNull()

    /** The maker's app words for the connected product, first in the search (Sony, boAt, JBL, Bose, Jabra, Sennheiser, Nothing...). */
    private fun brandWords(name: String?): List<String> {
        val n = name.orEmpty().lowercase()
        return when {
            vegaRx("\\b(wf|wh|linkbuds)[- ]?\\w*|sony").containsMatchIn(n) -> listOf("sound connect", "headphones connect", "sony")
            vegaRx("boat|airdopes|rockerz|nirvana|immortal|bassheads|stone").containsMatchIn(n) -> listOf("hearables", "boat")
            vegaRx("jbl|harman|tune|live |wave |endurance").containsMatchIn(n) -> listOf("jbl", "harman")
            n.contains("bose") -> listOf("bose")
            n.contains("jabra") -> listOf("jabra")
            n.contains("sennheiser") || n.contains("momentum") -> listOf("sennheiser")
            n.contains("soundcore") || n.contains("anker") || n.contains("liberty") -> listOf("soundcore")
            n.contains("nothing") || n.contains("ear (") -> listOf("nothing x")
            n.contains("realme") -> listOf("realme link")
            n.contains("oneplus") || n.contains("oppo") || n.contains("enco") -> listOf("heymelody", "oneplus", "oppo")
            n.contains("galaxy") || n.contains("buds") -> listOf("wearable")
            n.contains("noise") -> listOf("noise")
            else -> emptyList()
        }
    }

    fun openEarbudApp(c: Context): String {
        val pm = c.packageManager
        val connected = connectedEarbudName(c)
        val preferred = brandWords(connected)
        val launch = runCatching {
            val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val apps = pm.queryIntentActivities(q, 0).filter { it.activityInfo.packageName != c.packageName }
                .map { it to it.loadLabel(pm).toString().lowercase() }
            // the connected product's own app first, then any known earbud app
            (preferred.firstNotNullOfOrNull { w -> apps.firstOrNull { it.second.contains(w) } }
                ?: apps.firstOrNull { (_, label) -> EARBUD_APP_WORDS.any { label.contains(it) } })
                ?.let { (ri, _) -> ri.loadLabel(pm).toString() to pm.getLaunchIntentForPackage(ri.activityInfo.packageName) }
        }.getOrNull()
        val who = if (connected != null) "Connected: $connected. " else ""
        val what = "Noise cancelling, transparency, ear-tip fit test, tap controls and firmware updates are set in your earbuds' own app. " +
            "Android does not let another app change them."
        val intent = launch?.second
        return if (launch != null && intent != null) {
            runCatching { c.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            "${who}Opening ${launch.first}. $what"
        } else {
            runCatching { c.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            "${who}I could not find your earbuds' app, so I opened Bluetooth settings. $what Install the maker's app (Sony Sound Connect, boAt Hearables, JBL Headphones...) to use them."
        }
    }

    /**
     * "Sound check": plays a short bass, voice and treble test and reports which effects this phone really accepts. The tones are
     * played on a private audio session of their own, so the result shows what Android allows for Vega's tuning, in seconds.
     * Runs on its own thread; the report is shown as a message when it is done.
     */
    fun startSoundCheck(c: Context) {
        val ctx = c.applicationContext
        Thread {
            val report = runCatching { soundCheck(ctx) }.getOrElse { "Sound check could not run on this phone (${it.javaClass.simpleName})." }
            Log.i(TAG, report)
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                runCatching { android.widget.Toast.makeText(ctx, report, android.widget.Toast.LENGTH_LONG).show() }
            }
        }.apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 }.start()
    }

    private fun soundCheck(c: Context): String {
        val rate = 44100
        val freqs = intArrayOf(60, 1000, 8000)   // bass, voice, treble
        val per = rate * 450 / 1000
        val pcm = ShortArray(per * freqs.size)
        for ((k, f) in freqs.withIndex()) for (i in 0 until per) {
            val fade = minOf(1.0, minOf(i, per - 1 - i) / (rate * 0.03))   // 30 ms fades, no clicks
            pcm[k * per + i] = (Math.sin(2.0 * Math.PI * f * i / rate) * 0.35 * fade * Short.MAX_VALUE).toInt().toShort()
        }
        val am = c.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        val sid = am.generateAudioSessionId()
        val track = android.media.AudioTrack.Builder()
            .setAudioAttributes(android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(android.media.AudioFormat.Builder()
                .setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(rate).setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(pcm.size * 2)
            .setTransferMode(android.media.AudioTrack.MODE_STATIC)
            .setSessionId(sid)
            .build()
        val ch = Chain(sid)
        val m = mode(c).let { if (it == Mode.OFF) Mode.AUTO else it }
        val (p, _) = resolve(c, m)
        try {
            configure(ch, p)
            track.write(pcm, 0, pcm.size)
            track.play()
            Thread.sleep(1_500L)
        } finally {
            runCatching { track.stop() }; track.release(); ch.release()
        }
        fun yn(b: Boolean) = if (b) "works" else "not available"
        val apps = synchronized(this) { chains.keys.count { it > 0 } }
        val route = runCatching { VoiceBoost.route(c) }.getOrDefault(VoiceBoost.Route.SPEAKER)
        return "Sound check (${if (route == VoiceBoost.Route.SPEAKER) "phone speaker" else "earbuds"}): " +
            "10-band equaliser ${yn(ch.eqInDp)}, 5-band equaliser ${yn(ch.eq != null)}, peak limiter ${yn(ch.dp != null)}, " +
            "bass boost ${yn(ch.bass != null)}, surround ${yn(ch.virt != null)}. " +
            "Apps letting Vega tune them right now: $apps." +
            (if (apps == 0) " If your music app has its own equaliser or Dolby setting, switch it off so Vega can reach it." else "")
    }

    /** Presets, gaming mode and earbud-app requests. Returns null when the sentence is none of these. */
    private fun handleEarbudCommand(c: Context, t: String): String? {
        fun has(re: String) = vegaRx(re).containsMatchIn(t)
        if (has("\\b(anc|noise cancel\\w*|transparency|ambient (mode|sound)|fit test|ear ?tip|firmware|earbuds? app|tap gestures?|touch controls?)\\b") &&
            has("\\b(open|turn|switch|enable|disable|set|change|adjust|start|update|run|check|test|remap|mode|on|off)\\b")) {
            return openEarbudApp(c)
        }
        if (has("\\b(compare (the )?sound|sound compar\\w*|sound screen|normal (vs|versus|and) vega)\\b")) {
            runCatching {
                c.startActivity(Intent(c, com.vega.assistant.ui.SoundCompareActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            return "Opening the sound comparison screen."
        }
        val off = has("\\b(off|disable|stop|exit)\\b")
        if (has("\\b(gaming|game|low[- ]latency)( mode)?\\b") && has("\\b(mode|latency)\\b")) {
            return if (off) { setMode(c, Mode.AUTO); "Gaming mode off." }
            else { setMode(c, Mode.GAMING); "Gaming mode on. The effects that add delay are off. For the lowest Bluetooth delay also switch on low latency in your earbuds' app." }
        }
        if (has("\\b(sound check|test (?:my |the )?(?:sound|bass|earbuds?|speakers?)|check (?:my |the )?(?:sound|bass))\\b")) {
            startSoundCheck(c)
            return "Playing a short bass, voice and treble test. Keep the volume at a normal level. I will show what works when it ends."
        }
        if (has("\\bvoice\\b") && has("\\b(boost|bass|loud\\w*)\\b")) return null   // that is the spoken-voice boost, not music EQ
        if (has("\\b(match|auto|suit)\\b.*\\b(earbuds?|headphones?|brand)\\b|\\b(earbuds?|brand) (sound|style)\\b")) {
            setMatchBrand(c, !off)
            val n = connectedEarbudName(c)
            return if (off) "Okay, the sound stays as you chose it."
            else "Matching your earbuds' brand" + (if (n != null) " ($n)." else ". I will use the signature sound until I can see which earbuds are connected.")
        }
        val pr = when {
            has("\\b(bounce|bouncy|next[- ]level)\\b") && has("\\b(sound|mode|preset|style|beats?)\\b") && !off -> Preset.BOUNCE
            has("\\b(flagship|premium|ultra|hi[- ]?fi|combo|blend)\\b") && has("\\b(sound|mode|preset|style)\\b") -> Preset.FLAGSHIP
            has("\\bjbl\\b") && has("\\b(sound|mode|preset|style|bass|beat)\\b") -> Preset.JBL
            has("\\bsony\\b") && has("\\b(sound|mode|preset|style|bass|beat)\\b") -> Preset.SONY
            has("\\b(boat|boult)\\b") && has("\\b(sound|mode|preset|style|bass|beat)\\b") -> Preset.BOAT
            has("\\b(signature|party|punchy)\\b") && has("\\b(sound|mode|preset|beat)\\b") -> Preset.SIGNATURE
            has("\\b(soft )?vocals?\\b") && has("\\b(boost|mode|preset|soft|clear|on)\\b") -> Preset.VOCAL
            has("\\bless bass\\b") || (has("\\b(balanced|flat)\\b") && has("\\b(sound|equali[sz]er|eq|mode|preset)\\b")) -> Preset.BALANCED
            has("\\btreble\\b") && has("\\b(boost|more|mode|preset|on)\\b") -> Preset.TREBLE
            has("\\b(more bass|bass boost|bass mode|bass preset|heavy bass|extra bass)\\b") && !off -> Preset.BASS
            else -> null
        }
        if (pr != null) { setPreset(c, pr); return "${pr.label}." }
        if (has("\\b(equalizer|equaliser|eq)\\b")) {
            return "Say bounce sound, flagship sound, signature sound, bass boost, vocal boost, balanced or treble boost. Say gaming mode for the lowest delay."
        }
        return null
    }

    fun handleCommand(c: Context, raw: String): String? {
        var t = raw.lowercase().replace(vegaRx("[.,!?]+"), " ").replace(vegaRx("\\s+"), " ").trim()
        if (t.split(" ").size > 9) return null
        handleEarbudCommand(c, t)?.let { return it }
        if (!vegaRx("\\b(3d|three d|spatial|surround|dolby|atmos|sound effects?|sound enhancer|bass boost|cinema mode|music mode|beat)\\b").containsMatchIn(t)) return null
        val hasOn = vegaRx("\\b(on|enable|turn|switch|activate|boost|mode|more|less|soft|status|supported)\\b").containsMatchIn(t)
        val hasOff = vegaRx("\\b(off|disable|stop|normal|remove)\\b").containsMatchIn(t)
        val wantsSettings = vegaRx("\\b(open|show)\\b").containsMatchIn(t) && t.contains("sound effect")
        if (!hasOn && !hasOff && !wantsSettings) return null   // e.g. "play dolby atmos songs" is not a sound command
        if (t.contains("beat")) {
            // only clear beat-level commands; "play soft beat music" is a request for songs, not a sound setting
            if (vegaRx("\\b(play|song|songs|video|videos|search|open)\\b").containsMatchIn(t) ||
                !vegaRx("\\b(more|less|softer|soft|increase|reduce|off|on|level)\\b").containsMatchIn(t)) return null
            val cur = beat(c)
            return when {
                hasOff -> { setBeat(c, 0); "Beat is off." }
                t.contains("less") || t.contains("soft") -> { setBeat(c, (cur - 1).coerceAtLeast(0)); "Softer beat." }
                else -> { setBeat(c, (cur + 1).coerceAtMost(3)); if (cur >= 3) "Beat is already at the maximum." else "More beat." }
            }
        }
        if (t.contains("status") || t.contains("supported")) return systemSpatialStatus(c)
        return when {
            wantsSettings && !hasOff -> { openSystemSoundSettings(c); "Opening sound settings." }
            hasOff -> { setMode(c, Mode.OFF); "3D sound off." }
            t.contains("music") -> { setMode(c, Mode.MUSIC); "Music sound on." }
            t.contains("cinema") || t.contains("video") -> { setMode(c, Mode.CINEMA); "3D cinema sound on." }
            else -> { setMode(c, Mode.AUTO); "Best sound on. It adjusts for music, video, speaker or earbuds." }
        }
    }
}
