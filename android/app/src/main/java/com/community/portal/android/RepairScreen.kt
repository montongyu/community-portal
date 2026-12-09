package com.community.portal.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private sealed interface RepairDestination {
    data object Orders : RepairDestination
    data object New : RepairDestination
    data object Inbox : RepairDestination
    data class Booking(val type: ConvenienceType) : RepairDestination
    data class Order(val id: Long, val publicView: Boolean = false, val quoteId: Long? = null) : RepairDestination
    data class Notice(val id: Long) : RepairDestination
}

internal data class RepairPicture(val bytes: ByteArray, val preview: Bitmap)
private const val MAX_PHOTO = 5 * 1024 * 1024

internal fun repairPreview(bytes: ByteArray, maxEdge: Int = 1400): Bitmap? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    if (options.outWidth <= 0 || options.outHeight <= 0 ||
        options.outWidth.toLong() * options.outHeight > 16_000_000L) return null
    options.inJustDecodeBounds = false
    var sample = 1
    while (maxOf(options.outWidth, options.outHeight) / sample > maxEdge) sample *= 2
    options.inSampleSize = sample
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
}

internal suspend fun loadPicture(context: Context, uri: Uri): RepairPicture = withContext(Dispatchers.IO) {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    val opened = context.contentResolver.openInputStream(uri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, bounds)
        true
    } ?: false
    if (!opened) throw IOException("无法读取照片，请重新选择。")
    if (bounds.outMimeType !in listOf("image/jpeg", "image/png") || bounds.outWidth <= 0 || bounds.outHeight <= 0) {
        throw IOException("请选择可读取的 JPG 或 PNG 照片。")
    }
    val pixels = bounds.outWidth.toLong() * bounds.outHeight.toLong()
    var rawWithinLimit: ByteArray? = null
    if (pixels <= 16_000_000L) {
        rawWithinLimit = context.contentResolver.openInputStream(uri)?.use { stream ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var exceeded = false
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                if (output.size() + count > MAX_PHOTO) {
                    exceeded = true
                    break
                }
                output.write(buffer, 0, count)
            }
            if (exceeded) null else output.toByteArray()
        }
    }
    if (rawWithinLimit != null) {
        return@withContext RepairPicture(
            rawWithinLimit,
            repairPreview(rawWithinLimit) ?: throw IOException("无法读取照片，请重新选择。"),
        )
    }
    // High-resolution phone camera photo (> 5 MB or > 16 MP): auto-downsample & JPEG-compress within server limits
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2048) sample *= 2
    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
    val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, decodeOpts)
    } ?: throw IOException("无法读取照片，请重新选择。")
    val maxEdge = maxOf(decoded.width, decoded.height)
    val scaled = if (maxEdge > 2048) {
        val ratio = 2048f / maxEdge.toFloat()
        Bitmap.createScaledBitmap(
            decoded,
            (decoded.width * ratio).toInt().coerceAtLeast(1),
            (decoded.height * ratio).toInt().coerceAtLeast(1),
            true,
        ).also { if (it !== decoded) decoded.recycle() }
    } else {
        decoded
    }
    var compressed: ByteArray? = null
    try {
        for (quality in listOf(86, 76, 65)) {
            val out = ByteArrayOutputStream()
            if (scaled.compress(Bitmap.CompressFormat.JPEG, quality, out) && out.size() <= MAX_PHOTO) {
                compressed = out.toByteArray()
                break
            }
        }
    } finally {
        scaled.recycle()
    }
    val finalBytes = compressed ?: throw IOException("照片不得超过 5 MB。")
    RepairPicture(finalBytes, repairPreview(finalBytes) ?: throw IOException("无法读取照片，请重新选择。"))
}

private fun JSONObject.rows(name: String): List<JSONObject> {
    val array: JSONArray = getJSONArray(name)
    return List(array.length()) { array.getJSONObject(it) }
}

private fun JSONObject.text(name: String): String = if (isNull(name)) "" else optString(name)

private val repairTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
private fun time(value: String): String =
    runCatching { OffsetDateTime.parse(value).format(repairTime) }.getOrDefault(value)

