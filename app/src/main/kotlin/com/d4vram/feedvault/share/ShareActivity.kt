package com.d4vram.feedvault.share

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.d4vram.feedvault.FeedVaultApp
import com.d4vram.feedvault.R
import com.d4vram.feedvault.save.SaveOutcome
import kotlinx.coroutines.launch

/**
 * Recibe «Compartir → FeedVault». Transparente y sin pantalla: guarda, avisa con un toast y se cierra,
 * para que el usuario siga en la app de la que venía. La extracción sigue en ExtractWorker.
 */
class ShareActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        val repository = (application as FeedVaultApp).container.saveRepository
        lifecycleScope.launch {
            val message = when (repository.save(text)) {
                SaveOutcome.NoUrl -> R.string.share_no_link
                is SaveOutcome.AlreadySaved -> R.string.share_already_saved
                is SaveOutcome.Enqueued -> R.string.share_saving
            }
            Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
            finish()
        }
    }
}
