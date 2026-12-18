package dev.puremusic.android.audio

import dev.puremusic.android.domain.ChorusSpec
import dev.puremusic.android.domain.CrackleSpec
import dev.puremusic.android.domain.CrushSpec
import dev.puremusic.android.domain.Pan8DSpec
import dev.puremusic.android.domain.ReverbSpec
import dev.puremusic.android.domain.StyleParams
import dev.puremusic.android.domain.WowSpec
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Звено обработки стиля: работает по месту над буферами L/R (неинтерливные),
 * `startFrame` — глобальный номер первого кадра (для фаз модуляций и бит-краша).
 */
interface StyleEffect {
    fun process(left: FloatArray, right: FloatArray, frames: Int, startFrame: Long)
}

/**
 * Varispeed: пересэмплирование с линейной интерполяцией (темп и тон вместе).
 * Потоковая: позиция чтения переносится между чанками.
 */
class VarispeedResampler(speed: Double) {
    private val rate = speed.coerceAtLeast(0.01)
    private var pos = 0.0
    private var base = 0L
    private var prevL = 0f
    private var prevR = 0f

    class Chunk(val left: FloatArray, val right: FloatArray, val frames: Int)

    fun process(inputL: FloatArray, inputR: FloatArray, frames: Int): Chunk? {
        if (frames <= 0) return null
        val outMax = (frames / rate).toInt() + 4
        val outL = FloatArray(outMax)
        val outR = FloatArray(outMax)
        var out = 0
        while (out < outMax) {
            val p = pos - base
            val i0 = floor(p).toInt()
            // Нужны кадры i0 и i0+1: i0 == -1 берёт прошлый кадр и первый текущий.
            if (i0 >= frames - 1) break
            if (i0 < -1) break
            val frac = (p - i0).toFloat()
            val aL: Float
            val bL: Float
            val aR: Float
            val bR: Float
            if (i0 < 0) {
                aL = prevL
                aR = prevR
                bL = inputL[0]
                bR = inputR[0]
            } else {
                aL = inputL[i0]
                aR = inputR[i0]
                bL = inputL[i0 + 1]
                bR = inputR[i0 + 1]
            }
            outL[out] = aL + (bL - aL) * frac
            outR[out] = aR + (bR - aR) * frac
            out++
            pos += rate
        }
        prevL = inputL[frames - 1]
        prevR = inputR[frames - 1]
        base += frames
        return if (out > 0) Chunk(outL.copyOf(out), outR.copyOf(out), out) else null
    }
}

