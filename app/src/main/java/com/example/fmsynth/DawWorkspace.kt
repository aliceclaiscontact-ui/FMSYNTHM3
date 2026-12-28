
@file:OptIn(ExperimentalMaterial3Api::class)

package com.example.fmsynth

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

private enum class DawPage(val label: String, val icon: String) {
    ARRANGE("Arrange", "▤"), SESSION("Session", "▦"),
    PIANO("Piano", "▥"), MACHINE("Devices", "◉"), MIXER("Mixer", "≋")
}

private data class AutoTarget(val label: String, val p: Int, val range: ClosedFloatingPointRange<Float>)
private val AUTO_TARGETS = listOf(
    AutoTarget("Filter", P.CUT, 0f..1f),
    AutoTarget("Resonance", P.RES, 0f..1f),
    AutoTarget("Volume", P.VOL, 0f..1f),
    AutoTarget("Pan", P.PAN, -1f..1f),
    AutoTarget("Delay", P.DL_MIX, 0f..1f),
    AutoTarget("Reverb", P.RV_MIX, 0f..1f),
    AutoTarget("Drive", P.DRIVE, 0f..1f),
    AutoTarget("Compressor", P.COMP_MIX, 0f..1f),
    AutoTarget("Tremolo", P.TREM_DEPTH, 0f..1f)
)

private class DawClip {
    var exists = false
    var name = "MIDI"
    var length = 16
    var notes = IntArray(STEPS) { -1 }
    var vel = FloatArray(STEPS) { 1f }
    var gate = FloatArray(STEPS) { 16f }
    var prob = FloatArray(STEPS) { 1f }
}

