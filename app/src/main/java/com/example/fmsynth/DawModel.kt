package com.example.fmsynth

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

enum class DawInstrument(val title: String) {
    FM("FM Synth"),
    ANALOG("Analog"),
    MELD("Hybrid / Meld-style"),
    DRUMS("Drum Synth")
}

data class DawMidiNote(
    val id: Long,
    val pitch: Int,
    val startStep: Int,
    val lengthSteps: Int,
    val velocity: Float
)

object DawParam {
    const val ATTACK = 0
    const val DECAY = 1
    const val SUSTAIN = 2
    const val RELEASE = 3
    const val CUTOFF = 4
    const val RESONANCE = 5
    const val DRIVE = 6
    const val OSC_A = 7
    const val OSC_B = 8
    const val MORPH = 9
    const val DETUNE = 10
    const val FM = 11
    const val SUB = 12
    const val VOLUME = 13
    const val PAN = 14
    const val DELAY_MIX = 15
    const val DELAY_FEEDBACK = 16
    const val REVERB_MIX = 17
    const val CHORUS_MIX = 18
    const val FILTER_MODE = 19
    const val DELAY_TIME = 20
    const val EQ_LOW = 21
    const val EQ_MID = 22
    const val EQ_HIGH = 23
    const val BITCRUSH_BITS = 24
    const val BITCRUSH_MIX = 25
    const val RING_FREQ = 26
    const val RING_MIX = 27
    const val N = 28
}

private class DawVoice {
    private var active = false
    private var pitch = 60
    private var velocity = 0f
    private var phaseA = 0.0
    private var phaseB = 0.0
    private var phaseC = 0.0
    private var envelope = 0f
    private var gateSamples = 0
    private var releasing = false
    private var noiseState = 0x1234567
    private var drumAge = 0
    private var fmFeedback = 0f
    private var attackStep = 0.001f
    private var decayStep = 0.0001f
    private var sustainLevel = 0.7f
    private var releaseCoefficient = 0.999f
    private var incA = 0.0
    private var incB = 0.0
    private var drumFrequency = 140.0

    fun isActive(): Boolean = active

    fun start(note: Int, vel: Float, lengthSamples: Int, p: FloatArray, sampleRate: Int) {
        pitch = note.coerceIn(0, 127)
        velocity = vel.coerceIn(0f, 1f)
        phaseA = 0.0
        phaseB = 0.0
        phaseC = 0.0
        envelope = 0f
        gateSamples = lengthSamples.coerceAtLeast(1)
        releasing = false
        drumAge = 0
        fmFeedback = 0f
        drumFrequency = 140.0
        val attack = p[DawParam.ATTACK].coerceIn(0.001f, 4f)
        val decay = p[DawParam.DECAY].coerceIn(0.01f, 6f)
        sustainLevel = p[DawParam.SUSTAIN].coerceIn(0f, 1f)
        val release = p[DawParam.RELEASE].coerceIn(0.01f, 8f)
        attackStep = 1f / (attack * sampleRate)
        decayStep = (1f - sustainLevel) / (decay * sampleRate)
        releaseCoefficient = exp(-1.0 / (release * sampleRate)).toFloat()
        val baseFrequency = 440.0 * 2.0.pow((pitch - 69) / 12.0)
        val detune = p[DawParam.DETUNE].coerceIn(-50f, 50f).toDouble()
        incA = 2.0 * PI * baseFrequency / sampleRate
        incB = 2.0 * PI * baseFrequency * 2.0.pow(detune / 1200.0) / sampleRate
        noiseState = (note * 7919 + lengthSamples * 13 + 0x1234567)
        active = true
    }

    private fun wave(phase: Double, shape: Int): Float {
        val p = phase / (2.0 * PI)
        return when (shape.coerceIn(0, 3)) {
            0 -> sin(phase).toFloat()
            1 -> (1.0 - 4.0 * abs(p - 0.5)).toFloat()
            2 -> (2.0 * p - 1.0).toFloat()
            else -> if (p < 0.5) 1f else -1f
        }
    }

