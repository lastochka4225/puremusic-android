package dev.puremusic.android.domain

import dev.puremusic.android.data.AnalysisEntity
import dev.puremusic.android.data.TrackEntity
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import java.util.Locale

/** Константы миксапов (порт MashupConstants из iOS-проекта). */
object MashupConstants {
    const val AUTO_TEMPO_LIMIT = 0.08
    const val MANUAL_TEMPO_LIMIT = 0.16
    const val EDGE_RAMP_SECONDS = 0.02
    const val ARTIST = "Миксап"
    const val ALBUM = "Миксапы"
    const val FADE_OUT_SECONDS = 2.0
}

enum class MashupTransition { CUT, CROSSFADE }

data class MashupClip(
    val id: String,
    val uri: String,
    val title: String,
    val artist: String,
    val sourceBpm: Double? = null,
    val inSeconds: Double = 0.0,
    val outSeconds: Double = 0.0,
    val atBeat: Double = 0.0,
    val rate: Double = 1.0,
    val rateAuto: Boolean = true,
    val gain: Double = 0.9,
    val transition: MashupTransition = MashupTransition.CUT,
    val transitionBeats: Double = 0.0,
    val beatOffsetMs: Long = 0L,
)

enum class MashupLaneKind { CHAIN, LAYER }

data class MashupLane(
    val id: String,
    val kind: MashupLaneKind,
    val clips: List<MashupClip>,
)

data class MashupProject(
    val id: String,
    val title: String,
    val bpm: Double,
    val lanes: List<MashupLane>,
    val updatedAt: Long = System.currentTimeMillis(),
)

/**
 * Раскладка проекта по долям (порт MashupTimeline): длины клипов, авто-темп,
 * цепочки встык с перекрытием перехода. Позиции — в долях проекта, поэтому смена
 * темпа оставляет клипы на своих тактах.
 */
object MashupTimeline {
    fun framesPerBeat(bpm: Double, sampleRate: Int = 48_000): Double = 60.0 / max(bpm, 1.0) * sampleRate

    /** Длина клипа в долях проекта: отрезок источника, сжатый или растянутый скоростью. */
    fun lengthBeats(clip: MashupClip, bpm: Double): Double =
        max(0.0, clip.outSeconds - clip.inSeconds) / max(clip.rate, 0.01) * bpm / 60.0

    fun endBeat(clip: MashupClip, bpm: Double): Double = clip.atBeat + lengthBeats(clip, bpm)

    /** Перекрытие входящего клипа цепочки с предыдущим; не больше половины любого из двух. */
    fun overlapBeats(incoming: MashupClip, previous: MashupClip, bpm: Double): Double {
        if (incoming.transition != MashupTransition.CROSSFADE || incoming.transitionBeats <= 0.0) return 0.0
        val limit = min(lengthBeats(incoming, bpm), lengthBeats(previous, bpm)) / 2
        return max(0.0, min(incoming.transitionBeats, limit))
    }

    /**
     * Авто-скорость: темп проекта к темпу источника, взятому ×1, ×2 или ÷2 — что ближе к
     * родному. Дальше ручного предела (±16 %) не растягиваем: клип играет в родном темпе.
     */
    fun autoRate(sourceBpm: Double?, projectBpm: Double): Double {
        val source = sourceBpm?.takeIf { it > 0.0 } ?: return 1.0
        if (projectBpm <= 0.0) return 1.0
        val best = listOf(source, source * 2, source / 2)
            .map { projectBpm / it }
            .minByOrNull { abs(ln(it)) } ?: 1.0
        return if (abs(best - 1.0) <= MashupConstants.MANUAL_TEMPO_LIMIT + 1e-9) best else 1.0
    }

    sealed interface TempoFit {
        data object NoGrid : TempoFit
        data object Native : TempoFit
        data class Matched(val percent: Double) : TempoFit
        data class Strong(val percent: Double) : TempoFit
        data class Unmatched(val sourceBpm: Double) : TempoFit
    }

    fun tempoFit(clip: MashupClip, projectBpm: Double): TempoFit {
        val source = clip.sourceBpm?.takeIf { it > 0.0 } ?: return TempoFit.NoGrid
        val delta = clip.rate - 1.0
        if (abs(delta) < 0.0005) {
            val octaves = listOf(source, source * 2, source / 2)
            return if (octaves.any { abs(it - projectBpm) / projectBpm < 0.0005 }) {
                TempoFit.Native
            } else {
                TempoFit.Unmatched(source)
            }
        }
        val percent = delta * 100
        return if (abs(delta) <= MashupConstants.AUTO_TEMPO_LIMIT + 1e-9) TempoFit.Matched(percent) else TempoFit.Strong(percent)
    }

