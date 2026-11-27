package com.community.portal.android

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

private enum class Screen { Loading, Login, Register, Workspace, Profile, Password, Repairs, RepairMessages, Meals, Pets, Bills, Households, Calendar, Plans, Incidents, Staff, WorkbenchLink }

@Composable
internal fun AccountScreen(api: AccountApi, resume: Int, appearance: PortalAppearance, onAppearanceChange: (PortalAppearance) -> Unit, connectionScreen: () -> Unit) {
    val scope = rememberCoroutineScope()
    val squareState = rememberSaveableStateHolder()
    var screen by remember { mutableStateOf(Screen.Loading) }
    var workspacePage by remember { mutableStateOf(WorkspacePage.Home) }
    var unreadCount by remember { mutableLongStateOf(0) }
    var workbenchLink by remember { mutableStateOf<WorkbenchLink?>(null) }
    var staffModule by remember { mutableStateOf<StaffModule?>(null) }
    var profile by remember { mutableStateOf<JSONObject?>(null) }
    var options by remember { mutableStateOf<JSONObject?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }

    fun navigate(target: Screen) {
        screen = target
        message = ""
        error = false
    }

    fun unbind(reason: String) {
        api.clear()
        profile?.optLong("accountId")?.let { squareState.removeState(it) }
        profile = null
        workspacePage = WorkspacePage.Home
        unreadCount = 0
        navigate(Screen.Login)
        message = reason
    }

    fun call(operation: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = ""
        scope.launch {
            try {
                operation()
            } catch (failure: ApiError) {
                if (failure.code == "SESSION_EXPIRED") unbind(
                    if (screen == Screen.Loading && !api.hasRestoredSession) "请登录社区账号。"
                    else "会话已失效，请重新登录。"
                ) else {
                    error = true
                    message = failure.message.orEmpty()
                }
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: Exception) {
                error = true
                message = "暂时无法连接服务器，请检查网络后重试。"
            } finally {
                busy = false
            }
        }
    }

    fun openWorkbenchLink(link: WorkbenchLink) {
        workbenchLink = link
        navigate(Screen.WorkbenchLink)
    }

    suspend fun enter(account: JSONObject) {
        api.workspace(account)
        profile = account
        navigate(Screen.Workspace)
    }

    LaunchedEffect(resume) {
        if (screen == Screen.Loading) call { enter(api.session()) }
        else if (profile != null) call { profile = api.session() }
    }

    BackHandler(screen in listOf(Screen.Register, Screen.Profile, Screen.Password)) {
        if (!busy) navigate(when (screen) {
            Screen.Register -> Screen.Login
            Screen.Password -> Screen.Profile
            else -> Screen.Workspace
        })
    }

    BackHandler(screen == Screen.Workspace && workspacePage !in setOf(WorkspacePage.Home, WorkspacePage.Square)) {
        workspacePage = WorkspacePage.Home
    }

    val current = profile
    val role = current?.field("role").orEmpty()
    val workspacePages = workspacePages(role)
    val showNavigation = workspacePages.size > 1 && screen == Screen.Workspace
    LaunchedEffect(current?.optLong("accountId"), screen, resume) {
        if (current == null || screen != Screen.Workspace) return@LaunchedEffect
        while (true) {
            try {
                unreadCount = api.get("/messages/unread").optLong("unreadCount")
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: Exception) {
                // Keep the last successful count during a connection interruption.
            }
            delay(20_000)
        }
    }
    val avatarId = current?.optString("avatarId").orEmpty()
    var bitmap by remember(avatarId, current?.optLong("accountId")) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(avatarId, current?.optLong("accountId")) {
        if (avatarId.startsWith("upload-")) {
            try {
                bitmap = api.uploadedAvatar()
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: ApiError) {
                if (failure.code == "SESSION_EXPIRED") unbind("会话已失效，请重新登录。")
            } catch (_: Exception) {
                // Continue showing the account initial until its picture is available.
            }
        }
    }

    val upload = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && profile != null) call {
            profile = api.upload(uri)
            message = "头像已保存。"
        }
    }

    val openProfile = { navigate(Screen.Profile); call { profile = api.session() } }
    val openMessages = { navigate(Screen.RepairMessages) }
    val workspaceBackLabel = if (workspacePage == WorkspacePage.Square) "返回广场" else "工作台"
    val activeStaff = staffModule
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        PortalPageTransition(
            targetState = screen,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            forward = screen != Screen.Workspace && screen != Screen.Login && screen != Screen.Profile,
        ) { activeScreen ->
            if (activeScreen == Screen.Workspace && workspacePage == WorkspacePage.Square && current != null) {
                squareState.SaveableStateProvider(current.optLong("accountId")) {
                    SquareScreen(api, onExpired = { unbind("会话已失效，请重新登录。") }) { refreshing, refresh ->
                        WorkspaceHeading(
                            current, bitmap, busy, appearance, onAppearanceChange, unreadCount > 0,
                            openProfile, openMessages, refresh = refresh, refreshEnabled = !refreshing,
                        )
                    }
                }
                return@PortalPageTransition
            }
            when (activeScreen) {
                Screen.WorkbenchLink -> workbenchLink?.let { link ->
                    WorkbenchLinkScreen(api, link, { navigate(Screen.Workspace) },
                        { unbind("会话已失效，请重新登录。") })
                }
                Screen.Staff -> if (activeStaff != null) {
                    StaffWorkScreen(
                        api,
                        activeStaff,
                        onBack = { staffModule = null; navigate(Screen.Workspace) },
                        onExpired = { staffModule = null; unbind("会话已失效，请重新登录。") },
                    )
                }
                Screen.Incidents -> IncidentScreen(
                    api,
                    onBack = { navigate(Screen.Workspace) },
                    onExpired = { unbind("会话已失效，请重新登录。") },
                )
                Screen.RepairMessages -> InboxScreen(
                    api,
                    onBack = { navigate(Screen.Workspace) },
                    onExpired = { unbind("会话已失效，请重新登录。") },
                    onUnreadCount = { unreadCount = it },
                    onMessageRead = { unreadCount = (unreadCount - 1).coerceAtLeast(0) },
                    rootBackLabel = workspaceBackLabel,
                )
                Screen.Plans -> RecurringPlanScreen(
                    api,
                    onBack = { navigate(Screen.Workspace) },
                    onExpired = { unbind("会话已失效，请重新登录。") },
                )
                Screen.Calendar -> FamilyCalendarScreen(
                    api,
                    onBack = { navigate(Screen.Workspace) },
                    onExpired = { unbind("会话已失效，请重新登录。") },
                )
                Screen.Households -> HouseholdScreen(
                    api,
                    onBack = { navigate(Screen.Profile) },
                    onExpired = { unbind("会话已失效，请重新登录。") },
                )
                Screen.Bills -> BillScreen(
                    api,
                    onBack = { navigate(Screen.Workspace) },
                    onExpired = { unbind("会话已失效，请重新登录。") },
                )
                Screen.Pets -> PetScreen(
                    api,
                    onBack = { navigate(Screen.Workspace) },
                    onExpired = { unbind("会话已失效，请重新登录。") },
                )
                Screen.Meals -> MealScreen(
                    api,
                    onBack = { navigate(Screen.Workspace) },
                    onExpired = { unbind("会话已失效，请重新登录。") },
                )
                Screen.Repairs -> RepairScreen(
                    api = api,
                    startMessages = false,
                    onBack = { navigate(Screen.Workspace) },
                    onExpired = { unbind("会话已失效，请重新登录。") },
                )
                else -> {
                    Column(Modifier.fillMaxSize().imePadding()) {
                        when (activeScreen) {
                            Screen.Workspace -> if (current != null) WorkspaceHeading(
                                current, bitmap, busy, appearance, onAppearanceChange, unreadCount > 0,
                                openProfile = openProfile, openMessages = openMessages,
                            )
                            Screen.Profile -> PortalTopBar("个人信息", workspaceBackLabel, { navigate(Screen.Workspace) }, busy)
                            Screen.Password -> PortalTopBar("修改密码", "返回", { navigate(Screen.Profile) }, busy)
                            Screen.Register -> PortalTopBar("注册社区账号", "登录", { navigate(Screen.Login) }, busy)
                            else -> {
                                Spacer(Modifier.statusBarsPadding())
                                Box(Modifier.fillMaxWidth().height(3.dp)) {
                                    if (busy) LinearProgressIndicator(Modifier.fillMaxSize())
                                }
                            }
                        }
                        val bodyScroll = if (activeScreen == Screen.Workspace) key(workspacePage) {
                            rememberScrollState()
                        } else rememberScrollState()
                        Column(
                            Modifier.weight(1f)
                                .fillMaxWidth()
                                .verticalScroll(bodyScroll)
                                .padding(horizontal = 18.dp, vertical = 18.dp)
                                .then(if (activeScreen == Screen.Workspace && showNavigation) Modifier
                                    else Modifier.navigationBarsPadding()),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            if (message.isNotBlank()) PortalBanner(message, isError = error)
                            when (activeScreen) {
                                Screen.Loading -> {
                                    Heading("检查登录状态")
                                    Button(onClick = { call { enter(api.session()) } }, enabled = !busy) { Text("重试") }
                                    if (!busy) TextButton(onClick = { navigate(Screen.Login) }) { Text("返回登录") }
                                }
                                Screen.Login -> LoginForm(busy, onLogin = { username, password ->
                                    if (username.isBlank() || password.isEmpty()) {
                                        error = true
                                        message = "请填写账号和密码。"
                                    } else call { enter(api.login(username, password)) }
                                }, onRegister = {
                                    navigate(Screen.Register)
                                    call { options = api.options() }
                                }, onConnection = connectionScreen)
                                Screen.Register -> RegisterForm(options, busy,
                                    retry = { call { options = api.options() } },
                                    cancel = { navigate(Screen.Login) },
                                    submit = { form -> call {
                                        val result = api.send("/register", "POST", form)
                                        navigate(Screen.Login)
                                        message = result.getString("message")
                                    } })
                                Screen.Workspace -> if (current != null) {
                                    val section = when (workspacePage) {
                                        WorkspacePage.Home -> WorkbenchSection.Tasks
                                        WorkspacePage.Schedule -> WorkbenchSection.Upcoming
                                        WorkspacePage.Operations -> WorkbenchSection.Operations
                                        else -> null
                                    }
                                    if (section != null) LiveWorkbench(api, section, resume, ::openWorkbenchLink,
                                        { unbind("会话已失效，请重新登录。") })
                                    Workspace(role, workspacePage, busy,
                                    openRepairs = { navigate(Screen.Repairs) },
                                    openMeals = { navigate(Screen.Meals) },
                                    openPets = { navigate(Screen.Pets) },
                                    openBills = { navigate(Screen.Bills) },
                                    openCalendar = { navigate(Screen.Calendar) },
                                    openPlans = { navigate(Screen.Plans) },
                                    openIncidents = { navigate(Screen.Incidents) },
                                    openStaff = { module -> staffModule = module; navigate(Screen.Staff) },
                                    openOperations = { openWorkbenchLink(WorkbenchLink("运营概览", "/admin/operations")) })
                                }
                                Screen.Profile -> if (current != null) ProfileForm(current, busy,
                                    save = { fields -> call {
                                        profile = api.send("/profile", "PUT", fields)
                                        message = "个人资料已保存。"
                                    } },
                                    chooseAvatar = { avatar -> call {
                                        profile = api.send("/profile/avatar", "PUT", obj("avatarId" to avatar))
                                        message = "头像已保存。"
                                    } },
                                    upload = { upload.launch("image/*") },
                                    password = { navigate(Screen.Password) },
                                    households = { navigate(Screen.Households) },
                                    serverSettings = connectionScreen,
                                    signOut = { call {
                                        api.send("/logout", "POST")
                                        unbind("已退出登录。")
                                    } })
                                Screen.Password -> PasswordForm(busy, back = { navigate(Screen.Profile) }) { fields ->
                                    call {
                                        api.send("/profile/password", "POST", fields)
                                        unbind("密码已修改，请使用新密码登录。")
                                    }
                                }
                                else -> Unit
                            }
                        }
                    }
                }
            }
        }
        if (showNavigation) {
            WorkspaceNavigation(workspacePages, workspacePage, !busy) { page ->
                workspacePage = page
                navigate(Screen.Workspace)
            }
        }
    }
}