/** Биквад RBJ (Audio EQ Cookbook) на два канала, состояние в Double. */
class BiquadEffect(
    private val kind: Kind,
    hz: Double,
    private val sampleRate: Int,
    private val q: Double = 0.7071,
    private val db: Double = 0.0,
) : StyleEffect {
    enum class Kind { LOW_PASS, HIGH_PASS, LOW_SHELF, HIGH_SHELF }

    private var b0 = 1.0
    private var b1 = 0.0
    private var b2 = 0.0
    private var a1 = 0.0
    private var a2 = 0.0
    private var l1 = 0.0
    private var l2 = 0.0
    private var r1 = 0.0
    private var r2 = 0.0

    init {
        val w0 = 2 * Math.PI * min(max(hz, 1.0), sampleRate * 0.49) / sampleRate
        val cosw = cos(w0)
        val sinw = sin(w0)
        var nb0: Double
        var nb1: Double
        var nb2: Double
        var na0: Double
        var na1: Double
        var na2: Double
        when (kind) {
            Kind.LOW_PASS -> {
                val alpha = sinw / (2 * q)
                nb0 = (1 - cosw) / 2; nb1 = 1 - cosw; nb2 = (1 - cosw) / 2
                na0 = 1 + alpha; na1 = -2 * cosw; na2 = 1 - alpha
            }
            Kind.HIGH_PASS -> {
                val alpha = sinw / (2 * q)
                nb0 = (1 + cosw) / 2; nb1 = -(1 + cosw); nb2 = (1 + cosw) / 2
                na0 = 1 + alpha; na1 = -2 * cosw; na2 = 1 - alpha
            }
            Kind.LOW_SHELF -> {
                val a = 10.0.pow(db / 40.0)
                val alpha = sinw / 2 * sqrt(2.0)
                val k = 2 * sqrt(a) * alpha
                nb0 = a * ((a + 1) - (a - 1) * cosw + k)
                nb1 = 2 * a * ((a - 1) - (a + 1) * cosw)
                nb2 = a * ((a + 1) - (a - 1) * cosw - k)
                na0 = (a + 1) + (a - 1) * cosw + k
                na1 = -2 * ((a - 1) + (a + 1) * cosw)
                na2 = (a + 1) + (a - 1) * cosw - k
            }
            Kind.HIGH_SHELF -> {
                val a = 10.0.pow(db / 40.0)
                val alpha = sinw / 2 * sqrt(2.0)
                val k = 2 * sqrt(a) * alpha
                nb0 = a * ((a + 1) + (a - 1) * cosw + k)
                nb1 = -2 * a * ((a - 1) + (a + 1) * cosw)
                nb2 = a * ((a + 1) + (a - 1) * cosw - k)
                na0 = (a + 1) - (a - 1) * cosw + k
                na1 = 2 * ((a - 1) - (a + 1) * cosw)
                na2 = (a + 1) - (a - 1) * cosw - k
            }
        }
        b0 = nb0 / na0; b1 = nb1 / na0; b2 = nb2 / na0
        a1 = na1 / na0; a2 = na2 / na0
    }

    /** АЧХ на частоте [f], дБ (для тестов). */
    fun magnitudeDb(f: Double): Double {
        val w = 2 * Math.PI * f / sampleRate
        val c1 = cos(w); val s1 = sin(w); val c2 = cos(2 * w); val s2 = sin(2 * w)
        val nr = b0 + b1 * c1 + b2 * c2
        val ni = -(b1 * s1 + b2 * s2)
        val dr = 1 + a1 * c1 + a2 * c2
        val di = -(a1 * s1 + a2 * s2)
        return 10 * kotlin.math.log10((nr * nr + ni * ni) / max(dr * dr + di * di, 1e-300))
    }

    override fun process(left: FloatArray, right: FloatArray, frames: Int, startFrame: Long) {
        for (i in 0 until frames) {
            val xl = left[i].toDouble()
            val yl = b0 * xl + l1
            l1 = b1 * xl - a1 * yl + l2
            l2 = b2 * xl - a2 * yl
            left[i] = yl.toFloat()
            val xr = right[i].toDouble()
            val yr = b0 * xr + r1
            r1 = b1 * xr - a1 * yr + r2
            r2 = b2 * xr - a2 * yr
            right[i] = yr.toFloat()
        }
    }
}

/** Кольцевая линия задержки (стерео, степень двойки) с дробным чтением. */
class DelayLine(maxFrames: Int) {
    private val size: Int
    private val mask: Int
    private val left: FloatArray
    private val right: FloatArray
    private var write = 0

    init {
        var n = 1
        while (n < maxFrames + 4) n = n shl 1
        size = n
        mask = n - 1
        left = FloatArray(n)
        right = FloatArray(n)
    }

    fun push(l: Float, r: Float) {
        write = (write + 1) and mask
        left[write] = l
        right[write] = r
    }

    fun readLeft(delay: Double): Float = read(left, delay)

    fun readRight(delay: Double): Float = read(right, delay)

    private fun read(data: FloatArray, delay: Double): Float {
        val d = min(max(delay, 0.0), (size - 2).toDouble())
        val whole = d.toInt()
        val frac = (d - whole).toFloat()
        val a = data[(write - whole) and mask]
        val b = data[(write - whole - 1) and mask]
        return a + (b - a) * frac
    }
}

