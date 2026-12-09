package com.community.portal.android

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID

private enum class SquareTab(val label: String) { Posts("话题广场"), Events("社区活动"), Wishes("愿望清单") }

private enum class SquareSubPage { Home, PostDetail, PostForm, WishDetail, WishForm }

internal class SquareHomeFeed {
    var posts by mutableStateOf<JSONObject?>(null)
    var events by mutableStateOf<List<JSONObject>?>(null)
    var wishes by mutableStateOf<List<JSONObject>?>(null)
    val avatars = mutableStateMapOf<SquareAvatarRef, Bitmap>()
    val postPhotos = mutableStateMapOf<Pair<Long, Long>, Bitmap>()
}

internal data class SquareAvatarRef(val authorId: Long, val key: UUID)

private fun JSONObject.squareAvatarRef(): SquareAvatarRef? {
    val avatar = field("authorAvatarId")
    val authorId = optLong("authorId")
    if (!avatar.startsWith("upload-") || authorId <= 0) return null
    return runCatching { SquareAvatarRef(authorId, UUID.fromString(avatar.removePrefix("upload-"))) }.getOrNull()
}

private fun JSONObject.imageIds(): List<Long> =
    optJSONArray("imageIds")?.let { arr ->
        List(arr.length()) { arr.optLong(it) }.filter { it > 0L }
    }.orEmpty()

private fun shortSquareTime(raw: String): String {
    val trimmed = raw.trim()
    return if (trimmed.length >= 16 && trimmed[4] == '-' && trimmed.substring(0, 4).all { it.isDigit() }) {
        trimmed.substring(5)
    } else trimmed
}

@Composable
private fun squareCategoryStyle(category: String): Pair<Color, Color> {
    val dark = LocalPortalDark.current
    val colors = MaterialTheme.colorScheme
    return when {
        category.contains("活动") -> if (dark) Color(0xFF153429) to Color(0xFF6EE7B7) else Color(0xFFE8F3EE) to Color(0xFF1F6E58)
        category.contains("互助") -> if (dark) Color(0xFF392317) to Color(0xFFFDBA74) else Color(0xFFFDF1EB) to Color(0xFFC86432)
        category.contains("交流") -> if (dark) Color(0xFF1C2B42) to Color(0xFF93C5FD) else Color(0xFFEEF2FA) to Color(0xFF2E5B9E)
        else -> colors.primaryContainer to colors.onPrimaryContainer
    }
}

