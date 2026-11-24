package com.community.portal.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

private val palette = lightColorScheme(
    primary = Color(0xFF24566F),
    background = Color(0xFFF4F6F8),
    surface = Color.White,
    onSurface = Color(0xFF17232E),
    onSurfaceVariant = Color(0xFF526371),
    outlineVariant = Color(0xFFD9E1E8)
)

class MainActivity : ComponentActivity() {
    private var resume by mutableIntStateOf(0)

    override fun onResume() {
        super.onResume()
        resume++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // ADB can override the endpoint for a debug installation without rebuilding.
        val override = if (BuildConfig.DEBUG) intent.getStringExtra("portal_endpoint") else null
        setContent {
            MaterialTheme(colorScheme = palette) {
                val endpoint = override ?: BuildConfig.BASE_URL
                val api = remember(endpoint) { AccountApi(applicationContext, endpoint) }
                var checking by remember { mutableStateOf(false) }
                androidx.activity.compose.BackHandler(checking) { checking = false }
                if (checking) {
                    ConnectionScreen(endpoint)
                } else {
                    AccountScreen(api, resume) { checking = true }
                }
            }
        }
    }
}

private enum class Connection(val label: Int) {
    Checking(R.string.checking), Ready(R.string.connected), Failed(R.string.failed),
    Unconfigured(R.string.unconfigured)
}

@Composable
private fun ConnectionScreen(endpoint: String) {
    var attempt by remember { mutableIntStateOf(0) }
    var status by remember(endpoint) { mutableStateOf(Connection.Checking) }
    LaunchedEffect(endpoint, attempt) {
        status = Connection.Checking
        status = if (endpoint.isBlank()) Connection.Unconfigured
            else if (checkHealth(endpoint)) Connection.Ready else Connection.Failed
    }
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(Modifier.widthIn(max = 520.dp).fillMaxWidth()) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(24.dp))
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(R.string.connection), style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (status == Connection.Checking) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(
                                stringResource(status.label),
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                color = if (status == Connection.Failed) MaterialTheme.colorScheme.error
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (BuildConfig.DEBUG && endpoint.isNotBlank()) {
                            Text(endpoint, style = MaterialTheme.typography.bodySmall)
                        }
                        Button(onClick = { attempt++ }, enabled = status != Connection.Checking) {
                            Text(stringResource(R.string.retry))
                        }
                    }
                }
            }
        }
    }
}

private suspend fun checkHealth(endpoint: String): Boolean = withContext(Dispatchers.IO) {
    try {
        val uri = URI.create(endpoint)
        if (uri.scheme != "https" && !(BuildConfig.DEBUG && uri.scheme == "http")) return@withContext false
        val connection = uri.resolve("/health").toURL().openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 4000
            connection.readTimeout = 4000
            connection.instanceFollowRedirects = false
            connection.responseCode == 200 && connection.inputStream.bufferedReader().use { reader ->
                val body = CharArray(32)
                var length = 0
                while (length < body.size) {
                    val read = reader.read(body, length, body.size - length)
                    if (read < 0) break
                    length += read
                }
                length < body.size && String(body, 0, length).trim() == "ready"
            }
        } finally {
            connection.disconnect()
        }
    } catch (_: IOException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    }
}