    /** Раскладка: авто-скорости, цепочка встык с перекрытием перехода, слои как стоят; пустые клипы прочь. */
    fun layout(project: MashupProject): MashupProject {
        val lanes = project.lanes.map { lane ->
            val clips = lane.clips
                .filter { it.outSeconds > it.inSeconds }
                .map { clip ->
                    if (clip.rateAuto) clip.copy(rate = autoRate(clip.sourceBpm, project.bpm)) else clip
                }
                .toMutableList()
            if (lane.kind == MashupLaneKind.CHAIN) {
                for (i in clips.indices) {
                    clips[i] = if (i == 0) {
                        clips[i].copy(atBeat = max(0.0, clips[i].atBeat))
                    } else {
                        val previous = clips[i - 1]
                        val overlap = overlapBeats(clips[i], previous, project.bpm)
                        clips[i].copy(atBeat = endBeat(previous, project.bpm) - overlap)
                    }
                }
            } else {
                for (i in clips.indices) clips[i] = clips[i].copy(atBeat = max(0.0, clips[i].atBeat))
            }
            lane.copy(clips = clips)
        }
        return project.copy(lanes = lanes)
    }

    fun lengthBeats(project: MashupProject): Double =
        project.lanes.flatMap { it.clips }.map { endBeat(it, project.bpm) }.maxOrNull() ?: 0.0

    fun lengthSeconds(project: MashupProject): Double = lengthBeats(project) * 60.0 / max(project.bpm, 1.0)

    /** Темп нового проекта по первому треку: округление до 0.5 BPM; без сетки — 120. */
    fun initialBpm(sourceBpm: Double?): Double {
        val bpm = sourceBpm?.takeIf { it > 0.0 } ?: return 120.0
        return (bpm * 2).roundToInt() / 2.0
    }
}

/** Один слой плана «свести два трека». */
data class MashupLayerPlan(
    val uri: String,
    val title: String,
    val artist: String,
    val rate: Double,
    val startMs: Long,
    val gain: Double,
    /** Позиция клипа на общем таймлайне в долях проекта. */
    val atBeats: Double = 0.0,
    /** Сколько долей источника пропущено с его beat-старта. */
    val trimStartBeats: Double = 0.0,
    /** Длина клипа на таймлайне в долях проекта. */
    val lengthBeats: Double = 0.0,
    /** Сколько долей проекта доступно от [startMs] до конца трека. */
    val availableBeats: Double = 0.0,
    /** Независимый сдвиг высоты тона в полутонах (темп не меняется). */
    val pitchSemitones: Int = 0,
)

/** Какое ребро клипа двигает пользователь (шаг — один такт). */
enum class MashupTrimAction { POSITION, TRIM_START, LENGTH, LEFT_EDGE }

data class MashupPlan(
    val bpm: Double,
    val layers: List<MashupLayerPlan>,
    val lengthMs: Long,
    val notes: List<String>,
    val beatsPerBar: Int = 4,
)

/** Арифметика клипов таймлайна: доли проекта ↔ исходные и выходные миллисекунды. */
object MashupTimelineEditor {
    fun beatMs(bpm: Double): Double = 60_000.0 / max(bpm, 1.0)

    fun timelineBeats(plan: MashupPlan): Double =
        plan.layers.maxOfOrNull { it.atBeats + it.lengthBeats.coerceAtLeast(0.0) } ?: 0.0

    fun timelineMs(plan: MashupPlan): Long =
        (timelineBeats(plan) * beatMs(plan.bpm)).roundToLong().coerceAtLeast(0L)

    fun layerProjectStartMs(layer: MashupLayerPlan, bpm: Double): Long =
        (layer.atBeats * beatMs(bpm)).roundToLong().coerceAtLeast(0L)

    fun layerOutputDurationMs(layer: MashupLayerPlan, bpm: Double): Long =
        (layer.lengthBeats * beatMs(bpm)).roundToLong().coerceAtLeast(0L)

