package com.example.xiaop

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.min
import kotlin.math.sin

class MainActivity : ComponentActivity() {
    private lateinit var voice: VoiceInput

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        voice = VoiceInput(applicationContext)
        setContent { MaterialTheme(colorScheme = lightColorScheme()) { ChatScreen(voice) } }
    }

    override fun onStop() {
        if (::voice.isInitialized) voice.cancel()
        super.onStop()
    }
}

private data class ChatMessage(val id: Int, val text: String)

private class VoiceInput(private val context: Context) {
    val messages: SnapshotStateList<ChatMessage> = mutableStateListOf()
    var recording by mutableStateOf(false)
        private set
    var level by mutableFloatStateOf(0f)
        private set
    var notice by mutableStateOf<String?>(null)
        private set
    var pendingId by mutableStateOf<Int?>(null)
        private set
    private var nextId = 0
    private var recognizer: SpeechRecognizer? = null
    private var transcript = ""
    private var errorText: String? = null
    private var ended = false

    fun append(text: String): Int {
        val id = nextId++
        messages.add(ChatMessage(id, text))
        return id
    }

    fun permissionDenied() {
        notice = "请允许使用麦克风后再按住说话。"
    }

    fun start() {
        if (recording) return
        if (pendingId != null) complete()
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            notice = "这台设备没有可用的语音识别服务。"
            return
        }
        notice = null
        transcript = ""
        errorText = null
        ended = false
        level = 0f
        val active = try { SpeechRecognizer.createSpeechRecognizer(context) }
        catch (_: RuntimeException) {
            notice = "无法创建语音识别服务。"
            return
        }
        recognizer = active
        recording = true
        active.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onEndOfSpeech() { if (recognizer === active) level = 0f }
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
            override fun onRmsChanged(rmsdB: Float) {
                if (recognizer === active && recording && rmsdB.isFinite()) {
                    level = ((rmsdB - 1f) / 9f).coerceIn(0f, 1f)
                }
            }
            override fun onPartialResults(partialResults: Bundle?) {
                if (recognizer === active) takeResult(partialResults)
            }
            override fun onResults(results: Bundle?) {
                if (recognizer !== active) return
                takeResult(results)
                ended = true
                if (pendingId != null) complete()
            }
            override fun onError(error: Int) {
                if (recognizer !== active) return
                ended = true
                level = 0f
                errorText = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> null
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "语音识别未获得麦克风权限。"
                    else -> "语音转写暂不可用，请重试。"
                }
                if (pendingId != null) complete()
            }
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        try { active.startListening(intent) }
        catch (_: RuntimeException) {
            cancel()
            notice = "无法开启语音识别，请重试。"
        }
    }

    fun finish() {
        val active = recognizer ?: return
        if (!recording) return
        recording = false
        level = 0f
        pendingId = append("正在转写…")
        if (ended) complete() else {
            try { active.stopListening() } catch (_: RuntimeException) { complete() }
        }
    }

    fun complete() {
        val id = pendingId
        val index = messages.indexOfFirst { it.id == id }
        if (index >= 0) {
            messages[index] = messages[index].copy(text = transcript.ifBlank { errorText ?: "未识别到语音，请重试。" })
        }
        pendingId = null
        release()
    }

    fun cancel() {
        if (pendingId != null) {
            complete()
        } else {
            release()
        }
    }

    private fun takeResult(bundle: Bundle?) {
        bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.let { transcript = it }
    }

    private fun release() {
        val active = recognizer
        recognizer = null
        recording = false
        level = 0f
        if (active != null) {
            try { active.cancel() } finally { active.destroy() }
        }
    }
}

private val backdrop = Color(0xFFF2F3F7)
private val bubble = listOf(Color(0xFFE0E7FF), Color(0xFFD6EFFF))
private val border = listOf(Color(0xFF80DEFA), Color(0xFFB0A0FA))

