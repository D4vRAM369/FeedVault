package com.d4vram.feedvault

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.d4vram.feedvault.ui.FeedVaultRoot
import com.d4vram.feedvault.ui.theme.FeedVaultTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as FeedVaultApp).container
        setContent {
            FeedVaultTheme {
                FeedVaultRoot(container)
            }
        }
    }
}