/** Wow и flutter плёнки: задержка, качаемая медленными синусами. */
class WowFlutterEffect(spec: WowSpec, private val sampleRate: Int) : StyleEffect {
    private val line = DelayLine(2_048)
    private val depthFrames = spec.depthMs / 1000.0 * sampleRate
    private val rateHz = spec.rateHz
    private val flutterFrames = spec.flutterMs / 1000.0 * sampleRate
    private val flutterHz = spec.flutterHz

    override fun process(left: FloatArray, right: FloatArray, frames: Int, startFrame: Long) {
        for (i in 0 until frames) {
            line.push(left[i], right[i])
            val t = (startFrame + i).toDouble() / sampleRate
            val wow = 0.7 * sin(2 * Math.PI * rateHz * t) + 0.3 * sin(2 * Math.PI * rateHz * 0.37 * t + 1.3)
            val flutter = sin(2 * Math.PI * flutterHz * t)
            val delay = depthFrames + flutterFrames + 2.0 + depthFrames * wow + flutterFrames * flutter
            left[i] = line.readLeft(delay)
            right[i] = line.readRight(delay)
        }
    }
}

/** Лёгкий хорус: по голосу на канал, подмешивается к сухому. */
class ChorusEffect(spec: ChorusSpec, private val sampleRate: Int) : StyleEffect {
    private val line = DelayLine(4_096)
    private val mix = spec.mix.toFloat()
    private val baseFrames = spec.baseMs / 1000.0 * sampleRate
    private val depthFrames = spec.depthMs / 1000.0 * sampleRate
    private val rateHz = spec.rateHz

    override fun process(left: FloatArray, right: FloatArray, frames: Int, startFrame: Long) {
        for (i in 0 until frames) {
            line.push(left[i], right[i])
            val phase = 2 * Math.PI * rateHz * (startFrame + i) / sampleRate
            val dl = baseFrames + depthFrames * (1 + sin(phase)) / 2
            val dr = baseFrames * 1.27 + depthFrames * (1 + cos(phase)) / 2
            val wetL = line.readLeft(dl)
            val wetR = line.readRight(dr)
            val dry = 1 - mix * 0.5f
            left[i] = left[i] * dry + wetL * mix
            right[i] = right[i] * dry + wetR * mix
        }
    }
}

/**
 * 8D: моно-источник кружит вокруг головы; равномощная панорама, ITD дальнего
 * уха, тень головы (ФНЧ) и затемнение сзади.
 */
class Panner8DEffect(spec: Pan8DSpec, private val sampleRate: Int) : StyleEffect {
    private val line = DelayLine(256)
    private val width = spec.width.coerceIn(0.0, 1.0)
    private val maxItdFrames = spec.maxItdMs / 1000.0 * sampleRate * width
    private val shadowCoef = 1 - exp(-2 * Math.PI * spec.shadowHz / sampleRate)
    private val backCoef = 1 - exp(-2 * Math.PI * 9_000.0 / sampleRate)
    private val periodFrames = max(1.0, spec.periodSeconds * sampleRate)
    private var lowL = 0.0
    private var lowR = 0.0
    private var backL = 0.0
    private var backR = 0.0

    override fun process(left: FloatArray, right: FloatArray, frames: Int, startFrame: Long) {
        val sqrt2 = sqrt(2.0)
        for (i in 0 until frames) {
            line.push((left[i] + right[i]) * 0.5f, 0f)
            val turns = (startFrame + i) / periodFrames
            val theta = 2 * Math.PI * (turns - floor(turns))
            val x = sin(theta)
            val front = cos(theta)
            val p = 0.5 + 0.5 * width * x
            val gLeft = cos(p * Math.PI / 2)
            val gRight = sin(p * Math.PI / 2)
            val farL = max(0.0, x)
            val farR = max(0.0, -x)
            val inL = line.readLeft(maxItdFrames * farL) * gLeft * sqrt2
            val inR = line.readLeft(maxItdFrames * farR) * gRight * sqrt2
            val aL = 1 + (shadowCoef - 1) * farL
            val aR = 1 + (shadowCoef - 1) * farR
            lowL += aL * (inL - lowL)
            lowR += aR * (inR - lowR)
            val aB = 1 + (backCoef - 1) * max(0.0, -front)
            backL += aB * (lowL - backL)
            backR += aB * (lowR - backR)
            left[i] = backL.toFloat()
            right[i] = backR.toFloat()
        }
    }
}