@Composable
private fun DawTheme(hue: Float, light: Boolean, content: @Composable () -> Unit) {
    val accent = Color.hsl(hue, 0.72f, if (light) 0.42f else 0.72f)
    val scheme = (if (light) lightColorScheme() else darkColorScheme()).copy(
        primary = accent,
        onPrimary = if (light) Color.White else Color(0xFF17131D),
        primaryContainer = Color.hsl(hue, 0.42f, if (light) 0.88f else 0.27f),
        onPrimaryContainer = if (light) Color(0xFF21182A) else Color(0xFFF0E8FA),
        secondary = Color.hsl(hue + 34f, 0.40f, if (light) 0.40f else 0.72f),
        background = if (light) Color(0xFFF5F5F7) else Color(0xFF101114),
        surface = if (light) Color(0xFFF9F9FB) else Color(0xFF17191E),
        surfaceVariant = if (light) Color(0xFFE9E9EF) else Color(0xFF252830),
        surfaceContainer = if (light) Color(0xFFEFEFF3) else Color(0xFF1D2026),
        surfaceContainerHigh = if (light) Color(0xFFE5E5EA) else Color(0xFF262A32),
        outline = if (light) Color(0xFFB8B8C2) else Color(0xFF454A56)
    )
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
fun LegacyDawApp(
    engine: FmEngine, theme: Int, orient: Int,
    onTheme: (Int) -> Unit, onOrient: (Int) -> Unit, onRec: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("fmsynth", Context.MODE_PRIVATE) }
    var hue by remember { mutableFloatStateOf(prefs.getFloat("accentHue", when (theme) { 3 -> 140f; 4 -> 330f; else -> 275f })) }
    var page by remember { mutableStateOf(DawPage.ARRANGE) }
    var selectedTrack by remember { mutableIntStateOf(0) }
    var machineTab by remember { mutableIntStateOf(0) }
    var settings by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(engine.playing) }
    var recording by remember { mutableStateOf(engine.recording) }
    var bpm by remember { mutableFloatStateOf(engine.bpm) }
    var revision by remember { mutableIntStateOf(0) }
    val clips = remember { Array(NTRACKS) { Array(4) { DawClip() } } }
    val active = remember { IntArray(NTRACKS) { -1 } }
    val names = remember { mutableStateListOf("KICK", "BASS", "LEAD", "KEYS", "PAD", "TEXTURE") }
    val colors = listOf(
        Color(0xFFE99A70), Color(0xFF8BC5A5), Color(0xFF8EA9E8),
        Color(0xFFD1A0E8), Color(0xFFE4C779), Color(0xFF7BC9CF)
    )

    fun persistClips() {
        val allTracks = JSONArray()
        for (track in 0 until NTRACKS) {
            val row = JSONArray()
            for (slot in 0 until 4) {
                val clip = clips[track][slot]
                val notes = JSONArray()
                val velocities = JSONArray()
                val gates = JSONArray()
                val probabilities = JSONArray()
                clip.notes.forEach { notes.put(it) }
                clip.vel.forEach { velocities.put(it.toDouble()) }
                clip.gate.forEach { gates.put(it.toDouble()) }
                clip.prob.forEach { probabilities.put(it.toDouble()) }
                row.put(JSONObject()
                    .put("exists", clip.exists)
                    .put("name", clip.name)
                    .put("length", clip.length)
                    .put("notes", notes)
                    .put("velocity", velocities)
                    .put("gate", gates)
                    .put("probability", probabilities))
            }
            allTracks.put(row)
        }
        val activeJson = JSONArray()
        active.forEach { activeJson.put(it) }
        prefs.edit().putString("daw_clips", JSONObject()
            .put("tracks", allTracks).put("active", activeJson).toString()).apply()
    }

    fun restoreClips() {
        try {
            val raw = prefs.getString("daw_clips", null)
            if (raw == null) {
                // Migrate the previous synth-only project into the first arrangement scene.
                for (track in 0 until NTRACKS) {
                    val source = engine.tracks[track]
                    val clip = clips[track][0]
                    clip.exists = true
                    clip.name = "Clip 1"
                    clip.length = source.len
                    clip.notes = source.notes.copyOf()
                    clip.vel = source.vel.copyOf()
                    clip.gate = source.gate.copyOf()
                    clip.prob = source.prob.copyOf()
                    engine.arrangementExists[track][0] = true
                    engine.arrangementLength[track][0] = clip.length
                    for (step in 0 until STEPS) {
                        engine.arrangementNotes[track][0][step] = clip.notes[step]
                        engine.arrangementVelocity[track][0][step] = clip.vel[step]
                        engine.arrangementGate[track][0][step] = clip.gate[step]
                        engine.arrangementProbability[track][0][step] = clip.prob[step]
                    }
                    active[track] = 0
                }
                persistClips()
                revision++
                return
            }
            val root = JSONObject(raw)
            val allTracks = root.optJSONArray("tracks") ?: return
            for (track in 0 until minOf(NTRACKS, allTracks.length())) {
                val row = allTracks.optJSONArray(track) ?: continue
                for (slot in 0 until minOf(4, row.length())) {
                    val obj = row.optJSONObject(slot) ?: continue
                    val clip = clips[track][slot]
                    clip.exists = obj.optBoolean("exists", false)
                    clip.name = obj.optString("name", "Clip ${slot + 1}")
                    clip.length = obj.optInt("length", 16).coerceIn(1, STEPS)
                    val notes = obj.optJSONArray("notes")
                    val vel = obj.optJSONArray("velocity")
                    val gate = obj.optJSONArray("gate")
                    val prob = obj.optJSONArray("probability")
                    for (step in 0 until STEPS) {
                        clip.notes[step] = notes?.optInt(step, -1) ?: -1
                        clip.vel[step] = vel?.optDouble(step, 1.0)?.toFloat() ?: 1f
                        clip.gate[step] = gate?.optDouble(step, 16.0)?.toFloat() ?: 16f
                        clip.prob[step] = prob?.optDouble(step, 1.0)?.toFloat() ?: 1f
                    }
                    engine.arrangementExists[track][slot] = clip.exists
                    engine.arrangementLength[track][slot] = clip.length
                    for (step in 0 until STEPS) {
                        engine.arrangementNotes[track][slot][step] = clip.notes[step]
                        engine.arrangementVelocity[track][slot][step] = clip.vel[step]
                        engine.arrangementGate[track][slot][step] = clip.gate[step]
                        engine.arrangementProbability[track][slot][step] = clip.prob[step]
                    }
                }
            }
            val activeJson = root.optJSONArray("active")
            if (activeJson != null) {
                for (track in 0 until minOf(NTRACKS, activeJson.length())) {
                    active[track] = activeJson.optInt(track, -1).coerceIn(-1, 3)
                }
            }
            revision++
        } catch (_: Exception) {
            // A damaged clip cache must not prevent the project from opening.
        }
    }

    LaunchedEffect(Unit) {
        engine.arrangementMode = true
        restoreClips()
        while (true) {
            playing = engine.playing
            recording = engine.recording
            bpm = engine.bpm
            delay(120)
        }
    }

    fun captureClip(trackIndex: Int, slotIndex: Int) {
        val source = engine.tracks[trackIndex]
        val clip = clips[trackIndex][slotIndex]
        clip.exists = true
        clip.name = "Clip ${slotIndex + 1}"
        clip.length = source.len
        clip.notes = source.notes.copyOf()
        clip.vel = source.vel.copyOf()
        clip.gate = source.gate.copyOf()
        clip.prob = source.prob.copyOf()
        engine.arrangementExists[trackIndex][slotIndex] = true
        engine.arrangementLength[trackIndex][slotIndex] = clip.length
        for (step in 0 until STEPS) {
            engine.arrangementNotes[trackIndex][slotIndex][step] = clip.notes[step]
            engine.arrangementVelocity[trackIndex][slotIndex][step] = clip.vel[step]
            engine.arrangementGate[trackIndex][slotIndex][step] = clip.gate[step]
            engine.arrangementProbability[trackIndex][slotIndex][step] = clip.prob[step]
        }
        active[trackIndex] = slotIndex
        revision++
        persistClips()
    }

    fun launchClip(trackIndex: Int, slotIndex: Int, start: Boolean = false) {
        val clip = clips[trackIndex][slotIndex]
        if (!clip.exists) {
            captureClip(trackIndex, slotIndex)
            if (start) {
                engine.arrangementMode = false
                engine.playing = true
            }
            return
        }
        val target = engine.tracks[trackIndex]
        target.len = clip.length
        for (step in 0 until STEPS) {
            target.notes[step] = clip.notes[step]
            target.vel[step] = clip.vel[step]
            target.gate[step] = clip.gate[step]
            target.prob[step] = clip.prob[step]
        }
        target.pos = -1
        active[trackIndex] = slotIndex
        if (start) {
            engine.arrangementMode = false
            engine.playing = true
        }
        revision++
    }

    fun launchScene(scene: Int) {
        engine.arrangementMode = false
        for (track in 0 until NTRACKS) launchClip(track, scene)
        engine.playing = true
        playing = true
    }

    DawTheme(hue, theme == 1) {
        BackHandler(enabled = settings) { settings = false }
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                Row(
                    Modifier.fillMaxWidth().height(54.dp).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(30.dp).clip(RoundedCornerShape(9.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) { Text("F", color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Bold) }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("FMSYNTHM3", fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, fontSize = 14.sp)
                        Text(if (settings) "PREFERENCES" else page.label.uppercase(), fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = {
                        Store.write(context, "auto", Store.engineToJson(engine))
                        Toast.makeText(context, "Project saved", Toast.LENGTH_SHORT).show()
                    }) { Text("SAVE") }
                    IconButton(onClick = { settings = true }) { Text("⚙", fontSize = 20.sp) }
                }
            },
            bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    DawPage.values().forEach { item ->
                        NavigationBarItem(
                            selected = page == item && !settings,
                            onClick = {
                                if (item == DawPage.ARRANGE) engine.arrangementMode = true
                                if (item == DawPage.SESSION) engine.arrangementMode = false
                                page = item
                                settings = false
                            },
                            icon = { Text(item.icon, fontSize = 19.sp) },
                            label = { Text(item.label, fontSize = 10.sp) }
                        )
                    }
                }
            }
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledIconButton(onClick = {
                        if (page == DawPage.ARRANGE) engine.arrangementMode = true
                        if (page == DawPage.SESSION) engine.arrangementMode = false
                        engine.playing = !engine.playing
                        playing = engine.playing
                    }) { Text(if (playing) "Ⅱ" else "▶") }
                    FilledTonalButton(
                        onClick = { recording = !recording; onRec(recording) },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (recording) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                    ) { Text(if (recording) "● REC" else "○ REC", fontSize = 10.sp) }
                    Column(Modifier.weight(1f)) {
                        Text("${bpm.roundToInt()} BPM", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Slider(value = bpm.coerceIn(40f, 240f), onValueChange = { bpm = it; engine.bpm = it }, valueRange = 40f..240f)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("4/4", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Text("44.1 kHz", fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                if (settings) {
                    DawSettings(
                        hue, theme == 1, orient,
                        onHue = { hue = it; prefs.edit().putFloat("accentHue", it).apply() },
                        onLight = { onTheme(if (it) 1 else 0) },
                        onOrient = onOrient,
                        onBack = { settings = false }
                    )
                } else {
                    when (page) {
                        DawPage.ARRANGE -> ArrangementPage(engine, clips, active, names, colors, selectedTrack, revision,
                            onTrack = { selectedTrack = it },
                            onCapture = ::captureClip,
                            onLaunch = ::launchClip,
                            onPiano = { page = DawPage.PIANO })
                        DawPage.SESSION -> SessionPage(clips, names, colors,
                            onLaunch = ::launchClip, onScene = ::launchScene,
                            onEdit = { selectedTrack = it; page = DawPage.PIANO })
                        DawPage.PIANO -> PianoRollPage(engine, selectedTrack, names[selectedTrack],
                            onChanged = { revision++ }, onAutomation = { page = DawPage.MACHINE; machineTab = 3 },
                            onDone = { page = DawPage.ARRANGE })
                        DawPage.MACHINE -> MachinePage(engine, selectedTrack, names, machineTab,
                            onTrack = { selectedTrack = it }, onTab = { machineTab = it })
                        DawPage.MIXER -> MixerPageDaw(engine, names, colors)
                    }
                }
            }
        }
    }
}

