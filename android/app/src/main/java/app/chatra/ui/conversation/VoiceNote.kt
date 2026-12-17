package app.chatra.ui.conversation

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.chatra.core.designsystem.component.GlassStyles
import app.chatra.core.designsystem.component.GlassSurface
import app.chatra.core.designsystem.component.pressable
import app.chatra.core.designsystem.icon.ChatraIcons
import app.chatra.core.designsystem.icon.Icon
import app.chatra.core.designsystem.theme.ChatraColors
import app.chatra.core.designsystem.component.Shadows
import app.chatra.core.designsystem.theme.chatraText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Najdłuższa głosówka: AMR-NB 12,2 kb/s to ok. 1,5 KB na sekundę, więc 3 minuty mieszczą się w typowym limicie MMS. */
internal const val MaxVoiceMillis = 180_000L
/** Krótsze przytrzymanie traktujemy jako pomyłkę, nie nagranie. */
internal const val MinVoiceMillis = 700L
/** Tyle słupków fali widać w polu podczas nagrywania. */
private const val VoiceBars = 40

/** Nagrywanie głosówki w AMR-NB, czyli w formacie, który operatorzy przyjmują w MMS. */
internal class VoiceRecorder(private val context: Context) {
    var active by mutableStateOf(false); private set
    var elapsed by mutableLongStateOf(0L); private set
    /** Głośność ostatnich próbek 0..1, najnowsza na końcu. */
    val levels = mutableStateListOf<Float>()
    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var started = 0L

    fun start(): Boolean {
        cancel()
        val dir = File(context.filesDir, "voice").apply { mkdirs() }
        // Resztki po przerwanym nagraniu: plik trafia do magazynu kopią, więc katalog może być pusty.
        dir.listFiles()?.forEach { it.delete() }
        val target = File(dir, "glosowka-${System.currentTimeMillis()}.amr")
        val r = MediaRecorder(context)
        return try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.AMR_NB)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AMR_NB)
            r.setOutputFile(target)
            r.prepare()
            r.start()
            recorder = r; file = target; started = SystemClock.elapsedRealtime()
            elapsed = 0; levels.clear(); active = true
            true
        } catch (_: Exception) {
            r.release(); target.delete(); false
        }
    }

    fun sample() {
        val r = recorder ?: return
        elapsed = SystemClock.elapsedRealtime() - started
        val level = (runCatching { r.maxAmplitude }.getOrDefault(0) / 32767f).coerceIn(0f, 1f)
        levels += sqrt(level)
        if (levels.size > VoiceBars) levels.removeAt(0)
    }

    /** Plik nagrania albo null, gdy było za krótkie lub zapis się nie udał. */
    fun finish(): File? {
        val r = recorder ?: return null
        val target = file
        val length = SystemClock.elapsedRealtime() - started
        val ok = runCatching { r.stop() }.isSuccess
        r.release(); recorder = null; file = null; active = false
        if (!ok || length < MinVoiceMillis || target == null || target.length() == 0L) { target?.delete(); return null }
        return target
    }

    fun cancel() { finish()?.delete() }
}

/**
 * Przytrzymanie pola nagrywa. Zdarzenia czytamy przed polem tekstowym (PointerEventPass.Initial), więc zwykłe
 * dotknięcie nadal ustawia kursor. Próg jest krótszy od systemowego długiego naciśnięcia, a po nim pochłaniamy
 * ruch palca, żeby pole nie zaczęło zaznaczania.
 */
internal fun Modifier.holdToRecord(
    enabled: () -> Boolean,
    onStart: () -> Boolean,
    onSlide: (Float) -> Unit,
    onRelease: () -> Unit,
    onCancel: () -> Unit,
): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (!enabled()) return@awaitEachGesture
        val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis * 4 / 5) {
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
            }
        }
        if (ended != null || !onStart()) return@awaitEachGesture
        try {
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                if (change == null) { onRelease(); break }
                change.consume()
                if (!change.pressed) { onRelease(); break }
                onSlide(change.position.x - down.position.x)
            }
        } catch (e: CancellationException) { onCancel(); throw e }
    }
}

/** Zawartość pola w czasie nagrywania: kropka, czas, fala i podpowiedź anulowania. */
@Composable
internal fun RecordingField(recorder: VoiceRecorder, slide: Float, cancelling: Boolean) {
    val pulse by produceState(1f) { while (true) { withFrameMillis { value = .55f + .45f * kotlin.math.abs(kotlin.math.cos(it / 420.0)).toFloat() } } }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 45.dp).offset { IntOffset(slide.coerceAtMost(0f).roundToInt(), 0) }
            .semantics(mergeDescendants = true) { contentDescription = "Nagrywanie głosówki, ${voiceTime(recorder.elapsed)}" },
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(9.dp).alpha(pulse).clip(CircleShape).background(ChatraColors.Error))
        BasicText(voiceTime(recorder.elapsed), style = chatraText(15f, 600).copy(fontFeatureSettings = "tnum"))
        Wave(recorder.levels, ChatraColors.TextSecondary)
        BasicText(if (cancelling) "Puść, aby anulować" else "‹ anuluj", style = chatraText(12f, 600, color = if (cancelling) ChatraColors.ErrorText else ChatraColors.TextTertiary))
    }
}

