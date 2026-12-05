package com.community.portal.android

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

private enum class SquareTab(val label: String) { Posts("话题广场"), Events("社区活动"), Wishes("愿望清单") }

private enum class SquareSubPage { Home, PostDetail, PostForm, WishDetail, WishForm }

internal class SquareHomeFeed {
    var posts by mutableStateOf<JSONObject?>(null)
    var events by mutableStateOf<List<JSONObject>?>(null)
    var wishes by mutableStateOf<List<JSONObject>?>(null)
    val avatars = mutableStateMapOf<SquareAvatarRef, Bitmap>()
}

internal data class SquareAvatarRef(val authorId: Long, val key: UUID)

private fun JSONObject.squareAvatarRef(): SquareAvatarRef? {
    val avatar = field("authorAvatarId")
    val authorId = optLong("authorId")
    if (!avatar.startsWith("upload-") || authorId <= 0) return null
    return runCatching { SquareAvatarRef(authorId, UUID.fromString(avatar.removePrefix("upload-"))) }.getOrNull()
}

@Composable
private fun SquareAuthor(item: JSONObject, bitmap: Bitmap?, modifier: Modifier = Modifier) {
    val name = item.field("author").trim()
    val displayName = name.ifBlank { "社区居民" }
    val initial = if (name.isBlank()) "" else String(Character.toChars(name.codePointAt(0)))
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        PortalAvatar(item.field("authorAvatarId"), initial, bitmap, "$displayName 的头像", Modifier.size(32.dp))
        Column(Modifier.weight(1f)) {
            Text(displayName, style = MaterialTheme.typography.labelLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (item.field("createdAt").isNotBlank()) {
                Text(item.field("createdAt"), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun SquareScreen(api: AccountApi, feed: SquareHomeFeed, onExpired: () -> Unit,
    homeHeader: @Composable (busy: Boolean, refresh: () -> Unit) -> Unit) {
    val scope = rememberCoroutineScope()
    val postScroll = rememberScrollState()
    val eventScroll = rememberScrollState()
    val wishScroll = rememberScrollState()
    var tab by rememberSaveable { mutableStateOf(SquareTab.Posts) }
    var subPage by remember { mutableStateOf(SquareSubPage.Home) }
    var sort by rememberSaveable { mutableStateOf("latest") }
    var minePosts by rememberSaveable { mutableStateOf(false) }
    var replySort by rememberSaveable { mutableStateOf("latest") }
    var replyDrawerOpen by remember { mutableStateOf(false) }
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
    var replyBody by remember { mutableStateOf("") }
    var replyParentId by remember { mutableStateOf<Long?>(null) }
    var showReport by remember { mutableStateOf(false) }
    var reportEvidence by remember { mutableStateOf("") }
    var wishTitle by remember { mutableStateOf("") }
    var wishDesc by remember { mutableStateOf("") }

    var reload by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }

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

    fun problem(failure: Exception, fallback: String = "暂时无法连接服务器，请重试。"): String {
        if (failure is CancellationException) throw failure
        if (failure is ApiError && failure.code == "SESSION_EXPIRED") onExpired()
        return if (failure is ApiError) failure.message.orEmpty() else fallback
    }

    fun back() {
        if (saving || subPage == SquareSubPage.Home) return
        subPage = SquareSubPage.Home
        showReport = false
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
            error = problem(failure, "暂时无法加载邻里广场，请刷新重试。")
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
                val payload = JSONObject()
                    .put("title", postTitle.trim())
                    .put("body", postBody.trim())
                    .put("category", postCategory)
                    .put("tags", postTags.trim())
                val editId = editingPostId
                if (editId == null) {
                    val saved = api.send("/square/posts", "POST", payload)
                    selectedPostId = saved.getLong("id")
                    selectedPostDraft = true
                    subPage = SquareSubPage.PostDetail
                    notice = "帖子已提交，等待社区审核。"
                } else {
                    payload.put("version", editingPostVersion)
                    postDetail = api.send("/square/posts/$editId/revise", "POST", payload)
                    selectedPostId = editId
                    selectedPostDraft = true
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
                replyDrawerOpen = false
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
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().imePadding()) {
            val refresh = { error = ""; notice = ""; reload++; Unit }
            if (subPage == SquareSubPage.Home) {
                homeHeader(busy, refresh)
            } else {
                val showRefresh = subPage != SquareSubPage.PostForm && subPage != SquareSubPage.WishForm
                PortalTopBar(
                    title = topTitle,
                    backLabel = "返回广场",
                    onBack = ::back,
                    busy = busy,
                    actionLabel = if (showRefresh) "刷新" else null,
                    onAction = if (showRefresh) refresh else null,
                )
            }
            if (subPage == SquareSubPage.Home) {
                PortalSegmentedTabs(
                    options = SquareTab.entries.map { it to it.label },
                    selected = tab,
                    onSelect = { tab = it; error = ""; notice = "" },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    enabled = !saving,
                )
            }
            PortalPageTransition(
                subPage,
                modifier = Modifier.weight(1f),
                forward = subPage != SquareSubPage.Home,
            ) { activeSubPage ->
                if (activeSubPage == SquareSubPage.Home) {
                    PortalTabContent(
                        targetState = tab,
                        modifier = Modifier.fillMaxSize(),
                    ) { activeTab ->
                        Column(
                            Modifier.fillMaxSize()
                                .verticalScroll(when (activeTab) {
                                    SquareTab.Posts -> postScroll
                                    SquareTab.Events -> eventScroll
                                    SquareTab.Wishes -> wishScroll
                                })
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (error.isNotBlank()) PortalBanner(error, isError = true)
                            if (notice.isNotBlank()) PortalBanner(notice, isError = false)
                            when (activeTab) {
                            SquareTab.Posts -> {
                                val categories = feed.posts?.optJSONArray("categories")?.let { arr ->
                                    List(arr.length()) { arr.optString(it) }
                                }.orEmpty()
                                val activePostFilter = if (minePosts) "mine" else sort
                                PortalCard {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        PortalSegmentedTabs(
                                            options = listOf("latest" to "最新", "popular" to "热门", "related" to "相关", "mine" to "我的"),
                                            selected = activePostFilter,
                                            onSelect = { mode ->
                                                if (mode == "mine") {
                                                    minePosts = true
                                                } else {
                                                    minePosts = false
                                                    sort = mode
                                                }
                                            },
                                            modifier = Modifier.weight(1f),
                                            enabled = !saving,
                                            scrollable = true,
                                        )
                                        Button(onClick = {
                                            editingPostId = null
                                            postTitle = ""
                                            postCategory = categories.firstOrNull() ?: "邻里交流"
                                            postTags = ""
                                            postBody = ""
                                            subPage = SquareSubPage.PostForm
                                        }, enabled = !saving) { Text("＋ 发帖") }
                                    }
                                    if (categories.isNotEmpty()) {
                                        ChoiceMenu("分类", category, listOf("" to "全部分类") + categories.map { it to it }, !saving) {
                                            category = it
                                        }
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        OutlinedTextField(
                                            value = query,
                                            onValueChange = { query = it },
                                            label = { Text("搜索关键词") },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f),
                                            enabled = !saving,
                                        )
                                        OutlinedButton(onClick = { reload++ }, enabled = !saving) { Text("搜索") }
                                    }
                                }
                                val list = feed.posts?.optJSONArray("posts")?.entries().orEmpty()
                                PortalTabContent(Triple(minePosts, sort, category)) { _ ->
                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        if (feed.posts != null && list.isEmpty()) {
                                            PortalEmptyCard("暂无符合条件的话题。")
                                        }
                                        list.forEach { post ->
                                            val id = post.optLong("id")
                                            PortalCard(onClick = {
                                                if (!saving) {
                                                    selectedPostId = id
                                                    selectedPostDraft = minePosts
                                                    postDetail = null
                                                    replyBody = ""
                                                    replyParentId = null
                                                    replyDrawerOpen = false
                                                    showReport = false
                                                    subPage = SquareSubPage.PostDetail
                                                }
                                            }) {
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                    Text(post.field("title"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                                    StatusPill(post.field("category"), PortalTone.Primary)
                                                }
                                                if (minePosts) {
                                                    StatusPill(post.field("statusLabel"), statusTone(post.field("statusLabel")))
                                                }
                                                if (post.field("excerpt").isNotBlank()) {
                                                    Text(post.field("excerpt"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                                    SquareAuthor(post, post.squareAvatarRef()?.let { avatarImages[it] }, Modifier.weight(1f))
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                    ) {
                                                        PortalVectorIcon(
                                                            if (post.optBoolean("liked", false)) PortalIconKind.ThumbUpFilled else PortalIconKind.ThumbUp,
                                                            MaterialTheme.colorScheme.primary,
                                                            size = 14.dp,
                                                        )
                                                        Text(
                                                            post.optInt("votes").toString(),
                                                            style = MaterialTheme.typography.labelMedium,
                                                            color = MaterialTheme.colorScheme.primary,
                                                        )
                                                        Spacer(Modifier.width(4.dp))
                                                        PortalVectorIcon(
                                                            PortalIconKind.Message,
                                                            MaterialTheme.colorScheme.onSurfaceVariant,
                                                            size = 14.dp,
                                                        )
                                                        Text(
                                                            post.optLong("replyCount").toString(),
                                                            style = MaterialTheme.typography.labelMedium,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            SquareTab.Events -> {
                                PortalSegmentedTabs(
                                    options = listOf(false to "全部活动", true to "我报名的"),
                                    selected = mineEvents,
                                    onSelect = { mineEvents = it },
                                    enabled = !saving,
                                )
                                val list = feed.events
                                PortalTabContent(mineEvents) { _ ->
                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        if (list != null && list.isEmpty()) {
                                            PortalEmptyCard(if (mineEvents) "暂未报名任何社区活动。" else "本社区暂无发布的活动。")
                                        }
                                        list.orEmpty().forEach { ev ->
                                            val id = ev.optLong("id")
                                            val joined = ev.optBoolean("joined", false)
                                            val open = ev.optBoolean("open", false)
                                            val full = ev.optBoolean("full", false)
                                            val cap = if (ev.isNull("capacity")) "不限人数" else "${ev.optLong("signedCount")} / ${ev.optInt("capacity")} 人"
                                            PortalCard {
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                    Text(ev.field("name"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                                    StatusPill(ev.field("status"), statusTone(ev.field("status")))
                                                }
                                                if (ev.field("description").isNotBlank()) Text(ev.field("description"), style = MaterialTheme.typography.bodyMedium)
                                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                                PortalInfoRow("活动地点", ev.field("location"))
                                                PortalInfoRow("开始时间", ev.field("startsAt"))
                                                PortalInfoRow("结束时间", ev.field("endsAt"))
                                                PortalInfoRow("报名人数", cap)
                                                if (open) {
                                                    if (joined) {
                                                        OutlinedButton(
                                                            onClick = { toggleEventSignup(id, false) },
                                                            enabled = !saving,
                                                            modifier = Modifier.fillMaxWidth(),
                                                        ) { Text("取消报名") }
                                                    } else {
                                                        Button(
                                                            onClick = { toggleEventSignup(id, true) },
                                                            enabled = !saving && !full,
                                                            modifier = Modifier.fillMaxWidth(),
                                                        ) { Text(if (full) "名额已满" else "立即报名") }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            SquareTab.Wishes -> {
                                Button(
                                    onClick = { wishTitle = ""; wishDesc = ""; subPage = SquareSubPage.WishForm },
                                    enabled = !saving,
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text("＋ 提出社区建议 / 愿望") }
                                val list = feed.wishes
                                if (list != null && list.isEmpty()) {
                                    PortalEmptyCard("暂无社区愿望清单记录。")
                                }
                                list.orEmpty().forEach { w ->
                                    val id = w.optLong("id")
                                    val supported = w.optBoolean("supported", false)
                                    PortalCard(onClick = {
                                        if (!busy) {
                                            selectedWishId = id
                                            wishDetail = null
                                            subPage = SquareSubPage.WishDetail
                                        }
                                    }) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Text(w.field("title"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                            StatusPill(w.field("statusLabel"), statusTone(w.field("statusLabel")))
                                        }
                                        Text(w.field("description"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Text("${w.field("author")} · ${w.field("createdAt")}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            OutlinedButton(
                                                onClick = { toggleWishSupport(id, !supported) },
                                                enabled = !saving,
                                                colors = ButtonDefaults.outlinedButtonColors(
                                                    containerColor = if (supported) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f) else Color.Transparent,
                                                ),
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                            ) {
                                                PortalVectorIcon(
                                                    if (supported) PortalIconKind.ThumbUpFilled else PortalIconKind.ThumbUp,
                                                    if (supported) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    size = 15.dp,
                                                )
                                                Spacer(Modifier.width(6.dp))
                                                Text((if (supported) "已支持 " else "支持 ") + w.optLong("supporters"))
                                            }
                                        }
                                    }
                                }
                            }
                            }
                        }
                    }
                } else {
                    Column(
                        Modifier.fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .navigationBarsPadding(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (error.isNotBlank()) PortalBanner(error, isError = true)
                        if (notice.isNotBlank()) PortalBanner(notice, isError = false)
                        when (activeSubPage) {
                        SquareSubPage.Home -> Unit
                        SquareSubPage.PostDetail -> postDetail?.let { data ->
                            val post = data.getJSONObject("post")
                            val id = post.optLong("id")
                            val liked = post.optBoolean("liked", false)
                            val published = post.optBoolean("published", false)
                            val owner = post.optBoolean("owner", false)
                            PortalCard {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(post.field("title"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                                    StatusPill(post.field("category"), PortalTone.Primary)
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    SquareAuthor(post, post.squareAvatarRef()?.let { avatarImages[it] }, Modifier.weight(1f))
                                    if (!published) StatusPill(post.field("statusLabel"), statusTone(post.field("statusLabel")))
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Text(post.field("body"), style = MaterialTheme.typography.bodyLarge)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (published) {
                                        OutlinedButton(
                                            onClick = { togglePostVote(id, !liked) },
                                            enabled = !busy,
                                            colors = ButtonDefaults.outlinedButtonColors(
                                                containerColor = if (liked) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f) else Color.Transparent,
                                            ),
                                        ) {
                                            PortalVectorIcon(
                                                if (liked) PortalIconKind.ThumbUpFilled else PortalIconKind.ThumbUp,
                                                if (liked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                size = 16.dp,
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text((if (liked) "已点赞 " else "点赞 ") + post.optInt("votes"))
                                        }
                                        TextButton(onClick = { showReport = !showReport }, enabled = !busy) {
                                            PortalVectorIcon(
                                                PortalIconKind.Flag,
                                                if (showReport) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                                size = 15.dp,
                                            )
                                            Spacer(Modifier.width(5.dp))
                                            Text(if (showReport) "收起举报" else "举报")
                                        }
                                    }
                                    if (owner) {
                                        TextButton(onClick = {
                                            editingPostId = id
                                            editingPostVersion = post.optInt("version", 1)
                                            postTitle = post.field("title")
                                            postCategory = post.field("category")
                                            postTags = post.optJSONArray("tags")?.let { arr ->
                                                List(arr.length()) { arr.optString(it) }.joinToString("、")
                                            }.orEmpty()
                                            postBody = post.field("body")
                                            subPage = SquareSubPage.PostForm
                                        }, enabled = !busy) { Text("编辑") }
                                    }
                                }
                                PortalExpandable(showReport) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedTextField(
                                            value = reportEvidence,
                                            onValueChange = { if (it.length <= 500) reportEvidence = it },
                                            label = { Text("举报原因与说明") },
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
                                        }, enabled = !busy) { Text("提交举报") }
                                    }
                                }
                            }

                            val replies = data.optJSONArray("replies")?.entries().orEmpty()
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("回复 ${replies.size}", style = MaterialTheme.typography.titleMedium)
                                if (data.optBoolean("canReply", false)) {
                                    OutlinedButton(
                                        onClick = { replyDrawerOpen = !replyDrawerOpen },
                                        enabled = !busy,
                                    ) { Text(if (replyDrawerOpen) "收起写回复" else "写回复") }
                                }
                            }
                            if (data.optBoolean("canReply", false)) {
                                PortalExpandable(replyDrawerOpen || replyParentId != null) {
                                    PortalCard {
                                        if (replyParentId != null) {
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                Text("正在回复评论 #$replyParentId", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                                TextButton(onClick = { replyParentId = null }) { Text("取消") }
                                            }
                                        }
                                        OutlinedTextField(
                                            value = replyBody,
                                            onValueChange = { if (it.length <= 1200) replyBody = it },
                                            label = { Text("写下你的回复") },
                                            minLines = 2,
                                            modifier = Modifier.fillMaxWidth(),
                                            enabled = !busy,
                                        )
                                        Button(
                                            onClick = { submitReply(id) },
                                            enabled = !busy,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) { Text("发送回复") }
                                    }
                                }
                            }
                            PortalSegmentedTabs(
                                options = listOf("latest" to "最新", "hot" to "最热"),
                                selected = replySort,
                                onSelect = { replySort = it },
                                enabled = !busy,
                            )
                            PortalTabContent(replySort) { _ ->
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (replies.isEmpty()) PortalEmptyCard("暂无回复，来说两句吧。")
                                    replies.forEach { rep ->
                                        val repId = rep.optLong("id")
                                        val repLiked = rep.optBoolean("liked", false)
                                        val pinned = rep.optBoolean("pinned", false)
                                        PortalCard {
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                                SquareAuthor(rep, rep.squareAvatarRef()?.let { avatarImages[it] }, Modifier.weight(1f))
                                                if (pinned) StatusPill("置顶", PortalTone.Warning)
                                            }
                                            Text(rep.field("body"), style = MaterialTheme.typography.bodyMedium)
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                TextButton(onClick = {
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
                                                }, enabled = !busy) {
                                                    PortalVectorIcon(
                                                        if (repLiked) PortalIconKind.ThumbUpFilled else PortalIconKind.ThumbUp,
                                                        if (repLiked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                        size = 14.dp,
                                                    )
                                                    Spacer(Modifier.width(4.dp))
                                                    Text((if (repLiked) "已赞 " else "赞 ") + rep.optLong("likes"))
                                                }
                                                if (data.optBoolean("canReply", false)) {
                                                    TextButton(onClick = {
                                                        replyParentId = repId
                                                        replyDrawerOpen = true
                                                    }, enabled = !busy) { Text("回复") }
                                                }
                                                if (data.optBoolean("canPin", false)) {
                                                    TextButton(onClick = {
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
                                                    }, enabled = !busy) { Text(if (pinned) "取消置顶" else "置顶") }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        SquareSubPage.PostForm -> {
                            PortalCard {
                                ChoiceMenu(
                                    "分类",
                                    postCategory,
                                    listOf("社区活动", "邻里交流", "邻里互助").map { it to it },
                                    !busy,
                                ) { postCategory = it }
                                OutlinedTextField(
                                    value = postTitle,
                                    onValueChange = { if (it.length <= 100) postTitle = it },
                                    label = { Text("标题") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    enabled = !busy,
                                )
                                OutlinedTextField(
                                    value = postTags,
                                    onValueChange = { if (it.length <= 80) postTags = it },
                                    label = { Text("标签（选填，用顿号或逗号分隔）") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    enabled = !busy,
                                )
                                OutlinedTextField(
                                    value = postBody,
                                    onValueChange = { postBody = it },
                                    label = { Text("正文内容") },
                                    minLines = 4,
                                    modifier = Modifier.fillMaxWidth(),
                                    enabled = !busy,
                                )
                                Button(
                                    onClick = ::submitPost,
                                    enabled = !busy,
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text(if (editingPostId == null) "提交发布" else "保存修改") }
                            }
                        }

                        SquareSubPage.WishDetail -> wishDetail?.let { data ->
                            val w = data.getJSONObject("wish")
                            val id = w.optLong("id")
                            val supported = w.optBoolean("supported", false)
                            PortalCard {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(w.field("title"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                                    StatusPill(w.field("statusLabel"), statusTone(w.field("statusLabel")))
                                }
                                Text(w.field("description"), style = MaterialTheme.typography.bodyLarge)
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                PortalInfoRow("提出人", w.field("author"))
                                PortalInfoRow("登记时间", w.field("createdAt"))
                                Button(
                                    onClick = { toggleWishSupport(id, !supported) },
                                    enabled = !busy,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    PortalVectorIcon(
                                        if (supported) PortalIconKind.ThumbUpFilled else PortalIconKind.ThumbUp,
                                        MaterialTheme.colorScheme.onPrimary,
                                        size = 16.dp,
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text((if (supported) "已支持 · 取消支持（" else "支持此建议（") + w.optLong("supporters") + "）")
                                }
                            }
                            val events = data.optJSONArray("events")?.entries().orEmpty()
                            if (events.isNotEmpty()) {
                                Text("社区跟进记录", style = MaterialTheme.typography.titleMedium)
                                events.forEach { ev ->
                                    PortalCard {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            StatusPill(ev.field("statusLabel"), statusTone(ev.field("statusLabel")))
                                            Text(ev.field("createdAt"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        if (ev.field("note").isNotBlank()) Text(ev.field("note"))
                                        Text(ev.field("editor"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }

                        SquareSubPage.WishForm -> {
                            PortalCard {
                                OutlinedTextField(
                                    value = wishTitle,
                                    onValueChange = { if (it.length <= 100) wishTitle = it },
                                    label = { Text("建议标题") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    enabled = !busy,
                                )
                                OutlinedTextField(
                                    value = wishDesc,
                                    onValueChange = { if (it.length <= 1200) wishDesc = it },
                                    label = { Text("建议说明") },
                                    minLines = 4,
                                    modifier = Modifier.fillMaxWidth(),
                                    enabled = !busy,
                                )
                                Button(
                                    onClick = ::submitWish,
                                    enabled = !busy,
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text("提交建议") }
                            }
                        }
                    }
                }
                }
            }
        }
    }
}