    fun layerSourceStartMs(layer: MashupLayerPlan, bpm: Double): Long =
        layer.startMs + (layer.trimStartBeats * beatMs(bpm) * layer.rate).roundToLong().coerceAtLeast(0L)

    fun layerSourceDurationMs(layer: MashupLayerPlan, bpm: Double): Long =
        (layer.lengthBeats * beatMs(bpm) * layer.rate).roundToLong().coerceAtLeast(0L)

    /**
     * Сдвигает выбранное ребро клипа на [bars] тактов и пересчитывает длину микса.
     * Обрезка начала уменьшает длину, если продолжение выходит за конец трека.
     */
    fun adjust(plan: MashupPlan, layerIndex: Int, action: MashupTrimAction, bars: Int): MashupPlan {
        val layer = plan.layers.getOrNull(layerIndex) ?: return plan
        if (bars == 0) return plan
        val barBeats = plan.beatsPerBar.coerceAtLeast(1).toDouble()
        val delta = bars * barBeats
        val available = layer.availableBeats.coerceAtLeast(0.0)
        val minLength = minOf(barBeats, available).coerceAtLeast(0.0)
        val updated = when (action) {
            MashupTrimAction.POSITION -> layer.copy(
                atBeats = max(0.0, layer.atBeats + delta),
            )
            MashupTrimAction.TRIM_START -> {
                val maxTrim = max(0.0, available - minLength)
                val newTrim = (layer.trimStartBeats + delta).coerceIn(0.0, maxTrim)
                val maxLength = max(minLength, available - newTrim)
                val newLength = layer.lengthBeats.coerceIn(minLength, maxLength)
                layer.copy(trimStartBeats = newTrim, lengthBeats = newLength)
            }
            MashupTrimAction.LENGTH -> {
                val maxLength = max(minLength, available - layer.trimStartBeats)
                layer.copy(lengthBeats = (layer.lengthBeats + delta).coerceIn(minLength, maxLength))
            }
            MashupTrimAction.LEFT_EDGE -> {
                // Перетаскивание левого края: одновременно уходит старт на таймлайне,
                // сдвигается начало источника и уменьшается длина; правый конец остаётся на месте.
                var change = delta
                if (change > 0) {
                    change = min(change, layer.lengthBeats - minLength)
                } else if (change < 0) {
                    change = max(change, -min(layer.atBeats, layer.trimStartBeats))
                }
                if (change > -1e-9 && change < 1e-9) layer else layer.copy(
                    atBeats = layer.atBeats + change,
                    trimStartBeats = layer.trimStartBeats + change,
                    lengthBeats = layer.lengthBeats - change,
                )
            }
        }
        if (updated == layer) return plan
        val updatedPlan = plan.copy(layers = plan.layers.mapIndexed { index, item ->
            if (index == layerIndex) updated else item
        })
        return updatedPlan.copy(lengthMs = timelineMs(updatedPlan))
    }

    const val PITCH_LIMIT_SEMITONES = 3

    /** Независимый от темпа сдвиг высоты тона выбранного слоя на полутона. */
    fun adjustPitch(plan: MashupPlan, layerIndex: Int, deltaSemitones: Int): MashupPlan {
        val layer = plan.layers.getOrNull(layerIndex) ?: return plan
        val next = (layer.pitchSemitones + deltaSemitones).coerceIn(-PITCH_LIMIT_SEMITONES, PITCH_LIMIT_SEMITONES)
        if (next == layer.pitchSemitones) return plan
        return plan.copy(layers = plan.layers.mapIndexed { index, item ->
            if (index == layerIndex) item.copy(pitchSemitones = next) else item
        })
    }

    /** Коэффициент высоты тона для полутонового сдвига. */
    fun pitchFactor(semitones: Int): Double = 2.0.pow(semitones / 12.0)
}

/** Состояние рендера миксапа для UI. */
data class MashupRenderUiState(
    val running: Boolean = false,
    val progress: Float = 0f,
    val error: String? = null,
    val doneTitle: String? = null,
)

data class MashupPreviewUiState(
    val loading: Boolean = false,
    val playing: Boolean = false,
    val error: String? = null,
)

data class SavedMashupProject(
    val id: String,
    val name: String,
    val plan: MashupPlan,
    val savedAt: Long = System.currentTimeMillis(),
)

/** JSON-хранилище проектов миксапа: имя, время и вся редактируемая раскладка слоёв. */
object MashupProjectCodec {
    fun encode(project: SavedMashupProject): String = encodeList(listOf(project))

