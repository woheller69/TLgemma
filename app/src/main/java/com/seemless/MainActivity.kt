package com.seemless

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.text.Editable
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.Spinner
import android.widget.Toast
import androidx.annotation.Nullable
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.lifecycle.lifecycleScope
import com.google.android.material.floatingactionbutton.FloatingActionButton
import io.shubham0204.smollm.SmolLM
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale


class MainActivity : AppCompatActivity() {

    private lateinit var etvResult: EditText
    private lateinit var etvInput: EditText
    private lateinit var progressBar: ProgressBar
    private lateinit var translateButton: FloatingActionButton

    private lateinit var ttsButton: FloatingActionButton
    private lateinit var inputButton: FloatingActionButton
    private lateinit var spinnerSource: Spinner
    private lateinit var spinnerTarget: Spinner
    private lateinit var btnSwap: ImageButton
    private lateinit var etvCustomSource: EditText
    private lateinit var etvCustomTarget: EditText

    private var tts: TextToSpeech? = null

    private var smolLM: SmolLM? = null

    private val LANGUAGES = listOf(
        "ar-EG", "ar-SA", "bg-BG", "bn-IN", "ca-ES",
        "cs-CZ", "da-DK", "de-DE", "el-GR", "en-US",
        "es-MX", "et-EE", "fa-IR", "fi-FI", "fil-PH",
        "fr-CA", "fr-FR", "gu-IN", "he-IL", "hi-IN",
        "hr-HR", "hu-HU", "id-ID", "is-IS", "it-IT",
        "ja-JP", "kn-IN", "ko-KR", "lt-LT", "lv-LV",
        "ml-IN", "mr-IN", "nl-NL", "no-NO", "pa-IN",
        "pl-PL", "pt-BR", "pt-PT", "ro-RO", "ru-RU",
        "sk-SK", "sl-SI", "sr-RS", "sv-SE", "sw-KE",
        "sw-TZ", "ta-IN", "te-IN", "th-TH", "tr-TR",
        "uk-UA", "ur-PK", "vi-VN", "zh-CN", "zh-TW",
        "zu-ZA"
    )

    private val LANGUAGES_SRC = listOf("auto") + LANGUAGES + listOf("other")
    private val LANGUAGES_TARGET = LANGUAGES + listOf("other")

