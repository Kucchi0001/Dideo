package io.github.kucchi0001.dideo

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.kucchi0001.dideo.ui.DideoRoot
import io.github.kucchi0001.dideo.ui.theme.DideoTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            DideoTheme {
                DideoRoot()
            }
        }
    }
}
