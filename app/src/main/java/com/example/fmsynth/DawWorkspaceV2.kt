@file:OptIn(ExperimentalMaterial3Api::class)

package com.example.fmsynth

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private enum class DawScreen(val label: String) {
    ARRANGE("ARRANGE"), PIANO("PIANO"), DEVICES("DEVICES"),
    AUTO("AUTO"), MIXER("MIXER"), MONO("MONO")
}

private data class DawAutomationTarget(
    val label: String, val parameter: Int, val range: ClosedFloatingPointRange<Float>
)

private val DAW_AUTOMATION_TARGETS = listOf(
    DawAutomationTarget("Cutoff", DawParam.CUTOFF, 0f..1f),
    DawAutomationTarget("Resonance", DawParam.RESONANCE, 0f..0.95f),
    DawAutomationTarget("Drive", DawParam.DRIVE, 0f..1f),
    DawAutomationTarget("Morph", DawParam.MORPH, 0f..1f),
    DawAutomationTarget("FM", DawParam.FM, 0f..1f),
    DawAutomationTarget("EQ Low", DawParam.EQ_LOW, -12f..12f),
    DawAutomationTarget("EQ Mid", DawParam.EQ_MID, -12f..12f),
    DawAutomationTarget("EQ High", DawParam.EQ_HIGH, -12f..12f),
    DawAutomationTarget("Volume", DawParam.VOLUME, 0f..1.5f),
    DawAutomationTarget("Pan", DawParam.PAN, -1f..1f),
    DawAutomationTarget("Delay Time", DawParam.DELAY_TIME, 0.01f..1f),
    DawAutomationTarget("Delay Mix", DawParam.DELAY_MIX, 0f..1f),
    DawAutomationTarget("Reverb", DawParam.REVERB_MIX, 0f..1f),
    DawAutomationTarget("Chorus", DawParam.CHORUS_MIX, 0f..1f),
    DawAutomationTarget("Bitcrush", DawParam.BITCRUSH_MIX, 0f..1f),
    DawAutomationTarget("Ring Mod", DawParam.RING_MIX, 0f..1f)
)

private val TRACK_COLORS = listOf(
    0xFFE99A70.toInt(), 0xFF8BC5A5.toInt(), 0xFF8EA9E8.toInt(),
    0xFFD1A0E8.toInt(), 0xFFE4C779.toInt(), 0xFF7BC9CF.toInt(),
    0xFFE58CA8.toInt(), 0xFFB3A0E8.toInt()
)
private const val DAW_SAMPLE_RATE = 44100
private const val BAR_STEPS = 16
private const val VISIBLE_BARS = 8
private const val PIANO_VISIBLE_BARS = 4
private const val TRACK_HEADER_WIDTH = 86

