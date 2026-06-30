package com.example.nightjournal.ui

import android.content.res.Resources
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.example.nightjournal.databinding.ActivityPrivacyPolicyBinding
import com.example.nightjournal.utils.ThemeManager

class PrivacyPolicyActivity : AppCompatActivity() {

    override fun getTheme(): Resources.Theme =
        super.getTheme().also {
            it.applyStyle(ThemeManager.getTheme(this).themeResId, true)
        }

    private lateinit var binding: ActivityPrivacyPolicyBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPrivacyPolicyBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.btnBack.setOnClickListener { finish() }
        binding.tvPrivacyContent.text = PRIVACY_POLICY
    }

    companion object {
        private val PRIVACY_POLICY = """
Privacy Policy for Night Journal

Last updated: June 2026

1. Overview

Night Journal is a private, offline-first journaling app. All your journal entries, voice recordings, and AI-generated content stay on your device. We do not collect, store, or transmit any personal data to external servers.

2. Data We Collect

We do not collect any data. The following information is stored locally on your device only:

• Journal entries (text, title, mood, tags, date)
• Voice recordings (.wav files stored in the app's private directory)
• AI transcriptions of voice recordings
• App settings and preferences (theme, AI model selection, prompts)
• Performance benchmark logs (inference timing, memory usage — device metrics only, never uploaded)

3. Microphone Access

The app requests microphone permission solely to record voice notes that you initiate. Recordings are processed entirely on-device using Google's Gemma AI model. No audio data is ever sent to any server.

4. Network Access

The app uses the internet only for:

• Downloading AI model files from HuggingFace (one-time, user-initiated)
• No other network requests are made

Your HuggingFace token, if provided, is stored in the app's private SharedPreferences and is only ever sent to huggingface.co for model file downloads. It is never sent anywhere else.

5. AI Processing

All AI features — mood detection, transcription, event extraction, weekly recap — run entirely on your device using on-device models. Your journal content is never sent to any AI service or cloud provider.

6. Data Sharing

We do not share any data with third parties. The app has no analytics, no crash reporting services, no advertising SDKs, and no third-party tracking of any kind.

7. Data Export

You can export all your journal entries as a CSV file at any time from the More screen. This export is initiated by you and saved to a location of your choosing on your device.

8. Data Deletion

Deleting the app removes all locally stored data including entries, voice recordings, and settings. Individual entries can be deleted from within the app.

9. Children's Privacy

Night Journal does not knowingly collect any information from anyone. Since no data leaves your device, there is no age-related data concern.

10. Changes to This Policy

If we update this privacy policy, the updated version will be included in the next app update. Continued use of the app after an update constitutes acceptance of the revised policy.

11. Contact

If you have any questions about this privacy policy, please open an issue on the project's GitHub repository.
        """.trimIndent()
    }
}
