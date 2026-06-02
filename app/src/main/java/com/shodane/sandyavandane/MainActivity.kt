package com.shodane.sandyavandane

import android.content.Context
import android.os.Bundle
import android.util.Log
import android.app.AlertDialog
import android.content.ContextWrapper
import android.content.Intent
import android.widget.Button
import android.widget.ImageButton
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.ProgressBar
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import org.json.JSONObject
import android.speech.tts.TextToSpeech
import android.text.style.BackgroundColorSpan
import android.widget.SeekBar
import android.text.SpannableString
import android.text.Spannable
import android.speech.tts.UtteranceProgressListener
import androidx.compose.ui.semantics.text
import com.google.android.material.switchmaterial.SwitchMaterial


import java.util.Locale

// Alternative: Top-level constant
private const val UPDATE_REQUEST_CODE = 123


class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {
    lateinit var viewPager: ViewPager2
    private lateinit var pagerAdapter: PanchangaPagerAdapter
    private var currentLang = "en"
    private var selectedVoiceName: String? = null
    private var isAutoModeActive = false

    // In MainActivity.kt
    var tts: TextToSpeech? = null // Change from private to public (default)

    // OR add a getter if you want to keep it private
    fun getTTS(): TextToSpeech? = tts

    fun startAutoReadCurrentPage() {
        val recyclerView = viewPager.getChildAt(0) as? RecyclerView
        val holder = recyclerView?.findViewHolderForAdapterPosition(viewPager.currentItem)

        // Only read if the current page is a StaticViewHolder
        if (holder is StaticViewHolder) {
            val textToRead = holder.textView.text.toString()
            speakText(textToRead)
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == UPDATE_REQUEST_CODE) {
            if (resultCode != RESULT_OK) {
                Log.e("Update", "Update flow failed! Result code: $resultCode")
                // You can call checkForPlayStoreUpdate() again if it's a mandatory update
            }
        }
    }


    private fun checkForPlayStoreUpdate() {
        val appUpdateManager = com.google.android.play.core.appupdate.AppUpdateManagerFactory.create(this)
        val appUpdateInfoTask = appUpdateManager.appUpdateInfo

        appUpdateInfoTask.addOnSuccessListener { appUpdateInfo ->
            if (appUpdateInfo.updateAvailability() == com.google.android.play.core.install.model.UpdateAvailability.UPDATE_AVAILABLE
                && appUpdateInfo.isUpdateTypeAllowed(com.google.android.play.core.install.model.AppUpdateType.IMMEDIATE)
            ) {
                // Request the update
                appUpdateManager.startUpdateFlowForResult(
                    appUpdateInfo,
                    com.google.android.play.core.install.model.AppUpdateType.IMMEDIATE,
                    this,
                    UPDATE_REQUEST_CODE
                )
            }
        }
    }

    private fun setupTTSListener() {
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}

            override fun onDone(utteranceId: String?) {
                runOnUiThread {
                    // Clear highlights
                    updateHighlight(-1, -1)

                    // Refresh Settings page
                    viewPager.adapter?.notifyItemChanged(0)

                    // Handle Auto-Advance
                    val prefs = getSharedPreferences("Settings", MODE_PRIVATE)
                    if (prefs.getBoolean("AutoMode", false)) {
                        val total = viewPager.adapter?.itemCount ?: 0
                        if (viewPager.currentItem < total - 1) {
                            viewPager.currentItem += 1
                        }
                    }
                }
            }

            override fun onError(utteranceId: String?) {
                Log.e("TTS", "Error speaking: $utteranceId")
            }