@Composable
private fun RowScope.Wave(levels: List<Float>, color: Color) {
    Canvas(Modifier.weight(1f).height(26.dp)) {
        val bar = 3.dp.toPx(); val gap = 2.dp.toPx()
        val count = ((size.width + gap) / (bar + gap)).toInt()
        val shown = levels.takeLast(count)
        // Najnowsza próbka przy prawej krawędzi, jak przesuwająca się taśma.
        shown.forEachIndexed { i, level ->
            val h = (size.height * (.12f + .88f * level)).coerceAtLeast(bar)
            val x = size.width - (shown.size - i) * (bar + gap) + gap
            drawRoundRect(color, Offset(x, (size.height - h) / 2), Size(bar, h), CornerRadius(bar / 2))
        }
    }
}

internal fun voiceTime(millis: Long): String {
    val seconds = (millis / 1000).coerceAtLeast(0)
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

/**
 * Głosówka w dymku albo w szkicu: przycisk odtwarzania, postęp i czas. [outgoing] rysuje ją w kolorze wysłanego
 * dymka; [onDelete] dodaje krzyżyk (szkic).
 */
@Composable
internal fun VoiceNote(uri: String?, outgoing: Boolean, modifier: Modifier = Modifier, onDelete: (() -> Unit)? = null) {
    val context = LocalContext.current
    var player by remember(uri) { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember(uri) { mutableStateOf(false) }
    var failed by remember(uri) { mutableStateOf(false) }
    var position by remember(uri) { mutableIntStateOf(0) }
    val duration by produceState(0, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                MediaMetadataRetriever().use { it.setDataSource(context, Uri.parse(requireNotNull(uri))); it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toInt() }
            }.getOrNull() ?: 0
        }
    }
    DisposableEffect(uri) { onDispose { player?.release(); player = null } }
    LaunchedEffect(playing) { while (playing) { withFrameMillis { position = runCatching { player?.currentPosition }.getOrNull() ?: position } } }
    fun toggle() {
        val current = player
        if (current != null) {
            if (current.isPlaying) { current.pause(); playing = false } else { current.start(); playing = true }
            return
        }
        if (uri == null) { failed = true; return }
        try {
            player = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                setDataSource(context, Uri.parse(uri))
                setOnPreparedListener { it.start(); playing = true; failed = false }
                setOnCompletionListener { playing = false; position = 0; it.seekTo(0) }
                setOnErrorListener { mp, _, _ -> mp.release(); player = null; playing = false; failed = true; true }
                prepareAsync()
            }
        } catch (_: Exception) { player?.release(); player = null; failed = true }
    }
    val ink = if (outgoing) Color.White else ChatraColors.TextPrimary
    val progress = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val label = when {
        failed -> "Niedostępna"
        playing || position > 0 -> voiceTime(position.toLong())
        else -> voiceTime(duration.toLong())
    }
    val content: @Composable () -> Unit = {
        Row(
            Modifier.heightIn(min = 48.dp).padding(start = 6.dp, end = if (onDelete != null) 4.dp else 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(36.dp).clip(CircleShape).background(if (outgoing) Color.White else ChatraColors.Accent)
                    .semantics { role = Role.Button; contentDescription = if (playing) "Wstrzymaj głosówkę" else "Odtwórz głosówkę" }
                    .pressable(::toggle),
                contentAlignment = Alignment.Center,
            ) {
                Icon(if (playing) ChatraIcons.Pause else ChatraIcons.Play, 16.dp, if (outgoing) ChatraColors.Accent else Color.White)
            }
            Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(ink.copy(alpha = .28f))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(ink))
            }
            BasicText(label, style = chatraText(13f, 600, color = ink).copy(fontFeatureSettings = "tnum"))
            if (onDelete != null) Box(
                Modifier.size(36.dp).clip(CircleShape).semantics { role = Role.Button; contentDescription = "Usuń głosówkę" }.pressable(onDelete),
                contentAlignment = Alignment.Center,
            ) { Icon(ChatraIcons.Close, 16.dp, ink, 2.2f) }
        }
    }
    val shape = RoundedCornerShape(24.dp)
    val described = modifier.semantics(mergeDescendants = false) { contentDescription = "Głosówka, ${voiceTime(duration.toLong())}" }
    if (outgoing) Box(described.clip(shape).background(ChatraColors.Accent)) { content() }
    else GlassSurface(GlassStyles.Bubble, shape, described, shadows = listOf(Shadows.Bubble)) { content() }
}
