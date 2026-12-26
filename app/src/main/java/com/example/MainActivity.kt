package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.MainViewModel
import com.example.ui.NewTubeVotApp
import com.example.ui.theme.NewTubeVotTheme
import com.example.util.YouTubeUrlParser

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private var incomingVideoId by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        incomingVideoId = extractSharedVideoId(intent)

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            NewTubeVotTheme(darkTheme = settings.darkTheme) {
                NewTubeVotApp(
                    viewModel = viewModel,
                    incomingVideoId = incomingVideoId,
                    onConsumeIncomingVideo = { incomingVideoId = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractSharedVideoId(intent)?.let { id ->
            incomingVideoId = id
        }
    }

    private fun extractSharedVideoId(intent: Intent?): String? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
                ?.let(YouTubeUrlParser::extractVideoId)
            Intent.ACTION_VIEW -> intent.dataString
                ?.let(YouTubeUrlParser::extractVideoId)
            else -> null
        }
    }
}
