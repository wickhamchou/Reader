package com.wh.reader

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wh.reader.core.designsystem.ReaderTheme
import com.wh.reader.navigation.ReaderApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as ReaderApplication
        setContent {
            val settings by app.settings.state.collectAsStateWithLifecycle()
            ReaderTheme(settings ?: return@setContent) {
                ReaderApp(app)
            }
        }
    }

    override fun onStop() {
        (application as ReaderApplication).reading.flush()
        super.onStop()
    }
}