/** Бит-краш: удержание отсчёта и квантование до [bits]. */
class BitcrusherEffect(spec: CrushSpec) : StyleEffect {
    private val bits = spec.bits.coerceAtLeast(2)
    private val hold = spec.hold.coerceAtLeast(1)
    private var heldL = 0f
    private var heldR = 0f

    override fun process(left: FloatArray, right: FloatArray, frames: Int, startFrame: Long) {
        val steps = (1 shl (bits - 1)).toFloat()
        for (i in 0 until frames) {
            val f = startFrame + i
            if (((f % hold) + hold) % hold == 0L) {
                heldL = (left[i] * steps).roundToInt() / steps
                heldR = (right[i] * steps).roundToInt() / steps
            }
            left[i] = heldL
            right[i] = heldR
        }
    }
}

/** Мягкая сатурация tanh, нормированная по полной шкале. */
class SaturatorEffect(drive: Double) : StyleEffect {
    private val drive = max(drive, 0.01).toFloat()
    private val norm = (1.0 / tanh(this.drive.toDouble())).toFloat()

    override fun process(left: FloatArray, right: FloatArray, frames: Int, startFrame: Long) {
        for (i in 0 until frames) {
            left[i] = tanh(drive * left[i]) * norm
            right[i] = tanh(drive * right[i]) * norm
        }
    }
}

/**
 * Ревербератор в духе Freeverb (8 гребёнок + 4 всепропускающих на канал,
 * стерео-разнос 23 отсчёта) — офлайн-аналог AVAudioUnitReverb по комнатам.
 */
class ReverbEffect(spec: ReverbSpec, sampleRate: Int) : StyleEffect {
    private val wet = (spec.wetPercent / 100.0).coerceIn(0.0, 1.0).toFloat()
    private val dry = 1f - wet
    private val feedback: Float
    private val damp: Float

    private val scale = sampleRate / 44_100.0
    private val combTunings = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617)
    private val allpassTunings = intArrayOf(556, 441, 341, 225)
    private val stereoSpread = (23 * scale).toInt().coerceAtLeast(1)

    private val combsL: Array<FloatArray>
    private val combsR: Array<FloatArray>
    private val combIdxL = IntArray(8)
    private val combIdxR = IntArray(8)
    private val combStoreL = FloatArray(8)
    private val combStoreR = FloatArray(8)
    private val apsL: Array<FloatArray>
    private val apsR: Array<FloatArray>
    private val apIdxL = IntArray(4)
    private val apIdxR = IntArray(4)

    init {
        val roomSize = when (spec.room) {
            ReverbSpec.Room.SMALL_ROOM -> 0.70
            ReverbSpec.Room.LARGE_HALL -> 0.86
            ReverbSpec.Room.CATHEDRAL -> 0.92
            ReverbSpec.Room.PLATE -> 0.80
        }
        feedback = (roomSize * 0.28 + 0.70).toFloat()
        damp = when (spec.room) {
            ReverbSpec.Room.PLATE -> 0.40f
            ReverbSpec.Room.SMALL_ROOM -> 0.35f
            else -> 0.28f
        }
        combsL = Array(8) { FloatArray(max(1, (combTunings[it] * scale).toInt())) }
        combsR = Array(8) { FloatArray(max(1, ((combTunings[it] + stereoSpread) * scale).toInt())) }
        apsL = Array(4) { FloatArray(max(1, (allpassTunings[it] * scale).toInt())) }
        apsR = Array(4) { FloatArray(max(1, ((allpassTunings[it] + stereoSpread) * scale).toInt())) }
    }

    override fun process(left: FloatArray, right: FloatArray, frames: Int, startFrame: Long) {
        val damp1 = damp
        val damp2 = 1f - damp
        val fb = feedback
        for (i in 0 until frames) {
            val inL = left[i] * 0.015f
            val inR = right[i] * 0.015f
            var sumL = 0f
            var sumR = 0f
            for (c in 0 until 8) {
                val bufL = combsL[c]
                val idxL = combIdxL[c]
                val outL = bufL[idxL]
                combStoreL[c] = outL * damp2 + combStoreL[c] * damp1
                bufL[idxL] = inL + combStoreL[c] * fb
                combIdxL[c] = if (idxL + 1 >= bufL.size) 0 else idxL + 1
                sumL += outL

                val bufR = combsR[c]
                val idxR = combIdxR[c]
                val outR = bufR[idxR]
                combStoreR[c] = outR * damp2 + combStoreR[c] * damp1
                bufR[idxR] = inR + combStoreR[c] * fb
                combIdxR[c] = if (idxR + 1 >= bufR.size) 0 else idxR + 1
                sumR += outR
            }
            for (a in 0 until 4) {
                val bufL = apsL[a]
                val idxL = apIdxL[a]
                val bufOutL = bufL[idxL]
                bufL[idxL] = sumL + bufOutL * 0.5f
                sumL = bufOutL - sumL
                apIdxL[a] = if (idxL + 1 >= bufL.size) 0 else idxL + 1

                val bufR = apsR[a]
                val idxR = apIdxR[a]
                val bufOutR = bufR[idxR]
                bufR[idxR] = sumR + bufOutR * 0.5f
                sumR = bufOutR - sumR
                apIdxR[a] = if (idxR + 1 >= bufR.size) 0 else idxR + 1
            }
            left[i] = left[i] * dry + sumL * wet * 2.4f
            right[i] = right[i] * dry + sumR * wet * 2.4f
        }
    }
}