@Composable
private fun ChatScreen(voice: VoiceInput) {
    val context = LocalContext.current
    val list = rememberLazyListState()
    val focus = remember { FocusRequester() }
    var isOpen by remember { mutableStateOf(true) }
    var editing by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    var cancelling by remember { mutableStateOf(false) }
    val requestPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) voice.permissionDenied()
    }
    val begin: () -> Unit = {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            editing = false
            voice.start()
        } else {
            requestPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    val sendText: () -> Unit = {
        val text = draft.trim()
        if (text.isNotEmpty()) { voice.append(text); draft = "" }
    }
    val completeHold: (Boolean) -> Unit = { cancel ->
        cancelling = false
        if (cancel) voice.cancel() else voice.finish()
    }
    LaunchedEffect(editing) { if (editing) focus.requestFocus() }
    LaunchedEffect(voice.messages.size) {
        if (voice.messages.isNotEmpty()) list.animateScrollToItem(voice.messages.size)
    }
    LaunchedEffect(voice.pendingId) {
        if (voice.pendingId != null) { delay(7000); voice.complete() }
    }

    Box(Modifier.fillMaxSize().background(backdrop)) {
        if (!isOpen) {
            TextButton(onClick = { isOpen = true }, modifier = Modifier.align(Alignment.Center)) { Text("打开 AI小P") }
            return@Box
        }
        Box(Modifier.fillMaxWidth().height(200.dp).background(
            Brush.linearGradient(listOf(Color(0xFFDAEFF8), Color(0xFFDADDF6), backdrop))
        ))
        if (voice.recording) VoiceGlow(voice.level, cancelling)

        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            Box(Modifier.fillMaxWidth().height(60.dp)) {
                Text("AI小P", fontSize = 17.sp, modifier = Modifier.align(Alignment.Center))
                TextButton(onClick = { voice.cancel(); isOpen = false }, modifier = Modifier.align(Alignment.CenterEnd)) {
                    Text("×", fontSize = 26.sp, color = Color.Black, modifier = Modifier.semantics { contentDescription = "关闭对话" })
                }
            }

            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                state = list,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Image(painterResource(R.drawable.robot), null, Modifier.size(26.dp, 24.dp))
                        Text("Hi，鹏友您好！\n我是您的AI智能顾问，任何问题都可以问我～",
                            Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(12.dp)).padding(16.dp),
                            fontSize = 15.sp, lineHeight = 22.sp)
                    }
                }
                items(voice.messages, key = { it.id }) { message ->
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                        Text(message.text,
                            Modifier.fillMaxWidth(.92f).wrapContentWidth(Alignment.End)
                                .background(Brush.horizontalGradient(bubble), RoundedCornerShape(12.dp)).padding(12.dp),
                            color = Color.Black.copy(alpha = .9f), fontSize = 15.sp,
                            lineHeight = 22.sp, textAlign = TextAlign.End)
                    }
                }
            }
            if (!voice.recording) {
                voice.notice?.let { Text(it, Modifier.padding(horizontal = 16.dp), fontSize = 12.sp) }
            }
            Box(Modifier.fillMaxWidth()) {
                // Keep the pointer-input node composed until the finger is released.
                Row(
                    Modifier.fillMaxWidth().alpha(if (voice.recording) 0f else 1f).padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
                        .background(Color.White, RoundedCornerShape(14.dp))
                        .border(1.dp, Brush.horizontalGradient(border), RoundedCornerShape(14.dp))
                        .padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (editing || draft.isNotEmpty()) {
                        TextField(
                            draft, { draft = it }, Modifier.weight(1f).focusRequester(focus),
                            placeholder = { Text("发消息…") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { sendText() }),
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                                cursorColor = Color(0xFF87BD3E)
                            )
                        )
                    } else {
                        Box(
                            Modifier.weight(1f).height(52.dp)
                                .voiceGesture(false, { editing = true }, begin, { cancelling = it }, completeHold)
                                .semantics {
                                    role = Role.Button
                                    onClick("编辑消息") { editing = true; true }
                                },
                            contentAlignment = Alignment.CenterStart
                        ) { Text("发消息或按住说话...", fontSize = 15.sp, color = Color(0xFF90939C)) }
                    }
                    if (draft.isNotBlank()) {
                        TextButton(onClick = sendText) { Text("发送") }
                    } else {
                        Box(
                            Modifier.size(48.dp)
                                .voiceGesture(true, {}, begin, { cancelling = it }, completeHold)
                                .semantics { contentDescription = "按住说话，松开发送，上滑取消" },
                            contentAlignment = Alignment.Center
                        ) { MicIcon() }
                    }
                }
            }
        }
        if (voice.recording) {
            Box(Modifier.align(Alignment.BottomCenter).safeDrawingPadding()) {
                WavePanel(voice.level, cancelling)
            }
        }
    }
}