@Composable
private fun SquareAuthor(
    item: JSONObject,
    bitmap: Bitmap?,
    modifier: Modifier = Modifier,
    avatarSizeDp: Int = 36,
) {
    val name = item.field("author").trim()
    val displayName = name.ifBlank { "社区居民" }
    val initial = if (name.isBlank()) "" else String(Character.toChars(name.codePointAt(0)))
    val timeText = shortSquareTime(item.field("createdAt"))
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        PortalAvatar(item.field("authorAvatarId"), initial, bitmap, "$displayName 的头像", Modifier.size(avatarSizeDp.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                displayName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (timeText.isNotBlank()) {
                Text(
                    timeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SquareSectionTabs(
    selected: SquareTab,
    onSelect: (SquareTab) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(22.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SquareTab.entries.forEach { entry ->
            val active = entry == selected
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = enabled, role = Role.Tab) { onSelect(entry) }
                    .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = entry.label,
                    style = if (active) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    color = if (active) colors.onSurface else colors.onSurfaceVariant,
                    maxLines = 1,
                )
                Box(
                    modifier = Modifier
                        .width(if (active) 22.dp else 0.dp)
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(if (active) colors.primary else Color.Transparent),
                )
            }
        }
    }
}

@Composable
private fun SquareSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val dark = LocalPortalDark.current
    val hasBg = LocalHasBackground.current
    val focusManager = LocalFocusManager.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp),
        shape = RoundedCornerShape(999.dp),
        color = colors.surface.copy(alpha = if (hasBg) 0.92f else 1f),
        shadowElevation = if (dark || hasBg) 0.dp else 1.dp,
        border = if (dark || hasBg) BorderStroke(0.5.dp, colors.outlineVariant) else null,
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PortalVectorIcon(PortalIconKind.Search, colors.onSurfaceVariant, size = 17.dp)
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text(
                        "搜索邻里话题、失物招领、活动…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    enabled = enabled,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                    cursorBrush = SolidColor(colors.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        focusManager.clearFocus()
                        onSearch()
                    }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(colors.surfaceVariant.copy(alpha = 0.7f))
                        .clickable(enabled = enabled) { onClear() }
                        .semantics { contentDescription = "清除搜索" },
                    contentAlignment = Alignment.Center,
                ) {
                    PortalVectorIcon(PortalIconKind.Close, colors.onSurfaceVariant, size = 12.dp)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SquareScreen(
    api: AccountApi,
    feed: SquareHomeFeed,
    onExpired: () -> Unit,
    onSubPageChanged: (Boolean) -> Unit = {},
    homeHeader: @Composable (busy: Boolean, refresh: () -> Unit) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val postScroll = rememberScrollState()
    val eventScroll = rememberScrollState()
    val wishScroll = rememberScrollState()
    var tab by rememberSaveable { mutableStateOf(SquareTab.Posts) }
    var subPage by remember { mutableStateOf(SquareSubPage.Home) }
    var sort by rememberSaveable { mutableStateOf("latest") }
    var minePosts by rememberSaveable { mutableStateOf(false) }
    var replySort by rememberSaveable { mutableStateOf("latest") }
    var category by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var mineEvents by rememberSaveable { mutableStateOf(false) }
    var selectedPostId by remember { mutableLongStateOf(0L) }
    var selectedPostDraft by remember { mutableStateOf(false) }
    var postDetail by remember { mutableStateOf<JSONObject?>(null) }
    var selectedWishId by remember { mutableLongStateOf(0L) }
    var wishDetail by remember { mutableStateOf<JSONObject?>(null) }

    // Form states
    var editingPostId by remember { mutableStateOf<Long?>(null) }
    var editingPostVersion by remember { mutableIntStateOf(0) }
    var postTitle by remember { mutableStateOf("") }
    var postCategory by remember { mutableStateOf("邻里交流") }
    var postTags by remember { mutableStateOf("") }
    var postBody by remember { mutableStateOf("") }
    var selectedPhotoUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var existingImageIds by remember { mutableStateOf<List<Long>>(emptyList()) }
    var keepExistingPhotos by remember { mutableStateOf(true) }
    val pickedThumbnails = remember { mutableStateMapOf<Uri, Bitmap>() }
    var previewGallery by remember { mutableStateOf<Pair<List<Bitmap>, Int>?>(null) }

    fun openGallery(pid: Long, imgIds: List<Long>, clickedIdx: Int) {
        val loaded = imgIds.mapNotNull { feed.postPhotos[pid to it] }
        if (loaded.isEmpty()) return
        val mapped = imgIds.take(clickedIdx).count { feed.postPhotos[pid to it] != null }
        previewGallery = loaded to mapped.coerceIn(0, loaded.lastIndex)
    }

    var replyBody by remember { mutableStateOf("") }
    var replyParentId by remember { mutableStateOf<Long?>(null) }
    var replyParentAuthor by remember { mutableStateOf("") }
    var showReport by remember { mutableStateOf(false) }
    var reportEvidence by remember { mutableStateOf("") }
    var wishTitle by remember { mutableStateOf("") }
    var wishDesc by remember { mutableStateOf("") }

    var reload by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }

    LaunchedEffect(subPage) {
        onSubPageChanged(subPage != SquareSubPage.Home)
    }
    DisposableEffect(Unit) {
        onDispose { onSubPageChanged(false) }
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) {
            selectedPhotoUris = (selectedPhotoUris + uris).distinct().take(4)
            keepExistingPhotos = false
        }
    }

    LaunchedEffect(selectedPhotoUris) {
        for (uri in selectedPhotoUris) {
            if (uri in pickedThumbnails) continue
            val thumb = withContext(Dispatchers.IO) {
                runCatching {
                    val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream, null, opts)
                    }
                }.getOrNull()
            }
            if (thumb != null) pickedThumbnails[uri] = thumb
        }
    }

    val avatarRows = when {
        subPage == SquareSubPage.PostDetail -> listOfNotNull(postDetail?.optJSONObject("post")) +
            postDetail?.optJSONArray("replies")?.entries().orEmpty()
        subPage == SquareSubPage.Home && tab == SquareTab.Posts -> feed.posts?.optJSONArray("posts")?.entries().orEmpty()
        else -> emptyList()
    }
    val uploads = avatarRows.mapNotNull { it.squareAvatarRef() }.distinct()
    val avatarImages = feed.avatars
    LaunchedEffect(api, uploads, reload) {
        for (avatar in uploads) {
            if (avatar in avatarImages) continue
            try {
                api.squareAvatar(avatar.authorId, avatar.key)?.let { avatarImages[avatar] = it }
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: Exception) {
                // Keep the author's initial visible if the image is unavailable.
            }
        }
    }

    val photoRefs: List<Pair<Long, Long>> = when {
        subPage == SquareSubPage.PostDetail -> postDetail?.optJSONObject("post")?.let { post ->
            val pid = post.optLong("id")
            post.imageIds().map { pid to it }
        }.orEmpty()
        subPage == SquareSubPage.PostForm && editingPostId != null -> existingImageIds.map { editingPostId!! to it }
        subPage == SquareSubPage.Home && tab == SquareTab.Posts ->
            feed.posts?.optJSONArray("posts")?.entries().orEmpty().flatMap { post ->
                val pid = post.optLong("id")
                post.imageIds().map { pid to it }
            }
        else -> emptyList()
    }.distinct()
    val postPhotos = feed.postPhotos
    LaunchedEffect(api, photoRefs, reload) {
        for (ref in photoRefs) {
            if (ref in postPhotos) continue
            try {
                api.squarePostPhoto(ref.first, ref.second)?.let { postPhotos[ref] = it }
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: Exception) {
                // Ignore broken thumbnail quietly.
            }
        }
    }

    fun problem(failure: Exception, fallback: String = "暂时无法连接服务器，请重试。"): String {
        if (failure is CancellationException) throw failure
        if (failure is ApiError && failure.code == "SESSION_EXPIRED") onExpired()
        return if (failure is ApiError) failure.message.orEmpty() else fallback
    }

    fun back() {
        if (saving || subPage == SquareSubPage.Home) return
        subPage = SquareSubPage.Home
        showReport = false
        replyParentId = null
        replyParentAuthor = ""
        error = ""
        notice = ""
        reload++
    }

    BackHandler(enabled = subPage != SquareSubPage.Home, onBack = ::back)

    LaunchedEffect(tab, subPage, sort, minePosts, category, mineEvents, selectedPostId, selectedWishId, replySort, reload) {
        if (subPage in listOf(SquareSubPage.PostForm, SquareSubPage.WishForm)) return@LaunchedEffect
        loading = true
        error = ""
        try {
            when (subPage) {
                SquareSubPage.Home -> when (tab) {
                    SquareTab.Posts -> {
                        val encCat = java.net.URLEncoder.encode(category, "UTF-8")
                        val encQ = java.net.URLEncoder.encode(query.trim(), "UTF-8")
                        feed.posts = api.get("/square/posts?sort=$sort&category=$encCat&q=$encQ&mine=$minePosts")
                    }
                    SquareTab.Events -> {
                        feed.events = api.get("/square/events?mine=$mineEvents").optJSONArray("events")?.entries().orEmpty()
                    }
                    SquareTab.Wishes -> {
                        feed.wishes = api.get("/square/wishes").optJSONArray("wishes")?.entries().orEmpty()
                    }
                }
                SquareSubPage.PostDetail -> if (selectedPostId > 0) {
                    postDetail = api.get("/square/posts/$selectedPostId?draft=$selectedPostDraft&replySort=$replySort")
                }
                SquareSubPage.WishDetail -> if (selectedWishId > 0) {
                    wishDetail = api.get("/square/wishes/$selectedWishId")
                }
                else -> Unit
            }
        } catch (failure: Exception) {
            error = problem(failure, "暂时无法加载邻里广场，请下拉刷新重试。")
        } finally {
            loading = false
        }
    }

    fun submitPost() {
        if (saving) return
        if (postTitle.trim().isEmpty() || postBody.trim().isEmpty()) {
            error = "请填写帖子标题和正文。"
            return
        }
        saving = true
        error = ""
        notice = ""
        scope.launch {
            try {
                val editId = editingPostId
                if (editId == null) {
                    val saved = if (selectedPhotoUris.isEmpty()) {
                        api.send(
                            "/square/posts",
                            "POST",
                            JSONObject()
                                .put("title", postTitle.trim())
                                .put("body", postBody.trim())
                                .put("category", postCategory)
                                .put("tags", postTags.trim()),
                        )
                    } else {
                        api.submitSquarePost(
                            title = postTitle.trim(),
                            body = postBody.trim(),
                            category = postCategory,
                            tags = postTags.trim(),
                            photoUris = selectedPhotoUris,
                        )
                    }
                    selectedPostId = saved.getLong("id")
                    selectedPostDraft = true
                    selectedPhotoUris = emptyList()
                    existingImageIds = emptyList()
                    subPage = SquareSubPage.PostDetail
                    notice = "帖子已提交，等待社区审核。"
                } else {
                    postDetail = if (selectedPhotoUris.isEmpty() && keepExistingPhotos) {
                        api.send(
                            "/square/posts/$editId/revise",
                            "POST",
                            JSONObject()
                                .put("version", editingPostVersion)
                                .put("title", postTitle.trim())
                                .put("body", postBody.trim())
                                .put("category", postCategory)
                                .put("tags", postTags.trim()),
                        )
                    } else {
                        api.reviseSquarePost(
                            postId = editId,
                            version = editingPostVersion,
                            title = postTitle.trim(),
                            body = postBody.trim(),
                            category = postCategory,
                            tags = postTags.trim(),
                            photoUris = selectedPhotoUris,
                            keepExisting = keepExistingPhotos,
                        )
                    }
                    selectedPostId = editId
                    selectedPostDraft = true
                    selectedPhotoUris = emptyList()
                    existingImageIds = emptyList()
                    subPage = SquareSubPage.PostDetail
                    notice = "修改已提交，等待社区审核。"
                }
            } catch (failure: Exception) {
                error = problem(failure)
            } finally {
                saving = false
            }
        }
    }

    fun togglePostVote(id: Long, support: Boolean) {
        if (saving) return
        saving = true
        error = ""
        scope.launch {
            try {
                api.send("/square/posts/$id/vote", "POST", JSONObject().put("support", support))
                reload++
            } catch (failure: Exception) {
                error = problem(failure)
            } finally {
                saving = false
            }
        }
    }

    fun submitReply(postId: Long) {
        if (saving || replyBody.trim().isEmpty()) {
            if (replyBody.trim().isEmpty()) error = "请填写回复内容。"
            return
        }
        saving = true
        error = ""
        notice = ""
        scope.launch {
            try {
                val body = JSONObject()
                    .put("body", replyBody.trim())
                    .put("submissionKey", UUID.randomUUID().toString())
                replyParentId?.let { body.put("parentId", it) }
                postDetail = api.send("/square/posts/$postId/replies", "POST", body)
                replyBody = ""
                replyParentId = null
                replyParentAuthor = ""
                notice = "回复已发布。"
                reload++
            } catch (failure: Exception) {
                error = problem(failure)
            } finally {
                saving = false
            }
        }
    }

    fun toggleEventSignup(eventId: Long, join: Boolean) {
        if (saving) return
        saving = true
        error = ""
        notice = ""
        scope.launch {
            try {
                api.send("/square/events/$eventId/signup", "POST", JSONObject().put("join", join))
                notice = if (join) "报名成功。" else "已取消报名。"
                reload++
            } catch (failure: Exception) {
                error = problem(failure)
            } finally {
                saving = false
            }
        }
    }

    fun submitWish() {
        if (saving) return
        if (wishTitle.trim().isEmpty() || wishDesc.trim().isEmpty()) {
            error = "请填写建议标题和内容。"
            return
        }
        saving = true
        error = ""
        notice = ""
        scope.launch {
            try {
                val saved = api.send(
                    "/square/wishes",
                    "POST",
                    JSONObject().put("title", wishTitle.trim()).put("description", wishDesc.trim()),
                )
                wishTitle = ""
                wishDesc = ""
                selectedWishId = saved.getLong("id")
                subPage = SquareSubPage.WishDetail
                notice = "建议已登记。"
            } catch (failure: Exception) {
                error = problem(failure)
            } finally {
                saving = false
            }
        }
    }

    fun toggleWishSupport(wishId: Long, support: Boolean) {
        if (saving) return
        saving = true
        error = ""
        scope.launch {
            try {
                val updated = api.send("/square/wishes/$wishId/support", "POST", JSONObject().put("support", support))
                if (subPage == SquareSubPage.WishDetail) wishDetail = updated else reload++
            } catch (failure: Exception) {
                error = problem(failure)
            } finally {
                saving = false
            }
        }
    }

    val busy = loading || saving
    val topTitle = when (subPage) {
        SquareSubPage.Home -> "邻里广场"
        SquareSubPage.PostDetail -> "话题详情"
        SquareSubPage.PostForm -> if (editingPostId == null) "发布新帖" else "编辑帖子"
        SquareSubPage.WishDetail -> "愿望详情"
        SquareSubPage.WishForm -> "提出建议"
    }
    val colors = MaterialTheme.colorScheme
    val dark = LocalPortalDark.current
    val hasBg = LocalHasBackground.current
    val rootBg = if (hasBg) Color.Transparent else colors.background

    Surface(color = rootBg, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            val refresh = { error = ""; notice = ""; reload++; Unit }
            if (subPage == SquareSubPage.Home) {
                homeHeader(busy, refresh)
                Surface(
                    color = colors.surface.copy(alpha = if (hasBg) 0.94f else 1f),
                    tonalElevation = 0.dp,
                ) {
                    Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 4.dp)) {
                        SquareSectionTabs(
                            selected = tab,
                            onSelect = { tab = it; error = ""; notice = "" },
                            enabled = !saving,
                        )
                        HorizontalDivider(thickness = 0.5.dp, color = colors.outlineVariant)
                    }
                }
            } else {
                val showRefresh = subPage != SquareSubPage.PostForm && subPage != SquareSubPage.WishForm
                PortalTopBar(
                    title = topTitle,
                    backLabel = "广场",
                    onBack = ::back,
                    busy = busy,
                    actionLabel = if (showRefresh) "刷新" else null,
                    onAction = if (showRefresh) refresh else null,
                )
            }

            PortalPageTransition(
                subPage,
                modifier = Modifier.weight(1f),
                forward = subPage != SquareSubPage.Home,
            ) { activeSubPage ->
                if (activeSubPage == SquareSubPage.Home) {
                    val categories = feed.posts?.optJSONArray("categories")?.let { arr ->
                        List(arr.length()) { arr.optString(it) }
                    }.orEmpty()

                    Box(Modifier.fillMaxSize()) {
                        PullToRefreshBox(
                            isRefreshing = loading,
                            onRefresh = refresh,
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            PortalTabContent(
                                targetState = tab,
                                modifier = Modifier.fillMaxSize(),
                            ) { activeTab ->
                                Column(
                                    Modifier
                                        .fillMaxSize()
                                        .verticalScroll(
                                            when (activeTab) {
                                                SquareTab.Posts -> postScroll
                                                SquareTab.Events -> eventScroll
                                                SquareTab.Wishes -> wishScroll
                                            },
                                        )
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(11.dp),
                                ) {
                                    if (error.isNotBlank()) PortalBanner(error, isError = true)
                                    if (notice.isNotBlank()) PortalBanner(notice, isError = false)

                                    when (activeTab) {
                                        SquareTab.Posts -> {
                                            SquareSearchBar(
                                                query = query,
                                                onQueryChange = { query = it },
                                                onSearch = { reload++ },
                                                onClear = { query = ""; reload++ },
                                                enabled = !saving,
                                            )

                                            if (categories.isNotEmpty()) {
                                                val allCats = listOf("" to "全部") + categories.map { it to it }
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .horizontalScroll(rememberScrollState()),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    allCats.forEach { (value, label) ->
                                                        val selected = category == value
                                                        val chipShape = RoundedCornerShape(999.dp)
                                                        val chipMod = if (selected) {
                                                            Modifier
                                                                .clip(chipShape)
                                                                .background(portalBrandBrush())
                                                                .clickable(enabled = !saving) { category = value }
                                                        } else {
                                                            Modifier
                                                                .clip(chipShape)
                                                                .background(colors.surface.copy(alpha = if (hasBg) 0.90f else 1f))
                                                                .border(0.75.dp, colors.outlineVariant, chipShape)
                                                                .clickable(enabled = !saving) { category = value }
                                                        }
                                                        Box(modifier = chipMod) {
                                                            Text(
                                                                text = label,
                                                                style = MaterialTheme.typography.labelMedium,
                                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                                                color = if (selected) Color.White else colors.onSurfaceVariant,
                                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                                            )
                                                        }
                                                    }
                                                }
                                            }

                                            val list = feed.posts?.optJSONArray("posts")?.entries().orEmpty()
                                            val activePostFilter = if (minePosts) "mine" else sort
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    listOf(
                                                        "latest" to "最新",
                                                        "popular" to "热门",
                                                        "related" to "相关",
                                                        "mine" to "我的",
                                                    ).forEach { (mode, label) ->
                                                        val active = activePostFilter == mode
                                                        Surface(
                                                            onClick = {
                                                                if (!saving) {
                                                                    if (mode == "mine") {
                                                                        minePosts = true
                                                                    } else {
                                                                        minePosts = false
                                                                        sort = mode
                                                                    }
                                                                }
                                                            },
                                                            shape = RoundedCornerShape(8.dp),
                                                            color = if (active) colors.primaryContainer.copy(alpha = 0.78f) else Color.Transparent,
                                                            shadowElevation = 0.dp,
                                                        ) {
                                                            Text(
                                                                text = label,
                                                                style = MaterialTheme.typography.labelLarge,
                                                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                                                color = if (active) colors.primary else colors.onSurfaceVariant,
                                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                                            )
                                                        }
                                                    }
                                                }
                                                if (feed.posts != null) {
                                                    Text(
                                                        text = "${list.size} 条话题",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = colors.onSurfaceVariant,
                                                    )
                                                }
                                            }

                                            PortalTabContent(Triple(minePosts, sort, category)) { _ ->
                                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                                    if (feed.posts != null && list.isEmpty()) {
                                                        PortalEmptyCard("暂无符合条件的话题，下拉刷新或换个关键词试试。")
                                                    }
                                                    list.forEach { post ->
                                                        val postId = post.optLong("id")
                                                        SquarePostCard(
                                                            post = post,
                                                            avatarBitmap = post.squareAvatarRef()?.let { avatarImages[it] },
                                                            postPhotos = postPhotos,
                                                            showDraftStatus = minePosts,
                                                            busy = saving,
                                                            onOpen = {
                                                                if (!saving) {
                                                                    selectedPostId = postId
                                                                    selectedPostDraft = minePosts
                                                                    postDetail = null
                                                                    replyBody = ""
                                                                    replyParentId = null
                                                                    replyParentAuthor = ""
                                                                    showReport = false
                                                                    subPage = SquareSubPage.PostDetail
                                                                }
                                                            },
                                                            onToggleVote = { id, liked -> togglePostVote(id, !liked) },
                                                            onPreviewPhoto = { idx -> openGallery(postId, post.imageIds(), idx) },
                                                        )
                                                    }
                                                    Spacer(Modifier.height(74.dp))
                                                }
                                            }
                                        }

                                        SquareTab.Events -> {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                listOf(false to "全部活动", true to "我报名的").forEach { (mine, label) ->
                                                    val selected = mineEvents == mine
                                                    Surface(
                                                        onClick = { if (!saving) mineEvents = mine },
                                                        shape = RoundedCornerShape(999.dp),
                                                        color = if (selected) colors.primary else colors.surface,
                                                        border = if (!selected) BorderStroke(0.75.dp, colors.outlineVariant) else null,
                                                        shadowElevation = 0.dp,
                                                    ) {
                                                        Text(
                                                            text = label,
                                                            style = MaterialTheme.typography.labelMedium,
                                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                                            color = if (selected) colors.onPrimary else colors.onSurfaceVariant,
                                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                                        )
                                                    }
                                                }
                                            }
                                            val list = feed.events
                                            PortalTabContent(mineEvents) { _ ->
                                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                                    if (list != null && list.isEmpty()) {
                                                        PortalEmptyCard(if (mineEvents) "暂未报名任何社区活动。" else "本社区暂无发布的活动。")
                                                    }
                                                    list.orEmpty().forEach { ev ->
                                                        SquareEventCard(
                                                            ev = ev,
                                                            busy = saving,
                                                            onToggleSignup = { id, join -> toggleEventSignup(id, join) },
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        SquareTab.Wishes -> {
                                            val list = feed.wishes
                                            if (list != null && list.isEmpty()) {
                                                PortalEmptyCard("暂无社区愿望清单记录，点击右下角提出第一条建议吧。")
                                            }
                                            list.orEmpty().forEach { w ->
                                                SquareWishCard(
                                                    wish = w,
                                                    busy = saving,
                                                    onOpen = {
                                                        if (!busy) {
                                                            selectedWishId = w.optLong("id")
                                                            wishDetail = null
                                                            subPage = SquareSubPage.WishDetail
                                                        }
                                                    },
                                                    onToggleSupport = { id, supported -> toggleWishSupport(id, !supported) },
                                                )
                                            }
                                            Spacer(Modifier.height(74.dp))
                                        }
                                    }
                                }
                            }
                        }

                        if (tab == SquareTab.Posts || tab == SquareTab.Wishes) {
                            Surface(
                                onClick = {
                                    if (!saving) {
                                        if (tab == SquareTab.Posts) {
                                            editingPostId = null
                                            postTitle = ""
                                            postCategory = categories.firstOrNull() ?: "邻里交流"
                                            postTags = ""
                                            postBody = ""
                                            selectedPhotoUris = emptyList()
                                            existingImageIds = emptyList()
                                            keepExistingPhotos = true
                                            subPage = SquareSubPage.PostForm
                                        } else {
                                            wishTitle = ""
                                            wishDesc = ""
                                            subPage = SquareSubPage.WishForm
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(999.dp),
                                color = colors.primary,
                                contentColor = colors.onPrimary,
                                shadowElevation = 4.dp,
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(end = 16.dp, bottom = 16.dp),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    PortalVectorIcon(PortalIconKind.Plus, colors.onPrimary, size = 16.dp)
                                    Text(
                                        text = if (tab == SquareTab.Posts) "发帖" else "提建议",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }
                } else {
                    when (activeSubPage) {
                        SquareSubPage.Home -> Unit
                        SquareSubPage.PostDetail -> {
                            val data = postDetail
                            val postId = data?.optJSONObject("post")?.optLong("id") ?: selectedPostId
                            val canReply = data?.optBoolean("canReply", false) == true
                            Column(Modifier.fillMaxSize()) {
                                Column(
                                    Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .verticalScroll(rememberScrollState())
                                        .padding(horizontal = 16.dp, vertical = 10.dp)
                                        .then(if (!canReply) Modifier.navigationBarsPadding() else Modifier),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    if (error.isNotBlank()) PortalBanner(error, isError = true)
                                    if (notice.isNotBlank()) PortalBanner(notice, isError = false)
                                    if (data == null && !loading) {
                                        PortalEmptyCard("暂时无法加载帖子详情，请点击右上角刷新重试。")
                                    }
                                    data?.let { detail ->
                                        val post = detail.getJSONObject("post")
                                        val id = post.optLong("id")
                                        val liked = post.optBoolean("liked", false)
                                        val published = post.optBoolean("published", false)
                                        val owner = post.optBoolean("owner", false)
                                        val (catBg, catFg) = squareCategoryStyle(post.field("category"))
                                        val tags = post.optJSONArray("tags")?.let { arr ->
                                            List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }
                                        }.orEmpty()
                                        val imgIds = post.imageIds()

                                        PortalCard {
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                SquareAuthor(post, post.squareAvatarRef()?.let { avatarImages[it] }, Modifier.weight(1f), avatarSizeDp = 40)
                                                Surface(shape = RoundedCornerShape(999.dp), color = catBg) {
                                                    Text(
                                                        post.field("category"),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.Medium,
                                                        color = catFg,
                                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                                    )
                                                }
                                            }
                                            if (!published) {
                                                StatusPill(post.field("statusLabel"), statusTone(post.field("statusLabel")))
                                            }
                                            Text(post.field("title"), style = MaterialTheme.typography.headlineSmall)
                                            if (tags.isNotEmpty()) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    tags.forEach { tag ->
                                                        Surface(
                                                            shape = RoundedCornerShape(6.dp),
                                                            color = colors.surfaceVariant.copy(alpha = 0.65f),
                                                        ) {
                                                            Text(
                                                                text = "# $tag",
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = colors.onSurfaceVariant,
                                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                            HorizontalDivider(thickness = 0.5.dp, color = colors.outlineVariant)
                                            Text(post.field("body"), style = MaterialTheme.typography.bodyLarge)
                                            if (imgIds.isNotEmpty()) {
                                                SquarePostImageGrid(
                                                    postId = id,
                                                    imageIds = imgIds,
                                                    postPhotos = postPhotos,
                                                    onPreview = { idx -> openGallery(id, imgIds, idx) },
                                                )
                                            }
                                            HorizontalDivider(thickness = 0.5.dp, color = colors.outlineVariant)
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                                    if (published) {
                                                        Surface(
                                                            onClick = { togglePostVote(id, !liked) },
                                                            enabled = !busy,
                                                            shape = RoundedCornerShape(999.dp),
                                                            color = if (liked) colors.primaryContainer else colors.surfaceVariant.copy(alpha = 0.55f),
                                                        ) {
                                                            Row(
                                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                                                verticalAlignment = Alignment.CenterVertically,
                                                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                            ) {
                                                                PortalVectorIcon(
                                                                    if (liked) PortalIconKind.ThumbUpFilled else PortalIconKind.ThumbUp,
                                                                    if (liked) colors.primary else colors.onSurfaceVariant,
                                                                    size = 15.dp,
                                                                )
                                                                Text(
                                                                    (if (liked) "已点赞 " else "点赞 ") + post.optInt("votes"),
                                                                    style = MaterialTheme.typography.labelLarge,
                                                                    fontWeight = FontWeight.SemiBold,
                                                                    color = if (liked) colors.primary else colors.onSurface,
                                                                )
                                                            }
                                                        }
                                                    }
                                                    if (owner) {
                                                        TextButton(onClick = {
                                                            editingPostId = id
                                                            editingPostVersion = post.optInt("version", 1)
                                                            postTitle = post.field("title")
                                                            postCategory = post.field("category")
                                                            postTags = tags.joinToString("、")
                                                            postBody = post.field("body")
                                                            selectedPhotoUris = emptyList()
                                                            existingImageIds = imgIds
                                                            keepExistingPhotos = true
                                                            subPage = SquareSubPage.PostForm
                                                        }, enabled = !busy) { Text("编辑") }
                                                    }
                                                }
                                                if (published) {
                                                    TextButton(onClick = { showReport = !showReport }, enabled = !busy) {
                                                        PortalVectorIcon(
                                                            PortalIconKind.Flag,
                                                            if (showReport) colors.error else colors.onSurfaceVariant,
                                                            size = 14.dp,
                                                        )
                                                        Spacer(Modifier.width(4.dp))
                                                        Text(
                                                            if (showReport) "收起" else "举报",
                                                            color = if (showReport) colors.error else colors.onSurfaceVariant,
                                                        )
                                                    }
                                                }
                                            }
                                            PortalExpandable(showReport) {
                                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    OutlinedTextField(
                                                        value = reportEvidence,
                                                        onValueChange = { if (it.length <= 500) reportEvidence = it },
                                                        label = { Text("举报原因与说明") },
                                                        shape = RoundedCornerShape(12.dp),
                                                        modifier = Modifier.fillMaxWidth(),
                                                        enabled = !busy,
                                                    )
                                                    Button(onClick = {
                                                        if (reportEvidence.trim().isEmpty()) {
                                                            error = "请填写举报说明。"
                                                        } else {
                                                            saving = true
                                                            scope.launch {
                                                                try {
                                                                    val res = api.send(
                                                                        "/square/posts/$id/report",
                                                                        "POST",
                                                                        JSONObject()
                                                                            .put("version", post.optInt("version", 1))
                                                                            .put("evidence", reportEvidence.trim()),
                                                                    )
                                                                    notice = res.field("message")
                                                                    reportEvidence = ""
                                                                    showReport = false
                                                                } catch (f: Exception) {
                                                                    error = problem(f)
                                                                } finally {
                                                                    saving = false
                                                                }
                                                            }
                                                        }
                                                    }, enabled = !busy, shape = RoundedCornerShape(12.dp)) { Text("提交举报") }
                                                }
                                            }
                                        }

                                        val replies = detail.optJSONArray("replies")?.entries().orEmpty()
                                        Row(
                                            Modifier.fillMaxWidth().padding(top = 4.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text("全部评论 (${replies.size})", style = MaterialTheme.typography.titleMedium)
                                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                listOf("latest" to "最新", "hot" to "最热").forEach { (mode, label) ->
                                                    val active = replySort == mode
                                                    Surface(
                                                        onClick = { if (!busy) replySort = mode },
                                                        shape = RoundedCornerShape(8.dp),
                                                        color = if (active) colors.primaryContainer.copy(alpha = 0.78f) else Color.Transparent,
                                                        shadowElevation = 0.dp,
                                                    ) {
                                                        Text(
                                                            label,
                                                            style = MaterialTheme.typography.labelMedium,
                                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                                            color = if (active) colors.primary else colors.onSurfaceVariant,
                                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        PortalTabContent(replySort) { _ ->
                                            if (replies.isEmpty()) {
                                                PortalEmptyCard("暂无评论，快来抢沙发吧。")
                                            } else {
                                                PortalCard {
                                                    replies.forEachIndexed { idx, rep ->
                                                        if (idx > 0) {
                                                            HorizontalDivider(thickness = 0.5.dp, color = colors.outlineVariant)
                                                        }
                                                        val repId = rep.optLong("id")
                                                        val repLiked = rep.optBoolean("liked", false)
                                                        val pinned = rep.optBoolean("pinned", false)
                                                        val nested = rep.optInt("depth", 0) > 0
                                                        Column(
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .padding(start = if (nested) 20.dp else 0.dp, top = 4.dp, bottom = 2.dp),
                                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                                        ) {
                                                            Row(
                                                                Modifier.fillMaxWidth(),
                                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                                verticalAlignment = Alignment.CenterVertically,
                                                            ) {
                                                                SquareAuthor(
                                                                    rep,
                                                                    rep.squareAvatarRef()?.let { avatarImages[it] },
                                                                    Modifier.weight(1f),
                                                                    avatarSizeDp = 30,
                                                                )
                                                                if (pinned) StatusPill("置顶", PortalTone.Warning)
                                                            }
                                                            Text(rep.field("body"), style = MaterialTheme.typography.bodyMedium)
                                                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                                                Row(
                                                                    modifier = Modifier
                                                                        .clip(RoundedCornerShape(6.dp))
                                                                        .clickable(enabled = !busy) {
                                                                            saving = true
                                                                            scope.launch {
                                                                                try {
                                                                                    api.send("/square/posts/$id/replies/$repId/vote", "POST", JSONObject().put("support", !repLiked))
                                                                                    reload++
                                                                                } catch (f: Exception) {
                                                                                    error = problem(f)
                                                                                } finally {
                                                                                    saving = false
                                                                                }
                                                                            }
                                                                        }
                                                                        .padding(horizontal = 4.dp, vertical = 3.dp),
                                                                    verticalAlignment = Alignment.CenterVertically,
                                                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                                ) {
                                                                    PortalVectorIcon(
                                                                        if (repLiked) PortalIconKind.ThumbUpFilled else PortalIconKind.ThumbUp,
                                                                        if (repLiked) colors.primary else colors.onSurfaceVariant,
                                                                        size = 13.dp,
                                                                    )
                                                                    Text(
                                                                        text = (if (repLiked) "已赞 " else "赞 ") + rep.optLong("likes"),
                                                                        style = MaterialTheme.typography.labelMedium,
                                                                        color = if (repLiked) colors.primary else colors.onSurfaceVariant,
                                                                    )
                                                                }
                                                                if (canReply) {
                                                                    Text(
                                                                        text = "回复",
                                                                        style = MaterialTheme.typography.labelMedium,
                                                                        fontWeight = FontWeight.Medium,
                                                                        color = colors.onSurfaceVariant,
                                                                        modifier = Modifier
                                                                            .clip(RoundedCornerShape(6.dp))
                                                                            .clickable(enabled = !busy) {
                                                                                replyParentId = repId
                                                                                replyParentAuthor = rep.field("author").ifBlank { "居民" }
                                                                            }
                                                                            .padding(horizontal = 10.dp, vertical = 7.dp),
                                                                    )
                                                                }
                                                                if (detail.optBoolean("canPin", false)) {
                                                                    Text(
                                                                        text = if (pinned) "取消置顶" else "置顶",
                                                                        style = MaterialTheme.typography.labelMedium,
                                                                        fontWeight = FontWeight.Medium,
                                                                        color = colors.primary,
                                                                        modifier = Modifier
                                                                            .clip(RoundedCornerShape(6.dp))
                                                                            .clickable(enabled = !busy) {
                                                                                saving = true
                                                                                scope.launch {
                                                                                    try {
                                                                                        postDetail = api.send("/square/posts/$id/replies/$repId/pin", "POST", JSONObject().put("pinned", !pinned))
                                                                                    } catch (f: Exception) {
                                                                                        error = problem(f)
                                                                                    } finally {
                                                                                        saving = false
                                                                                    }
                                                                                }
                                                                            }
                                                                            .padding(horizontal = 10.dp, vertical = 7.dp),
                                                                    )
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                if (canReply) {
                                    StickyReplyBar(
                                        replyBody = replyBody,
                                        onReplyBodyChange = { if (it.length <= 1200) replyBody = it },
                                        parentAuthor = if (replyParentId != null) replyParentAuthor else null,
                                        onCancelParent = {
                                            replyParentId = null
                                            replyParentAuthor = ""
                                        },
                                        onSend = { submitReply(postId) },
                                        busy = busy,
                                    )
                                }
                            }
                        }

                        SquareSubPage.PostForm -> {
                            Column(
                                Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                                    .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                if (error.isNotBlank()) PortalBanner(error, isError = true)
                                if (notice.isNotBlank()) PortalBanner(notice, isError = false)
                                PortalCard {
                                    Text("选择话题分类", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                                    Row(
                                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        listOf("邻里交流", "邻里互助", "社区活动").forEach { item ->
                                            val selected = postCategory == item
                                            Surface(
                                                onClick = { if (!busy) postCategory = item },
                                                shape = RoundedCornerShape(999.dp),
                                                color = if (selected) colors.primary else colors.surfaceVariant.copy(alpha = 0.65f),
                                                shadowElevation = 0.dp,
                                            ) {
                                                Text(
                                                    item,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                                    color = if (selected) colors.onPrimary else colors.onSurface,
                                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                                )
                                            }
                                        }
                                    }
                                    OutlinedTextField(
                                        value = postTitle,
                                        onValueChange = { if (it.length <= 100) postTitle = it },
                                        label = { Text("标题") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                        enabled = !busy,
                                    )
                                    OutlinedTextField(
                                        value = postTags,
                                        onValueChange = { if (it.length <= 80) postTags = it },
                                        label = { Text("标签（选填，用顿号或逗号分隔）") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                        enabled = !busy,
                                    )
                                    OutlinedTextField(
                                        value = postBody,
                                        onValueChange = { postBody = it },
                                        label = { Text("分享身边的邻里故事或想法…") },
                                        minLines = 5,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                        enabled = !busy,
                                    )

                                    // Photo Picker Section
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "配图（可选，${selectedPhotoUris.size}/4）",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = colors.onSurfaceVariant,
                                        )
                                        if (editingPostId != null && existingImageIds.isNotEmpty() && selectedPhotoUris.isEmpty()) {
                                            TextButton(
                                                onClick = { keepExistingPhotos = !keepExistingPhotos },
                                                enabled = !busy,
                                            ) {
                                                Text(if (keepExistingPhotos) "清除原图" else "保留原图")
                                            }
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        selectedPhotoUris.forEach { uri ->
                                            Box(
                                                modifier = Modifier
                                                    .size(84.dp)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(colors.surfaceVariant.copy(alpha = 0.6f))
                                                    .border(0.75.dp, colors.outlineVariant, RoundedCornerShape(12.dp)),
                                            ) {
                                                val bmp = pickedThumbnails[uri]
                                                if (bmp != null) {
                                                    Image(
                                                        bitmap = bmp.asImageBitmap(),
                                                        contentDescription = "已选配图",
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize(),
                                                    )
                                                }
                                                Surface(
                                                    onClick = { selectedPhotoUris = selectedPhotoUris - uri },
                                                    enabled = !busy,
                                                    shape = CircleShape,
                                                    color = Color.Black.copy(alpha = 0.60f),
                                                    modifier = Modifier
                                                        .align(Alignment.TopEnd)
                                                        .padding(4.dp)
                                                        .size(22.dp),
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        PortalVectorIcon(PortalIconKind.Close, Color.White, size = 11.dp)
                                                    }
                                                }
                                            }
                                        }
                                        if (selectedPhotoUris.isEmpty() && editingPostId != null && keepExistingPhotos && existingImageIds.isNotEmpty()) {
                                            existingImageIds.forEach { imgId ->
                                                val bmp = postPhotos[editingPostId!! to imgId]
                                                Box(
                                                    modifier = Modifier
                                                        .size(84.dp)
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(colors.surfaceVariant.copy(alpha = 0.6f))
                                                        .border(0.75.dp, colors.outlineVariant, RoundedCornerShape(12.dp)),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    if (bmp != null) {
                                                        Image(
                                                            bitmap = bmp.asImageBitmap(),
                                                            contentDescription = "原有配图",
                                                            contentScale = ContentScale.Crop,
                                                            modifier = Modifier.fillMaxSize(),
                                                        )
                                                    } else {
                                                        PortalVectorIcon(PortalIconKind.Image, colors.onSurfaceVariant, size = 22.dp)
                                                    }
                                                }
                                            }
                                        }
                                        if (selectedPhotoUris.size < 4) {
                                            Surface(
                                                onClick = { photoPicker.launch("image/*") },
                                                enabled = !busy,
                                                shape = RoundedCornerShape(12.dp),
                                                color = colors.surfaceVariant.copy(alpha = 0.45f),
                                                border = BorderStroke(1.dp, colors.outlineVariant),
                                                modifier = Modifier.size(84.dp),
                                            ) {
                                                Column(
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.Center,
                                                ) {
                                                    PortalVectorIcon(PortalIconKind.Plus, colors.primary, size = 22.dp)
                                                    Spacer(Modifier.height(4.dp))
                                                    Text(
                                                        "加图片",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = colors.onSurfaceVariant,
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    Button(
                                        onClick = ::submitPost,
                                        enabled = !busy,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth().height(48.dp),
                                    ) { Text(if (editingPostId == null) "发布新帖" else "保存修改") }
                                }
                            }
                        }

                        SquareSubPage.WishDetail -> {
                            Column(
                                Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                                    .navigationBarsPadding(),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                if (error.isNotBlank()) PortalBanner(error, isError = true)
                                if (notice.isNotBlank()) PortalBanner(notice, isError = false)
                                if (wishDetail == null && !loading) {
                                    PortalEmptyCard("暂时无法加载建议详情，请点击右上角刷新重试。")
                                }
                                wishDetail?.let { data ->
                                    val w = data.getJSONObject("wish")
                                    val id = w.optLong("id")
                                    val supported = w.optBoolean("supported", false)
                                    PortalCard {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Text(w.field("title"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                                            Spacer(Modifier.width(8.dp))
                                            StatusPill(w.field("statusLabel"), statusTone(w.field("statusLabel")))
                                        }
                                        Text(w.field("description"), style = MaterialTheme.typography.bodyLarge)
                                        HorizontalDivider(thickness = 0.5.dp, color = colors.outlineVariant)
                                        PortalInfoRow("提出人", w.field("author"))
                                        PortalInfoRow("登记时间", shortSquareTime(w.field("createdAt")))
                                        Button(
                                            onClick = { toggleWishSupport(id, !supported) },
                                            enabled = !busy,
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier.fillMaxWidth().height(46.dp),
                                        ) {
                                            PortalVectorIcon(
                                                if (supported) PortalIconKind.ThumbUpFilled else PortalIconKind.ThumbUp,
                                                colors.onPrimary,
                                                size = 16.dp,
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text((if (supported) "已支持 · 取消支持（" else "支持此建议（") + w.optLong("supporters") + "）")
                                        }
                                    }
                                    val events = data.optJSONArray("events")?.entries().orEmpty()
                                    if (events.isNotEmpty()) {
                                        Text("社区跟进记录", style = MaterialTheme.typography.titleMedium)
                                        PortalCard {
                                            events.forEachIndexed { idx, ev ->
                                                if (idx > 0) HorizontalDivider(thickness = 0.5.dp, color = colors.outlineVariant)
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                    StatusPill(ev.field("statusLabel"), statusTone(ev.field("statusLabel")))
                                                    Text(shortSquareTime(ev.field("createdAt")), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                                                }
                                                if (ev.field("note").isNotBlank()) Text(ev.field("note"), style = MaterialTheme.typography.bodyMedium)
                                                Text(ev.field("editor"), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        SquareSubPage.WishForm -> {
                            Column(
                                Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                                    .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                if (error.isNotBlank()) PortalBanner(error, isError = true)
                                if (notice.isNotBlank()) PortalBanner(notice, isError = false)
                                PortalCard {
                                    OutlinedTextField(
                                        value = wishTitle,
                                        onValueChange = { if (it.length <= 100) wishTitle = it },
                                        label = { Text("建议标题") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                        enabled = !busy,
                                    )
                                    OutlinedTextField(
                                        value = wishDesc,
                                        onValueChange = { if (it.length <= 1200) wishDesc = it },
                                        label = { Text("详细说明你期待改进的地方…") },
                                        minLines = 4,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                        enabled = !busy,
                                    )
                                    Button(
                                        onClick = ::submitWish,
                                        enabled = !busy,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth().height(48.dp),
                                    ) { Text("提交建议") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    previewGallery?.let { (photos, initialPage) ->
        SquarePhotoLightbox(
            photos = photos,
            initialPage = initialPage,
            onDismiss = { previewGallery = null },
        )
    }
}

@Composable
private fun SquarePhotoLightbox(
    photos: List<Bitmap>,
    initialPage: Int,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (photos.isEmpty()) return
    val pagerState = rememberPagerState(
        initialPage = initialPage.coerceIn(0, photos.lastIndex),
    ) { photos.size }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                var zoomed by remember(page) { mutableStateOf(false) }
                LaunchedEffect(pagerState.currentPage) {
                    if (pagerState.currentPage != page) zoomed = false
                }
                val scale by animateFloatAsState(
                    targetValue = if (zoomed) 2.2f else 1f,
                    label = "photo-zoom",
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(page) {
                            detectTapGestures(
                                onTap = { onDismiss() },
                                onDoubleTap = { zoomed = !zoomed },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        bitmap = photos[page].asImageBitmap(),
                        contentDescription = "大图预览 ${page + 1}",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                            },
                    )
                }
            }

            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (photos.size > 1) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color.Black.copy(alpha = 0.55f),
                    ) {
                        Text(
                            text = "${pagerState.currentPage + 1} / ${photos.size}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                } else {
                    Spacer(Modifier.width(1.dp))
                }
                Surface(
                    onClick = onDismiss,
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.55f),
                    modifier = Modifier.size(38.dp).semantics { contentDescription = "关闭大图" },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        PortalVectorIcon(PortalIconKind.Close, Color.White, size = 16.dp)
                    }
                }
            }

            if (photos.size > 1) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 26.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    repeat(photos.size) { idx ->
                        val active = idx == pagerState.currentPage
                        Box(
                            modifier = Modifier
                                .size(if (active) 8.dp else 6.dp)
                                .clip(CircleShape)
                                .background(
                                    if (active) Color.White else Color.White.copy(alpha = 0.38f),
                                ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SquarePostImageGrid(
    postId: Long,
    imageIds: List<Long>,
    postPhotos: Map<Pair<Long, Long>, Bitmap>,
    modifier: Modifier = Modifier,
    onPreview: ((Int) -> Unit)? = null,
) {
    if (imageIds.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    if (imageIds.size == 1) {
        val bmp = postPhotos[postId to imageIds.first()]
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(184.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(colors.surfaceVariant.copy(alpha = 0.55f))
                .then(
                    if (onPreview != null && bmp != null) Modifier.clickable { onPreview(0) }
                    else Modifier,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "帖子配图",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                PortalVectorIcon(PortalIconKind.Image, colors.onSurfaceVariant, size = 24.dp)
            }
        }
    } else if (imageIds.size == 4) {
        Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            imageIds.chunked(2).forEachIndexed { rowIdx, pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    pair.forEachIndexed { colIdx, imgId ->
                        val idx = rowIdx * 2 + colIdx
                        SquareGridTile(
                            bmp = postPhotos[postId to imgId],
                            onPreview = onPreview?.let { cb -> { cb(idx) } },
                            modifier = Modifier.weight(1f).height(118.dp),
                        )
                    }
                }
            }
        }
    } else {
        Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            imageIds.forEachIndexed { idx, imgId ->
                SquareGridTile(
                    bmp = postPhotos[postId to imgId],
                    onPreview = onPreview?.let { cb -> { cb(idx) } },
                    modifier = Modifier.weight(1f).height(if (imageIds.size == 2) 132.dp else 98.dp),
                )
            }
        }
    }
}

@Composable
private fun SquareGridTile(
    bmp: Bitmap?,
    onPreview: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(colors.surfaceVariant.copy(alpha = 0.55f))
            .then(
                if (onPreview != null && bmp != null) Modifier.clickable { onPreview() }
                else Modifier,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "帖子配图",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            PortalVectorIcon(PortalIconKind.Image, colors.onSurfaceVariant, size = 20.dp)
        }
    }
}

@Composable
private fun SquarePostCard(
    post: JSONObject,
    avatarBitmap: Bitmap?,
    postPhotos: Map<Pair<Long, Long>, Bitmap>,
    showDraftStatus: Boolean,
    busy: Boolean,
    onOpen: () -> Unit,
    onToggleVote: (Long, Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onPreviewPhoto: ((Int) -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val id = post.optLong("id")
    val liked = post.optBoolean("liked", false)
    val categoryLabel = post.field("category")
    val (catBg, catFg) = squareCategoryStyle(categoryLabel)
    val tags = post.optJSONArray("tags")?.let { arr ->
        List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }.take(4)
    }.orEmpty()
    val imgIds = post.imageIds()

    PortalCard(modifier = modifier, onClick = onOpen) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SquareAuthor(post, avatarBitmap, Modifier.weight(1f), avatarSizeDp = 36)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (showDraftStatus && post.field("statusLabel").isNotBlank()) {
                    StatusPill(post.field("statusLabel"), statusTone(post.field("statusLabel")))
                }
                if (categoryLabel.isNotBlank()) {
                    Surface(shape = RoundedCornerShape(999.dp), color = catBg) {
                        Text(
                            text = categoryLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = catFg,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }

        Text(
            text = post.field("title"),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        val excerpt = post.field("excerpt")
        if (excerpt.isNotBlank()) {
            Text(
                text = excerpt,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurface.copy(alpha = 0.78f),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (imgIds.isNotEmpty()) {
            SquarePostImageGrid(
                postId = id,
                imageIds = imgIds,
                postPhotos = postPhotos,
                onPreview = onPreviewPhoto,
            )
        }

        if (tags.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                tags.forEach { tag ->
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = colors.surfaceVariant.copy(alpha = 0.65f),
                    ) {
                        Text(
                            text = "# $tag",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }

        HorizontalDivider(thickness = 0.5.dp, color = colors.outlineVariant)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    onClick = { onToggleVote(id, liked) },
                    enabled = !busy,
                    shape = RoundedCornerShape(999.dp),
                    color = if (liked) colors.primaryContainer.copy(alpha = 0.85f) else colors.surfaceVariant.copy(alpha = 0.50f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        PortalVectorIcon(
                            if (liked) PortalIconKind.ThumbUpFilled else PortalIconKind.ThumbUp,
                            if (liked) colors.primary else colors.onSurfaceVariant,
                            size = 14.dp,
                        )
                        Text(
                            text = post.optInt("votes").toString(),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (liked) colors.primary else colors.onSurfaceVariant,
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    PortalVectorIcon(PortalIconKind.Message, colors.onSurfaceVariant, size = 15.dp)
                    Text(
                        text = post.optLong("replyCount").toString(),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            Text(
                text = "查看详情 ›",
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SquareEventCard(
    ev: JSONObject,
    busy: Boolean,
    onToggleSignup: (Long, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val id = ev.optLong("id")
    val joined = ev.optBoolean("joined", false)
    val open = ev.optBoolean("open", false)
    val full = ev.optBoolean("full", false)
    val signed = ev.optLong("signedCount")
    val hasCap = !ev.isNull("capacity")
    val capacity = if (hasCap) ev.optInt("capacity").coerceAtLeast(1) else 0
    val capText = if (hasCap) "已报名 $signed / $capacity 人" else "已报名 $signed 人 · 不限名额"

    PortalCard(modifier = modifier) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(ev.field("name"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            StatusPill(ev.field("status"), statusTone(ev.field("status")))
        }
        if (ev.field("description").isNotBlank()) {
            Text(
                ev.field("description"),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurface.copy(alpha = 0.80f),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            val timeRange = listOf(shortSquareTime(ev.field("startsAt")), shortSquareTime(ev.field("endsAt")))
                .filter { it.isNotBlank() }
                .joinToString(" ~ ")
            if (timeRange.isNotBlank()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    PortalVectorIcon(PortalIconKind.Clock, colors.primary, size = 14.dp)
                    Text(timeRange, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
            if (ev.field("location").isNotBlank()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    PortalVectorIcon(PortalIconKind.Location, colors.secondary, size = 14.dp)
                    Text(ev.field("location"), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(capText, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                if (joined) {
                    Text("已预约", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = colors.primary)
                }
            }
            if (hasCap) {
                LinearProgressIndicator(
                    progress = { (signed.toFloat() / capacity.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                    color = if (full) colors.secondary else colors.primary,
                    trackColor = colors.surfaceVariant,
                )
            }
        }
        if (open) {
            if (joined) {
                OutlinedButton(
                    onClick = { onToggleSignup(id, false) },
                    enabled = !busy,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(42.dp),
                ) { Text("取消报名") }
            } else {
                Button(
                    onClick = { onToggleSignup(id, true) },
                    enabled = !busy && !full,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                ) { Text(if (full) "名额已满" else "立即报名") }
            }
        }
    }
}

@Composable
private fun SquareWishCard(
    wish: JSONObject,
    busy: Boolean,
    onOpen: () -> Unit,
    onToggleSupport: (Long, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val id = wish.optLong("id")
    val supported = wish.optBoolean("supported", false)
    PortalCard(modifier = modifier, onClick = onOpen) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Surface(
                onClick = { onToggleSupport(id, supported) },
                enabled = !busy,
                shape = RoundedCornerShape(14.dp),
                color = if (supported) colors.primaryContainer else colors.surfaceVariant.copy(alpha = 0.58f),
                modifier = Modifier.width(56.dp),
            ) {
                Column(
                    modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    PortalVectorIcon(
                        if (supported) PortalIconKind.ThumbUpFilled else PortalIconKind.ThumbUp,
                        if (supported) colors.primary else colors.onSurfaceVariant,
                        size = 16.dp,
                    )
                    Text(
                        text = wish.optLong("supporters").toString(),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (supported) colors.primary else colors.onSurface,
                    )
                    Text(
                        text = if (supported) "已顶" else "支持",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (supported) colors.primary else colors.onSurfaceVariant,
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        wish.field("title"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(6.dp))
                    StatusPill(wish.field("statusLabel"), statusTone(wish.field("statusLabel")))
                }
                Text(
                    wish.field("description"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurface.copy(alpha = 0.78f),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        wish.field("author"),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                    )
                    Text(
                        shortSquareTime(wish.field("createdAt")),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun StickyReplyBar(
    replyBody: String,
    onReplyBodyChange: (String) -> Unit,
    parentAuthor: String?,
    onCancelParent: () -> Unit,
    onSend: () -> Unit,
    busy: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val hasBg = LocalHasBackground.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = colors.surface.copy(alpha = if (hasBg) 0.96f else 1f),
        shadowElevation = 4.dp,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)),
        ) {
            HorizontalDivider(thickness = 0.5.dp, color = colors.outlineVariant)
            if (parentAuthor != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.primaryContainer.copy(alpha = 0.5f))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "正在回复 @$parentAuthor",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.primary,
                    )
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onCancelParent),
                        contentAlignment = Alignment.Center,
                    ) {
                        PortalVectorIcon(PortalIconKind.Close, colors.onSurfaceVariant, size = 12.dp)
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    modifier = Modifier.weight(1f).heightIn(min = 40.dp),
                    shape = RoundedCornerShape(999.dp),
                    color = colors.surfaceVariant.copy(alpha = 0.58f),
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (replyBody.isEmpty()) {
                            Text(
                                text = "写下友善的回复…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        BasicTextField(
                            value = replyBody,
                            onValueChange = onReplyBodyChange,
                            enabled = !busy,
                            maxLines = 4,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                            cursorBrush = SolidColor(colors.primary),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                val canSend = replyBody.trim().isNotEmpty() && !busy
                Surface(
                    onClick = onSend,
                    enabled = canSend,
                    shape = RoundedCornerShape(999.dp),
                    color = if (canSend) colors.primary else colors.surfaceVariant,
                    modifier = Modifier.size(40.dp).semantics { contentDescription = "发送回复" },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        PortalVectorIcon(
                            PortalIconKind.Send,
                            if (canSend) colors.onPrimary else colors.onSurfaceVariant,
                            size = 17.dp,
                        )
                    }
                }
            }
        }
    }
}
