package com.mazan.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.IntentCompat
import kotlinx.coroutines.flow.MutableStateFlow
import com.mazan.app.ui.MazanRoot

class MainActivity : AppCompatActivity() {
    /** Route requested by a notification or a share intent. */
    val pendingRoute = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        setContent { MazanRoot(pendingRoute) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        val container = (application as MazanApp).container
        when (intent.action) {
            Intent.ACTION_SEND -> {
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let {
                    container.pendingImports.value = listOf(it)
                    pendingRoute.value = "import"
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.takeIf { it.isNotEmpty() }?.let {
                    container.pendingImports.value = it.take(com.mazan.app.ui.importer.ImportViewModel.MAX_FILES)
                    pendingRoute.value = "import"
                }
            }
            Intent.ACTION_VIEW -> intent.data?.takeIf { it.scheme == "content" }?.let {
                container.pendingImports.value = listOf(it)
                pendingRoute.value = "import"
            }
        }
        intent.getStringExtra(EXTRA_ROUTE)?.let { pendingRoute.value = it }
    }

    companion object {
        const val EXTRA_ROUTE = "route"
    }
}