            override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                runOnUiThread {
                    updateHighlight(start, end)
                }
            }
        })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // 1. Load the saved language BEFORE calling super or creating the adapter
        val prefs = getSharedPreferences("Settings", MODE_PRIVATE)
        currentLang = prefs.getString("My_Lang", "en") ?: "en"

        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tts = TextToSpeech(this, this)

        // 3. Setup ViewPager
        viewPager = findViewById(R.id.viewPager)
        pagerAdapter = PanchangaPagerAdapter { langCode -> updateLocale(langCode) }
        viewPager.adapter = pagerAdapter

        // 4. Register the swipe callback to stop TTS
        viewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                super.onPageSelected(position)

                val prefs = getSharedPreferences("Settings", MODE_PRIVATE)
                if (prefs.getBoolean("AutoMode", false) && position >= 2) {
                    // Small delay to allow transition animation to finish
                    viewPager.postDelayed({
                        startAutoReadCurrentPage()
                    }, 600)
                }
            }
        })

        // 5. Handle Navigation / First Run
        val appPrefs = getSharedPreferences("AppPrefs", MODE_PRIVATE)
        val isFirstRun = appPrefs.getBoolean("isFirstRun", true)

        if (isFirstRun) {
            viewPager.post { viewPager.setCurrentItem(0, false) }
            showNavigationGuide()
            appPrefs.edit().putBoolean("isFirstRun", false).apply()
        } else {
            viewPager.post { viewPager.setCurrentItem(1, false) }
        }

        // Replace both existing viewPager callbacks with this ONE:
        viewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                super.onPageSelected(position)

                val prefs = getSharedPreferences("Settings", MODE_PRIVATE)
                val isAutoMode = prefs.getBoolean("AutoMode", false)

                if (position < 2) {
                    // STOP speech only when moving to Settings or Panchanga
                    tts?.stop()
                    updateHighlight(-1, -1)
                } else if (isAutoMode) {
                    // Only trigger auto-read if AutoMode is enabled
                    tts?.stop()
                    viewPager.postDelayed({
                        startAutoReadCurrentPage()
                    }, 600)
                }
                // Notice: No 'else { tts?.stop() }' here!
                // This allows manual button clicks to keep playing on pages >= 2.
            }
        })
    }


    private fun updateHighlight(start: Int, end: Int) {
        val recyclerView = viewPager.getChildAt(0) as? RecyclerView
        val holder = recyclerView?.findViewHolderForAdapterPosition(viewPager.currentItem)

        // Check if the current page has a TextView (Static or Panchanga)
        val textView = when (holder) {
            is StaticViewHolder -> holder.textView
            // If you want to highlight Panchanga, you'd need a specific TextView reference here
            else -> null
        } ?: return

        val fullText = textView.text.toString()
        val spannable = SpannableString(fullText)

        if (start != -1 && end != -1 && start < end && end <= fullText.length) {
            // Apply highlight color (yellow with some transparency)
            spannable.setSpan(
                BackgroundColorSpan(android.graphics.Color.parseColor("#80FFEB3B")),
                start,
                end,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }

        textView.text = spannable
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val lang = if (getCurrentLang() == "kn") Locale("kn", "IN") else Locale.US
            val result = tts?.setLanguage(lang)

            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                Log.e("TTS", "The Language is not supported!")
            } else {
                setupTTSListener()
                // Force refresh of the settings page so the voice spinner populates
                window.decorView.postDelayed({
                    viewPager.adapter?.notifyItemChanged(0)
                }, 1000)
            }

            checkForPlayStoreUpdate()
        } else {
            Log.e("TTS", "Initialization failed")
        }
    }



    // Inside MainActivity class
    fun getSpeechParams(): Pair<Float, Float> {
        val prefs = getSharedPreferences("Settings", MODE_PRIVATE)
        val speed = prefs.getInt("TTS_Speed", 10) / 10f
        val pitch = prefs.getInt("TTS_Pitch", 10) / 10f
        return Pair(speed, pitch)
    }

    fun speakText(text: String) {
        if (text.isEmpty() || tts == null) {
            Log.d("TTS", "TTS is not initialized or text is empty.")
                return}

        val utteranceId = "VedicSpeech_${System.currentTimeMillis()}"
        val params = Bundle()
        params.putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)

        // 1. Apply speed/pitch
        val (speed, pitch) = getSpeechParams()
        tts?.setSpeechRate(speed)
        tts?.setPitch(pitch)

        // 2. Set the language correctly
        val langCode = getCurrentLang()
        val locale = if (langCode == "kn") Locale("kn", "IN") else Locale.US

        val result = tts?.setLanguage(locale)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            Log.e("TTS", "Language $langCode is not supported on this device.")
            return
        }

        // 3. Speak using QUEUE_FLUSH (stops previous speech and starts this one)
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
    }

    // Add this function to be called from the LanguageViewHolder
    fun updateTTSSettings(speed: Int, pitch: Int) {
        val prefs = getSharedPreferences("Settings", MODE_PRIVATE)
        prefs.edit().putInt("TTS_Speed", speed).putInt("TTS_Pitch", pitch).apply()
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }

    fun showNavigationGuide() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_guide, null)
        val builder = AlertDialog.Builder(this)
        builder.setView(dialogView)
        val dialog = builder.create()
        dialogView.findViewById<Button>(R.id.btnGotIt).setOnClickListener { dialog.dismiss() }
        dialog.show()
    }

    fun getCurrentLang(): String {
        return getSharedPreferences("Settings", MODE_PRIVATE).getString("Language", "en") ?: "en"
    }

    fun updateLocale(langCode: String) {
        val prefs = getSharedPreferences("Settings", MODE_PRIVATE)
        prefs.edit().putString("Language", langCode).apply()

        // Restart the activity to apply strings across the whole app
        recreate()
    }

    override fun attachBaseContext(newBase: Context) {
        val prefs = newBase.getSharedPreferences("Settings", MODE_PRIVATE)
        val lang = prefs.getString("Language", "en") ?: "en"

        val locale = java.util.Locale(lang)
        java.util.Locale.setDefault(locale)

        val config = android.content.res.Configuration(newBase.resources.configuration)
        config.setLocale(locale)

        // This forces the Activity to use the selected language for everything
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }
}


