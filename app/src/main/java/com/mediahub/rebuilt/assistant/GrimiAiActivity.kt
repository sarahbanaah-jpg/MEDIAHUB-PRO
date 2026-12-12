package com.mediahub.rebuilt.assistant

import android.graphics.Typeface
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import java.util.Locale
import java.util.UUID
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.mediahub.rebuilt.auth.SupabaseAuth
import org.json.JSONArray
import org.json.JSONObject

/** Authenticated GRIMI AI chat. Conversation history is stored locally on this device. */
class GrimiAiActivity : AppCompatActivity() {
    private lateinit var transcript: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var composer: EditText
    private lateinit var send: TextView
    private lateinit var status: TextView
    private val messages = mutableListOf<Pair<String, String>>()
    private var busy = false

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var focusRequest: AudioFocusRequest? = null
    private val audioManager by lazy { getSystemService(AudioManager::class.java) }
    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            runOnUiThread { stopSpeaking() }
        }
    }
    private val microphonePermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchSpeechRecognition()
        else Toast.makeText(this, "Microphone permission is needed for voice input.", Toast.LENGTH_LONG).show()
    }
    private val speechRecognition = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
            if (spoken.isNotBlank()) {
                composer.setText(spoken)
                composer.setSelection(spoken.length)
            }
        }
    }

    private val historyKey by lazy { "grimi_ai_history_" + (SupabaseAuth.currentSession(this)?.userId ?: "guest") }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xFF080607.toInt()
        window.navigationBarColor = 0xFF080607.toInt()
        buildUi()
        initialiseTextToSpeech()
        restoreHistory()
        if (messages.isEmpty()) addBubble("assistant",
            "Hi, I'm GRIMI AI. Ask me a question and I'll help you work through it. I can explain, draft, plan and write code. I can't access your phone or browse the live web from this chat.")
    }

    private fun buildUi() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(20), dp(16), dp(12))
            setBackgroundColor(0xFF080607.toInt())
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        header.addView(label("GRIMI AI", 0xFFFF3789.toInt(), 12f, true))
        header.addView(label("Your assistant", 0xFFFFFFFF.toInt(), 25f, true))
        status = label("Private chat · Saved on this device", 0xFFB8AAB1.toInt(), 12f)
        header.addView(status)
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
        actions.addView(actionText("MIC") { startVoiceInput() })
        actions.addView(actionText("VOICE") { chooseVoice() })
        actions.addView(actionText("SPEAK") { speakLatest() })
        actions.addView(actionText("STOP") { stopSpeaking() })
        header.addView(actions)
        val chatActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
        chatActions.addView(actionText("SEARCH") { searchChat() })
        chatActions.addView(actionText("EXPORT") { exportChat() })
        chatActions.addView(actionText("CLEAR") { clearChat() })
        header.addView(chatActions)
        page.addView(header)

        scroll = ScrollView(this)
        transcript = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(14), 0, dp(14)) }
        scroll.addView(transcript)
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(6), dp(6), dp(6))
            background = rounded(0xFF191217.toInt(), 0x44FF3789)
        }
        composer = EditText(this).apply {
            hint = "Message GRIMI AI…"
            setHintTextColor(0xFF95858D.toInt())
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 15f
            minLines = 1
            maxLines = 4
            imeOptions = EditorInfo.IME_ACTION_SEND
            setBackgroundColor(0x00000000)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND) { sendMessage(); true } else false
            }
        }
        inputRow.addView(composer, LinearLayout.LayoutParams(0, -2, 1f))
        send = actionText("SEND") { sendMessage() }.apply {
            setTextColor(0xFFFFFFFF.toInt())
            background = rounded(0xFFFF3789.toInt(), 0x00FFFFFF)
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        inputRow.addView(send)
        page.addView(inputRow)
        setContentView(page)
    }


    private fun initialiseTextToSpeech() {
        tts = TextToSpeech(this) { result ->
            if (result == TextToSpeech.SUCCESS) {
                ttsReady = true
                tts?.setLanguage(Locale.getDefault())
                tts?.setSpeechRate(0.96f)
                tts?.setPitch(1.0f)
                val saved = getSharedPreferences("grimi_ai", MODE_PRIVATE).getString("voice_name", null)
                val selected = tts?.voices?.firstOrNull { it.name == saved }
                if (selected != null) tts?.voice = selected
                tts?.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String) {}
                    override fun onDone(utteranceId: String) { runOnUiThread { abandonSpeechFocus() } }
                    override fun onError(utteranceId: String) { runOnUiThread { abandonSpeechFocus() } }
                })
            } else {
                ttsReady = false
            }
        }
    }

    private fun startVoiceInput() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
        } else launchSpeechRecognition()
    }

    private fun launchSpeechRecognition() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, "Speech recognition is not available on this device.", Toast.LENGTH_LONG).show()
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak your message to GRIMI AI")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        runCatching { speechRecognition.launch(intent) }
            .onFailure { Toast.makeText(this, "Could not start speech recognition.", Toast.LENGTH_LONG).show() }
    }

    private fun chooseVoice() {
        if (!ttsReady) {
            Toast.makeText(this, "The device speech engine is still starting.", Toast.LENGTH_SHORT).show()
            return
        }
        val all = tts?.voices?.sortedBy { it.name }.orEmpty()
        if (all.isEmpty()) {
            Toast.makeText(this, "No additional voices are installed. Check your Android Text-to-Speech settings.", Toast.LENGTH_LONG).show()
            return
        }
        val labels = all.map { "${it.name} · ${it.locale.displayName}" }.toTypedArray()
        val selectedName = tts?.voice?.name
        val selectedIndex = all.indexOfFirst { it.name == selectedName }
        AlertDialog.Builder(this)
            .setTitle("Choose installed voice")
            .setMessage("Voice quality and available voices depend on your Android speech engine and downloaded language packs.")
            .setSingleChoiceItems(labels, selectedIndex) { dialog, which ->
                stopSpeaking()
                tts?.voice = all[which]
                getSharedPreferences("grimi_ai", MODE_PRIVATE).edit().putString("voice_name", all[which].name).apply()
                Toast.makeText(this, "Voice selected: ${all[which].name}", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun requestSpeechFocus(): Boolean {
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener(audioFocusListener)
            .setAcceptsDelayedFocusGain(false)
            .build()
        focusRequest = request
        return audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun speakLatest() {
        if (!ttsReady || tts == null) {
            Toast.makeText(this, "The device speech engine is not ready yet.", Toast.LENGTH_SHORT).show()
            return
        }
        val latest = messages.lastOrNull { it.first == "assistant" }?.second
        if (latest.isNullOrBlank()) {
            Toast.makeText(this, "There is no GRIMI AI response to read yet.", Toast.LENGTH_SHORT).show()
            return
        }
        stopSpeaking()
        if (!requestSpeechFocus()) {
            Toast.makeText(this, "Audio focus is unavailable. Try again shortly.", Toast.LENGTH_SHORT).show()
            return
        }
        tts?.speak(latest, TextToSpeech.QUEUE_FLUSH, Bundle(), "grimi-${UUID.randomUUID()}")
    }

    private fun stopSpeaking() {
        tts?.stop()
        abandonSpeechFocus()
    }

    private fun abandonSpeechFocus() {
        focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        focusRequest = null
    }

    private fun sendMessage() {
        if (busy) return
        val prompt = composer.text?.toString()?.trim().orEmpty()
        if (prompt.isBlank()) return
        if (prompt.length > 4000) { composer.error = "Please keep each message under 4,000 characters."; return }
        composer.setText("")
        addBubble("user", prompt)
        setBusy(true)
        val payload = JSONArray()
        messages.takeLast(11).dropLast(1).takeLast(10).forEach { (role, content) ->
            payload.put(JSONObject().put("role", role).put("content", content))
        }
        payload.put(JSONObject().put("role", "user").put("content", prompt))
        status.text = "GRIMI AI is thinking…"
        SupabaseAuth.askGrimiAi(this, payload) { result ->
            if (isFinishing || isDestroyed) return@askGrimiAi
            setBusy(false)
            result.onSuccess { response ->
                val answer = response.optString("answer").trim()
                if (answer.isBlank()) {
                    status.text = "Ready"
                    Toast.makeText(this, "GRIMI AI returned an empty response.", Toast.LENGTH_LONG).show()
                } else {
                    addBubble("assistant", answer)
                    val remaining = response.optInt("device_remaining", -1)
                    status.text = if (remaining >= 0) "Ready · $remaining daily device requests left" else "Ready"
                }
            }.onFailure { error ->
                status.text = "Could not connect"
                Toast.makeText(this, error.message ?: "GRIMI AI could not respond. Try again.", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun addBubble(role: String, text: String) {
        messages.add(role to text)
        val bubble = TextView(this).apply {
            this.text = text
            setTextColor(0xFFF7F1F4.toInt())
            textSize = 15f
            setLineSpacing(dp(3).toFloat(), 1.05f)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = rounded(if (role == "user") 0xFF492038.toInt() else 0xFF191217.toInt(),
                if (role == "user") 0x00FFFFFF else 0x33FF3789)
            layoutParams = LinearLayout.LayoutParams(
                if (role == "user") (resources.displayMetrics.widthPixels * 0.82f).toInt() else -1, -2
            ).apply { gravity = if (role == "user") Gravity.END else Gravity.START; bottomMargin = dp(10) }
        }
        transcript.addView(bubble)
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
        persistHistory()
    }

    private fun restoreHistory() {
        val raw = getSharedPreferences("grimi_ai", MODE_PRIVATE).getString(historyKey, null) ?: return
        runCatching {
            val saved = JSONArray(raw)
            for (i in 0 until saved.length()) {
                val item = saved.getJSONObject(i)
                val role = item.optString("role")
                val text = item.optString("content")
                if ((role == "user" || role == "assistant") && text.isNotBlank()) {
                    messages.add(role to text)
                    val bubble = TextView(this).apply {
                        this.text = text
                        setTextColor(0xFFF7F1F4.toInt())
                        textSize = 15f
                        setPadding(dp(14), dp(12), dp(14), dp(12))
                        background = rounded(if (role == "user") 0xFF492038.toInt() else 0xFF191217.toInt(), 0x33FF3789)
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
                    }
                    transcript.addView(bubble)
                }
            }
        }.onFailure { messages.clear(); transcript.removeAllViews() }
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun persistHistory() {
        val json = JSONArray()
        messages.takeLast(60).forEach { (role, content) ->
            json.put(JSONObject().put("role", role).put("content", content.take(4000)))
        }
        getSharedPreferences("grimi_ai", MODE_PRIVATE).edit().putString(historyKey, json.toString()).apply()
    }

    private fun clearChat() {
        messages.clear()
        transcript.removeAllViews()
        getSharedPreferences("grimi_ai", MODE_PRIVATE).edit().remove(historyKey).apply()
        addBubble("assistant", "Chat cleared. What would you like to work on?")
        status.text = "Private chat · Saved on this device"
    }


    private fun searchChat() {
        if (messages.isEmpty()) return
        val query = EditText(this).apply {
            hint = "Search this conversation"
            setSingleLine(true)
            setPadding(dp(16), dp(10), dp(16), dp(10))
        }
        AlertDialog.Builder(this)
            .setTitle("Search conversation")
            .setView(query)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Search") { _, _ ->
                val term = query.text?.toString()?.trim().orEmpty()
                if (term.isBlank()) return@setPositiveButton
                val matches = messages.mapIndexedNotNull { index, entry ->
                    if (entry.second.contains(term, ignoreCase = true)) index else null
                }
                if (matches.isEmpty()) {
                    Toast.makeText(this, "No matching messages found.", Toast.LENGTH_SHORT).show()
                } else {
                    val labels = matches.map { index ->
                        val (role, content) = messages[index]
                        (if (role == "user") "You: " else "GRIMI AI: ") + content.replace("\\n", " ").take(110)
                    }.toTypedArray()
                    AlertDialog.Builder(this)
                        .setTitle("${matches.size} matching message(s)")
                        .setItems(labels) { dialog, which ->
                            val target = transcript.getChildAt(matches[which])
                            scroll.post { scroll.smoothScrollTo(0, target.top) }
                            dialog.dismiss()
                        }
                        .setNegativeButton("Close", null)
                        .show()
                }
            }.show()
    }

    private fun exportChat() {
        if (messages.isEmpty()) return
        val text = messages.joinToString("\n\n") { (role, content) ->
            (if (role == "user") "You" else "GRIMI AI") + ":\n" + content
        }
        val share = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_SUBJECT, "GRIMI AI conversation")
            putExtra(android.content.Intent.EXTRA_TEXT, text)
        }
        startActivity(android.content.Intent.createChooser(share, "Export conversation"))
    }

    private fun setBusy(value: Boolean) {
        busy = value
        send.isEnabled = !value
        send.alpha = if (value) 0.5f else 1f
        composer.isEnabled = !value
    }

    private fun label(value: String, color: Int, size: Float, bold: Boolean = false) =
        TextView(this).apply {
            text = value; setTextColor(color); textSize = size
            if (bold) setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(4), 0, dp(4))
        }

    private fun actionText(value: String, action: () -> Unit) =
        TextView(this).apply {
            text = value; setTextColor(0xFFFF6BA6.toInt()); textSize = 11f
            setTypeface(null, Typeface.BOLD); setPadding(dp(12), dp(8), dp(12), dp(8))
            isClickable = true; isFocusable = true; setOnClickListener { action() }
        }

    private fun rounded(color: Int, stroke: Int) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(18).toFloat()
        if (stroke != 0) setStroke(dp(1), stroke)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        stopSpeaking()
        tts?.shutdown()
        tts = null
        super.onDestroy()
    }
}