@Composable
fun DawApp(
    engine: FmEngine,
    theme: Int,
    orient: Int,
    onTheme: (Int) -> Unit,
    onOrient: (Int) -> Unit,
    onRec: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("fmsynth", Context.MODE_PRIVATE) }
    val tracks = remember { mutableStateListOf<DawTrack>() }
    var screen by remember { mutableStateOf(DawScreen.ARRANGE) }
    var selectedTrackId by remember { mutableLongStateOf(-1L) }
    var selectedMonoPart by remember { mutableIntStateOf(0) }
    var monoTab by remember { mutableIntStateOf(0) }
    var settings by remember { mutableStateOf(false) }
    var accentHue by remember {
        mutableFloatStateOf(prefs.getFloat("dawAccentHue", 274f))
    }
    var playing by remember { mutableStateOf(engine.playing) }
    var recording by remember { mutableStateOf(engine.recording) }
    var bpm by remember { mutableFloatStateOf(engine.bpm) }
    var revision by remember { mutableIntStateOf(0) }
    var songBars by remember { mutableIntStateOf(16) }
    var timelineStart by remember { mutableIntStateOf(0) }
    var pianoStartBar by remember { mutableIntStateOf(0) }
    var selectedBar by remember { mutableIntStateOf(0) }
    var loopA by remember { mutableIntStateOf(0) }
    var loopB by remember { mutableIntStateOf(4) }
    var loopEnabled by remember { mutableStateOf(false) }
    var noteLength by remember { mutableIntStateOf(4) }
    var octaveBase by remember { mutableIntStateOf(48) }
    var selectedNoteId by remember { mutableLongStateOf(-1L) }
    var nextTrackId by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var nextNoteId by remember { mutableLongStateOf(System.currentTimeMillis() * 10L) }
    var initialized by remember { mutableStateOf(false) }
    val selectedTrack = tracks.firstOrNull { it.id == selectedTrackId }
    val isLight = theme == 1

    fun syncAudioTracks() {
        engine.dawTracks.clear()
        engine.dawTracks.addAll(tracks)
    }

    fun persistProject() {
        try {
            val root = JSONObject()
            root.put("bars", songBars)
            root.put("loopA", loopA)
            root.put("loopB", loopB)
            root.put("loopEnabled", loopEnabled)
            val trackArray = JSONArray()
            for (track in tracks) {
                val obj = JSONObject()
                obj.put("id", track.id)
                obj.put("name", track.name)
                obj.put("instrument", track.instrument.name)
                obj.put("color", track.color)
                obj.put("mute", track.mute)
                obj.put("solo", track.solo)
                val params = JSONArray()
                track.p.forEach { params.put(it.toDouble()) }
                obj.put("params", params)
                val auto = JSONArray()
                for (lane in track.automation) {
                    val values = JSONArray()
                    lane.entries.sortedBy { it.key }.forEach { entry ->
                        values.put(JSONObject().put("step", entry.key).put("value", entry.value.toDouble()))
                    }
                    auto.put(values)
                }
                obj.put("automation", auto)
                val notes = JSONArray()
                for (note in track.notes) {
                    notes.put(JSONObject()
                        .put("id", note.id)
                        .put("pitch", note.pitch)
                        .put("start", note.startStep)
                        .put("length", note.lengthSteps)
                        .put("velocity", note.velocity.toDouble()))
                }
                obj.put("notes", notes)
                trackArray.put(obj)
            }
            root.put("tracks", trackArray)
            prefs.edit().putString("dawProjectV2", root.toString()).apply()
        } catch (_: Exception) {
            Toast.makeText(context, "Could not save project", Toast.LENGTH_SHORT).show()
        }
    }

    fun addTrack(instrument: DawInstrument) {
        val id = ++nextTrackId
        val number = tracks.size + 1
        val defaultName = when (instrument) {
            DawInstrument.FM -> "FM " + number
            DawInstrument.ANALOG -> "ANALOG " + number
            DawInstrument.MELD -> "HYBRID " + number
            DawInstrument.DRUMS -> "DRUMS " + number
        }
        val track = DawTrack(id, defaultName, instrument, TRACK_COLORS[(number - 1) % TRACK_COLORS.size])
        when (instrument) {
            DawInstrument.FM -> {
                track.p[DawParam.FM] = 0.72f
                track.p[DawParam.MORPH] = 0f
                track.p[DawParam.DECAY] = 0.7f
            }
            DawInstrument.ANALOG -> {
                track.p[DawParam.OSC_A] = 2f
                track.p[DawParam.OSC_B] = 3f
                track.p[DawParam.DETUNE] = 9f
                track.p[DawParam.CUTOFF] = 0.72f
            }
            DawInstrument.MELD -> {
                track.p[DawParam.OSC_A] = 0f
                track.p[DawParam.OSC_B] = 2f
                track.p[DawParam.MORPH] = 0.5f
                track.p[DawParam.FM] = 0.45f
                track.p[DawParam.SUB] = 0.25f
            }
            DawInstrument.DRUMS -> {
                track.p[DawParam.ATTACK] = 0.001f
                track.p[DawParam.DECAY] = 0.2f
                track.p[DawParam.SUSTAIN] = 0f
                track.p[DawParam.RELEASE] = 0.08f
            }
        }
        tracks.add(track)
        engine.dawTracks.add(track)
        selectedTrackId = id
        screen = DawScreen.DEVICES
        revision++
    }

    fun updateLoop() {
        loopA = loopA.coerceIn(0, max(0, songBars - 1))
        loopB = loopB.coerceIn(loopA + 1, max(loopA + 1, songBars))
        engine.dawLoopStartStep = loopA * BAR_STEPS
        engine.dawLoopEndStep = loopB * BAR_STEPS
        engine.dawLoopEnabled = loopEnabled
    }

    fun addMidiNote(track: DawTrack, pitch: Int, start: Int, length: Int = noteLength) {
        val existing = track.notes.firstOrNull { it.pitch == pitch && it.startStep == start }
        if (existing != null) {
            selectedNoteId = existing.id
        } else {
            val id = ++nextNoteId
            track.addNote(DawMidiNote(id, pitch, start, length.coerceAtLeast(1), 0.9f))
            selectedNoteId = id
            val requiredBars = ceil((start + length).toDouble() / BAR_STEPS).toInt()
            if (requiredBars > songBars) songBars = requiredBars
        }
        revision++
    }

    fun deleteSelectedNote() {
        val track = selectedTrack ?: return
        if (selectedNoteId >= 0L) {
            track.removeNote(selectedNoteId)
            selectedNoteId = -1L
            revision++
        }
    }

    fun updateSelectedNote(change: (DawMidiNote) -> DawMidiNote) {
        val track = selectedTrack ?: return
        val old = track.notes.firstOrNull { it.id == selectedNoteId } ?: return
        track.removeNote(old.id)
        val updated = change(old)
        track.addNote(updated)
        revision++
    }

    LaunchedEffect(Unit) {
        try {
            val raw = prefs.getString("dawProjectV2", null)
            if (raw != null) {
                val root = JSONObject(raw)
                songBars = root.optInt("bars", 16).coerceAtLeast(8)
                loopA = root.optInt("loopA", 0).coerceAtLeast(0)
                loopB = root.optInt("loopB", 4).coerceAtLeast(loopA + 1)
                loopEnabled = root.optBoolean("loopEnabled", false)
                val array = root.optJSONArray("tracks") ?: JSONArray()
                for (index in 0 until array.length()) {
                    val obj = array.optJSONObject(index) ?: continue
                    val instrument = runCatching {
                        DawInstrument.valueOf(obj.optString("instrument", DawInstrument.ANALOG.name))
                    }.getOrDefault(DawInstrument.ANALOG)
                    val track = DawTrack(
                        obj.optLong("id", ++nextTrackId),
                        obj.optString("name", "Track " + (index + 1)),
                        instrument,
                        obj.optInt("color", TRACK_COLORS[index % TRACK_COLORS.size])
                    )
                    track.mute = obj.optBoolean("mute", false)
                    track.solo = obj.optBoolean("solo", false)
                    val parameters = obj.optJSONArray("params")
                    if (parameters != null) {
                        for (p in 0 until min(parameters.length(), track.p.size)) {
                            track.p[p] = parameters.optDouble(p, track.p[p].toDouble()).toFloat()
                        }
                    }
                    val automation = obj.optJSONArray("automation")
                    if (automation != null) {
                        for (parameter in 0 until min(automation.length(), track.automation.size)) {
                            val lane = automation.optJSONArray(parameter) ?: continue
                            for (index in 0 until lane.length()) {
                                val key = lane.optJSONObject(index) ?: continue
                                val step = key.optInt("step", -1)
                                val value = key.optDouble("value", Double.NaN).toFloat()
                                if (step >= 0 && !value.isNaN()) track.automation[parameter][step] = value
                            }
                        }
                    }
                    val noteArray = obj.optJSONArray("notes")
                    val noteList = ArrayList<DawMidiNote>()
                    if (noteArray != null) {
                        for (n in 0 until noteArray.length()) {
                            val note = noteArray.optJSONObject(n) ?: continue
                            noteList.add(DawMidiNote(
                                note.optLong("id", ++nextNoteId),
                                note.optInt("pitch", 60),
                                note.optInt("start", 0).coerceAtLeast(0),
                                note.optInt("length", 4).coerceAtLeast(1),
                                note.optDouble("velocity", 0.9).toFloat().coerceIn(0f, 1f)
                            ))
                        }
                    }
                    track.replaceNotes(noteList)
                    tracks.add(track)
                    nextTrackId = max(nextTrackId, track.id)
                    for (note in noteList) nextNoteId = max(nextNoteId, note.id)
                }
            } else {
                val starterTypes = listOf(
                    DawInstrument.DRUMS, DawInstrument.ANALOG, DawInstrument.MELD,
                    DawInstrument.ANALOG, DawInstrument.MELD, DawInstrument.FM
                )
                val starterNames = listOf("DRUMS", "BASS", "LEAD", "KEYS", "PAD", "TEXTURE")
                for (index in 0 until NTRACKS) {
                    val old = engine.tracks[index]
                    val track = DawTrack(
                        ++nextTrackId, starterNames[index], starterTypes[index],
                        TRACK_COLORS[index % TRACK_COLORS.size]
                    )
                    val notes = ArrayList<DawMidiNote>()
                    for (step in 0 until STEPS) {
                        if (old.notes[step] >= 0) {
                            notes.add(DawMidiNote(
                                ++nextNoteId, old.notes[step], step,
                                old.gate[step].roundToInt().coerceAtLeast(1),
                                old.vel[step].coerceIn(0f, 1f)
                            ))
                        }
                    }
                    track.replaceNotes(notes)
                    tracks.add(track)
                    old.mute = true
                }
            }
            if (tracks.isNotEmpty()) selectedTrackId = tracks.first().id
            syncAudioTracks()
            engine.arrangementMode = false
            updateLoop()
            initialized = true
            revision++
        } catch (error: Exception) {
            Toast.makeText(context, "Project recovery: " + (error.message ?: "unknown error"), Toast.LENGTH_LONG).show()
            initialized = true
        }
    }

    LaunchedEffect(revision, initialized) {
        if (initialized) {
            delay(750)
            persistProject()
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            playing = engine.playing
            recording = engine.recording
            bpm = engine.bpm
            delay(120)
        }
    }

    BackHandler(enabled = settings) { settings = false }

    val accent = Color.hsl(accentHue, 0.72f, if (isLight) 0.42f else 0.72f)
    val base = if (isLight) lightColorScheme() else darkColorScheme()
    val scheme = base.copy(
        primary = accent,
        onPrimary = if (isLight) Color.White else Color(0xFF17131D),
        primaryContainer = Color.hsl(accentHue, 0.42f, if (isLight) 0.89f else 0.27f),
        onPrimaryContainer = if (isLight) Color(0xFF21182A) else Color(0xFFF0E8FA),
        background = if (isLight) Color(0xFFF3F4F6) else Color(0xFF101114),
        surface = if (isLight) Color(0xFFF8F9FA) else Color(0xFF17191E),
        surfaceContainer = if (isLight) Color(0xFFE9EBEF) else Color(0xFF1C1F25),
        surfaceContainerHigh = if (isLight) Color(0xFFDFE2E7) else Color(0xFF252932),
        outline = if (isLight) Color(0xFFB8BDC7) else Color(0xFF414650)
    )

    MaterialTheme(colorScheme = scheme) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            Row(
                Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(28.dp).clip(RoundedCornerShape(7.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) { Text("F", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer) }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("FMSYNTHM3", fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    Text(if (settings) "PREFERENCES" else screen.label, fontSize = 8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(
                    onClick = {
                        persistProject()
                        Store.write(context, "auto", Store.engineToJson(engine))
                        Toast.makeText(context, "Project saved", Toast.LENGTH_SHORT).show()
                    },
                    contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp)
                ) { Text("SAVE", fontSize = 10.sp) }
                IconButton(onClick = { settings = !settings }, modifier = Modifier.size(36.dp)) {
                    Text("⚙", fontSize = 18.sp)
                }
            }

            Row(
                Modifier.fillMaxWidth().height(54.dp)
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                FilledIconButton(
                    onClick = {
                        if (!engine.playing) {
                            engine.dawLoopEnabled = loopEnabled
                            engine.dawLoopStartStep = loopA * BAR_STEPS
                            engine.dawLoopEndStep = loopB * BAR_STEPS
                        }
                        engine.playing = !engine.playing
                        playing = engine.playing
                    },
                    modifier = Modifier.size(38.dp)
                ) { Text(if (playing) "Ⅱ" else "▶", fontSize = 16.sp) }
                FilledTonalIconButton(
                    onClick = { recording = !recording; onRec(recording) },
                    modifier = Modifier.size(34.dp)
                ) { Text(if (recording) "●" else "○", fontSize = 14.sp) }
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(bpm.roundToInt().toString(), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text(" BPM", fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.weight(1f))
                        Text("4/4", fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(8.dp))
                        Text("44.1 kHz", fontSize = 8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Slider(
                        value = bpm.coerceIn(40f, 240f),
                        onValueChange = { bpm = it; engine.bpm = it },
                        valueRange = 40f..240f,
                        modifier = Modifier.height(27.dp)
                    )
                }
                TextButton(onClick = { engine.playing = false; playing = false }, contentPadding = PaddingValues(4.dp)) {
                    Text("STOP", fontSize = 9.sp)
                }
            }

            Row(
                Modifier.fillMaxWidth().height(36.dp)
                    .background(MaterialTheme.colorScheme.surface)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                DawScreen.values().forEach { item ->
                    val active = screen == item && !settings
                    Text(
                        item.label,
                        Modifier.clip(RoundedCornerShape(5.dp))
                            .background(if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                            .clickable { screen = item; settings = false }
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                        fontSize = 9.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

            if (settings) {
                DawSettingsV2(
                    accentHue, isLight, orient,
                    onHue = { accentHue = it; prefs.edit().putFloat("dawAccentHue", it).apply() },
                    onLight = { onTheme(if (it) 1 else 0) },
                    onOrient = onOrient
                )
            } else {
                when (screen) {
                    DawScreen.ARRANGE -> ArrangementV2(
                        tracks, selectedTrackId, songBars, timelineStart, selectedBar,
                        loopA, loopB, loopEnabled, revision,
                        onSelectTrack = { selectedTrackId = it; revision++ },
                        onAddTrack = ::addTrack,
                        onAddBars = { songBars += 8; revision++ },
                        onPrev = { timelineStart = (timelineStart - VISIBLE_BARS).coerceAtLeast(0) },
                        onNext = {
                            timelineStart += VISIBLE_BARS
                            if (timelineStart + VISIBLE_BARS > songBars) songBars = timelineStart + VISIBLE_BARS
                        },
                        onBar = { selectedBar = it; if (it >= songBars) songBars = it + 1; revision++ },
                        onSetA = { loopA = selectedBar; if (loopB <= loopA) loopB = loopA + 1; updateLoop(); revision++ },
                        onSetB = { loopB = max(selectedBar + 1, loopA + 1); songBars = max(songBars, loopB); updateLoop(); revision++ },
                        onLoop = { loopEnabled = it; updateLoop(); revision++ },
                        onMute = { track, value -> track.mute = value; revision++ },
                        onSolo = { track, value -> track.solo = value; revision++ },
                        onEdit = { selectedTrackId = it; screen = DawScreen.PIANO }
                    )
                    DawScreen.PIANO -> {
                        val track = selectedTrack
                        if (track == null) EmptyWorkspace("Add a track to open Piano Roll")
                        else PianoRollV2(
                            track, songBars, pianoStartBar, octaveBase, noteLength,
                            selectedNoteId, revision,
                            onStartBar = { pianoStartBar = it },
                            onOctave = { octaveBase = it },
                            onLength = { noteLength = it },
                            onTapNote = { pitch, step -> addMidiNote(track, pitch, step) },
                            onSelectNote = { selectedNoteId = it },
                            onLengthSelected = { len -> updateSelectedNote { it.copy(lengthSteps = len) } },
                            onVelocitySelected = { vel -> updateSelectedNote { it.copy(velocity = vel) } },
                            onDeleteSelected = ::deleteSelectedNote,
                            onExtend = { songBars += 8; revision++ }
                        )
                    }
                    DawScreen.DEVICES -> {
                        if (selectedTrack == null) EmptyWorkspace("Select or add a track")
                        else DeviceViewV2(selectedTrack!!, revision, onChanged = { revision++ }, onDelete = {
                            tracks.remove(selectedTrack)
                            engine.dawTracks.remove(selectedTrack)
                            selectedTrackId = tracks.firstOrNull()?.id ?: -1L
                            screen = DawScreen.ARRANGE
                            revision++
                        })
                    }
                    DawScreen.AUTO -> {
                        if (selectedTrack == null) EmptyWorkspace("Select a track to automate")
                        else AutomationV2(
                            selectedTrack!!, selectedBar, songBars, revision,
                            onBar = { bar -> selectedBar = bar; if (bar >= songBars) songBars = bar + 1; revision++ },
                            onChanged = { revision++ }
                        )
                    }
                    DawScreen.MIXER -> MixerV2(tracks, engine, revision, onChanged = { revision++ })
                    DawScreen.MONO -> MonoMachineV2(engine, selectedMonoPart, monoTab,
                        onPart = { selectedMonoPart = it }, onTab = { monoTab = it })
                }
            }
        }
    }
}

@Composable
private fun ArrangementV2(
    tracks: List<DawTrack>, selectedTrackId: Long, songBars: Int, timelineStart: Int,
    selectedBar: Int, loopA: Int, loopB: Int, loopEnabled: Boolean, revision: Int,
    onSelectTrack: (Long) -> Unit, onAddTrack: (DawInstrument) -> Unit,
    onAddBars: () -> Unit, onPrev: () -> Unit, onNext: () -> Unit,
    onBar: (Int) -> Unit, onSetA: () -> Unit, onSetB: () -> Unit,
    onLoop: (Boolean) -> Unit, onMute: (DawTrack, Boolean) -> Unit,
    onSolo: (DawTrack, Boolean) -> Unit, onEdit: (Long) -> Unit
) {
    var addMenu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().height(42.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("ARRANGEMENT", Modifier.weight(1f), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            Box {
                TextButton(onClick = { addMenu = true }, contentPadding = PaddingValues(5.dp)) { Text("+ TRACK", fontSize = 9.sp) }
                DropdownMenu(expanded = addMenu, onDismissRequest = { addMenu = false }) {
                    DawInstrument.values().forEach { type ->
                        DropdownMenuItem(text = { Text(type.title) }, onClick = { addMenu = false; onAddTrack(type) })
                    }
                }
            }
            TextButton(onClick = onAddBars, contentPadding = PaddingValues(5.dp)) { Text("+ BARS", fontSize = 9.sp) }
        }
        Row(
            Modifier.fillMaxWidth().height(36.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text("LOOP", fontSize = 8.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FilterChip(selected = loopEnabled, onClick = { onLoop(!loopEnabled) }, label = { Text(if (loopEnabled) "ON" else "OFF", fontSize = 8.sp) })
            OutlinedButton(onClick = onSetA, contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp)) {
                Text("A " + (loopA + 1), fontSize = 8.sp)
            }
            OutlinedButton(onClick = onSetB, contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp)) {
                Text("B " + (loopB + 1), fontSize = 8.sp)
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onPrev, modifier = Modifier.size(29.dp)) { Text("‹", fontSize = 19.sp) }
            Text((timelineStart + 1).toString() + "–" + min(timelineStart + VISIBLE_BARS, songBars), fontSize = 8.sp)
            IconButton(onClick = onNext, modifier = Modifier.size(29.dp)) { Text("›", fontSize = 19.sp) }
        }
        Row(
            Modifier.fillMaxWidth().height(30.dp).background(MaterialTheme.colorScheme.surfaceContainer),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("TRACK", Modifier.width(TRACK_HEADER_WIDTH.dp).padding(start = 8.dp), fontSize = 8.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.weight(1f)) {
                (0 until VISIBLE_BARS).forEach { offset ->
                    val bar = timelineStart + offset
                    val isA = bar == loopA
                    val isB = bar == loopB - 1
                    Box(
                        Modifier.weight(1f).fillMaxHeight()
                            .background(if (bar in loopA until loopB && loopEnabled) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f) else Color.Transparent)
                            .clickable { onBar(bar) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            (bar + 1).toString(),
                            fontSize = 8.sp,
                            fontWeight = if (bar == selectedBar) FontWeight.Bold else FontWeight.Normal,
                            color = if (bar == selectedBar || isA || isB) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        LazyColumn(Modifier.weight(1f)) {
            items(tracks, key = { it.id }) { track ->
                TrackLaneV2(
                    track, selectedTrackId == track.id, timelineStart,
                    loopA, loopB, loopEnabled,
                    onSelect = { onSelectTrack(track.id) },
                    onEdit = { onEdit(track.id) },
                    onMute = { onMute(track, !track.mute) },
                    onSolo = { onSolo(track, !track.solo) }
                )
            }
            item {
                Row(
                    Modifier.fillMaxWidth().height(38.dp).background(MaterialTheme.colorScheme.surfaceContainer),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("MASTER", Modifier.width(TRACK_HEADER_WIDTH.dp).padding(start = 8.dp), fontSize = 8.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Box(Modifier.weight(1f).fillMaxHeight().padding(3.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                        Text("STEREO OUT", fontSize = 8.sp, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().height(30.dp).background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(tracks.size.toString() + " TRACKS", fontSize = 8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text("Tap a lane to edit MIDI", fontSize = 8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TrackLaneV2(
    track: DawTrack, selected: Boolean, timelineStart: Int,
    loopA: Int, loopB: Int, loopEnabled: Boolean,
    onSelect: () -> Unit, onEdit: () -> Unit,
    onMute: () -> Unit, onSolo: () -> Unit
) {
    val color = Color(track.color)
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().height(62.dp)
            .background(if (selected) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.background),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            Modifier.width(TRACK_HEADER_WIDTH.dp).fillMaxHeight()
                .clickable(onClick = onSelect).padding(start = 7.dp, end = 4.dp, top = 5.dp, bottom = 3.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(color))
                Spacer(Modifier.width(4.dp))
                Text(track.name.take(10), fontSize = 8.sp, fontWeight = FontWeight.Bold, color = color, maxLines = 1)
            }
            Text(track.instrument.title.uppercase(), fontSize = 6.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "M",
                    Modifier.clip(RoundedCornerShape(3.dp)).background(if (track.mute) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainer)
                        .clickable(onClick = onMute).padding(horizontal = 5.dp, vertical = 1.dp),
                    fontSize = 7.sp,
                    color = if (track.mute) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "S",
                    Modifier.clip(RoundedCornerShape(3.dp)).background(if (track.solo) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer)
                        .clickable(onClick = onSolo).padding(horizontal = 5.dp, vertical = 1.dp),
                    fontSize = 7.sp,
                    color = if (track.solo) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Canvas(
            Modifier.weight(1f).fillMaxHeight()
                .clickable(onClick = onEdit)
                .padding(vertical = 3.dp)
        ) {
            val barWidth = size.width / VISIBLE_BARS
            val stepWidth = barWidth / BAR_STEPS
            val stepHeight = 2.4.dp.toPx()
            for (bar in 0 until VISIBLE_BARS) {
                val absoluteBar = timelineStart + bar
                val startX = bar * barWidth
                val tint = if (loopEnabled && absoluteBar in loopA until loopB) color.copy(alpha = 0.075f) else Color.Transparent
                drawRect(tint, topLeft = Offset(startX, 0f), size = Size(barWidth, size.height))
                val barNotes = track.notesInRange(absoluteBar * BAR_STEPS, (absoluteBar + 1) * BAR_STEPS)
                if (barNotes.isNotEmpty()) {
                    drawRoundRect(
                        color.copy(alpha = 0.15f),
                        topLeft = Offset(startX + 2.dp.toPx(), 2.dp.toPx()),
                        size = Size((barWidth - 4.dp.toPx()).coerceAtLeast(1f), size.height - 4.dp.toPx()),
                        cornerRadius = CornerRadius(4.dp.toPx())
                    )
                }
                drawLine(cs.outline.copy(alpha = 0.5f), Offset(startX, 0f), Offset(startX, size.height), 1.dp.toPx())
                drawLine(cs.outline.copy(alpha = 0.18f), Offset(startX + barWidth * 0.5f, 0f), Offset(startX + barWidth * 0.5f, size.height), 0.6.dp.toPx())
            }
            drawLine(cs.outline.copy(alpha = 0.6f), Offset(size.width, 0f), Offset(size.width, size.height), 1.dp.toPx())
            val firstStep = timelineStart * BAR_STEPS
            val lastStep = (timelineStart + VISIBLE_BARS) * BAR_STEPS
            for (note in track.notesInRange(firstStep, lastStep)) {
                if (note.startStep + note.lengthSteps <= firstStep || note.startStep >= lastStep) continue
                val rel = note.startStep - firstStep
                val x = rel * stepWidth
                val y = 8.dp.toPx() + ((note.pitch % 24) / 24f) * (size.height - 16.dp.toPx())
                val w = min(note.lengthSteps * stepWidth, size.width - x).coerceAtLeast(2.dp.toPx())
                drawRoundRect(
                    color.copy(alpha = 0.85f),
                    topLeft = Offset(x, y),
                    size = Size(w, stepHeight),
                    cornerRadius = CornerRadius(2.dp.toPx())
                )
            }
            if (selected) drawRect(cs.primary.copy(alpha = 0.12f), size = size, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.32f), thickness = 0.5.dp)
}

@Composable
private fun PianoRollV2(
    track: DawTrack, songBars: Int, pianoStartBar: Int, octaveBase: Int, noteLength: Int,
    selectedNoteId: Long, revision: Int,
    onStartBar: (Int) -> Unit, onOctave: (Int) -> Unit, onLength: (Int) -> Unit,
    onTapNote: (Int, Int) -> Unit, onSelectNote: (Long) -> Unit,
    onLengthSelected: (Int) -> Unit, onVelocitySelected: (Float) -> Unit,
    onDeleteSelected: () -> Unit, onExtend: () -> Unit
) {
    val selectedNote = track.notes.firstOrNull { it.id == selectedNoteId }
    val gridWidth = (PIANO_VISIBLE_BARS * BAR_STEPS * 18).dp
    val gridHeight = (36 * 17).dp
    val scroll = rememberScrollState()
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
        Row(Modifier.fillMaxWidth().height(38.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(track.name, Modifier.weight(1f), fontSize = 11.sp, fontWeight = FontWeight.Bold)
            TextButton(onClick = { onStartBar((pianoStartBar - PIANO_VISIBLE_BARS).coerceAtLeast(0)) }, contentPadding = PaddingValues(3.dp)) { Text("‹", fontSize = 14.sp) }
            Text((pianoStartBar + 1).toString() + "–" + min(pianoStartBar + PIANO_VISIBLE_BARS, songBars), fontSize = 8.sp)
            TextButton(onClick = { onStartBar(pianoStartBar + PIANO_VISIBLE_BARS); if (pianoStartBar + PIANO_VISIBLE_BARS >= songBars) onExtend() }, contentPadding = PaddingValues(3.dp)) { Text("›", fontSize = 14.sp) }
            TextButton(onClick = onExtend, contentPadding = PaddingValues(3.dp)) { Text("+ BARS", fontSize = 8.sp) }
        }
        Row(Modifier.fillMaxWidth().height(32.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { onOctave((octaveBase - 12).coerceAtLeast(0)) }, contentPadding = PaddingValues(2.dp)) { Text("− OCT", fontSize = 8.sp) }
            Text("C" + (octaveBase / 12 - 1) + " – C" + ((octaveBase + 35) / 12 - 1), Modifier.weight(1f), fontSize = 8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { onOctave((octaveBase + 12).coerceAtMost(96)) }, contentPadding = PaddingValues(2.dp)) { Text("+ OCT", fontSize = 8.sp) }
        }
        Box(Modifier.weight(1f).fillMaxWidth().horizontalScroll(scroll)) {
            Canvas(
                Modifier.width(gridWidth).height(gridHeight)
                    .pointerInput(track.id, pianoStartBar, octaveBase, revision) {
                        detectTapGestures { point ->
                            val cellW = 18.dp.toPx()
                            val rowH = 17.dp.toPx()
                            val localStep = (point.x / cellW).toInt().coerceIn(0, PIANO_VISIBLE_BARS * BAR_STEPS - 1)
                            val row = (point.y / rowH).toInt().coerceIn(0, 35)
                            val pitch = octaveBase + 35 - row
                            onTapNote(pitch, pianoStartBar * BAR_STEPS + localStep)
                        }
                    }
            ) {
                val rowHeight = 17.dp.toPx()
                val cellWidth = 18.dp.toPx()
                val blackKeys = setOf(1, 3, 6, 8, 10)
                for (row in 0 until 36) {
                    val pitch = octaveBase + 35 - row
                    val black = pitch % 12 in blackKeys
                    drawRect(
                        if (black) cs.surfaceContainerHigh else cs.surface,
                        topLeft = Offset(0f, row * rowHeight),
                        size = Size(size.width, rowHeight)
                    )
                    drawLine(cs.outline.copy(alpha = 0.25f), Offset(0f, (row + 1) * rowHeight), Offset(size.width, (row + 1) * rowHeight), 0.5.dp.toPx())
                    if (pitch % 12 == 0) {
                        drawLine(cs.outline, Offset(0f, row * rowHeight), Offset(size.width, row * rowHeight), 1.dp.toPx())
                    }
                }
                for (step in 0..PIANO_VISIBLE_BARS * BAR_STEPS) {
                    val thick = step % BAR_STEPS == 0
                    drawLine(
                        cs.outline.copy(alpha = if (thick) 0.85f else 0.22f),
                        Offset(step * cellWidth, 0f),
                        Offset(step * cellWidth, size.height),
                        if (thick) 1.dp.toPx() else 0.45.dp.toPx()
                    )
                }
                val pianoFirstStep = pianoStartBar * BAR_STEPS
                val pianoLastStep = (pianoStartBar + PIANO_VISIBLE_BARS) * BAR_STEPS
                for (note in track.notesInRange(pianoFirstStep, pianoLastStep)) {
                    val local = note.startStep - pianoStartBar * BAR_STEPS
                    if (local !in 0 until PIANO_VISIBLE_BARS * BAR_STEPS) continue
                    val row = octaveBase + 35 - note.pitch
                    if (row !in 0..35) continue
                    val x = local * cellWidth
                    val width = (note.lengthSteps * cellWidth).coerceAtLeast(3.dp.toPx())
                    drawRoundRect(
                        color = if (note.id == selectedNoteId) cs.tertiary else Color(track.color),
                        topLeft = Offset(x + 1.dp.toPx(), row * rowHeight + 1.5.dp.toPx()),
                        size = Size(min(width - 2.dp.toPx(), size.width - x), rowHeight - 3.dp.toPx()),
                        cornerRadius = CornerRadius(3.dp.toPx())
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth().height(42.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("NOTE LENGTH", fontSize = 8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Slider(value = noteLength.toFloat(), onValueChange = { onLength(it.roundToInt()) }, valueRange = 1f..64f, modifier = Modifier.weight(1f))
            Text(noteLength.toString(), fontSize = 9.sp)
        }
        if (selectedNote != null) {
            Row(Modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("LENGTH", fontSize = 8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Slider(
                    value = selectedNote.lengthSteps.toFloat().coerceIn(1f, 64f),
                    onValueChange = { onLengthSelected(it.roundToInt()) },
                    valueRange = 1f..64f,
                    modifier = Modifier.weight(1f)
                )
                Text(selectedNote.lengthSteps.toString(), fontSize = 8.sp)
            }
            Row(Modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("VELOCITY", fontSize = 8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Slider(value = selectedNote.velocity, onValueChange = onVelocitySelected, modifier = Modifier.weight(1f))
                Text((selectedNote.velocity * 127).roundToInt().toString(), fontSize = 9.sp)
                TextButton(onClick = onDeleteSelected, contentPadding = PaddingValues(2.dp)) { Text("DELETE", fontSize = 8.sp, color = MaterialTheme.colorScheme.error) }
            }
        } else {
            Text("Tap grid to add notes. Different pitches can overlap: this track is polyphonic.", fontSize = 8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 7.dp))
        }
    }
}

@Composable
private fun DeviceViewV2(track: DawTrack, revision: Int, onChanged: () -> Unit, onDelete: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 10.dp)) {
        Row(Modifier.fillMaxWidth().height(42.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("INSTRUMENT", Modifier.weight(1f), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            TextButton(onClick = onDelete, contentPadding = PaddingValues(2.dp)) { Text("REMOVE TRACK", fontSize = 8.sp, color = MaterialTheme.colorScheme.error) }
        }
        OutlinedTextField(
            value = track.name,
            onValueChange = { track.name = it; onChanged() },
            label = { Text("Track name", fontSize = 9.sp) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().height(54.dp),
            textStyle = MaterialTheme.typography.bodySmall
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            DawInstrument.values().forEach { type ->
                FilterChip(
                    selected = track.instrument == type,
                    onClick = { track.instrument = type; onChanged() },
                    label = { Text(type.title, fontSize = 8.sp) }
                )
            }
        }
        DawParameterV2("Attack", track, DawParam.ATTACK, 0.001f..4f, " s", onChanged)
        DawParameterV2("Decay", track, DawParam.DECAY, 0.01f..6f, " s", onChanged)
        DawParameterV2("Sustain", track, DawParam.SUSTAIN, 0f..1f, "", onChanged)
        DawParameterV2("Release", track, DawParam.RELEASE, 0.01f..8f, " s", onChanged)
        HorizontalDivider()
        Text("OSCILLATORS", Modifier.padding(vertical = 7.dp), fontSize = 9.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("Sine", "Tri", "Saw", "Pulse").forEachIndexed { index, label ->
                FilterChip(selected = track.p[DawParam.OSC_A].toInt() == index, onClick = { track.p[DawParam.OSC_A] = index.toFloat(); onChanged() }, label = { Text("A " + label, fontSize = 8.sp) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("Sine", "Tri", "Saw", "Pulse").forEachIndexed { index, label ->
                FilterChip(selected = track.p[DawParam.OSC_B].toInt() == index, onClick = { track.p[DawParam.OSC_B] = index.toFloat(); onChanged() }, label = { Text("B " + label, fontSize = 8.sp) })
            }
        }
        DawParameterV2("Oscillator morph", track, DawParam.MORPH, 0f..1f, "", onChanged)
        DawParameterV2("Detune", track, DawParam.DETUNE, -50f..50f, " ct", onChanged)
        DawParameterV2("FM amount", track, DawParam.FM, 0f..1f, "", onChanged)
        DawParameterV2("Sub oscillator", track, DawParam.SUB, 0f..1f, "", onChanged)
        HorizontalDivider()
        Text("FILTER & DRIVE", Modifier.padding(vertical = 7.dp), fontSize = 9.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(vertical = 3.dp)) {
            listOf("LP", "HP", "BP").forEachIndexed { mode, label ->
                FilterChip(
                    selected = track.p[DawParam.FILTER_MODE].toInt() == mode,
                    onClick = { track.p[DawParam.FILTER_MODE] = mode.toFloat(); onChanged() },
                    label = { Text(label, fontSize = 8.sp) }
                )
            }
        }
        DawParameterV2("Cutoff", track, DawParam.CUTOFF, 0f..1f, "", onChanged)
        DawParameterV2("Resonance", track, DawParam.RESONANCE, 0f..0.95f, "", onChanged)
        DawParameterV2("Drive / Saturation", track, DawParam.DRIVE, 0f..1f, "", onChanged)
        HorizontalDivider()
        Text("3-BAND EQ", Modifier.padding(vertical = 7.dp), fontSize = 9.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        DawParameterV2("Low", track, DawParam.EQ_LOW, -12f..12f, " dB", onChanged)
        DawParameterV2("Mid", track, DawParam.EQ_MID, -12f..12f, " dB", onChanged)
        DawParameterV2("High", track, DawParam.EQ_HIGH, -12f..12f, " dB", onChanged)
        HorizontalDivider()
        Text("EFFECTS", Modifier.padding(vertical = 7.dp), fontSize = 9.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        DawParameterV2("Delay time", track, DawParam.DELAY_TIME, 0.01f..1f, " ×", onChanged)
        DawParameterV2("Delay mix", track, DawParam.DELAY_MIX, 0f..1f, "", onChanged)
        DawParameterV2("Delay feedback", track, DawParam.DELAY_FEEDBACK, 0f..0.9f, "", onChanged)
        DawParameterV2("Reverb mix", track, DawParam.REVERB_MIX, 0f..1f, "", onChanged)
        DawParameterV2("Chorus amount", track, DawParam.CHORUS_MIX, 0f..1f, "", onChanged)
        DawParameterV2("Bitcrusher bits", track, DawParam.BITCRUSH_BITS, 2f..16f, " bit", onChanged)
        DawParameterV2("Bitcrusher mix", track, DawParam.BITCRUSH_MIX, 0f..1f, "", onChanged)
        DawParameterV2("Ring mod frequency", track, DawParam.RING_FREQ, 20f..5000f, " Hz", onChanged)
        DawParameterV2("Ring mod mix", track, DawParam.RING_MIX, 0f..1f, "", onChanged)
        if (track.instrument == DawInstrument.DRUMS) {
            Text("Drum synth mapping: C2 kick · D2 snare · F#2 closed hat · A#2 open hat.", fontSize = 8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun DawParameterV2(
    label: String, track: DawTrack, parameter: Int,
    range: ClosedFloatingPointRange<Float>, unit: String, onChanged: () -> Unit
) {
    var value by remember(track.id, parameter) { mutableFloatStateOf(track.p[parameter].coerceIn(range)) }
    Column(Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), fontSize = 9.sp)
            Text(String.format("%.2f", value) + unit, fontSize = 8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(
            value = value,
            onValueChange = { value = it; track.p[parameter] = it; onChanged() },
            valueRange = range,
            modifier = Modifier.height(27.dp)
        )
    }
}

@Composable
private fun AutomationV2(
    track: DawTrack,
    selectedBar: Int,
    songBars: Int,
    revision: Int,
    onBar: (Int) -> Unit,
    onChanged: () -> Unit
) {
    var targetIndex by remember(track.id) { mutableIntStateOf(0) }
    val target = DAW_AUTOMATION_TARGETS[targetIndex]
    Column(Modifier.fillMaxSize().padding(horizontal = 10.dp)) {
        Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("AUTOMATION", Modifier.weight(1f), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            Text(track.name, fontSize = 8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(Modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { onBar((selectedBar - 1).coerceAtLeast(0)) }, contentPadding = PaddingValues(3.dp)) { Text("‹ BAR", fontSize = 8.sp) }
            Text("BAR " + (selectedBar + 1) + " / " + songBars, Modifier.weight(1f), fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
            TextButton(onClick = { onBar(selectedBar + 1) }, contentPadding = PaddingValues(3.dp)) { Text("BAR ›", fontSize = 8.sp) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            DAW_AUTOMATION_TARGETS.forEachIndexed { index, item ->
                FilterChip(
                    selected = targetIndex == index,
                    onClick = { targetIndex = index },
                    label = { Text(item.label, fontSize = 8.sp) }
                )
            }
        }
        Text(
            "Keyframes hold their value until the next point. Each bar has 16 steps; the lane continues for the full song.",
            Modifier.padding(vertical = 7.dp),
            fontSize = 8.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        LazyColumn(Modifier.weight(1f)) {
            items(16) { step ->
                val absoluteStep = selectedBar * BAR_STEPS + step
                val keyValue = track.automation[target.parameter][absoluteStep]
                val hasKey = keyValue != null
                var value by remember(track.id, target.parameter, absoluteStep, revision) {
                    mutableFloatStateOf((keyValue ?: track.p[target.parameter]).coerceIn(target.range))
                }
                Row(
                    Modifier.fillMaxWidth().height(43.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text((step + 1).toString().padStart(2, '0'), Modifier.width(24.dp), fontSize = 8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Slider(
                        value = value,
                        onValueChange = {
                            value = it
                            track.automation[target.parameter][absoluteStep] = it
                            onChanged()
                        },
                        valueRange = target.range,
                        modifier = Modifier.weight(1f)
                    )
                    Text(String.format("%.2f", value), Modifier.width(36.dp), fontSize = 8.sp)
                    FilterChip(
                        selected = hasKey,
                        onClick = {
                            if (hasKey) track.automation[target.parameter].remove(absoluteStep)
                            else track.automation[target.parameter][absoluteStep] = value
                            onChanged()
                        },
                        label = { Text(if (hasKey) "KEY" else "SET", fontSize = 7.sp) },
                    )
                }
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
            }
        }
    }
}

@Composable
private fun MixerV2(tracks: List<DawTrack>, engine: FmEngine, revision: Int, onChanged: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 10.dp)) {
        Text("MIXER", Modifier.padding(vertical = 10.dp), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        tracks.forEach { track ->
            Row(
                Modifier.fillMaxWidth().height(56.dp).padding(vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.width(6.dp).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(Color(track.color)))
                Column(Modifier.weight(0.8f).padding(start = 7.dp)) {
                    Text(track.name, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    Text(track.instrument.title, fontSize = 7.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Column(Modifier.weight(1.4f)) {
                    Text("VOL " + String.format("%.2f", track.p[DawParam.VOLUME]), fontSize = 8.sp)
                    Slider(value = track.p[DawParam.VOLUME], onValueChange = { track.p[DawParam.VOLUME] = it; onChanged() }, valueRange = 0f..1.5f, modifier = Modifier.height(22.dp))
                }
                Column(Modifier.weight(1.1f)) {
                    Text("PAN " + String.format("%.2f", track.p[DawParam.PAN]), fontSize = 8.sp)
                    Slider(value = track.p[DawParam.PAN], onValueChange = { track.p[DawParam.PAN] = it; onChanged() }, valueRange = -1f..1f, modifier = Modifier.height(22.dp))
                }
                Text(if (track.mute) "M" else " ", Modifier.clickable { track.mute = !track.mute; onChanged() }.padding(5.dp), fontSize = 9.sp)
                Text(if (track.solo) "S" else " ", Modifier.clickable { track.solo = !track.solo; onChanged() }.padding(5.dp), fontSize = 9.sp)
            }
            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
        }
        Text("MASTER", Modifier.padding(top = 14.dp), fontSize = 10.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        var master by remember { mutableFloatStateOf(engine.master) }
        Slider(value = master, onValueChange = { master = it; engine.master = it; onChanged() }, valueRange = 0f..1f)
    }
}

@Composable
private fun MonoMachineV2(
    engine: FmEngine, selectedPart: Int, tab: Int,
    onPart: (Int) -> Unit, onTab: (Int) -> Unit
) {
    val enabled = engine.tracks.any { !it.mute }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 10.dp)) {
        Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("MONOMACHINE", Modifier.weight(1f), fontSize = 10.sp, fontWeight = FontWeight.Bold)
            FilterChip(
                selected = enabled,
                onClick = { engine.tracks.forEach { it.mute = enabled } },
                label = { Text(if (enabled) "AUDIO ON" else "AUDIO OFF", fontSize = 8.sp) }
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            (0 until NTRACKS).forEach { i ->
                FilterChip(selected = selectedPart == i, onClick = { onPart(i) }, label = { Text("T" + (i + 1), fontSize = 8.sp) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(vertical = 5.dp)) {
            FilterChip(selected = tab == 0, onClick = { onTab(0) }, label = { Text("SEQ", fontSize = 8.sp) })
            FilterChip(selected = tab == 1, onClick = { onTab(1) }, label = { Text("SYNTH", fontSize = 8.sp) })
            FilterChip(selected = tab == 2, onClick = { onTab(2) }, label = { Text("FX", fontSize = 8.sp) })
        }
        when (tab) {
            0 -> SeqPage(engine, selectedPart, false)
            1 -> FmPage(engine, selectedPart, false)
            else -> FxPage(engine, selectedPart, false)
        }
    }
}

@Composable
private fun DawSettingsV2(
    hue: Float, light: Boolean, orient: Int,
    onHue: (Float) -> Unit, onLight: (Boolean) -> Unit, onOrient: (Int) -> Unit
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp)) {
        Text("APPEARANCE", fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.padding(vertical = 8.dp)) {
            FilterChip(selected = !light, onClick = { onLight(false) }, label = { Text("DARK", fontSize = 9.sp) })
            FilterChip(selected = light, onClick = { onLight(true) }, label = { Text("LIGHT", fontSize = 9.sp) })
        }
        Text("ACCENT " + hue.roundToInt() + "°", fontSize = 9.sp)
        Slider(value = hue, onValueChange = onHue, valueRange = 0f..360f)
        Text("ORIENTATION", Modifier.padding(top = 12.dp), fontSize = 9.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.padding(vertical = 8.dp)) {
            listOf("AUTO", "PORTRAIT", "LANDSCAPE").forEachIndexed { index, text ->
                FilterChip(selected = orient == index, onClick = { onOrient(index) }, label = { Text(text, fontSize = 8.sp) })
            }
        }
    }
}

@Composable
private fun EmptyWorkspace(message: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
    }
}