class StaticViewHolder(view: View) : RecyclerView.ViewHolder(view) {
    val textView: TextView = view.findViewById(R.id.staticTextView)
    val btnSpeak: ImageButton = view.findViewById(R.id.btnSpeak)

    fun bind(text: String, activity: MainActivity) {
        textView.text = text
        btnSpeak.setOnClickListener {
            activity.tts?.stop()
            activity.speakText(textView.text.toString())
        }
    }

    fun loadStaticText(resId: Int) {
        // Use itemView instead of view
        itemView.findViewById<TextView>(R.id.staticTextView).text = itemView.context.getString(resId)
    }
}

class PanchangaPagerAdapter(private val onLanguageSelected: (String) -> Unit) :
    RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private val staticPages = listOf(
        R.string.p1, R.string.p2, R.string.p3, R.string.p4, R.string.p5,
        R.string.p6, R.string.p7, R.string.p8, R.string.p9, R.string.p10,
        R.string.p11, R.string.p12, R.string.p13, R.string.p14, R.string.p15,
        R.string.p16, R.string.p17, R.string.p18, R.string.p19
    )

    // Store the last known panchanga strings for p6
    private var panchangaMap = mutableMapOf<String, String>()

    private var localizedCtx: Context? = null
    private val TYPE_LANGUAGE = 0
    private val TYPE_PANCHANGA = 1
    private val TYPE_STATIC = 2

    override fun getItemViewType(position: Int): Int = when (position) {
        0 -> TYPE_LANGUAGE
        1 -> TYPE_PANCHANGA
        else -> TYPE_STATIC
    }

    override fun getItemCount(): Int = 2 + staticPages.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_LANGUAGE -> LanguageViewHolder(
                inflater.inflate(
                    R.layout.layout_page_language,
                    parent,
                    false
                )
            )

            TYPE_PANCHANGA -> PanchangaViewHolder(
                inflater.inflate(
                    R.layout.layout_page_panchanga,
                    parent,
                    false
                )
            )

            else -> StaticViewHolder(inflater.inflate(R.layout.layout_page_static, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        // 1. Safe Context Access
        val context = holder.itemView.context
        val activity = context as MainActivity

        when (holder) {
            is LanguageViewHolder -> {
                // Simplified setup call
                holder.bind(activity) { selectedCode ->
                    activity.updateLocale(selectedCode)
                }
            }

            is PanchangaViewHolder -> {
                holder.onDataScraped = { data ->
                    panchangaMap = data.toMutableMap()

                    // 3. Safe Notify: Only update if not currently scrolling/scrolling
                    activity.viewPager.post {
                        val recyclerView = activity.viewPager.getChildAt(0) as? RecyclerView
                        if (recyclerView != null && !recyclerView.isComputingLayout) {
                            notifyItemChanged(6)
                        }
                    }
                }
                holder.startScraping()
            }

            is StaticViewHolder -> {
                val pageIndex = position - 2
                if (pageIndex < 0 || pageIndex >= staticPages.size) return

                val resId = staticPages[pageIndex]
                val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)

                // Determine the text based on the resource ID
                val finalBodyText = when (resId) {
                    R.string.p9 -> {
                        val (v1, v2, v3, v4) = if (hour in 4..10) {
                            listOf(
                                R.string.suryashcha,
                                R.string.yadrathriya,
                                R.string.raathristhadavaLumpaTu,
                                R.string.suryo
                            )
                        } else if (hour in 11..15) {
                            listOf(
                                R.string.aapah,
                                R.string.yadahna,
                                R.string.ahasthadavaLumpaTu,
                                R.string.aapah
                            )
                        } else {
                            listOf(
                                R.string.agnishcha,
                                R.string.yadahna,
                                R.string.ahasthadavaLumpaTu,
                                R.string.sathye
                            )
                        }
                        context.getString(
                            resId,
                            context.getString(v1),
                            context.getString(v2),
                            context.getString(v3),
                            context.getString(v4)
                        )
                    }

                    R.string.p10 -> {
                        val deityRes =
                            if (hour in 4..15) R.string.bhaskaraya else R.string.savithrai
                        context.getString(resId, context.getString(deityRes))
                    }

                    R.string.p7 -> {
                        val timeLabel =
                            context.getString(if (hour in 4..15) R.string.prathaha else R.string.saayam)
                        try {
                            String.format(
                                context.getString(R.string.p7),
                                panchangaMap["Shaka Samvat"] ?: "...",
                                panchangaMap["Drik Ayana"] ?: "...",
                                panchangaMap["Drik Ritu"] ?: "...",
                                panchangaMap["Chandramasa"] ?: "...",
                                panchangaMap["Paksha"] ?: "...",
                                panchangaMap["Tithi"] ?: "...",
                                panchangaMap["Weekday"] ?: "...",
                                timeLabel
                            )
                        } catch (e: Exception) {
                            context.getString(R.string.p7)
                        }
                    }

                    else -> context.getString(resId)
                }

                // CRITICAL FIX: Set text AND call bind for EVERY static page
                holder.textView.text = finalBodyText
                holder.bind(finalBodyText, activity)
            }
        }
    }
}

    // --- ViewHolders ---

    class LanguageViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val spinner: Spinner = view.findViewById(R.id.spinner_language_page)
        private val seekSpeed: SeekBar = view.findViewById(R.id.seekSpeed)
        private val seekPitch: SeekBar = view.findViewById(R.id.seekPitch)
        private val switchAutoMode: SwitchMaterial = view.findViewById(R.id.switchAutoMode)
        private val voiceSpinner: Spinner = view.findViewById(R.id.spinner_voice_selection)
        private val voiceLabel: TextView = view.findViewById(R.id.tvSelectVoiceLabel)

        // Updated bind to call setup correctly
        fun bind(activity: MainActivity, onLanguageSelected: (String) -> Unit) {
            val currentLang = activity.getCurrentLang()

            // Call setup and pass the callback through
            setup(currentLang, onLanguageSelected)

            val prefs = activity.getSharedPreferences("Settings", Context.MODE_PRIVATE)

            // Auto Mode Switch
            switchAutoMode.isChecked = prefs.getBoolean("AutoMode", false)
            switchAutoMode.setOnCheckedChangeListener { _, isChecked ->
                prefs.edit().putBoolean("AutoMode", isChecked).apply()
                if (isChecked && activity.viewPager.currentItem >= 2) {
                    activity.startAutoReadCurrentPage()
                }
            }

            // Seekbar Settings
            seekSpeed.progress = prefs.getInt("TTS_Speed", 10)
            seekPitch.progress = prefs.getInt("TTS_Pitch", 10)
            val listener = object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, f: Boolean) {
                    if (f) activity.updateTTSSettings(seekSpeed.progress, seekPitch.progress)
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            }
            seekSpeed.setOnSeekBarChangeListener(listener)
            seekPitch.setOnSeekBarChangeListener(listener)
        }

        fun setup(currentLang: String, onLanguageSelected: (String) -> Unit) {
            val context = itemView.context
            val activity = context as MainActivity

            // 1. Language Spinner
            val languages = listOf("English" to "en", "ಕನ್ನಡ" to "kn")
            val items = languages.map {
                if (it.second == "en") context.getString(R.string.lang_english)
                else context.getString(R.string.lang_kannada)
            }

            spinner.adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, items)

            // Use 'false' in setSelection to prevent immediate trigger on first load
            spinner.setSelection(if (currentLang == "kn") 1 else 0, false)

            spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p0: AdapterView<*>?, p1: View?, pos: Int, p3: Long) {
                    val selectedCode = languages[pos].second
                    // ONLY trigger if the language actually changed
                    if (selectedCode != currentLang) {
                        onLanguageSelected(selectedCode)
                    }
                }
                override fun onNothingSelected(p0: AdapterView<*>?) {}
            }

            // 2. Voice Logic
            val tts = activity.tts
            val availableVoices = tts?.voices?.filter { voice ->
                val target = if (currentLang == "kn") "kn" else "en"
                voice.locale.language.startsWith(target)
            }?.sortedBy { it.name } ?: emptyList()

            if (availableVoices.isEmpty())
            {
                val loadingList = listOf(context.getString(R.string.loading_voices))
                val adapter = ArrayAdapter(context, android.R.layout.simple_spinner_item, loadingList)
                adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)

                voiceSpinner.adapter = adapter
                voiceSpinner.isEnabled = false // Prevent clicking while loading
                voiceLabel.alpha = 0.5f        // Make it look "disabled"

            }
            else
            {
                voiceSpinner.isEnabled = true
                voiceLabel.alpha = 1.0f
                val voiceNames = availableVoices.mapIndexed { index, voice ->
                    val gender = if (voice.name.contains("female", true)) "Female" else "Male"
                    "Vedic ${index + 1} ($gender)"
                }
                voiceSpinner.adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, voiceNames)
                voiceLabel.visibility = View.VISIBLE
                voiceSpinner.visibility = View.VISIBLE

                val prefs = context.getSharedPreferences("Settings", Context.MODE_PRIVATE)
                val savedVoice = prefs.getString("TTS_Voice_Name", "")
                val idx = availableVoices.indexOfFirst { it.name == savedVoice }
                if (idx != -1) voiceSpinner.setSelection(idx)

                voiceSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(p0: AdapterView<*>?, p1: View?, pos: Int, p3: Long) {
                        val voice = availableVoices[pos]
                        prefs.edit().putString("TTS_Voice_Name", voice.name).apply()
                        activity.tts?.voice = voice
                    }
                    override fun onNothingSelected(p0: AdapterView<*>?) {}
                }
            }