@Composable
private fun DawSection(title: String, subtitle: String? = null, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (subtitle != null) Text(subtitle, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (action != null) action()
    }
}

@Composable
private fun TrackPill(name: String, color: Color, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(10.dp))
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(name, fontSize = 10.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
    }
}

@Composable
private fun ArrangementPage(
    engine: FmEngine, clips: Array<Array<DawClip>>, active: IntArray, names: List<String>,
    colors: List<Color>, selected: Int, revision: Int,
    onTrack: (Int) -> Unit, onCapture: (Int, Int) -> Unit,
    onLaunch: (Int, Int, Boolean) -> Unit, onPiano: () -> Unit
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
        DawSection("Arrangement", "Timeline · MIDI clips · six MONOMACHINE parts")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            names.forEachIndexed { i, n -> TrackPill(n, colors[i], selected == i) { onTrack(i) } }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("TRACK", Modifier.width(64.dp), fontSize = 8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            (1..4).forEach { Text("BAR $it", Modifier.weight(1f), fontSize = 8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        names.forEachIndexed { track, name ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(
                    Modifier.width(64.dp).clip(RoundedCornerShape(9.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .clickable { onTrack(track) }.padding(6.dp)
                ) {
                    Text(name, fontSize = 8.sp, color = colors[track], fontWeight = FontWeight.Bold)
                    Text("MIDI", fontSize = 8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                (0..3).forEach { slot ->
                    val clip = clips[track][slot]
                    val chosen = active[track] == slot
                    Column(
                        Modifier.weight(1f).height(58.dp).clip(RoundedCornerShape(9.dp))
                            .background(if (clip.exists) colors[track].copy(alpha = if (chosen) 0.30f else 0.14f) else MaterialTheme.colorScheme.surfaceContainer)
                            .border(if (chosen) 1.5.dp else 0.6.dp, if (chosen) colors[track] else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), RoundedCornerShape(9.dp))
                            .clickable { onTrack(track); if (clip.exists) onLaunch(track, slot, false) else onCapture(track, slot) }
                            .padding(6.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(if (clip.exists) clip.name else "+ MIDI", fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
                        Text(if (clip.exists) "${clip.length} steps" else "empty", fontSize = 8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Column(
                Modifier.width(64.dp).clip(RoundedCornerShape(9.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer).padding(6.dp)
            ) {
                Text("MASTER", fontSize = 8.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text("STEREO OUT", fontSize = 7.sp, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Box(
                Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(9.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.48f)),
                contentAlignment = Alignment.Center
            ) {
                Text("MASTER BUS  ·  ALL PARTS", fontSize = 9.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = onPiano) { Text("Open piano roll") }
            OutlinedButton(onClick = {
                val slot = active[selected].takeIf { it in 0..3 }
                    ?: (0..3).firstOrNull { !clips[selected][it].exists } ?: 0
                onCapture(selected, slot)
            }) { Text(if (active[selected] in 0..3) "Update clip" else "Capture clip") }
        }
        Card(Modifier.fillMaxWidth().padding(top = 12.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Column(Modifier.padding(12.dp)) {
                Text("Clip workflow", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                Text("Tap an empty block to capture the current pattern. Tap a saved block to load it into that part. Session view launches saved clips as a performance grid.", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun SessionPage(
    clips: Array<Array<DawClip>>, names: List<String>, colors: List<Color>,
    onLaunch: (Int, Int, Boolean) -> Unit, onScene: (Int) -> Unit, onEdit: (Int) -> Unit
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
        DawSection("Session", "Launch clips and build ideas in real time")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("SCENE", Modifier.width(52.dp), fontSize = 8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            names.forEachIndexed { i, n -> Text(n, Modifier.width(82.dp).clickable { onEdit(i) }, fontSize = 9.sp, color = colors[i], fontWeight = FontWeight.Bold) }
        }
        (0..3).forEach { scene ->
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                FilledTonalButton(onClick = { onScene(scene) }, modifier = Modifier.width(52.dp), contentPadding = PaddingValues(0.dp)) {
                    Text("▶ ${scene + 1}", fontSize = 10.sp)
                }
                names.forEachIndexed { track, _ ->
                    val clip = clips[track][scene]
                    Box(
                        Modifier.width(82.dp).height(56.dp).clip(RoundedCornerShape(9.dp))
                            .background(if (clip.exists) colors[track].copy(alpha = 0.20f) else MaterialTheme.colorScheme.surfaceContainer)
                            .border(1.dp, if (clip.exists) colors[track].copy(alpha = 0.65f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.3f), RoundedCornerShape(9.dp))
                            .clickable { onLaunch(track, scene, true) }.padding(6.dp),
                        contentAlignment = Alignment.Center
                    ) { Text(if (clip.exists) clip.name else "+", fontSize = 10.sp, fontWeight = FontWeight.SemiBold) }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("Scene launch loads the corresponding saved pattern into each of the six FM parts.", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PianoRollPage(
    engine: FmEngine, trackIndex: Int, trackName: String,
    onChanged: () -> Unit, onAutomation: () -> Unit, onDone: () -> Unit
) {
    val track = engine.tracks[trackIndex]
    var octave by remember(trackIndex) { mutableIntStateOf(3) }
    val pitches = (octave * 12 + 11 downTo octave * 12 - 12).toList()
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        DawSection("Piano roll · $trackName", "16-step note editor", action = { TextButton(onClick = onDone) { Text("DONE") } })
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            OutlinedButton(onClick = { octave = (octave - 1).coerceAtLeast(1) }) { Text("− OCT") }
            Text("OCT $octave", fontSize = 10.sp, fontWeight = FontWeight.Bold)
            OutlinedButton(onClick = { octave = (octave + 1).coerceAtMost(7) }) { Text("+ OCT") }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onAutomation) { Text("AUTOMATION ↗") }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("NOTE", Modifier.width(34.dp), fontSize = 8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            (0 until STEPS).forEach { Text("${it + 1}", Modifier.weight(1f), fontSize = 8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            pitches.forEach { pitch ->
                Row(Modifier.fillMaxWidth().height(20.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                    val black = noteName(pitch).contains("#")
                    Text(noteName(pitch), Modifier.width(34.dp), fontSize = 8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    (0 until STEPS).forEach { step ->
                        val active = track.notes[step] == pitch
                        Box(
                            Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(3.dp))
                                .background(if (active) MaterialTheme.colorScheme.primary else if (black) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainer)
                                .clickable { track.notes[step] = if (active) -1 else pitch; onChanged() }
                        )
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { for (step in 0 until STEPS) track.notes[step] = -1; onChanged() }, modifier = Modifier.weight(1f)) { Text("Clear notes") }
            FilledTonalButton(onClick = { track.pending = track.notes.firstOrNull { it >= 0 } ?: 60 }, modifier = Modifier.weight(1f)) { Text("Preview note") }
        }
    }
}

private fun applySoundPreset(track: FmTrack, preset: Int) {
    track.resetSound()
    when (preset) {
        0 -> { // Sub bass
            track.p[P.ALGO] = 0f; track.p[P.R1] = 0.5f; track.p[P.R1 + 1] = 1f
            track.p[P.R1 + 2] = 1f; track.p[P.R1 + 3] = 2f
            track.p[P.L1] = 0.9f; track.p[P.L1 + 1] = 0.6f; track.p[P.L1 + 2] = 0.2f; track.p[P.L1 + 3] = 0.1f
            track.p[P.FB] = 0.35f; track.p[P.FMAMT] = 0.65f
            track.p[P.AMPDEC] = 0.55f; track.p[P.MODDEC] = 0.45f
            track.p[P.CUT] = 0.42f; track.p[P.DRIVE] = 0.2f
        }
        1 -> { // Pluck
            track.p[P.R1] = 1f; track.p[P.R1 + 1] = 2f; track.p[P.R1 + 2] = 3f; track.p[P.R1 + 3] = 5f
            track.p[P.L1] = 0.9f; track.p[P.L1 + 1] = 0.65f; track.p[P.L1 + 2] = 0.3f; track.p[P.L1 + 3] = 0.2f
            track.p[P.FMAMT] = 1.3f; track.p[P.AMPDEC] = 0.24f; track.p[P.MODDEC] = 0.07f
            track.p[P.CUT] = 0.82f; track.p[P.DL_MIX] = 0.1f
        }
        2 -> { // Bell
            track.p[P.ALGO] = 2f
            track.p[P.R1] = 1f; track.p[P.R1 + 1] = 2.76f; track.p[P.R1 + 2] = 5.4f; track.p[P.R1 + 3] = 8.93f
            track.p[P.L1] = 0.8f; track.p[P.L1 + 1] = 0.9f; track.p[P.L1 + 2] = 0.8f; track.p[P.L1 + 3] = 0.6f
            track.p[P.FB] = 0.55f; track.p[P.FMAMT] = 1.4f
            track.p[P.AMPDEC] = 1.5f; track.p[P.MODDEC] = 0.85f
            track.p[P.CUT] = 0.95f; track.p[P.RV_SIZE] = 0.8f; track.p[P.RV_MIX] = 0.22f
        }
        3 -> { // Digital keys
            track.p[P.ALGO] = 3f
            for (op in 0..3) { track.p[P.R1 + op] = 1f; track.p[P.L1 + op] = 0.65f }
            track.p[P.AMPDEC] = 0.8f; track.p[P.MODDEC] = 0.3f
            track.p[P.CUT] = 0.9f; track.p[P.FL_MIX] = 0.14f; track.p[P.RV_MIX] = 0.12f
        }
        4 -> { // Metallic
            track.p[P.R1] = 1f; track.p[P.R1 + 1] = 3.14f; track.p[P.R1 + 2] = 5.2f; track.p[P.R1 + 3] = 7.8f
            for (op in 0..3) track.p[P.L1 + op] = 0.8f
            track.p[P.FB] = 0.85f; track.p[P.FMAMT] = 1.7f
            track.p[P.AMPDEC] = 0.35f; track.p[P.MODDEC] = 0.12f
            track.p[P.CR_MIX] = 0.12f; track.p[P.RM_MIX] = 0.1f
        }
        else -> { // Pad
            track.p[P.ALGO] = 1f
            track.p[P.R1] = 1f; track.p[P.R1 + 1] = 1.01f; track.p[P.R1 + 2] = 2f; track.p[P.R1 + 3] = 3f
            track.p[P.L1] = 0.8f; track.p[P.L1 + 1] = 0.65f; track.p[P.L1 + 2] = 0.5f; track.p[P.L1 + 3] = 0.35f
            track.p[P.AMPDEC] = 2f; track.p[P.MODDEC] = 1.6f
            track.p[P.FL_MIX] = 0.28f; track.p[P.RV_MIX] = 0.32f; track.p[P.DL_MIX] = 0.2f
            track.p[P.VOL] = 0.65f
        }
    }
}

@Composable
private fun MachinePage(
    engine: FmEngine, selectedTrack: Int, names: List<String>, tab: Int,
    onTrack: (Int) -> Unit, onTab: (Int) -> Unit
) {
    val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
        DawSection("MONOMACHINE", "Six FM parts · one instrument")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            (0 until NTRACKS).forEach { i ->
                FilterChip(selected = selectedTrack == i, onClick = { onTrack(i) }, label = { Text("${i + 1} · ${names[i]}") })
            }
        }
        Card(Modifier.fillMaxWidth().padding(top = 8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Column(Modifier.padding(10.dp)) {
                Text("PART ${selectedTrack + 1}", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Text("Four-operator FM voice · step sequencer · per-part effects", fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    (0 until STEPS).forEach { step ->
                        val note = engine.tracks[selectedTrack].notes[step]
                        Box(Modifier.weight(1f).height(25.dp).clip(RoundedCornerShape(4.dp))
                            .background(if (note >= 0) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center
                        ) { Text(if (note >= 0) "●" else "${step + 1}", fontSize = 8.sp) }
                    }
                }
            }
        }
        Text("SOUND STARTERS", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            listOf("Sub", "Pluck", "Bell", "Keys", "Metal", "Pad").forEachIndexed { index, label ->
                AssistChip(onClick = { applySoundPreset(engine.tracks[selectedTrack], index) }, label = { Text(label, fontSize = 9.sp) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 8.dp)) {
            FilterChip(selected = tab == 0, onClick = { onTab(0) }, label = { Text("SYNTH") })
            FilterChip(selected = tab == 1, onClick = { onTab(1) }, label = { Text("STEP SEQ") })
            FilterChip(selected = tab == 2, onClick = { onTab(2) }, label = { Text("FX RACK") })
            FilterChip(selected = tab == 3, onClick = { onTab(3) }, label = { Text("AUTOMATION") })
        }
        when (tab) {
            0 -> FmPage(engine, selectedTrack, wide)
            1 -> SeqPage(engine, selectedTrack, wide)
            2 -> DeviceRack(engine.tracks[selectedTrack], selectedTrack)
            else -> AutomationPage(engine, selectedTrack)
        }
    }
}

@Composable
private fun DeviceRack(track: FmTrack, index: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        DawSection("Device rack", "Audio effects · Part ${index + 1}")
        EffectCard("FILTER", "State-variable multimode filter") {
            var filterMode by remember(index) { mutableIntStateOf(track.p[P.FILTER_MODE].toInt()) }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf("LP", "HP", "BP").forEachIndexed { mode, label ->
                    FilterChip(
                        selected = filterMode == mode,
                        onClick = { filterMode = mode; track.p[P.FILTER_MODE] = mode.toFloat() },
                        label = { Text(label, fontSize = 9.sp) }
                    )
                }
            }
            DawParameter("Cutoff", "cut$index", track.p[P.CUT], 0f..1f, "") { track.p[P.CUT] = it }
            DawParameter("Resonance", "res$index", track.p[P.RES], 0f..1f, "") { track.p[P.RES] = it }
            DawParameter("Drive", "drv$index", track.p[P.DRIVE], 0f..1f, "") { track.p[P.DRIVE] = it }
        }
        EffectCard("3-BAND EQ", "Low / mid / high tone shaping") {
            DawParameter("Low", "eqlo$index", track.p[P.EQ_LOW], -12f..12f, " dB") { track.p[P.EQ_LOW] = it }
            DawParameter("Mid", "eqmi$index", track.p[P.EQ_MID], -12f..12f, " dB") { track.p[P.EQ_MID] = it }
            DawParameter("High", "eqhi$index", track.p[P.EQ_HIGH], -12f..12f, " dB") { track.p[P.EQ_HIGH] = it }
        }
        EffectCard("COMPRESSOR", "Feed-forward dynamics processor") {
            DawParameter("Threshold", "cth$index", track.p[P.COMP_THRESH], 0.02f..0.8f, "") { track.p[P.COMP_THRESH] = it }
            DawParameter("Ratio", "crat$index", track.p[P.COMP_RATIO], 1f..20f, ":1") { track.p[P.COMP_RATIO] = it }
            DawParameter("Mix", "cmix$index", track.p[P.COMP_MIX], 0f..1f, "") { track.p[P.COMP_MIX] = it }
        }
        EffectCard("SATURATOR", "Harmonic density and soft clipping") {
            DawParameter("Amount", "sat$index", track.p[P.SAT], 0f..1f, "") { track.p[P.SAT] = it }
        }
        EffectCard("TREMOLO", "Amplitude modulation") {
            DawParameter("Rate", "trr$index", track.p[P.TREM_RATE], 0.05f..20f, " Hz") { track.p[P.TREM_RATE] = it }
            DawParameter("Depth", "trd$index", track.p[P.TREM_DEPTH], 0f..1f, "") { track.p[P.TREM_DEPTH] = it }
        }
        EffectCard("BITCRUSHER", "Bit depth and sample-rate reduction") {
            DawParameter("Bits", "bits$index", track.p[P.CR_BITS], 2f..16f, " bit") { track.p[P.CR_BITS] = it }
            DawParameter("Rate", "rate$index", track.p[P.CR_RATE], 1f..40f, "") { track.p[P.CR_RATE] = it }
            DawParameter("Mix", "crm$index", track.p[P.CR_MIX], 0f..1f, "") { track.p[P.CR_MIX] = it }
        }
        EffectCard("RING MODULATOR", "Metallic sidebands") {
            DawParameter("Frequency", "rmf$index", track.p[P.RM_FREQ], 20f..2000f, " Hz") { track.p[P.RM_FREQ] = it }
            DawParameter("Mix", "rmm$index", track.p[P.RM_MIX], 0f..1f, "") { track.p[P.RM_MIX] = it }
        }
        EffectCard("CHORUS / FLANGER", "Modulated short delay") {
            DawParameter("Rate", "flr$index", track.p[P.FL_RATE], 0.05f..5f, " Hz") { track.p[P.FL_RATE] = it }
            DawParameter("Depth", "fld$index", track.p[P.FL_DEPTH], 0f..15f, " ms") { track.p[P.FL_DEPTH] = it }
            DawParameter("Base delay", "flb$index", track.p[P.FL_BASE], 1f..25f, " ms") { track.p[P.FL_BASE] = it }
            DawParameter("Feedback", "flf$index", track.p[P.FL_FB], 0f..0.9f, "") { track.p[P.FL_FB] = it }
            DawParameter("Mix", "flm$index", track.p[P.FL_MIX], 0f..1f, "") { track.p[P.FL_MIX] = it }
        }
        EffectCard("DELAY", "Filtered feedback delay") {
            DawParameter("Time", "dlt$index", track.p[P.DL_TIME], 1f..900f, " ms") { track.p[P.DL_TIME] = it }
            DawParameter("Feedback", "dlf$index", track.p[P.DL_FB], 0f..0.95f, "") { track.p[P.DL_FB] = it }
            DawParameter("Tone", "dltone$index", track.p[P.DL_TONE], 0f..1f, "") { track.p[P.DL_TONE] = it }
            DawParameter("Mix", "dlm$index", track.p[P.DL_MIX], 0f..1f, "") { track.p[P.DL_MIX] = it }
        }
        EffectCard("REVERB", "Comb + all-pass diffusion") {
            DawParameter("Size", "rvs$index", track.p[P.RV_SIZE], 0f..1f, "") { track.p[P.RV_SIZE] = it }
            DawParameter("Damping", "rvd$index", track.p[P.RV_DAMP], 0f..0.9f, "") { track.p[P.RV_DAMP] = it }
            DawParameter("Mix", "rvm$index", track.p[P.RV_MIX], 0f..1f, "") { track.p[P.RV_MIX] = it }
        }
    }
}

@Composable
private fun AutomationPage(engine: FmEngine, trackIndex: Int) {
    val track = engine.tracks[trackIndex]
    var targetIndex by remember(trackIndex) { mutableIntStateOf(0) }
    var revision by remember { mutableIntStateOf(0) }
    val target = AUTO_TARGETS[targetIndex]
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        DawSection("Automation", "Parameter lanes · 16 step keyframes")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            AUTO_TARGETS.forEachIndexed { i, item ->
                FilterChip(selected = targetIndex == i, onClick = { targetIndex = i }, label = { Text(item.label, fontSize = 9.sp) })
            }
        }
        Text("Set a value per step. Empty steps keep the current parameter value.", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            (0 until STEPS).forEach { step ->
                val raw = track.automation[target.p][step]
                val exists = raw != LOCK_OFF
                val value = if (exists) raw else track.p[target.p]
                Column(
                    Modifier.width(54.dp).clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer).padding(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("${step + 1}", fontSize = 9.sp)
                    Slider(
                        value = value.coerceIn(target.range),
                        onValueChange = { track.automation[target.p][step] = it; revision++ },
                        valueRange = target.range,
                        modifier = Modifier.width(46.dp)
                    )
                    Text(if (exists) "● KEY" else "—", fontSize = 8.sp, color = MaterialTheme.colorScheme.primary)
                    TextButton(
                        onClick = { track.automation[target.p][step] = if (exists) LOCK_OFF else value; revision++ },
                        contentPadding = PaddingValues(0.dp)
                    ) { Text(if (exists) "clear" else "set", fontSize = 8.sp) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            OutlinedButton(onClick = { track.automation[target.p].fill(LOCK_OFF); revision++ }) { Text("Clear lane") }
            FilledTonalButton(onClick = { for (s in 0 until STEPS) track.automation[target.p][s] = track.p[target.p]; revision++ }) { Text("Write value") }
        }
        Text("Automation is stored with the project and applied by the audio engine at each step.", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun MixerPageDaw(engine: FmEngine, names: List<String>, colors: List<Color>) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
        DawSection("Mixer", "Six MONOMACHINE parts → stereo master")
        (0 until NTRACKS).forEach { i ->
            val track = engine.tracks[i]
            Card(Modifier.fillMaxWidth().padding(vertical = 4.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.padding(11.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(colors[i]))
                        Spacer(Modifier.width(7.dp))
                        Text(names[i], Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        FilterChip(selected = track.solo, onClick = { track.solo = !track.solo }, label = { Text("S") })
                        FilterChip(selected = track.mute, onClick = { track.mute = !track.mute }, label = { Text("M") })
                    }
                    DawParameter("Volume", "mixvol$i", track.p[P.VOL], 0f..1f, "") { track.p[P.VOL] = it }
                    DawParameter("Pan", "mixpan$i", track.p[P.PAN], -1f..1f, "") { track.p[P.PAN] = it }
                }
            }
        }
        Card(Modifier.fillMaxWidth().padding(vertical = 6.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
            Column(Modifier.padding(13.dp)) {
                Text("MASTER", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                DawParameter("Master level", "master", engine.master, 0f..1f, "") { engine.master = it }
                DawParameter("Swing", "swing", engine.swing, 0f..0.5f, "") { engine.swing = it }
                Text("Stereo output · soft peak limiting", fontSize = 9.sp, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun DawParameter(
    label: String, key: Any, value: Float,
    range: ClosedFloatingPointRange<Float>, unit: String, onChange: (Float) -> Unit
) {
    var current by remember(key) { mutableFloatStateOf(value.coerceIn(range)) }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), fontSize = 10.sp)
            Text("${"%.2f".format(current)}$unit", fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(value = current, onValueChange = { current = it; onChange(it) }, valueRange = range)
    }
}

@Composable
private fun EffectCard(title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(11.dp)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 10.sp, letterSpacing = 1.sp)
            Text(subtitle, fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(3.dp))
            content()
        }
    }
}

@Composable
private fun DawSettings(
    hue: Float, isLight: Boolean, orient: Int,
    onHue: (Float) -> Unit, onLight: (Boolean) -> Unit,
    onOrient: (Int) -> Unit, onBack: () -> Unit
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        DawSection("Appearance", "Personalise the workspace", action = { TextButton(onClick = onBack) { Text("DONE") } })
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            FilterChip(selected = !isLight, onClick = { onLight(false) }, label = { Text("Dark") })
            FilterChip(selected = isLight, onClick = { onLight(true) }, label = { Text("Light") })
        }
        Spacer(Modifier.height(12.dp))
        Text("ACCENT COLOUR · ${hue.roundToInt()}°", fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        Slider(value = hue, onValueChange = onHue, valueRange = 0f..360f)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf(265f, 205f, 145f, 35f, 330f, 0f).forEach { h ->
                Box(
                    Modifier.size(32.dp).clip(CircleShape)
                        .background(Color.hsl(h, 0.72f, if (isLight) 0.42f else 0.72f))
                        .border(2.dp, MaterialTheme.colorScheme.outline, CircleShape)
                        .clickable { onHue(h) }
                )
            }
        }
        DawSection("Display", "Screen orientation")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Auto", "Portrait", "Landscape").forEachIndexed { i, label ->
                FilterChip(selected = orient == i, onClick = { onOrient(i) }, label = { Text(label, fontSize = 10.sp) })
            }
        }
        Card(Modifier.fillMaxWidth().padding(top = 12.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Column(Modifier.padding(12.dp)) {
                Text("FMSYNTHM3 · DAW foundation", fontWeight = FontWeight.SemiBold)
                Text("Arrangement clips, session launching, piano-roll editing, step automation, six-part FM instrument, built-in effects and master mixing.", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
