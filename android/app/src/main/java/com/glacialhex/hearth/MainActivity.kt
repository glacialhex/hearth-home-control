package com.glacialhex.hearth

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.glacialhex.hearth.ui.HearthTheme
import com.glacialhex.hearth.ui.RootScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as HearthApp
        app.connector.resume()
        setContent {
            HearthTheme { RootScreen(app) }
        }
    }
}