/** Детерминированный шум SplitMix64 по номеру кадра. */
object StyleNoise {
    private fun hash(x: Long): Long {
        var z = x + -0x61c8864680b583ebL // 0x9E3779B97F4A7C15
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L // 0xBF58476D1CE4E5B9
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L // 0x94D049BB133111EB
        return z xor (z ushr 31)
    }

    /** Равномерное 0…1 для кадра и потока. */
    fun uniform(frame: Long, stream: Long): Double {
        val h = hash(frame * 16 + stream)
        val positive = h ushr 11
        return positive.toDouble() / (1L shl 53).toDouble()
    }
}

/** Подложка lo-fi: шорох пластинки и щелчки; громкость плавно идёт к цели. */
class CrackleBedEffect(spec: CrackleSpec, private val sampleRate: Int) : StyleEffect {
    private val rms = 10.0.pow(spec.levelDb / 20.0)
    private val hissCoef = 1 - exp(-2 * Math.PI * 3_500.0 / sampleRate)
    private val hissRms = sqrt(1.0 / 3.0 * hissCoef / (2 - hissCoef))
    private val clickDecay = exp(-1.0 / (0.00025 * sampleRate))
    private val smooth = 1 - exp(-1.0 / (0.03 * sampleRate))
    private val clickChance = spec.clicksPerSecond / sampleRate
    private val hissGain = rms * 0.97 / hissRms
    private val clickPeak = rms * 12
    private var hissL = 0.0
    private var hissR = 0.0
    private var clickL = 0.0
    private var clickR = 0.0
    private var level = 0.0