    private val PREFS_NAME = "translation_prefs"
    private val KEY_SRC_LANG = "src_lang"
    private val KEY_TGT_LANG = "tgt_lang"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        ThemeUtils.setStatusBarAppearance(this)
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)

        etvResult = findViewById(R.id.etvResult)
        etvInput = findViewById(R.id.etvInput)
        progressBar = findViewById(R.id.progressBar)
        translateButton = findViewById(R.id.translateButton)
        inputButton = findViewById(R.id.inputButton)
        ttsButton = findViewById(R.id.ttsButton)
        spinnerSource = findViewById(R.id.spinnerSource)
        spinnerTarget = findViewById(R.id.spinnerTarget)
        btnSwap = findViewById(R.id.btnSwap)
        etvCustomSource = findViewById(R.id.etvCustomSource)
        etvCustomTarget = findViewById(R.id.etvCustomTarget)

        inputButton.setOnClickListener { view: View? -> openSpeechRecognizer() }
        ttsButton.setOnClickListener { view: View? -> tts?.speak(etvResult.text, TextToSpeech.QUEUE_FLUSH, null, null) }

        // Populate spinners
        val srcAdapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, LANGUAGES_SRC).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        val tgtAdapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, LANGUAGES_TARGET).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        spinnerSource.adapter = srcAdapter
        spinnerTarget.adapter = tgtAdapter

        // Default selections (auto / German)
        spinnerSource.setSelection(0)   // auto
        spinnerTarget.setSelection(1)  // de-DE
        btnSwap.isEnabled = false      // disabled while auto is active
        btnSwap.imageAlpha = if (btnSwap.isEnabled) 255 else 128

        restorePrefs()

        // Show/hide custom input when "Other" is selected
        spinnerSource.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                etvCustomSource.visibility = if (LANGUAGES_SRC[pos] == "other") View.VISIBLE else View.GONE
                btnSwap.isEnabled = LANGUAGES_SRC[pos] != "auto"
                btnSwap.imageAlpha = if (btnSwap.isEnabled) 255 else 128
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        spinnerTarget.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                etvCustomTarget.visibility = if (LANGUAGES_TARGET[pos] == "other") View.VISIBLE else View.GONE
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        // Swap button — swaps values, not positions, to handle different list lengths
        btnSwap.setOnClickListener {
            val srcPos = spinnerSource.selectedItemPosition
            if (LANGUAGES_SRC[srcPos] == "auto") {
                Toast.makeText(this, "Cannot swap: source is set to Auto Detect", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            // Capture current values BEFORE changing anything
            val srcVal = getSourceLang()
            val tgtVal = getTargetLang()

            // Set target to the source value — find matching index in target list
            val newTgtPos = LANGUAGES_TARGET.indexOf(srcVal)
            if (newTgtPos >= 0) {
                spinnerTarget.setSelection(newTgtPos)
                etvCustomTarget.visibility = View.GONE
            } else {
                spinnerTarget.setSelection(LANGUAGES_TARGET.indexOf("other"))
                etvCustomTarget.setText(srcVal)
                etvCustomTarget.visibility = View.VISIBLE
            }

            // Set source to the target value — find matching index in source list
            val newSrcPos = LANGUAGES_SRC.indexOf(tgtVal)
            if (newSrcPos >= 0) {
                spinnerSource.setSelection(newSrcPos)
                etvCustomSource.visibility = View.GONE
            } else {
                spinnerSource.setSelection(LANGUAGES_SRC.indexOf("other"))
                etvCustomSource.setText(tgtVal)
                etvCustomSource.visibility = View.VISIBLE
            }

            btnSwap.isEnabled = LANGUAGES_SRC[spinnerSource.selectedItemPosition] != "auto"
            btnSwap.imageAlpha = if (btnSwap.isEnabled) 255 else 128
        }

        translateButton.setOnClickListener { processTranslationRequest() }

        // Init progress bar
        progressBar.isIndeterminate = true
        progressBar.visibility = ProgressBar.INVISIBLE

        val modelFile = File(getExternalFilesDir(null), "model.gguf")

        if (!modelFile.exists()) {
            startActivity(Intent(this, SetupActivity::class.java))
            return
        }

        loadModelWithProgress()
        // ─── handle intent on first launch (or if activity wasn't running yet) ───
        handleIntent(getIntent());
    }

    /** Extracts text from any incoming intent and places it in input window.  */
    private fun handleIntent(intent: Intent?) {
        if (intent == null) return

        if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            etvInput.setText(sharedText)
        }
        // Fall through: no actionable intent data found.
    }

    /** Returns the resolved source language code. */
    private fun getSourceLang(): String {
        val selected = LANGUAGES_SRC[spinnerSource.selectedItemPosition]
        return if (selected == "other") etvCustomSource.text.toString().trim() else selected
    }

    /** Returns the resolved target language code. */
    private fun getTargetLang(): String {
        val selected = LANGUAGES_TARGET[spinnerTarget.selectedItemPosition]
        return if (selected == "other") etvCustomTarget.text.toString().trim() else selected
    }

    /** Saves current source & target language selections to SharedPreferences. */
    private fun savePrefs() {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
        prefs.putString(KEY_SRC_LANG, getSourceLang())
        prefs.putString(KEY_TGT_LANG, getTargetLang())
        prefs.apply()
    }

    /** Restores previously saved language selections into the UI. */
    private fun restorePrefs() {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val srcLang = prefs.getString(KEY_SRC_LANG, "auto") ?: "auto"
        val tgtLang = prefs.getString(KEY_TGT_LANG, "de-DE") ?: "de-DE"

        // Source spinner
        val srcIdx = LANGUAGES_SRC.indexOf(srcLang)
        if (srcIdx >= 0) {
            spinnerSource.setSelection(srcIdx)
            etvCustomSource.visibility = View.GONE
        } else {
            spinnerSource.setSelection(LANGUAGES_SRC.indexOf("other"))
            etvCustomSource.setText(srcLang)
            etvCustomSource.visibility = View.VISIBLE
        }

        // Target spinner
        val tgtIdx = LANGUAGES_TARGET.indexOf(tgtLang)
        if (tgtIdx >= 0) {
            spinnerTarget.setSelection(tgtIdx)
            etvCustomTarget.visibility = View.GONE
        } else {
            spinnerTarget.setSelection(LANGUAGES_TARGET.indexOf("other"))
            etvCustomTarget.setText(tgtLang)
            etvCustomTarget.visibility = View.VISIBLE
        }

        btnSwap.isEnabled = LANGUAGES_SRC[spinnerSource.selectedItemPosition] != "auto"
        btnSwap.imageAlpha = if (btnSwap.isEnabled) 255 else 128
    }

    private fun loadModelWithProgress() {
        val modelFile = File(getExternalFilesDir(null), "model.gguf")
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                withContext(Dispatchers.Main) {
                    progressBar.visibility = ProgressBar.VISIBLE
                }
                smolLM?.close()
                val smolLMInstance = SmolLM()
                val params = SmolLM.InferenceParams(
                    contextSize = 4096,
                    storeChats = false,
                    temperature = 0.01f
                )
                smolLMInstance.load(modelFile.absolutePath, params)

                this@MainActivity.smolLM = smolLMInstance

                withContext(Dispatchers.Main) {
                    progressBar.visibility = ProgressBar.INVISIBLE
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    progressBar.visibility = ProgressBar.INVISIBLE
                    etvResult.text = Editable.Factory.getInstance().newEditable("❌ Error loading model:\n${e.message ?: "Unknown"}")
                    Toast.makeText(this@MainActivity, "Failed to load model: ${e.message}", Toast.LENGTH_LONG).show()
                }
                e.printStackTrace()
            }
        }
    }

    private fun processTranslationRequest() {
        savePrefs()
        val smolLM = this.smolLM ?: run {
            etvResult.text = Editable.Factory.getInstance().newEditable("❌ Model not initialized")
            return
        }

        val srcLang = getSourceLang()
        val tgtLang = getTargetLang()

        // Validate
        if (srcLang.isEmpty()) {
            Toast.makeText(this, "Please enter a source language code.", Toast.LENGTH_SHORT).show()
            return
        }
        if (tgtLang.isEmpty()) {
            Toast.makeText(this, "Please enter a target language code.", Toast.LENGTH_SHORT).show()
            return
        }
        if (srcLang == tgtLang) {
            Toast.makeText(this, "Source and target languages must differ.", Toast.LENGTH_SHORT).show()
            return
        }

        val textToTranslate = escapeJson(etvInput.text.toString().trim())
        if (textToTranslate.isEmpty()) {
            Toast.makeText(this, "Please enter text to translate.", Toast.LENGTH_SHORT).show()
            return
        }

        etvResult.text.clear()
        initTTS(Locale(getTargetLang()))

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                withContext(Dispatchers.Main) {
                    progressBar.visibility = ProgressBar.VISIBLE
                    progressBar.isIndeterminate = true
                    translateButton.isEnabled = false
                }

                val requestJson = """
                    {
                        "type": "text",
                        "source_lang_code": "$srcLang",
                        "target_lang_code": "$tgtLang",
                        "text": $textToTranslate
                    }
                """.trimIndent()

                var response = ""
                smolLM.getResponseAsFlow(requestJson).collect { token ->
                    response += token
                    // Unescape JSON escape sequences in the FULL accumulated response
                    val decoded = response
                        .replace("\\\\", "\u0000")   // protect real backslashes
                        .replace("\\n", "\n")        // \n → actual newline
                        .replace("\\t", "\t")        // \t → tab
                        .replace("\\r", "\r")        // \r → carriage return
                        .replace("\u0000", "\\")     // restore real backslashes

                    withContext(Dispatchers.Main) {
                        etvResult.text = Editable.Factory.getInstance().newEditable(
                            decoded.ifEmpty { "⚠️ Empty response" }
                        )
                    }
                }

                withContext(Dispatchers.Main) {
                    progressBar.visibility = ProgressBar.INVISIBLE
                    translateButton.isEnabled = true
                }
                loadModelWithProgress()
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    progressBar.visibility = ProgressBar.INVISIBLE
                    etvResult.text = Editable.Factory.getInstance().newEditable("❌ Error:\n${e.message}")
                    Toast.makeText(this@MainActivity, "Inference failed: ${e.message}", Toast.LENGTH_SHORT).show()
                    translateButton.isEnabled = true
                }
                e.printStackTrace()
            }
        }
    }

    private fun openSpeechRecognizer() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        intent.putExtra(
            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
        )
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, getSourceLang());

        try {
            startActivityForResult(intent, 123)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, getString(R.string.install_whisper), Toast.LENGTH_LONG).show()
        }
    }

    /** JSON-escape a string value for embedding inside a template literal. */
    private fun escapeJson(value: String): String {
        return value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t")
    }

    override fun onDestroy() {
        super.onDestroy()
        deinitTTS()
        smolLM?.close()
        smolLM = null
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, @Nullable data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode == 123) {
            if (resultCode == RESULT_OK && data != null) {
                val results = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                if (results != null && results.size > 0) {
                    val spokenText = results.get(0)
                    runOnUiThread(Runnable { etvInput.setText(spokenText) })
                }
            } else {
                runOnUiThread(Runnable { etvInput.setText("Speech recognition failed") })
            }
        }
    }

    private fun deinitTTS() {
        if (tts != null) {
            tts!!.stop()
            tts!!.shutdown()
        }
    }

    private fun initTTS(locale: Locale?) {
        tts = TextToSpeech(this) { status: Int ->
            if (status == TextToSpeech.SUCCESS) {
                val result = tts!!.setLanguage(locale)
                if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts = null
                    runOnUiThread {
                        Toast.makeText(
                            this,
                            getString(R.string.language_not_supported),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            } else {
                tts = null
                runOnUiThread {
                    Toast.makeText(
                        this,
                        getString(R.string.tts_init_failed),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    /** Called when the activity is already running and receives a new share intent.  */
    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }
}