    fun encodeList(projects: List<SavedMashupProject>): String {
        val array = org.json.JSONArray()
        projects.forEach { project ->
            val json = org.json.JSONObject()
            json.put("id", project.id)
            json.put("name", project.name)
            json.put("savedAt", project.savedAt)
            json.put("plan", encodePlan(project.plan))
            array.put(json)
        }
        return array.toString()
    }

    fun decode(raw: String?): SavedMashupProject? = decodeList(raw).firstOrNull()

    fun decodeList(raw: String?): List<SavedMashupProject> {
        if (raw.isNullOrBlank()) return emptyList()
        val array = runCatching { org.json.JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            val json = array.optJSONObject(index) ?: return@mapNotNull null
            val plan = json.optJSONObject("plan")?.let(::decodePlan) ?: return@mapNotNull null
            SavedMashupProject(
                id = json.optString("id").ifBlank { json.optLong("savedAt").toString() },
                name = json.optString("name").ifBlank { "Миксап" },
                plan = plan,
                savedAt = json.optLong("savedAt", System.currentTimeMillis()),
            )
        }
    }

    private fun encodePlan(plan: MashupPlan): org.json.JSONObject {
        val json = org.json.JSONObject()
        json.put("bpm", plan.bpm)
        json.put("lengthMs", plan.lengthMs)
        json.put("beatsPerBar", plan.beatsPerBar)
        val layers = org.json.JSONArray()
        plan.layers.forEach { layer ->
            layers.put(org.json.JSONObject().apply {
                put("uri", layer.uri)
                put("title", layer.title)
                put("artist", layer.artist)
                put("rate", layer.rate)
                put("startMs", layer.startMs)
                put("gain", layer.gain)
                put("atBeats", layer.atBeats)
                put("trimStartBeats", layer.trimStartBeats)
                put("lengthBeats", layer.lengthBeats)
                put("availableBeats", layer.availableBeats)
                put("pitchSemitones", layer.pitchSemitones)
            })
        }
        json.put("layers", layers)
        val notes = org.json.JSONArray()
        plan.notes.forEach { notes.put(it) }
        json.put("notes", notes)
        return json
    }

    private fun decodePlan(json: org.json.JSONObject): MashupPlan? {
        val layersArray = json.optJSONArray("layers") ?: return null
        val layers = (0 until layersArray.length()).mapNotNull { index ->
            val item = layersArray.optJSONObject(index) ?: return@mapNotNull null
            val uri = item.optString("uri")
            if (uri.isBlank()) return@mapNotNull null
            MashupLayerPlan(
                uri = uri,
                title = item.optString("title"),
                artist = item.optString("artist"),
                rate = item.optDouble("rate", 1.0),
                startMs = item.optLong("startMs"),
                gain = item.optDouble("gain", 0.9),
                atBeats = item.optDouble("atBeats", 0.0),
                trimStartBeats = item.optDouble("trimStartBeats", 0.0),
                lengthBeats = item.optDouble("lengthBeats", 0.0),
                availableBeats = item.optDouble("availableBeats", 0.0),
                pitchSemitones = item.optInt("pitchSemitones", 0),
            )
        }
        if (layers.size != 2) return null
        val notesArray = json.optJSONArray("notes")
        val notes = buildList {
            if (notesArray != null) {
                for (index in 0 until notesArray.length()) {
                    notesArray.optString(index).takeIf { it.isNotBlank() }?.let(::add)
                }
            }
        }
        return MashupPlan(
            bpm = json.optDouble("bpm", 120.0),
            layers = layers,
            lengthMs = json.optLong("lengthMs", 0L),
            notes = notes,
            beatsPerBar = json.optInt("beatsPerBar", 4),
        )
    }
}

/**
 * «Свести два трека» (слоями): темп проекта — по первому треку (сетка из анализа),
 * каждый слой подгоняется авто-скоростью varispeed (±16 %) с учётом октавы,
 * старт слоя сдвигается на первую долю (beatOffsetMs из анализа), чтобы биты
 * совпали. Длина микса — по более короткому слою.
 */
object MashupPlanner {
    private const val MIN_TAIL_MS = 5_000L

    private fun bpmOf(analysis: AnalysisEntity?): Double? =
        analysis?.bpm?.takeIf { it in 40..220 }?.toDouble()