//            else {
//                // FIX for count error: Hide if no voices found
//                voiceLabel.visibility = View.GONE
//                voiceSpinner.visibility = View.GONE
//            }
        }
    }



    class PanchangaViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val webView: WebView = view.findViewById(R.id.webView)
        private val progressBar: ProgressBar = view.findViewById(R.id.progressBar)
        private var isDataLoaded = 0
        private var cachedJson: JSONObject? = null
        private var localizedCtx: Context = view.context // Initial default

        // NEW FLAG: To prevent scraping when the moon image is being displayed
        private var isDisplayingMoon = false

        private val btnHelp: ImageButton = view.findViewById(R.id.btnHelp) // Add this line
        // ... your other views (samvatsara, ayana, etc.)

        init {
            // Set the listener here so it's ready as soon as the page is created
            btnHelp.setOnClickListener {
                // We need to call showNavigationGuide() which is in MainActivity
                (view.context as? MainActivity)?.showNavigationGuide()
            }
        }

        var onDataScraped: ((Map<String, String>) -> Unit)? = null
        private val scrapedValues = mutableMapOf<String, String>()


        fun startScraping() {
            val activity = itemView.context as? MainActivity
            // If data is already there, just update UI and don't reload
            if (cachedJson != null) {
                // IMPORTANT: Re-enable swipe if we are using cached data
                activity?.viewPager?.isUserInputEnabled = true
                updateUI(cachedJson!!)
                return
            }

            webView.setBackgroundColor(android.graphics.Color.parseColor("#E6CF9B"))

            webView.post {
                progressBar.visibility = View.VISIBLE
                // SAFE SWIPE DISABLE: Only if activity is still valid
                activity?.let {
                    if (!it.isFinishing && !it.isDestroyed) {
                        it.viewPager.isUserInputEnabled = false
                    }
                }
                isDisplayingMoon = false // Reset flag for new scrape
                webView.settings.javaScriptEnabled = true
                webView.settings.domStorageEnabled = true

                webView.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        if (!isDisplayingMoon) {
                            Log.d("Panchanga", "Scraping data...")
                            scrapeData()
                        }
                    }
                }
                webView.loadUrl("https://www.drikpanchang.com/panchang/day-panchang.html")
            }
        }

        private fun scrapeData() {
            val js = """
                    (function() {
                        var data = {};
                        // 1. Extract text panchanga values
                        var targets = ["Shaka Samvat", "Drik Ayana", "Drik Ritu", "Chandramasa", "Paksha", "Tithi", "Weekday"];
                        Array.from(document.querySelectorAll('[class^="dpTableCell"]')).forEach((node, idx, nodes) => {
                            var text = node.textContent.trim();
                            if (targets.includes(text)) {
                                if (idx + 1 < nodes.length) { data[text] = nodes[idx + 1].textContent.trim(); }
                            }
                        });
                        
                        // 2. Extract Moon Image Source
                        var moonImg = document.querySelector('div.dpPHeaderImage img');
                        if (moonImg) {
                            data["moon_src"] = moonImg.getAttribute('src');
                        }
                        
                        return JSON.stringify(data);
                    })();
                    """.trimIndent()

            webView.evaluateJavascript(js) { result ->
                try {
                    val cleanJson = result.removeSurrounding("\"").replace("\\\"", "\"")
                    if (cleanJson == "null" || cleanJson.isEmpty()) return@evaluateJavascript

                    cachedJson = JSONObject(cleanJson)
                    updateUI(cachedJson!!)
                } catch (e: Exception) {
                    Log.e("ScrapeError", "${e.message}")
                }
            }
        }

        private fun updateUI(json: JSONObject) {

            Log.d("Panchanga", "Trying to find the key values in $json")
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val cleanedValue = json.getString(key).replace(Regex("\\d"), "")
                    .replace(Regex("[^\\x00-\\x7F]"), "").trim().lowercase().split(Regex("\\s+"))[0]
                val translated = getLocalizedString(itemView.context, cleanedValue)

                Log.d("Panchanga", "Translated: $translated")


                // Store for the callback
                scrapedValues[key] = translated

                // Use a more robust way to find the view
                val textViewId = when (key) {
                    "Shaka Samvat" -> R.id.samvatsara
                    "Drik Ayana" -> R.id.ayana
                    "Drik Ritu" -> R.id.ritu
                    "Chandramasa" -> R.id.maasa
                    "Paksha" -> R.id.paksha
                    "Tithi" -> R.id.thiti
                    "Weekday" -> R.id.vara
                    else -> null
                }

                textViewId?.let { id ->
                    itemView.findViewById<TextView>(id).text = translated
                }
            }
            // Inside PanchangaViewHolder.updateUI
            onDataScraped?.invoke(scrapedValues.toMap()) // .toMap() sends a read-only snapshot

            if (json.has("moon_src")) {
                val relativeSrc = json.getString("moon_src")
                val fullUrl = "https://www.drikpanchang.com$relativeSrc"

                webView.post {

                    // 1. Set the flag immediately to stop the scraper loop
                    isDisplayingMoon = true

                    // 2. Set a new WebViewClient to listen for the moon image load
                    webView.webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            // 3. ONLY make it visible when the page is fully loaded
                            progressBar.visibility = View.GONE
                            webView.visibility = View.VISIBLE        // SAFE RE-ENABLE
                            val activity = itemView.context as? MainActivity
                            activity?.let { act ->
                                act.runOnUiThread {
                                    if (!act.isFinishing && !act.isDestroyed) {
                                        act.viewPager.isUserInputEnabled = true
                                    }
                                }
                            }
                        }
                    }

                    // 4. Set the exact background color to match your parchment theme
                    webView.setBackgroundColor(android.graphics.Color.parseColor("#F2E0B9"))

                    val html = """
                                <html><head><style>
                                body { margin:0; padding:0; display:flex; justify-content:center; align-items:center; height:100vh; background-color: #F2E0B9; }
                                img { max-width:100%; height:auto; }
                                </style></head><body><img src="$fullUrl"></body></html>
                            """.trimIndent()
                    webView.loadDataWithBaseURL(
                        "https://www.drikpanchang.com",
                        html,
                        "text/html",
                        "UTF-8",
                        null
                    )
                }
            } else {
                // If no moon image, hide progress and re-enable swipe immediately
                progressBar.visibility = View.GONE
                val activity = itemView.context as? MainActivity
                activity?.runOnUiThread {
                    // 'activity' is checked via the ?. null-safe call above,
                    // so we only need to check if it's finishing.
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        activity.viewPager.isUserInputEnabled = true
                    }
                }
            }
        }

        private fun getLocalizedString(context: Context, value: String): String {
            val resId = when {
                // Samvatsaras (60 names)
                value.contains("shaka") -> R.string.shukla_sam
                value == "prabhava" -> R.string.prabhava
                value == "vibhava" -> R.string.vibhava
                value == "shukla" -> R.string.shukla_sam
                value == "pramoda" -> R.string.pramoda
                value == "prajapathi" -> R.string.prajapathi
                value == "angira" -> R.string.angira
                value == "shrimukha" -> R.string.shrimukha
                value == "bhava" -> R.string.bhava
                value == "yuva" -> R.string.yuva
                value == "dhata" -> R.string.dhata
                value == "ishvara" -> R.string.ishvara
                value == "bahudhanya" -> R.string.bahudhanya
                value == "pramathi" -> R.string.pramathi
                value == "vikrama" -> R.string.vikrama
                value == "vishu" -> R.string.vishu
                value == "chitrabanu" -> R.string.chitrabanu
                value == "svabanu" -> R.string.svabanu
                value == "tarana" -> R.string.tarana
                value == "parthiva" -> R.string.parthiva
                value == "vyaya" -> R.string.vyaya
                value == "sarvajitu" -> R.string.sarvajitu
                value == "sarvadhari" -> R.string.sarvadhari
                value == "virodhi" -> R.string.virodhi
                value == "vikruti" -> R.string.vikruti
                value == "khara" -> R.string.khara
                value == "nandana" -> R.string.nandana
                value == "vijaya" -> R.string.vijaya
                value == "jaya" -> R.string.jaya
                value == "manmatha" -> R.string.manmatha
                value == "durmukhi" -> R.string.durmukhi
                value == "hevilambi" -> R.string.hevilambi
                value == "vilambi" -> R.string.vilambi
                value == "vikari" -> R.string.vikari
                value == "sharvari" -> R.string.sharvari
                value == "plava" -> R.string.plava
                value == "shubhakrutu" -> R.string.shubhakrutu
                value == "shobhakrutu" -> R.string.shobhakrutu
                value == "krodhi" -> R.string.krodhi
                value == "vishwavasu" -> R.string.vishwavasu
                value == "parabhava" -> R.string.parabhava
                value == "pramadi" -> R.string.pramadi
                value == "ananda" -> R.string.ananda
                value == "rakshasa" -> R.string.rakshasa
                value == "nala" -> R.string.nala
                value == "pingala" -> R.string.pingala
                value == "kalayukti" -> R.string.kalayukti
                value == "siddharthi" -> R.string.siddharthi
                value == "roudri" -> R.string.roudri
                value == "durmati" -> R.string.durmati
                value == "dundubhi" -> R.string.dundubhi
                value == "rudhirodgari" -> R.string.rudhirodgari
                value == "raktakshi" -> R.string.raktakshi
                value == "krodhana" -> R.string.krodhana
                value == "akshaya" -> R.string.akshaya

                // Ayana, Ritu, Paksha, Vara, Tithi, Maasa
                value.contains("uttara") -> R.string.uttarayana
                value.contains("dakshina") -> R.string.dakshinayana
                value == "vasant" -> R.string.vasant
                value == "grishma" -> R.string.grishma
                value == "varsha" -> R.string.varsha
                value == "sharad" -> R.string.sharad
                value == "hemanta" -> R.string.hemanta
                value == "shishira" -> R.string.shishira
                value == "chaitra" -> R.string.chaitra
                value.contains("vaishakha") -> R.string.vaishakha
                value.contains("jyeshtha") -> R.string.jyeshtha
                value.contains("ashada") -> R.string.ashadha
                value == "shravana" -> R.string.shravana
                value == "bhadrapada" -> R.string.bhadrapada
                value.contains("ashwa") -> R.string.ashwayuja
                value == "kartika" -> R.string.kartika
                value.contains("margashir") -> R.string.margashirsha
                value.contains("pushya") || value.contains("pausha") -> R.string.pushya
                value == "magha" -> R.string.magha
                value == "phalguna" -> R.string.phalguna
                value == "shukla" -> R.string.shukla
                value == "krishna" -> R.string.krishna
                value == "sunday" || value.contains("raviwara") -> R.string.raviwara
                value == "monday" || value.contains("somawara") -> R.string.somawara
                value == "tuesday" || value.contains("mangalawara") -> R.string.mangalawara
                value == "wednesday" || value.contains("budhawara") -> R.string.bhudawara
                value == "thursday" || value.contains("guruwara") -> R.string.guruwara
                value == "friday" || value.contains("shukrawara") -> R.string.shukrawara
                value == "saturday" || value.contains("shaniwara") -> R.string.shaniwara
                value == "padya" || value == "prathama" -> R.string.padya
                value == "bidige" || value == "dwitiya" -> R.string.bidige
                value == "tadige" || value == "tritiya" -> R.string.tadige
                value.contains("chaturthi") -> R.string.chaturthi
                value == "panchami" -> R.string.panchami
                value == "shashthi" -> R.string.shashti
                value == "saptami" -> R.string.saptami
                value == "ashtami" -> R.string.ashtami
                value == "navami" -> R.string.navami
                value == "dashami" -> R.string.dashami
                value == "ekadashi" -> R.string.ekadashi
                value == "dwadashi" -> R.string.dwadashi
                value == "trayodashi" -> R.string.trayodashi
                value == "chaturdashi" -> R.string.chaturdashi
                value == "amavasya" -> R.string.amavasya
                value == "purnima" || value == "hunnime" -> R.string.purnima

                else -> -1
            }
            return if (resId != -1) context.getString(resId) else value
        }
    }