    private fun nextNoise(): Float {
        noiseState = noiseState * 1103515245 + 12345
        return (((noiseState ushr 16) and 0x7fff) / 16384f) - 1f
    }

    fun render(instrument: DawInstrument, p: FloatArray, sampleRate: Int): Float {
        if (!active) return 0f
        if (!releasing) {
            gateSamples--
            if (gateSamples <= 0) releasing = true
        }

        if (!releasing) {
            if (envelope < 1f) {
                envelope = min(1f, envelope + attackStep)
            } else {
                envelope = max(sustainLevel, envelope - decayStep)
            }
        } else {
            envelope *= releaseCoefficient
            if (envelope < 0.00025f) {
                active = false
                return 0f
            }
        }

        val shapeA = p[DawParam.OSC_A].toInt().coerceIn(0, 3)
        val shapeB = p[DawParam.OSC_B].toInt().coerceIn(0, 3)
        val morph = p[DawParam.MORPH].coerceIn(0f, 1f)
        val fm = p[DawParam.FM].coerceIn(0f, 1f)
        var sample = 0f

        when (instrument) {
            DawInstrument.FM -> {
                val modulator = sin(phaseB + fmFeedback * 2.2).toFloat()
                val carrier = sin(phaseA + modulator * (fm * 9.0f)).toFloat()
                fmFeedback = carrier * 0.35f
                sample = carrier
            }
            DawInstrument.ANALOG -> {
                val a = wave(phaseA, shapeA)
                val b = wave(phaseB, shapeB)
                sample = a * 0.58f + b * 0.42f
                sample += sin(phaseC).toFloat() * p[DawParam.SUB].coerceIn(0f, 1f) * 0.35f
            }
            DawInstrument.MELD -> {
                val a = wave(phaseA, shapeA)
                val b = wave(phaseB, shapeB)
                val blended = a * (1f - morph) + b * morph
                val modulator = sin(phaseC + blended * fm * 3.5f).toFloat()
                sample = blended * 0.72f + modulator * 0.28f
                sample += sin(phaseC * 0.5).toFloat() * p[DawParam.SUB].coerceIn(0f, 1f) * 0.3f
            }
            DawInstrument.DRUMS -> {
                drumAge++
                val noise = nextNoise()
                sample = when {
                    pitch <= 37 -> {
                        val sample = sin(phaseA).toFloat() * (0.8f + 0.2f * envelope) + noise * 0.02f
                        drumFrequency = max(42.0, drumFrequency * 0.99945)
                        incA = 2.0 * PI * drumFrequency / sampleRate
                        sample
                    }
                    pitch == 38 || pitch == 40 -> noise * 0.55f + sin(phaseA).toFloat() * 0.25f
                    else -> noise * 0.75f
                }
            }
        }

        phaseA += incA
        phaseB += incB * (if (instrument == DawInstrument.FM) 2.0 else 1.0)
        phaseC += incA * 0.5
        if (phaseA > 2.0 * PI) phaseA -= 2.0 * PI
        if (phaseB > 2.0 * PI) phaseB -= 2.0 * PI
        if (phaseC > 2.0 * PI) phaseC -= 2.0 * PI

        return sample * envelope * velocity * 0.22f
    }
}