@Composable
internal fun RepairScreen(api: AccountApi, startMessages: Boolean, onBack: () -> Unit, onExpired: () -> Unit,
    initialOrderId: Long? = null, initialPublicView: Boolean = false, initialQuoteId: Long? = null) {
    val routes = remember {
        mutableStateListOf<RepairDestination>(
            when {
                initialOrderId != null -> RepairDestination.Order(initialOrderId, initialPublicView, initialQuoteId)
                startMessages -> RepairDestination.Inbox
                else -> RepairDestination.Orders
            },
        )
    }
    val route = routes.last()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ordersScroll = rememberLazyListState()
    val inboxScroll = rememberLazyListState()
    var ordersPage by remember { mutableIntStateOf(1) }
    var inboxPage by remember { mutableIntStateOf(1) }
    var filter by remember { mutableStateOf("ALL") }
    var orderResults by remember { mutableStateOf<JSONObject?>(null) }
    var inboxResults by remember { mutableStateOf<JSONObject?>(null) }
    val details = remember { mutableStateMapOf<RepairDestination, JSONObject>() }
    var refreshing by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var bookingSuccess by remember { mutableStateOf("") }
    var draftError by remember { mutableStateOf("") }
    var location by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var picture by remember { mutableStateOf<RepairPicture?>(null) }
    var submitting by remember { mutableStateOf(false) }
    var loadingPicture by remember { mutableStateOf(false) }
    var submissionId by remember { mutableStateOf<String?>(null) }
    var unknown by remember { mutableStateOf(false) }
    val bookingDrafts = remember { ConvenienceType.entries.associateWith { ConvenienceDraft() } }
    var cameraName by rememberSaveable { mutableStateOf<String?>(null) }

    fun networkError(failure: Exception, fallback: String): String {
        if (failure is CancellationException) throw failure
        if (failure is ApiError && failure.code == "SESSION_EXPIRED") onExpired()
        return if (failure is ApiError) failure.message.orEmpty() else fallback
    }

    fun open(next: RepairDestination) {
        notice = ""
        bookingSuccess = ""
        routes.add(next)
    }

    fun back() {
        if (submitting || loadingPicture || loading) return
        if (routes.size == 1) onBack() else {
            notice = ""
            bookingSuccess = ""
            routes.removeAt(routes.lastIndex)
        }
    }

    BackHandler { back() }

    val page = when (route) {
        RepairDestination.Orders -> ordersPage
        RepairDestination.Inbox -> inboxPage
        else -> 1
    }
    LaunchedEffect(route, page, filter, refresh) {
        if (route == RepairDestination.New) return@LaunchedEffect
        refreshing = true
        notice = ""
        try {
            when (route) {
                RepairDestination.Orders -> orderResults = api.get("/repairs?page=$page")
                RepairDestination.Inbox -> inboxResults = api.get("/repair-messages?page=$page&filter=$filter")
                is RepairDestination.Order -> {
                    val suffix = if (route.publicView) "/public" else ""
                    details[route] = api.get("/repairs/${route.id}$suffix")
                }
                is RepairDestination.Notice -> details[route] = api.get("/repair-messages/${route.id}")
                RepairDestination.New, is RepairDestination.Booking -> Unit
            }
        } catch (failure: Exception) {
            notice = networkError(failure, "暂时无法连接服务器，请重试。")
            if (failure is ApiError && failure.status in listOf(403, 404)) {
                details.remove(route)
                if (route == RepairDestination.Orders) orderResults = null
                if (route == RepairDestination.Inbox) inboxResults = null
            }
        } finally {
            refreshing = false
        }
    }

    fun choose(uri: Uri, temporary: File? = null) {
        loadingPicture = true
        scope.launch {
            try {
                picture = loadPicture(context, uri)
                draftError = ""
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                draftError = failure.message?.takeIf { it in listOf(
                    "照片不得超过 5 MB。", "请选择可读取的 JPG 或 PNG 照片。",
                    "请上传不超过 1600 万像素的照片。", "无法读取照片，请重新选择。",
                ) } ?: "无法读取照片，请重新选择。"
            } finally {
                temporary?.delete()
                loadingPicture = false
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) choose(uri)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { captured ->
        val file = cameraName?.let { File(context.cacheDir, "repair-camera/$it") }
        cameraName = null
        if (file != null) {
            if (captured) choose(Uri.fromFile(file), file) else file.delete()
        }
    }

    fun takePhoto() {
        val folder = File(context.cacheDir, "repair-camera")
        var temporary: File? = null
        try {
            folder.mkdirs()
            val file = File.createTempFile("repair-", ".jpg", folder)
            temporary = file
            cameraName = file.name
            camera.launch(FileProvider.getUriForFile(context, "${context.packageName}.repair-camera", file))
        } catch (_: Exception) {
            temporary?.delete()
            cameraName = null
            draftError = "无法打开系统相机，可改用选择照片。"
        }
    }

    fun submit() {
        val selected = picture
        if (location.isBlank() || description.isBlank() || selected == null) {
            draftError = "请填写具体位置、问题描述并添加现场照片。"
            return
        }
        if (submitting) return
        val key = submissionId ?: UUID.randomUUID().toString().also { submissionId = it }
        submitting = true
        draftError = ""
        scope.launch {
            try {
                val result = api.submitRepair(key, location, description, selected.bytes)
                location = ""
                description = ""
                picture = null
                submissionId = null
                unknown = false
                routes.removeAt(routes.lastIndex)
                open(RepairDestination.Order(result.getLong("id")))
            } catch (failure: Exception) {
                draftError = networkError(failure, "提交结果未知。请先返回并刷新工单列表；如未查到，可回此表单重试同一笔。")
                if (failure !is ApiError || failure.status >= 500) {
                    unknown = true
                    draftError = "提交结果未知。请先返回并刷新工单列表；如未查到，可回此表单重试同一笔。"
                } else if (failure.status != 409) {
                    submissionId = null
                    unknown = false
                }
            } finally {
                submitting = false
            }
        }
    }

    val repairBusy = refreshing || submitting || loading || loadingPicture
    val repairTitle = when (route) {
        RepairDestination.Orders -> "报修与便民"
        RepairDestination.Inbox -> "站内消息"
        RepairDestination.New -> "发起报修"
        is RepairDestination.Order -> "工单详情"
        is RepairDestination.Notice -> "消息详情"
        is RepairDestination.Booking -> "便民预约"
    }
    val repairBack = when {
        routes.size > 1 -> "返回"
        initialOrderId != null -> "返回"
        else -> "工作台"
    }
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().imePadding()) {
            PortalTopBar(
                title = repairTitle,
                backLabel = repairBack,
                onBack = ::back,
                busy = repairBusy,
                actionLabel = if (route != RepairDestination.New) "刷新" else null,
                onAction = if (route != RepairDestination.New) { { refresh++ } } else null,
            )
            Column(Modifier.weight(1f).padding(horizontal = 16.dp).navigationBarsPadding()) {
                if (notice.isNotBlank()) PortalBanner(notice, isError = true, modifier = Modifier.padding(top = 10.dp))
                if (bookingSuccess.isNotBlank()) PortalBanner(bookingSuccess, isError = false, modifier = Modifier.padding(top = 10.dp))
                PortalPageTransition(route, modifier = Modifier.weight(1f)) { activeRoute ->
                when (activeRoute) {
                RepairDestination.Orders, RepairDestination.Inbox -> {
                    val inbox = route == RepairDestination.Inbox
                    val data = if (inbox) inboxResults else orderResults
                    val scroll = if (inbox) inboxScroll else ordersScroll
                    val rows = data?.rows("entries").orEmpty()
                    LazyColumn(state = scroll, contentPadding = PaddingValues(vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        item {
                            if (inbox) {
                                PortalSegmentedTabs(
                                    options = listOf("ALL" to "全部", "UNREAD" to "未读", "READ" to "已读"),
                                    selected = filter,
                                    onSelect = { value ->
                                        if (filter != value) {
                                            filter = value
                                            inboxPage = 1
                                            scope.launch { scroll.scrollToItem(0) }
                                        }
                                    },
                                )
                            } else {
                                PortalCard {
                                    Text("快速发起", style = MaterialTheme.typography.titleSmall)
                                    Button(
                                        onClick = { open(RepairDestination.New) },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(if (unknown) "查看待确认的提交" else "＋ 提交公共报修")
                                    }
                                    ConvenienceType.entries.forEach { type ->
                                        OutlinedButton(
                                            onClick = { open(RepairDestination.Booking(type)) },
                                            modifier = Modifier.fillMaxWidth(),
                                        ) { Text(type.title) }
                                    }
                                }
                            }
                        }
                        if (rows.isEmpty() && data != null) item {
                            PortalEmptyCard(if (inbox) "本页没有报修消息。" else "暂无可查看的报修工单。")
                        }
                        items(rows, key = { it.getLong("id") }) { row ->
                            val id = row.getLong("id")
                            PortalCard(onClick = {
                                open(if (inbox) RepairDestination.Notice(id) else RepairDestination.Order(id))
                            }) {
                                if (inbox) {
                                    val status = row.field("disposition").ifBlank { if (row.isNull("readAt")) "未读" else "已读" }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(row.getString("title"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                        StatusPill(status, statusTone(status))
                                    }
                                    Text(
                                        time(row.text("deliveredAt")),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                } else {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("#$id · ${row.getString("category")}", style = MaterialTheme.typography.titleMedium)
                                        StatusPill(row.getString("statusLabel"), statusTone(row.getString("statusLabel")))
                                    }
                                    if (row.text("location").isNotBlank()) Text(row.text("location"), style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        time(row.text("updatedAt")),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    if (!row.isNull("mergedInto")) {
                                        StatusPill("已合并至 #${row.getLong("mergedInto")}", PortalTone.Neutral)
                                    }
                                }
                            }
                        }
                        if (data != null && data.getInt("lastPage") > 1) item {
                            val shownPage = data.getInt("page")
                            val lastPage = data.getInt("lastPage")
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                fun go(next: Int) {
                                    if (inbox) inboxPage = next else ordersPage = next
                                    scope.launch { scroll.scrollToItem(0) }
                                }
                                TextButton(onClick = { go(shownPage - 1) }, enabled = !refreshing && shownPage > 1) {
                                    Text("上一页")
                                }
                                Text("$shownPage / $lastPage", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                TextButton(onClick = { go(shownPage + 1) }, enabled = !refreshing && shownPage < lastPage) {
                                    Text("下一页")
                                }
                            }
                        }
                    }
                }
                else -> key(route) {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        when (route) {
                            RepairDestination.New -> {
                                PortalCard {
                                    Text("提交公共报修", style = MaterialTheme.typography.titleLarge)
                                    val editable = !submitting && !loadingPicture && !unknown
                                    OutlinedTextField(location, { location = it }, Modifier.fillMaxWidth(),
                                        enabled = editable, label = { Text("具体位置") }, singleLine = true)
                                    OutlinedTextField(description, { description = it }, Modifier.fillMaxWidth(),
                                        enabled = editable, label = { Text("问题描述") }, minLines = 3)
                                    Text("现场照片 · JPG 或 PNG，最大 5 MB", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    picture?.let { PhotoPreview(it.preview, "所选现场照片") }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(onClick = ::takePhoto, enabled = editable, modifier = Modifier.weight(1f)) { Text("拍照") }
                                        OutlinedButton(
                                            onClick = {
                                                picker.launch(androidx.activity.result.PickVisualMediaRequest(
                                                    ActivityResultContracts.PickVisualMedia.ImageOnly))
                                            },
                                            enabled = editable,
                                            modifier = Modifier.weight(1f),
                                        ) { Text("选择照片") }
                                    }
                                    if (picture != null && !unknown) {
                                        TextButton(onClick = { picture = null }, enabled = editable) { Text("移除照片") }
                                    }
                                    if (draftError.isNotBlank()) PortalBanner(draftError, isError = true)
                                    Button(
                                        onClick = ::submit,
                                        enabled = !submitting && !loadingPicture,
                                        modifier = Modifier.fillMaxWidth().height(46.dp),
                                    ) {
                                        Text(if (unknown) "重试同一笔提交" else "提交报修")
                                    }
                                }
                            }
                            is RepairDestination.Booking -> ConvenienceBooking(
                                api, route.type, bookingDrafts.getValue(route.type), refresh, onExpired,
                                onWorking = { loading = it },
                                onBooked = { id, visible ->
                                    routes.removeAt(routes.lastIndex)
                                    if (visible) open(RepairDestination.Order(id))
                                    bookingSuccess = "预约已提交，工单 #$id。"
                                },
                            )
                            is RepairDestination.Order -> details[route]?.let { order ->
                                PortalCard {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("工单 #${order.getLong("id")} · ${order.getString("category")}", style = MaterialTheme.typography.titleLarge)
                                        StatusPill(order.getString("statusLabel"), statusTone(order.getString("statusLabel")))
                                    }
                                    if (order.getBoolean("publicView")) StatusPill("公共进度", PortalTone.Primary)
                                    PortalInfoRow("具体位置", order.text("location"))
                                    if (order.text("description").isNotBlank()) {
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                        Text(order.text("description"), style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                                order.optJSONObject("booking")?.let {
                                    ConvenienceDetails(api, order, route.quoteId, onExpired,
                                        onWorking = { loading = it }, onSaved = { refresh++ })
                                }
                                val historyEntries = order.rows("history")
                                if (historyEntries.isNotEmpty()) {
                                    PortalCard {
                                        Text("处理时间线", style = MaterialTheme.typography.titleMedium)
                                        historyEntries.forEachIndexed { idx, entry ->
                                            if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                Text(entry.text("action").ifBlank { entry.getString("statusLabel") }, style = MaterialTheme.typography.titleSmall)
                                                Text(listOf(entry.text("operator"), time(entry.text("occurredAt")))
                                                    .filter(String::isNotBlank).joinToString(" · "),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                val note = entry.text("note")
                                                if (note.isNotBlank()) Text(note, style = MaterialTheme.typography.bodyMedium)
                                            }
                                        }
                                    }
                                }
                                order.rows("photos").forEach { photo ->
                                    key(photo.getLong("id")) {
                                        AuthorizedPhoto(api, order.getLong("id"), photo, refresh, onExpired)
                                    }
                                }
                            }
                            is RepairDestination.Notice -> details[route]?.let { message ->
                                PortalCard {
                                    Text(message.getString("title"), style = MaterialTheme.typography.titleLarge)
                                    PortalInfoRow("送达时间", time(message.text("deliveredAt")))
                                    Text(message.getString("summary"), style = MaterialTheme.typography.bodyMedium)
                                    if (message.field("disposition").isNotBlank()) {
                                        StatusPill(message.field("disposition"), statusTone(message.field("disposition")))
                                    }
                                    if (message.isNull("readAt") && message.optBoolean("canMarkRead", true)) {
                                        Button(
                                            onClick = {
                                                if (!loading) {
                                                    loading = true
                                                    scope.launch {
                                                        try {
                                                            details[route] = api.send("/repair-messages/${route.id}/read", "POST")
                                                        } catch (failure: Exception) {
                                                            notice = networkError(failure, "暂时无法标为已读，请重试。")
                                                        } finally {
                                                            loading = false
                                                        }
                                                    }
                                                }
                                            },
                                            enabled = !loading && !refreshing,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) { Text("标为已读") }
                                    } else if (!message.isNull("readAt")) {
                                        PortalInfoRow("已读时间", time(message.text("readAt")))
                                    }
                                    val target = message.getJSONObject("target")
                                    OutlinedButton(
                                        onClick = {
                                            open(RepairDestination.Order(target.getLong("id"), target.getBoolean("publicView"),
                                                if (target.isNull("quoteId")) null else target.getLong("quoteId")))
                                        },
                                        enabled = !loading,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(if (target.isNull("quoteId")) "查看工单 #${target.getLong("id")}"
                                            else "查看工单 #${target.getLong("id")} 的报价")
                                    }
                                }
                            }
                            else -> Unit
                        }
                    }
                }
                }
            }
            }
        }
    }
}

@Composable
private fun PhotoPreview(bitmap: Bitmap, label: String) {
    Image(bitmap.asImageBitmap(), contentDescription = label, contentScale = ContentScale.Fit,
        modifier = Modifier.fillMaxWidth().heightIn(max = 230.dp))
}

@Composable
private fun AuthorizedPhoto(api: AccountApi, id: Long, photo: JSONObject, refresh: Int, onExpired: () -> Unit) {
    val photoId = photo.getLong("id")
    var image by remember(id, photoId) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(id, photoId) { mutableStateOf(false) }
    var attempt by remember(id, photoId) { mutableIntStateOf(0) }
    LaunchedEffect(api, id, photoId, refresh, attempt) {
        image = null
        failed = false
        try {
            image = api.repairPhoto(id, photoId)
            failed = image == null
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            if (failure is ApiError && failure.code == "SESSION_EXPIRED") onExpired()
            failed = true
        }
    }
    val label = photo.getString("label")
    PortalCard {
        Text(label, style = MaterialTheme.typography.titleSmall)
        image?.let { PhotoPreview(it, label) }
        if (failed) {
            Text("照片暂时无法加载。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { attempt++ }, contentPadding = PaddingValues(0.dp)) { Text("重试加载照片") }
        }
    }
}