private fun Modifier.voiceGesture(
    immediate: Boolean, tap: () -> Unit, start: () -> Unit, update: (Boolean) -> Unit, end: (Boolean) -> Unit
): Modifier = pointerInput(immediate) {
    awaitEachGesture {
        val down = awaitFirstDown()
        var held = immediate
        var cancelled = false
        var ended = false
        var moved = false
        down.consume()
        try {
            if (immediate) start() else {
                val released = withTimeoutOrNull(400) {
                    var releasedEarly = false
                    do {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        val distance = (change.position - down.position).getDistance()
                        moved = distance > 14.dp.toPx()
                        releasedEarly = !change.pressed
                        change.consume()
                    } while (!releasedEarly && !moved)
                    releasedEarly
                }
                if (released != null) {
                    if (released && !moved) tap()
                    return@awaitEachGesture
                }
                held = true
                start()
            }
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                val rise = down.position.y - change.position.y
                cancelled = rise >= (if (cancelled) 46.dp else 60.dp).toPx()
                change.consume()
                update(cancelled)
                if (!change.pressed) {
                    ended = true
                    end(cancelled)
                    break
                }
            }
        } finally {
            if (held && !ended) end(true)
        }
    }
}

@Composable
private fun MicIcon() {
    Canvas(Modifier.size(26.dp)) {
        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx())
        drawCircle(Color(0xFF303139), style = stroke)
        drawRoundRect(Color(0xFF303139), Offset(size.width * .39f, size.height * .24f),
            Size(size.width * .22f, size.height * .36f), CornerRadius(size.width * .11f), style = stroke)
        drawArc(Color(0xFF303139), 0f, 180f, false,
            Offset(size.width * .30f, size.height * .40f), Size(size.width * .40f, size.height * .31f), style = stroke)
        drawLine(Color(0xFF303139), Offset(center.x, size.height * .71f), Offset(center.x, size.height * .81f), stroke.width)
    }
}

@Composable
private fun BoxScope.VoiceGlow(level: Float, cancelling: Boolean) {
    val amount by animateFloatAsState(level, tween(if (level > .1f) 100 else 240), label = "glow")
    Canvas(Modifier.matchParentSize().clipToBounds().graphicsLayer {
        compositingStrategy = CompositingStrategy.Offscreen
    }) {
        val center = Offset(size.width / 2, size.height * .98f - 34.dp.toPx() * amount)
        val radius = min(size.height * .36f, 340.dp.toPx()) * (1f + amount * .14f)
        val colors = if (cancelling) listOf(Color(0xFFFFAABB), Color(0xFFFFBAC8), Color(0xFFFFD2DC))
            else listOf(Color(0xFF807AFA), Color(0xFF50AAFA))
        drawRect(Brush.horizontalGradient(colors))
        scale(scaleX = size.width / radius * .88f, scaleY = 1f, pivot = center) {
            drawCircle(
                Brush.radialGradient(
                    0f to Color.Black, .34f to Color.Black, .55f to Color.Black.copy(alpha = .79f),
                    .76f to Color.Black.copy(alpha = .35f), .90f to Color.Black.copy(alpha = .10f),
                    1f to Color.Transparent, center = center, radius = radius
                ), radius * 4, center, blendMode = BlendMode.DstIn
            )
        }
    }
}

private val bars = listOf(7,8,11,13,10,9,11,10,9,10,9,9,11,11,11,12,11,10,11,9,9,10,9,10,11,9,11,13,11,8,7)

@Composable
private fun WavePanel(level: Float, cancelling: Boolean) {
    val amount by animateFloatAsState(level, tween(132), label = "waveform")
    var phase by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val started = withFrameMillis { it }
        while (true) withFrameMillis { phase = (it - started) / 160f }
    }
    val color = if (cancelling) Color(0xFFFF2F32) else Color.White
    Column(
        Modifier.fillMaxWidth().padding(bottom = 62.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(23.dp)
    ) {
        Text(if (cancelling) "松开取消" else "松开发送，上滑取消",
            color = if (cancelling) Color(0xFFFF0003) else Color.White, fontSize = 14.sp)
        Canvas(Modifier.fillMaxWidth(.86f).height(35.dp)) {
            val width = 4.dp.toPx()
            val step = (size.width - width) / (bars.size - 1)
            bars.forEachIndexed { index, base ->
                val pulse = .45f + .55f * sin(phase + index * .76f)
                val height = (base * .45f + amount * (base * .65f + pulse * 21f)).dp.toPx()
                drawRoundRect(color, Offset(index * step, (size.height - height) / 2),
                    Size(width, height), CornerRadius(width / 2))
            }
        }
    }
}
