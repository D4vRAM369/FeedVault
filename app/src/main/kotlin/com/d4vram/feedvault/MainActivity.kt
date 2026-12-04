package com.d4vram.feedvault

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.d4vram.feedvault.ui.debug.SavedListScreen
import com.d4vram.feedvault.ui.theme.FeedVaultTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as FeedVaultApp).container
        setContent {
            FeedVaultTheme {
                val posts by container.postDao.observeAllWithMedia().collectAsStateWithLifecycle(emptyList())
                val scope = rememberCoroutineScope()
                Scaffold(Modifier.fillMaxSize()) { padding ->
                    SavedListScreen(posts, onRetry = { scope.launch { container.saveRepository.retry(it) } }, contentPadding = padding)
                }
            }
        }
    }
}