    /** Складывает подложку в буферы; [fadeOutEnd] — кадр конца выхода (100 мс затухания). */
    fun add(left: FloatArray, right: FloatArray, frames: Int, startFrame: Long, fadeOutEnd: Long?) {
        val fade = (0.1 * sampleRate).toInt().coerceAtLeast(1)
        for (i in 0 until frames) {
            val f = startFrame + i
            level += (1.0 - level) * smooth
            hissL += hissCoef * (StyleNoise.uniform(f, 1) * 2 - 1 - hissL)
            hissR += hissCoef * (StyleNoise.uniform(f, 2) * 2 - 1 - hissR)
            if (StyleNoise.uniform(f, 3) < clickChance) {
                val amp = clickPeak * (0.4 + 0.6 * StyleNoise.uniform(f, 4)) * (if (StyleNoise.uniform(f, 5) < 0.5) -1 else 1)
                clickL = amp * (0.7 + 0.3 * StyleNoise.uniform(f, 6))
                clickR = amp * (0.7 + 0.3 * StyleNoise.uniform(f, 7))
            } else {
                clickL *= clickDecay
                clickR *= clickDecay
            }
            var g = level
            if (fadeOutEnd != null) g *= ((fadeOutEnd - f).toDouble() / fade).coerceIn(0.0, 1.0)
            left[i] += ((hissL * hissGain + clickL) * g).toFloat()
            right[i] += ((hissR * hissGain + clickR) * g).toFloat()
        }
    }

    override fun process(left: FloatArray, right: FloatArray, frames: Int, startFrame: Long) {
        add(left, right, frames, startFrame, null)
    }
}

/** План рубки Chopped & Screwed: моменты переключения задержки чтения (0 → ½ доли → доля → 0 на следующей сильной доле). */
data class ChopPlan(val switches: List<Switch>) {
    data class Switch(val frame: Int, val delay: Int)

    val maxDelay: Int get() = switches.maxOfOrNull { it.delay } ?: 0

    fun indexAtOrBefore(frame: Int): Int? {
        var low = 0
        var high = switches.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (switches[mid].frame <= frame) low = mid + 1 else high = mid
        }
        return if (low == 0) null else low - 1
    }

    companion object {
        private const val MIN_BEAT_SECONDS = 0.1
        private const val MAX_BEAT_SECONDS = 2.0

        /**
         * В последнем такте каждой группы из [everyBars] тактов доли идут как [1, 1, 2, 3, …]:
         * первая повторяется, последняя пропадает, длина такта и сетка сохраняются.
         * С [stutter] — начало такта дробится на полудоли.
         */
        fun make(
            downbeats: List<Int>,
            meter: Int,
            everyBars: Int,
            stutter: Boolean,
            sampleRate: Int,
        ): ChopPlan {
            if (everyBars < 1 || downbeats.size < 2 || sampleRate <= 0) return ChopPlan(emptyList())
            val beats = meter.coerceAtLeast(1)
            val switches = ArrayList<Switch>()
            for (k in 0 until downbeats.size - 1) {
                if ((k + 1) % everyBars != 0) continue
                val start = downbeats[k]
                val end = downbeats[k + 1]
                val beat = (end - start).toDouble() / beats
                val beatSeconds = beat / sampleRate
                if (beatSeconds < MIN_BEAT_SECONDS || beatSeconds > MAX_BEAT_SECONDS) continue
                val half = (beat / 2).roundToInt()
                val whole = beat.roundToInt()
                val bar = ArrayList<Switch>()
                if (stutter) bar.add(Switch(start + half, half))
                if (beats >= 2) bar.add(Switch(start + whole, whole))
                if (bar.isEmpty()) continue
                switches.addAll(bar)
                switches.add(Switch(end, 0))
            }
            return ChopPlan(switches)
        }
    }
}

/** Звено рубки: линия задержки на долю, переключения с рампой 5 мс (линейный кроссфейд — без щелчка). */
class ChopperEffect(private val plan: ChopPlan) : StyleEffect {
    private val line = DelayLine(plan.maxDelay + 2)
    private var cursor: Int? = null

    override fun process(left: FloatArray, right: FloatArray, frames: Int, startFrame: Long) {
        if (plan.switches.isEmpty()) return
        for (i in 0 until frames) {
            val l = left[i]
            val r = right[i]
            line.push(l, r)
            val frame = startFrame + i
            val k = seek(frame)
            if (k == null) continue
            val to = plan.switches[k].delay.toDouble()
            val since = frame - plan.switches[k].frame
            if (since >= RAMP_FRAMES) {
                if (to == 0.0) continue
                left[i] = line.readLeft(to)
                right[i] = line.readRight(to)
            } else {
                val from = if (k > 0) plan.switches[k - 1].delay.toDouble() else 0.0
                val g = since.toFloat() / RAMP_FRAMES
                left[i] = line.readLeft(from) * (1f - g) + line.readLeft(to) * g
                right[i] = line.readRight(from) * (1f - g) + line.readRight(to) * g
            }
        }
    }

