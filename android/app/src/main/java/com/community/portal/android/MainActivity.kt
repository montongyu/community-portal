package com.community.portal.android

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

class MainActivity : ComponentActivity() {
    private var resume by mutableIntStateOf(0)

    override fun onResume() {
        super.onResume()
        resume++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val settings = getSharedPreferences("portal_settings", Context.MODE_PRIVATE)
        val debugOverride = if (BuildConfig.DEBUG) serverAddress(intent.getStringExtra("portal_endpoint").orEmpty()) else null
        val bundledEndpoint = serverAddress(BuildConfig.BASE_URL)
        if (debugOverride == null && BuildConfig.MIGRATE_SAVED_ENDPOINT && bundledEndpoint != null &&
            settings.getString("migratedEndpoint", null) != bundledEndpoint
        ) {
            settings.edit()
                .putString("endpoint", bundledEndpoint)
                .putString("migratedEndpoint", bundledEndpoint)
                .apply()
        }
        val initial = debugOverride ?: serverAddress(settings.getString("endpoint", "").orEmpty())
            ?: bundledEndpoint.orEmpty()
        val initialAppearance = PortalAppearance(
            mode = PortalDisplayMode.entries.firstOrNull { it.name == settings.getString("displayMode", "") }
                ?: PortalDisplayMode.System,
            hue = settings.getInt("themeHue", -1).takeIf { it in 0..360 },
        )
        setContent {
            var appearance by remember { mutableStateOf(initialAppearance) }
            val systemDark = isSystemInDarkTheme()
            PortalTheme(dark = appearance.mode == PortalDisplayMode.Dark ||
                appearance.mode == PortalDisplayMode.System && systemDark, hue = appearance.hue) {
                var endpoint by rememberSaveable { mutableStateOf(initial) }
                var editing by rememberSaveable { mutableStateOf(initial.isEmpty()) }
                if (editing) {
                    val close = { editing = false }
                    BackHandler(endpoint.isNotEmpty(), onBack = close)
                    ConnectionScreen(
                        endpoint = endpoint,
                        onCancel = if (endpoint.isEmpty()) null else close,
                        onSave = { address ->
                            settings.edit().putString("endpoint", address).apply()
                            endpoint = address
                            editing = false
                        },
                    )
                } else {
                    key(endpoint) {
                        val api = remember { AccountApi(applicationContext, endpoint) }
                        AccountScreen(api, resume, appearance, onAppearanceChange = { next ->
                            if (appearance != next) {
                                appearance = next
                                settings.edit().putString("displayMode", next.mode.name)
                                    .putInt("themeHue", next.hue ?: -1).apply()
                            }
                        }) { editing = true }
                    }
                }
            }
        }
    }
}

private fun serverAddress(input: String): String? {
    val uri = runCatching { URI(input.trim()) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase() ?: return null
    val host = uri.host?.lowercase() ?: return null
    if (scheme != "https" && !(BuildConfig.DEBUG && scheme == "http")) return null
    if (uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null ||
        uri.rawPath !in listOf("", "/") || (uri.port != -1 && uri.port !in 1..65535)
    ) return null
    val port = if ((scheme == "https" && uri.port == 443) || (scheme == "http" && uri.port == 80)) -1 else uri.port
    return URI(scheme, null, host, port, null, null, null).toASCIIString()
}

@Composable
private fun ConnectionScreen(endpoint: String, onCancel: (() -> Unit)?, onSave: (String) -> Unit) {
    var draft by rememberSaveable(endpoint) { mutableStateOf(endpoint) }
    var checking by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(checking) {
        val address = checking ?: return@LaunchedEffect
        if (connectsToPortal(address)) onSave(address)
        else error = "无法连接社区平台。请检查地址、端口和网络。"
        checking = null
    }
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().imePadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 520.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (onCancel != null) PortalTopBar("后端设置", "返回", onCancel, checking != null)
                else Text("后端设置", style = MaterialTheme.typography.headlineMedium)
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(if (BuildConfig.DEBUG) "手机与电脑在同一网络时，请填写电脑的局域网地址和端口。"
                            else "请输入服务管理员提供的 HTTPS 地址。")
                        OutlinedTextField(
                            value = draft,
                            onValueChange = { draft = it; error = "" },
                            label = { Text("后端地址") },
                            placeholder = { Text(if (BuildConfig.DEBUG) "http://192.168.1.10:18090" else "https://example.com") },
                            enabled = checking == null,
                            singleLine = true,
                            isError = error.isNotEmpty(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        Button(
                            onClick = {
                                val address = serverAddress(draft)
                                if (address == null) error = if (BuildConfig.DEBUG)
                                    "请填写带 http:// 或 https:// 的服务器地址，可带端口。"
                                else "请填写有效的 HTTPS 服务器地址。"
                                else {
                                    error = ""
                                    checking = address
                                }
                            },
                            enabled = checking == null && draft.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(if (checking == null) "检测并保存" else "正在检测")
                        }
                    }
                }
            }
        }
    }
}

private suspend fun connectsToPortal(endpoint: String): Boolean = withContext(Dispatchers.IO) {
    fun get(path: String, matches: (HttpURLConnection) -> Boolean): Boolean {
        val connection = URI.create(endpoint).resolve(path).toURL().openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 4000
            connection.readTimeout = 4000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", if (path == "/health") "text/plain" else "application/json")
            return connection.responseCode == 200 && matches(connection)
        } finally {
            connection.disconnect()
        }
    }
    try {
        get("/health") { connection ->
            connection.inputStream.use { stream ->
                val buffer = ByteArray(32)
                var total = 0
                while (total < buffer.size) {
                    val read = stream.read(buffer, total, buffer.size - total)
                    if (read < 0) break
                    total += read
                }
                total < buffer.size && buffer.decodeToString(endIndex = total).trim() == "ready"
            }
        } && get("/api/mobile/v1/registration/options") {
            it.contentType?.startsWith("application/json", ignoreCase = true) == true
        }
    } catch (_: IOException) {
        false
    }
}
