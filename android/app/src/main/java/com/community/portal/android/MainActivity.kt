package com.community.portal.android

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

class MainActivity : ComponentActivity() {
    private var resume by mutableIntStateOf(0)
    private var pendingOpenMessages by mutableStateOf(false)
    private var pendingMessageId by mutableLongStateOf(0L)

    override fun onResume() {
        super.onResume()
        resume++
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
    }

    private fun handleNotificationIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_MESSAGES, false) == true) {
            pendingMessageId = intent.getLongExtra(EXTRA_MESSAGE_ID, 0L)
            pendingOpenMessages = true
            intent.removeExtra(EXTRA_OPEN_MESSAGES)
            intent.removeExtra(EXTRA_MESSAGE_ID)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleNotificationIntent(intent)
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
        val savedFont = PortalFontStyle.entries.firstOrNull { it.name == settings.getString("fontStyle", "") }
            ?: PortalFontStyle.Sans
        val savedBgPath = settings.getString("bgPath", "").orEmpty().takeIf { File(it).isFile }.orEmpty()
        val savedBgOpacity = settings.getInt("bgOpacity", 32).coerceIn(15, 75)
        val savedElderMode = settings.getBoolean("elderMode", false)
        val initialAppearance = PortalAppearance(
            mode = PortalDisplayMode.entries.firstOrNull { it.name == settings.getString("displayMode", "") }
                ?: PortalDisplayMode.System,
            hue = settings.getInt("themeHue", -1).takeIf { it in 0..360 || it == PORTAL_HUE_INK },
            fontStyle = savedFont,
            backgroundPath = savedBgPath,
            backgroundOpacity = savedBgOpacity,
            elderMode = savedElderMode,
        )
        setContent {
            val scope = rememberCoroutineScope()
            var appearance by remember { mutableStateOf(initialAppearance) }
            var wallpaperBitmap by remember { mutableStateOf<Bitmap?>(null) }

            fun persistAppearance(next: PortalAppearance) {
                if (appearance == next) return
                appearance = next
                settings.edit()
                    .putString("displayMode", next.mode.name)
                    .putInt("themeHue", next.hue ?: -1)
                    .putString("fontStyle", next.fontStyle.name)
                    .putString("bgPath", next.backgroundPath)
                    .putInt("bgOpacity", next.backgroundOpacity)
                    .putBoolean("elderMode", next.elderMode)
                    .apply()
            }

            LaunchedEffect(appearance.backgroundPath) {
                val path = appearance.backgroundPath
                wallpaperBitmap = if (path.isBlank()) {
                    null
                } else {
                    withContext(Dispatchers.IO) {
                        runCatching { BitmapFactory.decodeFile(path) }.getOrNull()
                    }
                }
            }

            val wallpaperPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
                if (uri != null) {
                    scope.launch {
                        val saved = saveCompressedWallpaper(this@MainActivity, uri)
                        if (saved != null) {
                            persistAppearance(appearance.copy(backgroundPath = saved))
                        }
                    }
                }
            }

            val systemDark = isSystemInDarkTheme()
            val isDark = appearance.mode == PortalDisplayMode.Dark ||
                (appearance.mode == PortalDisplayMode.System && systemDark)
            PortalTheme(
                dark = isDark,
                hue = appearance.hue,
                fontStyle = appearance.fontStyle,
                hasBackground = wallpaperBitmap != null,
                elderMode = appearance.elderMode,
            ) {
                var endpoint by rememberSaveable { mutableStateOf(initial) }
                var editing by rememberSaveable { mutableStateOf(initial.isEmpty()) }
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    wallpaperBitmap?.let { bmp ->
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                            alpha = appearance.backgroundOpacity / 100f,
                            contentScale = ContentScale.Crop,
                        )
                    }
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
                            AccountScreen(
                                api = api,
                                resume = resume,
                                appearance = appearance,
                                onAppearanceChange = ::persistAppearance,
                                onPickBackground = { wallpaperPicker.launch("image/*") },
                                onClearBackground = {
                                    val oldPath = appearance.backgroundPath
                                    persistAppearance(appearance.copy(backgroundPath = ""))
                                    if (oldPath.isNotBlank()) {
                                        scope.launch(Dispatchers.IO) { runCatching { File(oldPath).delete() } }
                                    }
                                },
                                openMessagesSignal = pendingOpenMessages,
                                openMessageId = pendingMessageId,
                                onConsumedMessagesSignal = {
                                    pendingOpenMessages = false
                                    pendingMessageId = 0L
                                },
                            ) { editing = true }
                        }
                    }
                }
            }
        }
    }
}

private suspend fun saveCompressedWallpaper(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
    runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        val maxEdge = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
        var sample = 1
        while (maxEdge / sample > 1600) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return@withContext null
        val target = File(context.filesDir, "portal_wallpaper.jpg")
        try {
            FileOutputStream(target).use { out ->
                decoded.compress(Bitmap.CompressFormat.JPEG, 82, out)
            }
        } finally {
            decoded.recycle()
        }
        target.absolutePath
    }.getOrNull()
}

private fun serverAddress(input: String): String? {
    val uri = runCatching { URI(input.trim()) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase() ?: return null
    val host = uri.host?.lowercase() ?: return null
    if (scheme != "https" && !((BuildConfig.DEBUG || BuildConfig.ALLOW_HTTP_ENDPOINT) && scheme == "http")) return null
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
    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 520.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (onCancel != null) {
                PortalTopBar("后端设置", "返回", onCancel, checking != null)
            } else {
                Spacer(Modifier.height(12.dp))
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            PortalVectorIcon(PortalIconKind.Community, tint = MaterialTheme.colorScheme.onPrimary, size = 20.dp)
                        }
                    }
                    Text(
                        "配置服务端地址",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        "完成接口连通性检测后将自动进入登录页",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            PortalCard {
                Text(
                    if (BuildConfig.DEBUG || BuildConfig.ALLOW_HTTP_ENDPOINT) "手机与电脑在同一网络时，请填写电脑的局域网地址和端口。"
                    else "请输入服务管理员提供的 HTTPS 地址。",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it; error = "" },
                    label = { Text("后端地址") },
                    placeholder = { Text(if (BuildConfig.DEBUG || BuildConfig.ALLOW_HTTP_ENDPOINT) "http://192.168.1.10:18090" else "https://example.com") },
                    enabled = checking == null,
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    isError = error.isNotEmpty(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error.isNotEmpty()) {
                    PortalBanner(
                        error,
                        isError = true,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                Button(
                    onClick = {
                        val address = serverAddress(draft)
                        if (address == null) error = if (BuildConfig.DEBUG || BuildConfig.ALLOW_HTTP_ENDPOINT)
                            "请填写带 http:// 或 https:// 的服务器地址，可带端口。"
                        else "请填写有效的 HTTPS 服务器地址。"
                        else {
                            error = ""
                            checking = address
                        }
                    },
                    enabled = checking == null && draft.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Text(if (checking == null) "检测并保存" else "正在检测...")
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