    private fun seek(frame: Long): Int? {
        val switches = plan.switches
        val c = cursor
        if (c != null && switches[c].frame <= frame) {
            var k = c
            while (k + 1 < switches.size && switches[k + 1].frame <= frame) k++
            cursor = k
            return k
        }
        if (c == null) {
            val first = switches.first()
            if (first.frame > frame) return null
        }
        val index = plan.indexAtOrBefore(frame.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        cursor = index
        return index
    }

    private companion object {
        const val RAMP_FRAMES = 240
    }
}

/** Мягкий лимитер: ниже −1 дБ (0.891) прозрачен, выше плавно упирается в 0.999. */
fun softLimit(x: Float): Float {
    val a = abs(x)
    if (a <= 0.891f) return x
    val limited = 0.891f + 0.108f * tanh((a - 0.891f) / 0.108f)
    return if (x < 0f) -limited else limited
}

/**
 * Цепочка стиля после varispeed: wow → хорус → 8D → бит-краш → полки/ФНЧ →
 * сатурация → рубка → реверб → подложка треска → мягкий лимитер.
 */
class StyleChain(params: StyleParams, private val sampleRate: Int, chopPlan: ChopPlan? = null) {
    private val effects: List<StyleEffect> = buildList {
        params.wow?.let { add(WowFlutterEffect(it, sampleRate)) }
        params.chorus?.let { add(ChorusEffect(it, sampleRate)) }
        params.pan8D?.let { add(Panner8DEffect(it, sampleRate)) }
        params.crush?.let { add(BitcrusherEffect(it)) }
        if (params.highShelfDb != 0.0) add(BiquadEffect(BiquadEffect.Kind.HIGH_SHELF, params.highShelfHz, sampleRate, db = params.highShelfDb))
        if (params.lowShelfDb != 0.0) add(BiquadEffect(BiquadEffect.Kind.LOW_SHELF, params.lowShelfHz, sampleRate, db = params.lowShelfDb))
        params.lowPassHz?.let { hz ->
            val qs = if (params.lowPassStages >= 2) listOf(0.5412, 1.3066) else listOf(0.7071)
            qs.forEach { q -> add(BiquadEffect(BiquadEffect.Kind.LOW_PASS, hz, sampleRate, q = q)) }
        }
        params.saturationDrive?.let { add(SaturatorEffect(it)) }
        if (params.chop != null && chopPlan != null && chopPlan.switches.isNotEmpty()) {
            add(ChopperEffect(chopPlan))
        }
        params.reverb?.let { add(ReverbEffect(it, sampleRate)) }
    }
    private val crackle = params.crackle?.let { CrackleBedEffect(it, sampleRate) }

    var frame = 0L
        private set

    /** Обработать кадры на месте; [fadeOutEnd] — кадр конца выхода (для затухания хвоста). */
    fun process(left: FloatArray, right: FloatArray, frames: Int, fadeOutEnd: Long? = null) {
        if (frames <= 0) return
        val start = frame
        for (effect in effects) effect.process(left, right, frames, start)
        crackle?.add(left, right, frames, start, fadeOutEnd)
        if (fadeOutEnd != null) {
            val fadeFrames = (0.1 * sampleRate).toInt().coerceAtLeast(1)
            for (i in 0 until frames) {
                val dist = fadeOutEnd - (start + i)
                if (dist < fadeFrames) {
                    val g = (dist.toDouble() / fadeFrames).coerceIn(0.0, 1.0).toFloat()
                    left[i] *= g
                    right[i] *= g
                }
            }
        }
        for (i in 0 until frames) {
            left[i] = softLimit(left[i])
            right[i] = softLimit(right[i])
        }
        frame += frames
    }
}