    private fun offsetMs(analysis: AnalysisEntity?): Long {
        val offset = analysis?.beatOffsetMs ?: return 0L
        return offset.coerceIn(0L, 5_000L)
    }

    fun plan(
        a: TrackEntity,
        analysisA: AnalysisEntity?,
        b: TrackEntity,
        analysisB: AnalysisEntity?,
        projectBpmOverride: Double? = null,
    ): MashupPlan {
        val bpmA = bpmOf(analysisA)
        val bpmB = bpmOf(analysisB)
        val projectBpm = projectBpmOverride ?: MashupTimeline.initialBpm(bpmA ?: bpmB)
        val rateA = MashupTimeline.autoRate(bpmA ?: bpmB, projectBpm)
        val rateB = MashupTimeline.autoRate(bpmB ?: bpmA, projectBpm)
        val startA = offsetMs(analysisA).coerceAtMost(max(0L, a.durationMs - MIN_TAIL_MS))
        val startB = offsetMs(analysisB).coerceAtMost(max(0L, b.durationMs - MIN_TAIL_MS))
        val lengthA = ((a.durationMs - startA).coerceAtLeast(0L) / rateA).toLong()
        val lengthB = ((b.durationMs - startB).coerceAtLeast(0L) / rateB).toLong()
        val lengthMs = max(0L, min(lengthA, lengthB))
        val beatMs = MashupTimelineEditor.beatMs(projectBpm)
        val availableA = ((a.durationMs - startA).coerceAtLeast(0L) / rateA) / beatMs
        val availableB = ((b.durationMs - startB).coerceAtLeast(0L) / rateB) / beatMs
        val commonBeats = lengthMs / beatMs
        val beatsPerBar = analysisA?.meter?.takeIf { it in 1..12 } ?: analysisB?.meter?.takeIf { it in 1..12 } ?: 4
        val layerA = MashupLayerPlan(
            uri = a.uri, title = a.title, artist = a.artist, rate = rateA, startMs = startA, gain = 0.90,
            atBeats = 0.0, trimStartBeats = 0.0, lengthBeats = commonBeats, availableBeats = availableA,
        )
        val layerB = MashupLayerPlan(
            uri = b.uri, title = b.title, artist = b.artist, rate = rateB, startMs = startB, gain = 0.85,
            atBeats = 0.0, trimStartBeats = 0.0, lengthBeats = commonBeats, availableBeats = availableB,
        )
        val notes = buildList {
            if (bpmA != null || bpmB != null) {
                add("Темп проекта: ${formatBpm(projectBpm)} BPM")
            } else {
                add("Темпа нет — темп проекта 120 BPM, слои без подгонки")
            }
            add(layerNote("A", a.title, bpmA, rateA, projectBpm))
            add(layerNote("B", b.title, bpmB, rateB, projectBpm))
        }
        return MashupPlan(bpm = projectBpm, layers = listOf(layerA, layerB), lengthMs = lengthMs, notes = notes, beatsPerBar = beatsPerBar)
    }

    private fun layerNote(letter: String, title: String, sourceBpm: Double?, rate: Double, projectBpm: Double): String {
        val short = if (title.length > 24) title.take(23) + "…" else title
        return when {
            sourceBpm == null -> "$letter «$short»: темп не измерен — играет как есть"
            abs(rate - 1.0) < 0.0005 -> {
                val octaves = listOf(sourceBpm, sourceBpm * 2, sourceBpm / 2)
                if (octaves.any { abs(it - projectBpm) / projectBpm < 0.0005 }) {
                    "$letter «$short»: ${formatBpm(sourceBpm)} BPM, совпадает"
                } else {
                    "$letter «$short»: ${formatBpm(sourceBpm)} BPM — не подогнан (дальше ±16 %)"
                }
            }
            else -> {
                val percent = (rate - 1.0) * 100
                val sign = if (percent >= 0) "+" else "−"
                "$letter «$short»: ${formatBpm(sourceBpm)} → ${formatBpm(projectBpm)} BPM (×${String.format(Locale.US, "%.2f", rate)}, $sign${String.format(Locale.US, "%.1f", abs(percent))} %)"
            }
        }
    }

    fun formatBpm(value: Double): String =
        if (abs(value - value.roundToInt()) < 0.05) value.roundToInt().toString() else String.format(Locale.US, "%.1f", value)
}
