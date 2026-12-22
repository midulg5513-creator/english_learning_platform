package com.xnotes.english

import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.text.BreakIterator
import java.util.Locale
import org.json.JSONObject

@Composable
internal fun EnglishListeningDialog(text: String, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val memory = remember(context) { StudyMemoryStore(context) }
    val listeningMaterial = remember(text) { "listening:" + text.hashCode() }
    val sentences = remember(text) {
        val iterator = BreakIterator.getSentenceInstance(Locale.ENGLISH).apply { setText(text) }
        buildList {
            var from = iterator.first()
            var to = iterator.next()
            while (to != BreakIterator.DONE) {
                val line = text.substring(from, to).trim()
                if (line.isNotBlank()) addAll(line.chunked(TextToSpeech.getMaxSpeechInputLength()))
                from = to
                to = iterator.next()
            }
        }
    }
    var engine by remember { mutableStateOf<TextToSpeech?>(null) }
    var ready by remember { mutableStateOf(false) }
    var index by remember(text) { mutableStateOf(0) }
    var rate by remember { mutableFloatStateOf(1f) }
    var playing by remember { mutableStateOf(false) }
    var repeat by remember { mutableIntStateOf(0) }
    var dictation by remember { mutableStateOf(false) }
    var answer by remember(index) { mutableStateOf("") }
    var reveal by remember(index) { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var quiz by remember(text) { mutableStateOf<Pair<String, String>?>(null) }
    var quizLoading by remember { mutableStateOf(false) }
    var quizResponse by remember(text) { mutableStateOf("") }
    var quizSubmitted by remember(text) { mutableStateOf(false) }
    DisposableEffect(context) {
        val speech = TextToSpeech(context) { status ->
            scope.launch {
                ready = status == TextToSpeech.SUCCESS &&
                    (engine?.setLanguage(Locale.US) ?: TextToSpeech.LANG_NOT_SUPPORTED) >= TextToSpeech.LANG_AVAILABLE
                if (!ready) error = "英语语音不可用，请检查系统语音设置。"
            }
        }
        engine = speech
        onDispose { speech.shutdown() }
    }
    LaunchedEffect(engine, playing, index, repeat, rate) {
        val speech = engine ?: return@LaunchedEffect
        if (!playing) {
            speech.stop()
            return@LaunchedEffect
        }
        val sentence = sentences.getOrNull(index) ?: return@LaunchedEffect
        val id = java.util.UUID.randomUUID().toString()
        speech.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) = Unit
            override fun onDone(utteranceId: String) {
                if (utteranceId == id) scope.launch {
                    if (!playing) return@launch
                    if (!dictation && index < sentences.lastIndex) index++ else playing = false
                }
            }
            @Deprecated("Deprecated in Android")
            override fun onError(utteranceId: String) {
                if (utteranceId == id) scope.launch { playing = false; error = "朗读失败" }
            }
        })
        speech.setSpeechRate(rate)
        if (speech.speak(sentence, TextToSpeech.QUEUE_FLUSH, null, id) != TextToSpeech.SUCCESS) {
            playing = false
            error = "朗读失败"
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("精听") },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("第 ${index + 1} / ${sentences.size} 句")
                if (!dictation || reveal) Text(sentences.getOrNull(index).orEmpty())
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(enabled = index > 0, onClick = { index-- }) { Text("上一句") }
                    TextButton(enabled = ready && sentences.isNotEmpty(), onClick = { repeat++; playing = true }) { Text("重听") }
                    TextButton(enabled = index < sentences.lastIndex, onClick = { index++ }) { Text("下一句") }
                }
                Text("语速 ${String.format(Locale.ROOT, "%.2f", rate)}×")
                Slider(value = rate, onValueChange = { rate = it }, valueRange = .5f..1.5f, steps = 7)
                Row {
                    Switch(checked = dictation, onCheckedChange = { dictation = it; playing = false; reveal = false })
                    Text("听写", Modifier.padding(start = 12.dp, top = 12.dp))
                }
                if (dictation) {
                    OutlinedTextField(answer, { answer = it }, label = { Text("听写答案") })
                    TextButton(enabled = answer.isNotBlank(), onClick = {
                        reveal = true
                        val session = memory.upsertSession(listeningMaterial, sentences.getOrNull(index).orEmpty(), StudyTask.REVIEW_EXERCISE.name)
                        memory.addRecord(session, listeningMaterial, "dictation", JSONObject()
                            .put("sentence", sentences.getOrNull(index).orEmpty()).put("answer", answer).toString())
                    }) { Text("显示原句") }
                }
                TextButton(enabled = text.isNotBlank() && !quizLoading, onClick = {
                    quizLoading = true
                    error = ""
                    scope.launch {
                        try {
                            quiz = EnglishStudyAi().comprehension(EnglishAiPreferences(context).read(), text)
                            quizResponse = ""
                            quizSubmitted = false
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            error = failure.message ?: "无法生成理解题。"
                        } finally {
                            quizLoading = false
                        }
                    }
                }) { Text(if (quizLoading) "正在生成…" else "生成理解题") }
                quiz?.let { (question, solution) ->
                    Text(question)
                    OutlinedTextField(quizResponse, { quizResponse = it }, label = { Text("你的答案") })
                    if (quizSubmitted) Text(solution)
                    else TextButton(enabled = quizResponse.isNotBlank(), onClick = {
                        quizSubmitted = true
                        val session = memory.upsertSession(listeningMaterial, "reading", StudyTask.REVIEW_EXERCISE.name)
                        memory.addRecord(session, listeningMaterial, "exercise", JSONObject()
                            .put("question", question).put("answer", quizResponse).put("solution", solution).toString())
                    }) { Text("查看解析") }
                }
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(enabled = ready && sentences.isNotEmpty(), onClick = { playing = !playing }) {
                Text(if (playing) "暂停" else "播放")
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("关闭") } },
    )
}