class DawTrack(
    val id: Long,
    name: String,
    instrument: DawInstrument,
    color: Int
) {
    @Volatile var name: String = name
    @Volatile var instrument: DawInstrument = instrument
    @Volatile var color: Int = color
    @Volatile var mute: Boolean = false
    @Volatile var solo: Boolean = false

    val notes = CopyOnWriteArrayList<DawMidiNote>()
    private val noteIndex = ConcurrentHashMap<Int, CopyOnWriteArrayList<DawMidiNote>>()
    val p = FloatArray(DawParam.N).apply {
        this[DawParam.ATTACK] = 0.01f
        this[DawParam.DECAY] = 0.45f
        this[DawParam.SUSTAIN] = 0.72f
        this[DawParam.RELEASE] = 0.35f
        this[DawParam.CUTOFF] = 0.88f
        this[DawParam.RESONANCE] = 0.12f
        this[DawParam.DRIVE] = 0f
        this[DawParam.OSC_A] = 2f
        this[DawParam.OSC_B] = 3f
        this[DawParam.MORPH] = 0.35f
        this[DawParam.DETUNE] = 8f
        this[DawParam.FM] = 0.25f
        this[DawParam.SUB] = 0.15f
        this[DawParam.VOLUME] = 0.75f
        this[DawParam.PAN] = 0f
        this[DawParam.DELAY_MIX] = 0f
        this[DawParam.DELAY_FEEDBACK] = 0.25f
        this[DawParam.REVERB_MIX] = 0f
        this[DawParam.CHORUS_MIX] = 0f
        this[DawParam.FILTER_MODE] = 0f
        this[DawParam.DELAY_TIME] = 0.45f
        this[DawParam.EQ_LOW] = 0f
        this[DawParam.EQ_MID] = 0f
        this[DawParam.EQ_HIGH] = 0f
        this[DawParam.BITCRUSH_BITS] = 8f
        this[DawParam.BITCRUSH_MIX] = 0f
        this[DawParam.RING_FREQ] = 440f
        this[DawParam.RING_MIX] = 0f
    }

    // Absolute sixteenth-note positions: no fixed pattern or bar limit.
    val automation = Array(DawParam.N) { ConcurrentHashMap<Int, Float>() }
    private var lastAutomationStep = -1
    private val voices = ArrayList<DawVoice>(12)
    private var voiceCursor = 0
    private var lowState = 0f
    private var bandState = 0f
    private var cachedCutoff = Float.NaN
    private var cachedFilterAlpha = 0f
    private var cachedDelayTime = Float.NaN
    private var cachedDelaySamples = 1
    private var cachedRingFrequency = Float.NaN
    private var cachedRingIncrement = 0.0
    private var cachedEqLow = Float.NaN
    private var cachedEqMid = Float.NaN
    private var cachedEqHigh = Float.NaN
    private var cachedLowGain = 1f
    private var cachedMidGain = 1f
    private var cachedHighGain = 1f
    private var cachedCrushBits = Float.NaN
    private var cachedCrushLevels = 128f
    private var cachedPan = Float.NaN
    private var cachedPanLeft = 0.707f
    private var cachedPanRight = 0.707f
    private var eqLowState = 0f
    private var eqHighState = 0f
    private var ringPhase = 0.0
    private var crushCounter = 0
    private var crushHold = 0f
    private val delayBuffer = FloatArray(11025)
    private var delayWrite = 0
    private val chorusBuffer = FloatArray(4096)
    private var chorusWrite = 0
    private var chorusPhase = 0.0
    private val reverbA = FloatArray(1493)
    private val reverbB = FloatArray(1777)
    private var reverbWriteA = 0
    private var reverbWriteB = 0
    @Volatile var outL = 0f
        private set
    @Volatile var outR = 0f
        private set

    fun addNote(note: DawMidiNote) {
        notes.add(note)
        noteIndex.computeIfAbsent(note.startStep) { CopyOnWriteArrayList() }.add(note)
    }

    fun removeNote(noteId: Long) {
        val note = notes.firstOrNull { it.id == noteId } ?: return
        notes.remove(note)
        noteIndex[note.startStep]?.let { list ->
            list.removeIf { it.id == noteId }
            if (list.isEmpty()) noteIndex.remove(note.startStep, list)
        }
    }

    fun replaceNotes(replacement: List<DawMidiNote>) {
        notes.clear()
        noteIndex.clear()
        notes.addAll(replacement)
        for (note in replacement) {
            noteIndex.computeIfAbsent(note.startStep) { CopyOnWriteArrayList() }.add(note)
        }
    }

    fun notesInRange(startStep: Int, endStep: Int): List<DawMidiNote> {
        val result = ArrayList<DawMidiNote>()
        for (step in startStep.coerceAtLeast(0) until endStep.coerceAtLeast(startStep)) {
            noteIndex[step]?.let { result.addAll(it) }
        }
        return result
    }

    fun applyAutomation(step: Int) {
        val rewound = lastAutomationStep < 0 || step <= lastAutomationStep
        for (parameter in 0 until DawParam.N) {
            val lane = automation[parameter]
            if (rewound) {
                var nearestStep = -1
                var nearestValue: Float? = null
                for ((keyStep, value) in lane) {
                    if (keyStep <= step && keyStep > nearestStep) {
                        nearestStep = keyStep
                        nearestValue = value
                    }
                }
                if (nearestValue != null) p[parameter] = nearestValue
            } else {
                lane[step]?.let { p[parameter] = it }
            }
        }
        lastAutomationStep = step
    }

    fun triggerAt(step: Int, samplesPerStep: Double, sampleRate: Int) {
        val atStep = noteIndex[step] ?: return
        for (note in atStep) {
            val voice = if (voices.size < 12) {
                DawVoice().also { voices.add(it) }
            } else {
                voices[voiceCursor % voices.size]
            }
            voiceCursor = (voiceCursor + 1) % 12
            val duration = (note.lengthSteps.coerceAtLeast(1) * samplesPerStep)
                .coerceAtMost(Int.MAX_VALUE.toDouble()).toInt()
            voice.start(note.pitch, note.velocity, duration, p, sampleRate)
        }
    }

    fun render(sampleRate: Int) {
        var dry = 0f
        var index = 0
        while (index < voices.size) {
            val voice = voices[index]
            dry += voice.render(instrument, p, sampleRate)
            if (!voice.isActive()) voices.removeAt(index) else index++
        }
        if (dry == 0f && voices.isEmpty() &&
            p[DawParam.DELAY_MIX] < 0.001f &&
            p[DawParam.REVERB_MIX] < 0.001f &&
            p[DawParam.CHORUS_MIX] < 0.001f
        ) {
            outL = 0f
            outR = 0f
            return
        }

        val cutoffControl = p[DawParam.CUTOFF].coerceIn(0f, 1f)
        if (cutoffControl != cachedCutoff) {
            val cutoff = 40.0 * 450.0.pow(cutoffControl.toDouble())
            cachedFilterAlpha = (1.0 - exp(-2.0 * PI * cutoff / sampleRate)).toFloat()
            cachedCutoff = cutoffControl
        }
        lowState += cachedFilterAlpha * (dry - lowState)
        val highPass = dry - lowState
        bandState += 0.12f * (highPass - bandState)
        val resonance = p[DawParam.RESONANCE].coerceIn(0f, 0.95f)
        var y = when (p[DawParam.FILTER_MODE].toInt().coerceIn(0, 2)) {
            1 -> highPass
            2 -> bandState
            else -> lowState
        }
        y += bandState * resonance * 0.65f

        eqLowState += 0.012f * (y - eqLowState)
        eqHighState += 0.28f * (y - eqHighState)
        val lowBand = eqLowState
        val highBand = y - eqHighState
        val midBand = eqHighState - eqLowState
        val eqLow = p[DawParam.EQ_LOW].coerceIn(-12f, 12f)
        val eqMid = p[DawParam.EQ_MID].coerceIn(-12f, 12f)
        val eqHigh = p[DawParam.EQ_HIGH].coerceIn(-12f, 12f)
        if (eqLow != cachedEqLow || eqMid != cachedEqMid || eqHigh != cachedEqHigh) {
            cachedLowGain = 10f.pow(eqLow / 20f)
            cachedMidGain = 10f.pow(eqMid / 20f)
            cachedHighGain = 10f.pow(eqHigh / 20f)
            cachedEqLow = eqLow
            cachedEqMid = eqMid
            cachedEqHigh = eqHigh
        }
        y = lowBand * cachedLowGain + midBand * cachedMidGain + highBand * cachedHighGain

        val drive = p[DawParam.DRIVE].coerceIn(0f, 1f)
        if (drive > 0.001f) {
            val amount = 1f + drive * 10f
            y = tanh(y * amount) / tanh(amount)
        }

        val bitMix = p[DawParam.BITCRUSH_MIX].coerceIn(0f, 1f)
        if (bitMix > 0.001f) {
            val bits = p[DawParam.BITCRUSH_BITS].roundToInt().coerceIn(2, 16).toFloat()
            if (bits != cachedCrushBits) {
                cachedCrushLevels = 2f.pow(bits - 1f)
                cachedCrushBits = bits
            }
            val levels = cachedCrushLevels
            val crushed = kotlin.math.round(y * levels) / levels
            y += (crushed - y) * bitMix
        }

        val ringMix = p[DawParam.RING_MIX].coerceIn(0f, 1f)
        val ringFrequency = p[DawParam.RING_FREQ].coerceIn(20f, 5000f)
        if (ringFrequency != cachedRingFrequency) {
            cachedRingIncrement = 2.0 * PI * ringFrequency / sampleRate
            cachedRingFrequency = ringFrequency
        }
        if (ringMix > 0.001f) {
            ringPhase += cachedRingIncrement
            if (ringPhase >= 2.0 * PI) ringPhase -= 2.0 * PI
            val modulated = y * kotlin.math.sin(ringPhase).toFloat()
            y += (modulated - y) * ringMix
        }

        val delayMix = p[DawParam.DELAY_MIX].coerceIn(0f, 1f)
        val delayControl = p[DawParam.DELAY_TIME].coerceIn(0.01f, 1f)
        if (delayControl != cachedDelayTime) {
            cachedDelaySamples = (delayControl * (delayBuffer.size - 1))
                .toInt().coerceIn(1, delayBuffer.size - 1)
            cachedDelayTime = delayControl
        }
        var delayRead = delayWrite - cachedDelaySamples
        if (delayRead < 0) delayRead += delayBuffer.size
        val delayed = delayBuffer[delayRead]
        delayBuffer[delayWrite] = y + delayed * p[DawParam.DELAY_FEEDBACK].coerceIn(0f, 0.9f)
        delayWrite = (delayWrite + 1) % delayBuffer.size
        y += delayed * delayMix

        val chorusMix = p[DawParam.CHORUS_MIX].coerceIn(0f, 1f)
        chorusPhase += 0.23 / sampleRate
        if (chorusPhase >= 1.0) chorusPhase -= 1.0
        if (chorusMix > 0.001f) {
            val mod = 0.5 + 0.5 * kotlin.math.sin(chorusPhase * 2.0 * PI)
            val delay = (sampleRate * (0.008 + mod * 0.006)).toInt().coerceIn(1, chorusBuffer.size - 1)
            var read = chorusWrite - delay
            if (read < 0) read += chorusBuffer.size
            val chorus = chorusBuffer[read]
            chorusBuffer[chorusWrite] = y
            chorusWrite = (chorusWrite + 1) % chorusBuffer.size
            y += chorus * chorusMix * 0.65f
        } else {
            chorusBuffer[chorusWrite] = y
            chorusWrite = (chorusWrite + 1) % chorusBuffer.size
        }

        val reverbMix = p[DawParam.REVERB_MIX].coerceIn(0f, 1f)
        if (reverbMix > 0.001f) {
            val a = reverbA[reverbWriteA]
            val b = reverbB[reverbWriteB]
            reverbA[reverbWriteA] = y * 0.45f + a * 0.72f
            reverbB[reverbWriteB] = y * 0.38f + b * 0.68f
            reverbWriteA = (reverbWriteA + 1) % reverbA.size
            reverbWriteB = (reverbWriteB + 1) % reverbB.size
            y += (a + b) * 0.5f * reverbMix
        }

        y *= p[DawParam.VOLUME].coerceIn(0f, 1.5f)
        val pan = p[DawParam.PAN].coerceIn(-1f, 1f)
        if (pan != cachedPan) {
            val angle = (pan + 1f) * (PI / 4.0)
            cachedPanLeft = kotlin.math.cos(angle).toFloat()
            cachedPanRight = kotlin.math.sin(angle).toFloat()
            cachedPan = pan
        }
        outL = y * cachedPanLeft
        outR = y * cachedPanRight
    }
}