@Composable
private fun Heading(title: String) = Text(title, style = MaterialTheme.typography.headlineSmall)

@Composable
private fun Entry(label: String, value: String, update: (String) -> Unit,
    enabled: Boolean, secret: Boolean = false) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(value, update, Modifier.fillMaxWidth(), enabled = enabled, singleLine = true,
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else KeyboardType.Text),
        visualTransformation = if (secret && !visible) PasswordVisualTransformation() else VisualTransformation.None,
        trailingIcon = if (secret) { { TextButton(onClick = { visible = !visible }, enabled = enabled) {
            Text(if (visible) "隐藏" else "显示")
        } } } else null)
}

@Composable
private fun LoginForm(busy: Boolean, onLogin: (String, String) -> Unit,
    onRegister: () -> Unit, onConnection: () -> Unit) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    Spacer(Modifier.height(8.dp))
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = Color.Transparent,
        shadowElevation = 2.dp,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFF1F546D), Color(0xFF2F728F)),
                    ),
                )
                .padding(horizontal = 22.dp, vertical = 26.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color.White.copy(alpha = 0.16f),
                    modifier = Modifier.size(48.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        PortalVectorIcon(PortalIconKind.Community, tint = Color.White, size = 26.dp)
                    }
                }
                Text(
                    "社区一站式服务平台",
                    color = Color.White,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "便民报修 · 社区助餐 · 宠物照护 · 家庭协同",
                    color = Color.White.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
    PortalCard {
        Text("账号登录", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Entry("账号", username, { username = it }, !busy)
        Entry("密码", password, { password = it }, !busy, secret = true)
        Spacer(Modifier.height(4.dp))
        Button(
            onClick = { onLogin(username, password) },
            enabled = !busy,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            Text("登录", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(onClick = onRegister, enabled = !busy) { Text("注册社区账号") }
        TextButton(onClick = onConnection, enabled = !busy) { Text("设置后端地址") }
    }
}

private fun obj(vararg fields: Pair<String, Any?>) =
    JSONObject().apply { fields.forEach { (name, value) -> put(name, value ?: JSONObject.NULL) } }

internal fun JSONArray.entries(): List<JSONObject> = List(length()) { getJSONObject(it) }

@Composable
internal fun ChoiceMenu(label: String, selected: String, choices: List<Pair<String, String>>,
    enabled: Boolean, change: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val current = choices.firstOrNull { it.first == selected }?.second ?: "请选择"
    Box(Modifier.fillMaxWidth()) {
        Surface(
            onClick = { expanded = true },
            enabled = enabled,
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        current,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = if (choices.any { it.first == selected }) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    "▾",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            choices.forEach { (id, name) ->
                DropdownMenuItem(text = { Text(name) }, onClick = { expanded = false; change(id) })
            }
        }
    }
}

@Composable
private fun RegisterForm(options: JSONObject?, busy: Boolean, retry: () -> Unit,
    cancel: () -> Unit, submit: (JSONObject) -> Unit) {
    var role by remember { mutableStateOf("") }
    var community by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var invitation by remember { mutableStateOf("") }
    Heading("注册社区账号")
    if (options == null) {
        Button(onClick = retry, enabled = !busy) { Text("重新加载注册选项") }
    } else {
        val roles = options.getJSONArray("identities").entries().map { it.getString("id") to it.getString("label") }
        val communities = options.getJSONArray("communities").entries().map { it.getLong("id").toString() to it.getString("name") }
        ChoiceMenu("身份", role, roles, !busy) { role = it; if (it != "ADMIN") invitation = "" }
        ChoiceMenu("所属社区", community, communities, !busy) { community = it }
        Text(when (role) {
            "ADMIN" -> "请填写所属社区发放的一次性管理员邀请。"
            "RESIDENT" -> "注册后可直接登录。"
            "" -> "居民可自助注册，工作人员须由所属社区审核。"
            else -> "请等待所属社区审核。可联系社区查询结果。"
        })
        Entry("账号", username, { username = it }, !busy)
        Entry("显示名称", name, { name = it }, !busy)
        if (role == "ADMIN") Entry("管理员邀请", invitation, { invitation = it }, !busy)
        Entry("密码", password, { password = it }, !busy, true)
        Entry("确认密码", confirm, { confirm = it }, !busy, true)
        Button(enabled = !busy, onClick = {
            submit(obj("identity" to role.takeIf { it.isNotBlank() }, "communityId" to community.toLongOrNull(),
                "username" to username, "displayName" to name, "password" to password,
                "confirmPassword" to confirm, "invitation" to invitation))
        }) { Text("提交注册") }
    }
    TextButton(onClick = cancel, enabled = !busy) { Text("返回登录") }
}

@Composable
private fun Avatar(profile: JSONObject, bitmap: Bitmap?) {
    val preset = when (profile.optString("avatarId")) {
        "mountain" -> R.drawable.avatar_mountain
        "moon" -> R.drawable.avatar_moon
        "flower" -> R.drawable.avatar_flower
        "book" -> R.drawable.avatar_book
        "cloud" -> R.drawable.avatar_cloud
        "cat" -> R.drawable.avatar_cat
        else -> null
    }
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.size(38.dp)) {
        when {
            bitmap != null -> Image(bitmap.asImageBitmap(), "当前头像", contentScale = ContentScale.Crop)
            preset != null -> Image(painterResource(preset), "当前头像", Modifier.clip(CircleShape))
            else -> Box(contentAlignment = Alignment.Center) { Text(profile.getString("initial")) }
        }
    }
}

private enum class WorkspacePage(val label: String, val icon: PortalIconKind) {
    Home("工作台", PortalIconKind.Community),
    Services("服务", PortalIconKind.Repair),
    Schedule("日程", PortalIconKind.Calendar),
    Operations("运营", PortalIconKind.Recurring),
    Community("广场", PortalIconKind.Square),
    Square("邻里广场", PortalIconKind.Square),
}

private fun workspacePages(role: String) = when (role) {
    "RESIDENT" -> listOf(WorkspacePage.Home, WorkspacePage.Services, WorkspacePage.Schedule, WorkspacePage.Square)
    "ADMIN" -> listOf(WorkspacePage.Home, WorkspacePage.Services, WorkspacePage.Operations, WorkspacePage.Community)
    else -> listOf(WorkspacePage.Home)
}

private fun workspaceItems(role: String, page: WorkspacePage): List<String> = when (role) {
    "RESIDENT" -> when (page) {
        WorkspacePage.Home -> listOf("家庭日历", "异常中心", "报修与便民", "水电账单")
        WorkspacePage.Services -> listOf("报修与便民", "社区助餐", "宠物照护", "水电账单", "异常中心")
        WorkspacePage.Schedule -> listOf("家庭日历", "周期计划")
        else -> emptyList()
    }
    "ADMIN" -> when (page) {
        WorkspacePage.Home -> listOf("水电管理", "报修与便民")
        WorkspacePage.Services -> listOf("水电管理", "户号关联", "报修与便民", "异常中心", "账号审核", "宠物照护审核", "拒绝派单申请")
        WorkspacePage.Operations -> listOf("运营概览", "社区基础资料", "合作人员", "家庭业务交接", "家庭归属核对")
        WorkspacePage.Community -> listOf("帖子审核", "处理举报", "活动管理", "愿望清单")
        else -> emptyList()
    }
    "PARTNER" -> listOf("我的派单")
    "RESTAURANT" -> listOf("助餐订单", "周期订单变更", "菜单和供餐")
    "COURIER" -> listOf("我的配送")
    "CARER" -> listOf("照护需求与任务", "周期到访变更")
    else -> emptyList()
}

@Composable
private fun WorkspaceHeading(profile: JSONObject, bitmap: Bitmap?, busy: Boolean, appearance: PortalAppearance,
    onAppearanceChange: (PortalAppearance) -> Unit, hasUnread: Boolean, openProfile: () -> Unit,
    openMessages: () -> Unit, refresh: (() -> Unit)? = null, refreshEnabled: Boolean = true) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = openProfile, enabled = !busy,
                    modifier = Modifier.semantics { contentDescription = "个人信息" }) {
                    Avatar(profile, bitmap)
                }
                Spacer(Modifier.weight(1f))
                PortalAppearanceButtons(appearance, onAppearanceChange)
                if (refresh != null) {
                    IconButton(onClick = refresh, enabled = refreshEnabled,
                        modifier = Modifier.semantics { contentDescription = "刷新广场" }) {
                        PortalVectorIcon(PortalIconKind.Refresh, MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                IconButton(onClick = openMessages, enabled = !busy, modifier = Modifier.semantics {
                    contentDescription = if (hasUnread) "消息，有未读消息" else "消息"
                }) {
                    Box {
                        PortalVectorIcon(PortalIconKind.Envelope, MaterialTheme.colorScheme.onSurfaceVariant)
                        if (hasUnread) UnreadDot(Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-1).dp))
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
private fun WorkspaceNavigation(pages: List<WorkspacePage>, activePage: WorkspacePage,
    enabled: Boolean, select: (WorkspacePage) -> Unit) {
    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
        pages.forEach { page ->
            NavigationBarItem(
                selected = activePage == page,
                onClick = { if (page != activePage) select(page) },
                enabled = enabled,
                icon = {
                    PortalVectorIcon(page.icon, if (activePage == page) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant)
                },
                label = { Text(page.label, maxLines = 1) },
                colors = NavigationBarItemDefaults.colors(indicatorColor = MaterialTheme.colorScheme.primaryContainer),
            )
        }
    }
}

private data class ServiceStyle(val icon: PortalIconKind, val subtitle: String, val bg: Color, val fg: Color)

private fun serviceStyle(name: String): ServiceStyle = when (name) {
    "报修与便民" -> ServiceStyle(PortalIconKind.Repair, "报修 · 送水 · 疏通", Color(0xFFE3F1F6), Color(0xFF1A5872))
    "站内消息" -> ServiceStyle(PortalIconKind.Message, "工单进度与提醒", Color(0xFFE7EEFA), Color(0xFF28559A))
    "社区助餐" -> ServiceStyle(PortalIconKind.Meal, "订餐 · 配送 · 到店", Color(0xFFFFEFE6), Color(0xFFB54D1E))
    "宠物照护" -> ServiceStyle(PortalIconKind.Pet, "上门喂养 · 回执验收", Color(0xFFE5F4EB), Color(0xFF1F6E43))
    "水电账单" -> ServiceStyle(PortalIconKind.Bill, "缴费反馈与凭证", Color(0xFFE4F4F6), Color(0xFF156570))
    "家庭日历" -> ServiceStyle(PortalIconKind.Calendar, "月历议程 · 备忘录", Color(0xFFECEBFA), Color(0xFF47429A))
    "周期计划" -> ServiceStyle(PortalIconKind.Recurring, "定期助餐与照护", Color(0xFFDCEEF5), Color(0xFF15455B))
    "异常中心" -> ServiceStyle(PortalIconKind.Incident, "服务异常跟踪与反馈", Color(0xFFFDECEC), Color(0xFFB3261E))
    "邻里广场" -> ServiceStyle(PortalIconKind.Square, "话题 · 活动 · 愿望清单", Color(0xFFE6F4F1), Color(0xFF146356))
    "我的派单" -> ServiceStyle(PortalIconKind.Repair, "接单处理与提交结果", Color(0xFFE3F1F6), Color(0xFF1A5872))
    "助餐订单" -> ServiceStyle(PortalIconKind.Meal, "接单 · 备餐 · 分派配送", Color(0xFFFFEFE6), Color(0xFFB54D1E))
    "我的配送" -> ServiceStyle(PortalIconKind.Meal, "取餐 · 配送 · 登记送达", Color(0xFFFFEFE6), Color(0xFFB54D1E))
    "周期订单变更", "周期到访变更" -> ServiceStyle(PortalIconKind.Recurring, "审批居民单次变更", Color(0xFFDCEEF5), Color(0xFF15455B))
    "照护需求与任务" -> ServiceStyle(PortalIconKind.Pet, "到访登记与清单完成", Color(0xFFE5F4EB), Color(0xFF1F6E43))
    "账号审核" -> ServiceStyle(PortalIconKind.Community, "审批工作人员注册", Color(0xFFE7EEFA), Color(0xFF28559A))
    "帖子审核" -> ServiceStyle(PortalIconKind.Square, "邻里广场内容审核", Color(0xFFE6F4F1), Color(0xFF146356))
    "活动管理" -> ServiceStyle(PortalIconKind.Calendar, "查看与管理社区活动", Color(0xFFECEBFA), Color(0xFF47429A))
    "愿望清单" -> ServiceStyle(PortalIconKind.Message, "登记与更新处理进度", Color(0xFFE4F4F6), Color(0xFF156570))
    "菜单和供餐" -> ServiceStyle(PortalIconKind.Meal, "餐厅时段与菜品目录", Color(0xFFFFEFE6), Color(0xFFB54D1E))
    "户号关联" -> ServiceStyle(PortalIconKind.Bill, "审核居民提交的户号", Color(0xFFE4F4F6), Color(0xFF156570))
    "运营概览" -> ServiceStyle(PortalIconKind.Calendar, "查看社区业务统计", Color(0xFFECEBFA), Color(0xFF47429A))
    "水电管理" -> ServiceStyle(PortalIconKind.Bill, "账单核查与缴费审核", Color(0xFFE4F4F6), Color(0xFF156570))
    "宠物照护审核" -> ServiceStyle(PortalIconKind.Pet, "审批照护者接单资格", Color(0xFFE5F4EB), Color(0xFF1F6E43))
    "拒绝派单申请" -> ServiceStyle(PortalIconKind.Incident, "审批照护拒绝派单", Color(0xFFFDECEC), Color(0xFFB3261E))
    "社区基础资料" -> ServiceStyle(PortalIconKind.Community, "餐厅 · 设施 · 检查费", Color(0xFFE7EEFA), Color(0xFF28559A))
    "合作人员" -> ServiceStyle(PortalIconKind.Repair, "维修合作档案与状态", Color(0xFFE3F1F6), Color(0xFF1A5872))
    "家庭业务交接" -> ServiceStyle(PortalIconKind.Recurring, "撤权后在办事项交接", Color(0xFFDCEEF5), Color(0xFF15455B))
    "家庭归属核对" -> ServiceStyle(PortalIconKind.Calendar, "成员冲突与在册家庭", Color(0xFFECEBFA), Color(0xFF47429A))
    "处理举报" -> ServiceStyle(PortalIconKind.Square, "邻里广场举报核查", Color(0xFFE6F4F1), Color(0xFF146356))
    else -> ServiceStyle(PortalIconKind.Default, "网页办理", Color(0xFFEDF1F5), Color(0xFF536574))
}

@Composable
private fun Workspace(role: String, page: WorkspacePage, busy: Boolean, openRepairs: () -> Unit,
    openMeals: () -> Unit, openPets: () -> Unit, openBills: () -> Unit, openCalendar: () -> Unit,
    openPlans: () -> Unit, openIncidents: () -> Unit, openStaff: (StaffModule) -> Unit,
    openOperations: () -> Unit) {
    val items = workspaceItems(role, page).mapNotNull { item ->
        val target: (() -> Unit)? = when (role) {
            "RESIDENT" -> when (item) {
                "报修与便民" -> openRepairs
                "社区助餐" -> openMeals
                "宠物照护" -> openPets
                "水电账单" -> openBills
                "家庭日历" -> openCalendar
                "周期计划" -> openPlans
                "异常中心" -> openIncidents
                else -> null
            }
            "PARTNER" -> when (item) {
                "我的派单" -> { { openStaff(StaffModule.RepairDispatches) } }
                else -> null
            }
            "RESTAURANT" -> when (item) {
                "助餐订单" -> { { openStaff(StaffModule.MealOrders) } }
                "周期订单变更" -> { { openStaff(StaffModule.PlanChanges) } }
                "菜单和供餐" -> { { openStaff(StaffModule.RestaurantMenu) } }
                else -> null
            }
            "COURIER" -> when (item) {
                "我的配送" -> { { openStaff(StaffModule.CourierDeliveries) } }
                else -> null
            }
            "CARER" -> when (item) {
                "照护需求与任务" -> { { openStaff(StaffModule.CarerTasks) } }
                "周期到访变更" -> { { openStaff(StaffModule.PlanChanges) } }
                else -> null
            }
            "ADMIN" -> when (item) {
                "水电管理" -> { { openStaff(StaffModule.AdminBills) } }
                "户号关联" -> { { openStaff(StaffModule.AdminUtilityLinks) } }
                "运营概览" -> openOperations
                "报修与便民" -> { { openStaff(StaffModule.AdminRepairs) } }
                "异常中心" -> { { openStaff(StaffModule.AdminIncidents) } }
                "账号审核" -> { { openStaff(StaffModule.AdminRegistrations) } }
                "宠物照护审核" -> { { openStaff(StaffModule.AdminPetQualifications) } }
                "拒绝派单申请" -> { { openStaff(StaffModule.AdminPetRefusals) } }
                "社区基础资料" -> { { openStaff(StaffModule.AdminCatalog) } }
                "合作人员" -> { { openStaff(StaffModule.AdminPartners) } }
                "家庭业务交接" -> { { openStaff(StaffModule.AdminHandoffs) } }
                "家庭归属核对" -> { { openStaff(StaffModule.AdminHouseholdAudit) } }
                "帖子审核" -> { { openStaff(StaffModule.AdminPostReviews) } }
                "处理举报" -> { { openStaff(StaffModule.AdminReports) } }
                "活动管理" -> { { openStaff(StaffModule.AdminEvents) } }
                "愿望清单" -> { { openStaff(StaffModule.AdminWishes) } }
                else -> null
            }
            else -> null
        }
        target?.let { item to it }
    }
    if (page == WorkspacePage.Home) {
        Text("常用入口", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items.chunked(2).forEach { rowItems ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                rowItems.forEach { (item, action) ->
                    val style = serviceStyle(item)
                    val interaction = remember { MutableInteractionSource() }
                    val pressed by interaction.collectIsPressedAsState()
                    val scale by animateFloatAsState(
                        targetValue = if (pressed) 0.96f else 1f,
                        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
                        label = "tile-press",
                    )
                    Card(
                        onClick = action,
                        enabled = !busy,
                        interactionSource = interaction,
                        modifier = Modifier.weight(1f).graphicsLayer { scaleX = scale; scaleY = scale },
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    ) {
                        Column(
                            Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PortalIconBadge(style.icon, style.bg, style.fg, sizeDp = 40)
                            Text(
                                item,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                style.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (rowItems.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

internal fun JSONObject.field(name: String): String = if (isNull(name)) "" else optString(name)

@Composable
private fun ProfileForm(profile: JSONObject, busy: Boolean, save: (JSONObject) -> Unit,
    chooseAvatar: (String) -> Unit, upload: () -> Unit, password: () -> Unit, households: () -> Unit,
    serverSettings: () -> Unit, signOut: () -> Unit) {
    var name by remember(profile.field("displayName")) { mutableStateOf(profile.field("displayName")) }
    var phone by remember(profile.field("phone")) { mutableStateOf(profile.field("phone")) }
    var email by remember(profile.field("email")) { mutableStateOf(profile.field("email")) }
    val choices = profile.getJSONArray("avatars").entries().map { it.getString("id") to it.getString("label") }
    PortalCard {
        Text(profile.getString("displayName"), style = MaterialTheme.typography.titleLarge)
        Text(profile.getString("communityName") + " · " + profile.getString("roleName"),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        PortalInfoRow("账号", profile.getString("username"))
        if (profile.field("role") == "RESIDENT") {
            OutlinedButton(onClick = households, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("家庭档案与授权") }
        }
    }
    PortalCard {
        Text("基本资料", style = MaterialTheme.typography.titleMedium)
        Entry("姓名", name, { name = it }, !busy)
        Entry("手机号", phone, { phone = it }, !busy)
        Entry("邮箱", email, { email = it }, !busy)
        Button(
            onClick = { save(obj("displayName" to name, "phone" to phone, "email" to email)) },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("保存个人资料") }
    }
    PortalCard {
        Text("头像与安全", style = MaterialTheme.typography.titleMedium)
        ChoiceMenu("预设头像", profile.field("avatarId"), choices, !busy, chooseAvatar)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = upload, enabled = !busy, modifier = Modifier.weight(1f)) { Text("上传头像") }
            OutlinedButton(onClick = password, enabled = !busy, modifier = Modifier.weight(1f)) { Text("修改密码") }
        }
    }
    TextButton(onClick = serverSettings, enabled = !busy) { Text("设置后端地址") }
    OutlinedButton(onClick = signOut, enabled = !busy) { Text("退出登录") }
}

@Composable
private fun PasswordForm(busy: Boolean, back: () -> Unit, save: (JSONObject) -> Unit) {
    var current by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    PortalCard {
        Text("修改密码", style = MaterialTheme.typography.titleLarge)
        Entry("当前密码", current, { current = it }, !busy, true)
        Entry("新密码", replacement, { replacement = it }, !busy, true)
        Entry("确认新密码", confirmation, { confirmation = it }, !busy, true)
        Button(
            onClick = { save(obj("currentPassword" to current, "newPassword" to replacement, "confirmPassword" to confirmation)) },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("保存新密码") }
    }
    TextButton(onClick = back, enabled = !busy) { Text("‹ 取消") }
}
