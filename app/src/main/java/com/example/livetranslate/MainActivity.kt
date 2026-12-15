package com.example.livetranslate

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.common.model.DownloadConditions

/**
 * مترجم فوري: إنجليزي (صوت) -> عربي (نص)
 *
 * - التعرف على الكلام: SpeechRecognizer المدمج في أندرويد (مع النتائج الجزئية لعرض مباشر).
 * - الترجمة: ML Kit Translation على الجهاز بعد تنزيل النموذج مرة واحدة.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var statusText: TextView
    private lateinit var liveEnglish: TextView
    private lateinit var liveArabic: TextView
    private lateinit var historyText: TextView
    private lateinit var historyScroll: ScrollView
    private lateinit var toggleButton: Button
    private lateinit var clearButton: Button

    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var wantListening = false
    private var modelReady = false

    // لتجاهل نتائج ترجمة قديمة وصلت متأخرة
    private var partialRequestId = 0

    private lateinit var translator: Translator

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                startListening()
            } else {
                statusText.setText(R.string.status_permission_denied)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        statusText = findViewById(R.id.statusText)
        liveEnglish = findViewById(R.id.liveEnglish)
        liveArabic = findViewById(R.id.liveArabic)
        historyText = findViewById(R.id.historyText)
        historyScroll = findViewById(R.id.historyScroll)
        toggleButton = findViewById(R.id.toggleButton)
        clearButton = findViewById(R.id.clearButton)

        val options = TranslatorOptions.Builder()
            .setSourceLanguage(TranslateLanguage.ENGLISH)
            .setTargetLanguage(TranslateLanguage.ARABIC)
            .build()
        translator = Translation.getClient(options)
        lifecycle.addObserver(translator)

        toggleButton.setOnClickListener {
            if (wantListening) stopListening() else requestAndStart()
        }
        clearButton.setOnClickListener {
            historyText.text = ""
            liveEnglish.text = ""
            liveArabic.text = ""
        }

        prepareTranslationModel()
    }

    // ---------------------------------------------------------------- الترجمة

    private fun prepareTranslationModel() {
        statusText.setText(R.string.status_downloading)
        toggleButton.isEnabled = false
        translator.downloadModelIfNeeded(DownloadConditions.Builder().build())
            .addOnSuccessListener {
                modelReady = true
                toggleButton.isEnabled = true
                statusText.setText(R.string.status_idle)
            }
            .addOnFailureListener {
                statusText.setText(R.string.status_model_failed)
                // السماح بإعادة المحاولة بالضغط على الزر
                toggleButton.isEnabled = true
                toggleButton.setOnClickListener { prepareTranslationModel() }
            }
    }

    // ------------------------------------------------------------ التعرف على الكلام

    private fun requestAndStart() {
        if (!modelReady) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            statusText.setText(R.string.status_no_recognizer)
            return
        }
        val granted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) startListening() else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun startListening() {
        wantListening = true
        toggleButton.setText(R.string.stop)
        statusText.setText(R.string.status_listening)
        createRecognizerAndListen()
    }

    private fun stopListening() {
        wantListening = false
        handler.removeCallbacksAndMessages(null)
        recognizer?.destroy()
        recognizer = null
        toggleButton.setText(R.string.start)
        statusText.setText(R.string.status_stopped)
    }

    private fun createRecognizerAndListen() {
        if (!wantListening) return
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(listener)
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        recognizer?.startListening(intent)
    }

    /** إعادة تشغيل الاستماع بعد انتهاء كل جملة ليبقى التطبيق يستمع باستمرار. */
    private fun restartSoon(delayMs: Long = 250) {
        if (!wantListening) return
        handler.postDelayed({ createRecognizerAndListen() }, delayMs)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onPartialResults(partialResults: Bundle?) {
            val text = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (text.isEmpty()) return
            liveEnglish.text = text
            val id = ++partialRequestId
            translator.translate(text).addOnSuccessListener { arabic ->
                if (id == partialRequestId) liveArabic.text = arabic
            }
        }

        override fun onResults(results: Bundle?) {
            val text = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (text.isNotEmpty()) {
                liveEnglish.text = text
                val id = ++partialRequestId
                translator.translate(text).addOnSuccessListener { arabic ->
                    if (id == partialRequestId) liveArabic.text = arabic
                    appendHistory(text, arabic)
                }
            }
            restartSoon()
        }

        override fun onError(error: Int) {
            when (error) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    stopListening()
                    statusText.setText(R.string.status_permission_denied)
                }
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> restartSoon(800)
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> restartSoon()
                else -> restartSoon(600)
            }
        }
    }

    // --------------------------------------------------------------------- السجل

    private fun appendHistory(english: String, arabic: String) {
        val entry = "EN: $english\nAR: $arabic\n\n"
        historyText.append(entry)
        historyScroll.post { historyScroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        recognizer?.destroy()
        recognizer = null
        super.onDestroy()
    }
}
