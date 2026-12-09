package com.community.portal.android

import android.Manifest
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalTime

private enum class Screen {
    Loading, Login, Register, Workspace, Profile, Password, Repairs, RepairMessages, Meals, Pets,
    Bills, Households, Calendar, Plans, Incidents, Mutual, Health, Staff, WorkbenchLink,
}

@Composable
internal fun AccountScreen(
    api: AccountApi,
    resume: Int,
    appearance: PortalAppearance,
    onAppearanceChange: (PortalAppearance) -> Unit,
    onPickBackground: (() -> Unit)? = null,
    onClearBackground: (() -> Unit)? = null,
    openMessagesSignal: Boolean = false,
    openMessageId: Long = 0L,
    onConsumedMessagesSignal: () -> Unit = {},
    connectionScreen: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val workspaceState = rememberSaveableStateHolder()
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
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var activeDueDose by remember { mutableStateOf<JSONObject?>(null) }
    var latestHealthBoard by remember { mutableStateOf<JSONObject?>(null) }
    var squareInSubPage by remember { mutableStateOf(false) }
    var requestedNotif by remember { mutableStateOf(false) }
    var initialInboxMessageId by remember { mutableLongStateOf(0L) }
    var householdsReturnScreen by remember { mutableStateOf(Screen.Workspace) }
    var showServiceSearch by remember { mutableStateOf(false) }

    fun navigate(target: Screen) {
        screen = target
        message = ""
        error = false
    }

    fun unbind(reason: String) {
        cancelBackgroundMessagePolling(context)
        focusManager.clearFocus(force = true)
        api.clear()
        WorkspacePage.entries.forEach { workspaceState.removeState(it.name) }
        staffModule = null
        workbenchLink = null
        bitmap = null
        profile = null
        activeDueDose = null
        latestHealthBoard = null
        squareInSubPage = false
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
                    if (screen == Screen.Loading && !api.hasRestoredSession) ""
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

    val current = profile
    val role = current?.field("role").orEmpty()
    val squareFeed = remember(api, current?.optLong("accountId")) { SquareHomeFeed() }
    val workspacePages = workspacePages(role)
    val showNavigation = current != null && workspacePages.size > 1 && screen == Screen.Workspace &&
        !(workspacePage == WorkspacePage.Square && squareInSubPage)
    LaunchedEffect(current?.optLong("accountId"), openMessagesSignal, openMessageId) {
        if (current != null && openMessagesSignal) {
            initialInboxMessageId = openMessageId
            navigate(Screen.RepairMessages)
            onConsumedMessagesSignal()
        }
    }
    LaunchedEffect(current?.optLong("accountId"), resume) {
        val accountId = current?.optLong("accountId") ?: 0L
        if (current == null || accountId <= 0L) return@LaunchedEffect
        scheduleBackgroundMessagePolling(context, api.endpoint, accountId)
        while (true) {
            try {
                unreadCount = checkAndNotifyNewMessages(context, api, accountId)
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: Exception) {
                // Keep the last successful count during a connection interruption.
            }
            delay(10_000)
        }
    }
    val avatarId = current?.optString("avatarId").orEmpty()
    LaunchedEffect(avatarId, current?.optLong("accountId")) {
        bitmap = null
        if (current != null && avatarId.startsWith("upload-")) {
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

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(current?.optLong("accountId"), role) {
        if (current == null) return@LaunchedEffect
        ensureMessageNotificationChannel(context)
        if (role == "RESIDENT") {
            ensureMedicationChannel(context)
        }
        if (!requestedNotif && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission(context)) {
            requestedNotif = true
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    LaunchedEffect(current?.optLong("accountId"), role, resume) {
        if (current == null || role != "RESIDENT") return@LaunchedEffect
        while (true) {
            try {
                val healthBoard = api.get("/health")
                latestHealthBoard = healthBoard
                val plans = healthBoard.optJSONArray("plans")?.entries().orEmpty()
                scheduleMedicationReminders(context, plans)
                val todayDoses = healthBoard.optJSONArray("todayDoses")?.entries().orEmpty()
                val due = findFirstDueUntakenDose(context, todayDoses)
                if (due != null) {
                    val planId = due.optLong("planId", 0L)
                    if (planId > 0L) {
                        markDoseAlerted(context, planId)
                        showMedicationNotificationNow(
                            context = context,
                            planId = planId,
                            medicine = due.field("medicineName"),
                            dosage = due.field("dosage"),
                            timing = due.field("mealTimingLabel"),
                            remindTime = due.field("remindTime"),
                        )
                        if (activeDueDose?.optLong("planId") != planId) {
                            activeDueDose = due
                        }
                    }
                }
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: Exception) {
                // Keep polling quietly while offline.
            }
            delay(20_000)
        }
    }

    val upload = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && profile != null) call {
            profile = api.upload(uri)
            message = "头像已保存。"
        }
    }

    val openProfile = { navigate(Screen.Profile); call { profile = api.session() } }
    val openMessages = { initialInboxMessageId = 0L; navigate(Screen.RepairMessages) }
    val openHouseholds: (Screen) -> Unit = { returnTarget ->
        householdsReturnScreen = returnTarget
        navigate(Screen.Households)
    }
    val workspaceBackLabel = if (workspacePage == WorkspacePage.Square) "返回广场" else "工作台"
    val activeStaff = staffModule
    val rootBg = if (LocalHasBackground.current) Color.Transparent else MaterialTheme.colorScheme.background
    val heroStatusBar = screen == Screen.Workspace &&
        !(workspacePage == WorkspacePage.Square && !squareInSubPage) &&
        !LocalHasBackground.current
    PortalStatusBarStyle(lightIcons = LocalPortalDark.current || heroStatusBar)

    @Composable
    fun MainContent(onOpenDrawer: () -> Unit) {
        Column(Modifier.fillMaxSize().background(rootBg)) {
            PortalPageTransition(
                targetState = screen,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                forward = screen != Screen.Workspace && screen != Screen.Login && screen != Screen.Profile,
            ) { activeScreen ->
                when (activeScreen) {
                    Screen.Workspace -> if (current != null) {
                        val expired = { unbind("会话已失效，请重新登录。") }
                        val workbench = key(current.optLong("accountId")) {
                            rememberWorkbenchFeed(api, resume, expired)
                        }
                        PortalFadeContent(workspacePage, Modifier.fillMaxSize()) { activePage ->
                            workspaceState.SaveableStateProvider(activePage.name) {
                                if (activePage == WorkspacePage.Square) {
                                    SquareScreen(
                                        api = api,
                                        feed = squareFeed,
                                        onExpired = expired,
                                        onSubPageChanged = { squareInSubPage = it },
                                    ) { _, _ ->
                                        WorkspaceHeading(
                                            current, bitmap, busy, appearance, onAppearanceChange,
                                            unreadCount, onOpenDrawer, openProfile, openMessages,
                                            onPickBackground = onPickBackground,
                                            onClearBackground = onClearBackground,
                                            brandHero = false,
                                        )
                                    }
                                } else {
                                    Column(Modifier.fillMaxSize().imePadding()) {
                                        if (activePage != WorkspacePage.Home) {
                                            WorkspaceHeading(
                                                current, bitmap, busy, appearance, onAppearanceChange,
                                                unreadCount, onOpenDrawer, openProfile, openMessages,
                                                onPickBackground = onPickBackground,
                                                onClearBackground = onClearBackground,
                                                brandHero = true,
                                            )
                                        }
                                        Column(
                                            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                                                .then(if (workspacePages.size <= 1) Modifier.navigationBarsPadding() else Modifier),
                                        ) {
                                            if (activePage == WorkspacePage.Home) {
                                                BigTechHomeHeroSection(
                                                    profile = current,
                                                    role = role,
                                                    bitmap = bitmap,
                                                    busy = busy,
                                                    appearance = appearance,
                                                    onAppearanceChange = onAppearanceChange,
                                                    unreadCount = unreadCount,
                                                    feedData = workbench.data,
                                                    canOpenSchedule = WorkspacePage.Schedule in workspacePages,
                                                    onOpenDrawer = onOpenDrawer,
                                                    onOpenProfile = openProfile,
                                                    onOpenMessages = openMessages,
                                                    onOpenSchedule = { workspacePage = WorkspacePage.Schedule },
                                                    onOpenSearch = { showServiceSearch = true },
                                                    onPickBackground = onPickBackground,
                                                    onClearBackground = onClearBackground,
                                                )
                                            }
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                            ) {
                                                if (message.isNotBlank()) PortalBanner(message, isError = error)
                                                if (activePage == WorkspacePage.Home) {
                                                    if (role == "RESIDENT") {
                                                        BigTechQuickDock(
                                                            busy = busy,
                                                            onOpenHealth = { navigate(Screen.Health) },
                                                            onOpenMeals = { navigate(Screen.Meals) },
                                                            onOpenCalendar = { navigate(Screen.Calendar) },
                                                            onOpenMutual = { navigate(Screen.Mutual) },
                                                            onOpenRepairs = { navigate(Screen.Repairs) },
                                                            onOpenBills = { navigate(Screen.Bills) },
                                                            onOpenPets = { navigate(Screen.Pets) },
                                                            onOpenHouseholds = { openHouseholds(Screen.Workspace) },
                                                        )
                                                        BigTechMedicationHeroCard(
                                                            healthBoard = latestHealthBoard,
                                                            busy = busy,
                                                            onTakeDose = { planId, medicineName ->
                                                                call {
                                                                    api.send(
                                                                        "/health/medications/$planId/dose",
                                                                        "POST",
                                                                        JSONObject().put("taken", true),
                                                                    )
                                                                    latestHealthBoard = api.get("/health")
                                                                    message = "已记录「$medicineName」今日服药完成。"
                                                                }
                                                            },
                                                            onOpenHealth = { navigate(Screen.Health) },
                                                        )
                                                        WorkbenchContent(
                                                            feed = workbench,
                                                            section = WorkbenchSection.UpcomingCompact,
                                                            openLink = ::openWorkbenchLink,
                                                            onOpenAllUpcoming = if (WorkspacePage.Schedule in workspacePages) {
                                                                { workspacePage = WorkspacePage.Schedule }
                                                            } else null,
                                                        )
                                                    } else {
                                                        WorkbenchElderModeCard(
                                                            enabled = appearance.elderMode,
                                                            onToggle = { enabled ->
                                                                onAppearanceChange(appearance.copy(elderMode = enabled))
                                                            },
                                                        )
                                                    }
                                                }
                                                val section = when (activePage) {
                                                    WorkspacePage.Home -> WorkbenchSection.Tasks
                                                    WorkspacePage.Schedule -> WorkbenchSection.Upcoming
                                                    WorkspacePage.Operations -> WorkbenchSection.Operations
                                                    else -> null
                                                }
                                                if (section != null) WorkbenchContent(workbench, section, ::openWorkbenchLink)
                                                if (role == "RESIDENT" && activePage == WorkspacePage.Services) {
                                                    ResidentServicesHub(
                                                        busy = busy,
                                                        onSearchClick = { showServiceSearch = true },
                                                        onOpenMutual = { navigate(Screen.Mutual) },
                                                        onOpenMeals = { navigate(Screen.Meals) },
                                                        onOpenRepairs = { navigate(Screen.Repairs) },
                                                        onOpenBills = { navigate(Screen.Bills) },
                                                        onOpenPlans = { navigate(Screen.Plans) },
                                                        onOpenHealth = { navigate(Screen.Health) },
                                                        onOpenHouseholds = { openHouseholds(Screen.Workspace) },
                                                        onOpenPets = { navigate(Screen.Pets) },
                                                        onOpenCalendar = { navigate(Screen.Calendar) },
                                                        onOpenSquare = { workspacePage = WorkspacePage.Square },
                                                        onOpenIncidents = { navigate(Screen.Incidents) },
                                                        onOpenProfile = openProfile,
                                                    )
                                                } else if (!(role == "RESIDENT" && activePage == WorkspacePage.Home)) {
                                                    Workspace(
                                                        role, activePage, busy,
                                                        openRepairs = { navigate(Screen.Repairs) },
                                                        openMeals = { navigate(Screen.Meals) },
                                                        openPets = { navigate(Screen.Pets) },
                                                        openBills = { navigate(Screen.Bills) },
                                                        openCalendar = { navigate(Screen.Calendar) },
                                                        openPlans = { navigate(Screen.Plans) },
                                                        openIncidents = { navigate(Screen.Incidents) },
                                                        openMutual = { navigate(Screen.Mutual) },
                                                        openHealth = { navigate(Screen.Health) },
                                                        openStaff = { module -> staffModule = module; navigate(Screen.Staff) },
                                                        openOperations = {
                                                            openWorkbenchLink(WorkbenchLink("运营概览", "/admin/operations"))
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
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
                    Screen.Mutual -> MutualScreen(
                        api,
                        onBack = { navigate(Screen.Workspace) },
                        onExpired = { unbind("会话已失效，请重新登录。") },
                    )
                    Screen.Health -> HealthScreen(
                        api,
                        onBack = { navigate(Screen.Workspace) },
                        onExpired = { unbind("会话已失效，请重新登录。") },
                    )
                    Screen.RepairMessages -> InboxScreen(
                        api,
                        onBack = { initialInboxMessageId = 0L; navigate(Screen.Workspace) },
                        onExpired = { unbind("会话已失效，请重新登录。") },
                        onUnreadCount = { unreadCount = it },
                        onMessageRead = { unreadCount = (unreadCount - 1).coerceAtLeast(0) },
                        rootBackLabel = workspaceBackLabel,
                        onOpenSquare = {
                            workspacePage = if (role == "ADMIN") WorkspacePage.Community else WorkspacePage.Square
                            navigate(Screen.Workspace)
                        },
                        initialMessageId = initialInboxMessageId,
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
                        onBack = { navigate(householdsReturnScreen) },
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
                            Column(
                                Modifier.weight(1f)
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                                    .navigationBarsPadding(),
                                verticalArrangement = Arrangement.spacedBy(11.dp),
                            ) {
                                if (message.isNotBlank() && activeScreen !in setOf(Screen.Login, Screen.Register)) {
                                    PortalBanner(message, isError = error)
                                }
                                when (activeScreen) {
                                    Screen.Loading -> {
                                        PortalCard {
                                            Text("检查登录状态", style = MaterialTheme.typography.titleMedium)
                                            Button(
                                                onClick = { call { enter(api.session()) } },
                                                enabled = !busy,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.fillMaxWidth().height(46.dp),
                                            ) { Text("重试") }
                                            if (!busy) {
                                                OutlinedButton(
                                                    onClick = { navigate(Screen.Login) },
                                                    shape = RoundedCornerShape(12.dp),
                                                    modifier = Modifier.fillMaxWidth(),
                                                ) { Text("返回登录") }
                                            }
                                        }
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
                                    Screen.Profile -> if (current != null) ProfileForm(current, bitmap, busy,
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
                                        serverSettings = connectionScreen,
                                        signOut = { call {
                                            runCatching { api.send("/logout", "POST") }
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
                    message = ""
                    error = false
                }
            }
        }
        if ((screen == Screen.Login || screen == Screen.Register) && message.isNotBlank()) {
            AlertDialog(
                onDismissRequest = { message = ""; error = false },
                shape = RoundedCornerShape(18.dp),
                title = {
                    Text(
                        when {
                            error && screen == Screen.Login -> "登录提示"
                            error && screen == Screen.Register -> "注册提示"
                            else -> "提示"
                        },
                    )
                },
                text = { Text(message) },
                confirmButton = {
                    Button(
                        onClick = { message = ""; error = false },
                        shape = RoundedCornerShape(10.dp),
                    ) { Text("知道了") }
                },
            )
        }
    }

    if (current != null) {
        key(current.optLong("accountId")) {
            val drawerState = rememberDrawerState(DrawerValue.Closed)
            BackHandler(drawerState.isOpen) {
                scope.launch { drawerState.close() }
            }
            BackHandler(screen in listOf(Screen.Profile, Screen.Password) && !drawerState.isOpen) {
                if (!busy) navigate(if (screen == Screen.Password) Screen.Profile else Screen.Workspace)
            }
            BackHandler(
                screen == Screen.Workspace &&
                    workspacePage !in setOf(WorkspacePage.Home, WorkspacePage.Square) &&
                    !drawerState.isOpen,
            ) {
                workspacePage = WorkspacePage.Home
            }
            ModalNavigationDrawer(
                drawerState = drawerState,
                gesturesEnabled = screen == Screen.Workspace,
                drawerContent = {
                    PortalDrawerSheet(
                        profile = current,
                        bitmap = bitmap,
                        role = role,
                        unreadCount = unreadCount,
                        onSelectDestination = { action ->
                            scope.launch {
                                drawerState.close()
                                action()
                            }
                        },
                        onOpenSquare = {
                            scope.launch {
                                drawerState.close()
                                workspacePage = if (role == "ADMIN") WorkspacePage.Community else WorkspacePage.Square
                                navigate(Screen.Workspace)
                            }
                        },
                        onOpenMessages = {
                            scope.launch {
                                drawerState.close()
                                openMessages()
                            }
                        },
                        onOpenProfile = {
                            scope.launch {
                                drawerState.close()
                                openProfile()
                            }
                        },
                        onOpenHouseholds = {
                            scope.launch {
                                drawerState.close()
                                openHouseholds(Screen.Workspace)
                            }
                        },
                        onOpenConnection = {
                            scope.launch {
                                drawerState.close()
                                connectionScreen()
                            }
                        },
                        onSignOut = {
                            scope.launch {
                                drawerState.close()
                                call {
                                    runCatching { api.send("/logout", "POST") }
                                    unbind("已退出登录。")
                                }
                            }
                        },
                        onOpenService = { name ->
                            scope.launch {
                                drawerState.close()
                                when (role) {
                                    "RESIDENT" -> when (name) {
                                        "报修与便民" -> navigate(Screen.Repairs)
                                        "社区助餐" -> navigate(Screen.Meals)
                                        "宠物照护" -> navigate(Screen.Pets)
                                        "水电账单" -> navigate(Screen.Bills)
                                        "家庭日历" -> navigate(Screen.Calendar)
                                        "周期计划" -> navigate(Screen.Plans)
                                        "异常中心" -> navigate(Screen.Incidents)
                                        "邻里互助" -> navigate(Screen.Mutual)
                                        "健康与用药" -> navigate(Screen.Health)
                                    }
                                    "PARTNER" -> if (name == "我的派单") {
                                        staffModule = StaffModule.RepairDispatches
                                        navigate(Screen.Staff)
                                    }
                                    "RESTAURANT" -> {
                                        staffModule = when (name) {
                                            "助餐订单" -> StaffModule.MealOrders
                                            "周期订单变更" -> StaffModule.PlanChanges
                                            else -> StaffModule.RestaurantMenu
                                        }
                                        navigate(Screen.Staff)
                                    }
                                    "COURIER" -> if (name == "我的配送") {
                                        staffModule = StaffModule.CourierDeliveries
                                        navigate(Screen.Staff)
                                    }
                                    "CARER" -> {
                                        staffModule = if (name == "照护需求与任务") StaffModule.CarerTasks else StaffModule.PlanChanges
                                        navigate(Screen.Staff)
                                    }
                                    "ADMIN" -> {
                                        if (name == "运营概览") {
                                            openWorkbenchLink(WorkbenchLink("运营概览", "/admin/operations"))
                                        } else {
                                            val mod = adminModuleForName(name)
                                            if (mod != null) {
                                                staffModule = mod
                                                navigate(Screen.Staff)
                                            }
                                        }
                                    }
                                }
                            }
                        },
                    )
                },
            ) {
                MainContent(onOpenDrawer = { scope.launch { drawerState.open() } })
            }
        }
    } else {
        BackHandler(screen == Screen.Register) {
            if (!busy) navigate(Screen.Login)
        }
        MainContent(onOpenDrawer = {})
    }

    if (current != null && showServiceSearch) {
        QuickServiceSearchDialog(
            role = role,
            onDismiss = { showServiceSearch = false },
            onSelect = { target ->
                showServiceSearch = false
                when (target) {
                    "健康与用药" -> navigate(Screen.Health)
                    "社区助餐" -> navigate(Screen.Meals)
                    "家庭日历" -> navigate(Screen.Calendar)
                    "邻里互助" -> navigate(Screen.Mutual)
                    "报修与便民" -> navigate(Screen.Repairs)
                    "水电账单" -> navigate(Screen.Bills)
                    "宠物照护" -> navigate(Screen.Pets)
                    "周期计划" -> navigate(Screen.Plans)
                    "异常中心" -> navigate(Screen.Incidents)
                    "家庭档案与授权" -> openHouseholds(Screen.Workspace)
                    "邻里广场" -> {
                        workspacePage = if (role == "ADMIN") WorkspacePage.Community else WorkspacePage.Square
                        navigate(Screen.Workspace)
                    }
                    "站内消息" -> openMessages()
                    "个人信息" -> openProfile()
                    "运营概览" -> openWorkbenchLink(WorkbenchLink("运营概览", "/admin/operations"))
                    else -> {
                        val mod = when (role) {
                            "PARTNER" -> StaffModule.RepairDispatches
                            "RESTAURANT" -> when (target) {
                                "助餐订单" -> StaffModule.MealOrders
                                "周期订单变更" -> StaffModule.PlanChanges
                                else -> StaffModule.RestaurantMenu
                            }
                            "COURIER" -> StaffModule.CourierDeliveries
                            "CARER" -> if (target == "照护需求与任务") StaffModule.CarerTasks else StaffModule.PlanChanges
                            "ADMIN" -> adminModuleForName(target)
                            else -> null
                        }
                        if (mod != null) {
                            staffModule = mod
                            navigate(Screen.Staff)
                        }
                    }
                }
            },
        )
    }

    activeDueDose?.let { due ->
        val planId = due.optLong("planId", 0L)
        AlertDialog(
            onDismissRequest = { activeDueDose = null },
            title = { Text("该吃药了 · ${due.field("remindTime")}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = due.field("medicineName"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = listOf(due.field("periodLabel"), due.field("mealTimingLabel"), due.field("note"))
                            .filter { it.isNotBlank() }
                            .joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedButton(
                        onClick = {
                            snoozeDoseAlert(context, planId, 10L)
                            activeDueDose = null
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("10 分钟后再提醒") }
                }
            },
            confirmButton = {
                Button(onClick = {
                    activeDueDose = null
                    call {
                        api.send("/health/medications/$planId/dose", "POST", JSONObject().put("taken", true))
                        message = "已记录「${due.field("medicineName")}」今日服药完成。"
                    }
                }) {
                    Text("我已服药")
                }
            },
            dismissButton = {
                TextButton(onClick = { activeDueDose = null }) {
                    Text("关闭")
                }
            },
        )
    }
}

private fun adminModuleForName(name: String): StaffModule? = when (name) {
    "水电管理" -> StaffModule.AdminBills
    "户号关联" -> StaffModule.AdminUtilityLinks
    "报修与便民" -> StaffModule.AdminRepairs
    "异常中心" -> StaffModule.AdminIncidents
    "账号审核" -> StaffModule.AdminRegistrations
    "宠物照护审核" -> StaffModule.AdminPetQualifications
    "拒绝派单申请" -> StaffModule.AdminPetRefusals
    "社区基础资料" -> StaffModule.AdminCatalog
    "合作人员" -> StaffModule.AdminPartners
    "家庭业务交接" -> StaffModule.AdminHandoffs
    "家庭归属核对" -> StaffModule.AdminHouseholdAudit
    "帖子审核" -> StaffModule.AdminPostReviews
    "处理举报" -> StaffModule.AdminReports
    "活动管理" -> StaffModule.AdminEvents
    "愿望清单" -> StaffModule.AdminWishes
    "楼栋服务分布" -> StaffModule.AdminCommunityMap
    "月度互助礼品" -> StaffModule.AdminMutualGifts
    else -> null
}

@Composable
private fun PortalDrawerSheet(
    profile: JSONObject,
    bitmap: Bitmap?,
    role: String,
    unreadCount: Long,
    onSelectDestination: (() -> Unit) -> Unit,
    onOpenSquare: () -> Unit,
    onOpenMessages: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenHouseholds: () -> Unit,
    onOpenConnection: () -> Unit,
    onSignOut: () -> Unit,
    onOpenService: (String) -> Unit,
) {
    val modules: List<String> = when (role) {
        "RESIDENT" -> listOf("报修与便民", "社区助餐", "宠物照护", "邻里互助", "健康与用药", "水电账单", "家庭日历", "周期计划", "异常中心")
        "ADMIN" -> listOf(
            "运营概览", "楼栋服务分布", "月度互助礼品", "水电管理", "户号关联", "报修与便民", "异常中心", "账号审核",
            "宠物照护审核", "拒绝派单申请", "社区基础资料", "合作人员", "家庭业务交接",
            "家庭归属核对", "帖子审核", "处理举报", "活动管理", "愿望清单",
        )
        "PARTNER" -> listOf("我的派单")
        "RESTAURANT" -> listOf("助餐订单", "周期订单变更", "菜单和供餐")
        "COURIER" -> listOf("我的配送")
        "CARER" -> listOf("照护需求与任务", "周期到访变更")
        else -> emptyList()
    }
    ModalDrawerSheet(
        modifier = Modifier.width(292.dp),
        drawerContainerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Surface(
                onClick = { onSelectDestination(onOpenProfile) },
                shape = RoundedCornerShape(12.dp),
                color = Color.Transparent,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PortalAvatar(
                        profile.field("avatarId"),
                        profile.field("initial"),
                        bitmap,
                        profile.field("displayName"),
                        Modifier.size(42.dp),
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            profile.field("displayName"),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            profile.field("communityName") + " · " + profile.field("roleName"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    PortalVectorIcon(PortalIconKind.ChevronRight, MaterialTheme.colorScheme.onSurfaceVariant, size = 15.dp)
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(2.dp))
            Text(
                "快捷服务导航",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
            DrawerItemRow(
                label = "站内消息",
                style = serviceStyle("站内消息"),
                badgeCount = unreadCount,
                onClick = onOpenMessages,
            )
            if (role == "RESIDENT") {
                DrawerItemRow(
                    label = "邻里广场",
                    style = serviceStyle("邻里广场"),
                    onClick = onOpenSquare,
                )
            }
            modules.forEach { name ->
                DrawerItemRow(
                    label = name,
                    style = serviceStyle(name),
                    onClick = { onOpenService(name) },
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(vertical = 6.dp))
            Text(
                "账号与配置",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
            if (role == "RESIDENT") {
                DrawerItemRow(
                    label = "家庭档案与授权",
                    style = serviceStyle("家庭业务交接"),
                    onClick = onOpenHouseholds,
                )
            }
            DrawerItemRow(
                label = "个人信息与安全",
                style = serviceStyle("账号审核"),
                onClick = onOpenProfile,
            )
            DrawerItemRow(
                label = "设置后端地址",
                style = serviceStyle("默认"),
                onClick = onOpenConnection,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(vertical = 4.dp))
            DrawerItemRow(
                label = "退出登录",
                style = serviceStyle("默认"),
                danger = true,
                onClick = onSignOut,
            )
        }
    }
}

@Composable
private fun DrawerItemRow(
    label: String,
    style: ServiceStyle,
    badgeCount: Long = 0,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = Color.Transparent,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val tint = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
            PortalVectorIcon(style.icon, tint = tint, size = 20.dp)
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (badgeCount > 0) UnreadBadge(badgeCount)
        }
    }
}

@Composable
private fun BigTechHomeHeroSection(
    profile: JSONObject,
    role: String,
    bitmap: Bitmap?,
    busy: Boolean,
    appearance: PortalAppearance,
    onAppearanceChange: (PortalAppearance) -> Unit,
    unreadCount: Long,
    feedData: JSONObject?,
    canOpenSchedule: Boolean,
    onOpenDrawer: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenMessages: () -> Unit,
    onOpenSchedule: () -> Unit,
    onOpenSearch: () -> Unit,
    onPickBackground: (() -> Unit)?,
    onClearBackground: (() -> Unit)?,
) {
    val displayName = profile.field("displayName").ifBlank { "居民" }
    val community = profile.field("communityName").ifBlank { "桂雨苑社区" }
    val roleLabel = profile.field("roleName").ifBlank { "社区账号" }
    val hasBg = LocalHasBackground.current
    val greetingPeriod = remember {
        val h = LocalTime.now().hour
        when {
            h < 11 -> "早上好"
            h < 14 -> "中午好"
            h < 18 -> "下午好"
            else -> "晚上好"
        }
    }
    val elderMode = appearance.elderMode
    val headerBrush = if (hasBg) {
        Brush.verticalGradient(
            listOf(
                LocalPortalBrandColors.current.start.copy(alpha = 0.88f),
                LocalPortalBrandColors.current.end.copy(alpha = 0.84f),
            ),
        )
    } else {
        portalBrandBrush()
    }

    Box(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(bottomStart = 26.dp, bottomEnd = 26.dp))
                    .background(headerBrush)
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp)
                    .padding(top = 8.dp, bottom = 52.dp),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Row 1: Drawer + Community Pill + Quick Controls (Elder, Palette, Messages, Avatar)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Surface(
                            onClick = onOpenDrawer,
                            enabled = !busy,
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.18f),
                            modifier = Modifier.size(34.dp).semantics { contentDescription = "打开侧边栏" },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                PortalVectorIcon(PortalIconKind.Menu, Color.White, size = 18.dp)
                            }
                        }

                        Surface(
                            onClick = onOpenDrawer,
                            enabled = !busy,
                            shape = RoundedCornerShape(999.dp),
                            color = Color.White.copy(alpha = 0.18f),
                            modifier = Modifier.weight(1f, fill = false),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                PortalVectorIcon(PortalIconKind.Location, Color.White, size = 13.dp)
                                Text(
                                    text = "$community · $roleLabel",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        Spacer(Modifier.weight(1f))

                        Surface(
                            onClick = { onAppearanceChange(appearance.copy(elderMode = !elderMode)) },
                            shape = RoundedCornerShape(999.dp),
                            color = if (elderMode) Color.White else Color.White.copy(alpha = 0.18f),
                        ) {
                            Text(
                                text = if (elderMode) "大字开" else "长辈版",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (elderMode) MaterialTheme.colorScheme.primary else Color.White,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                            )
                        }

                        PortalAppearanceButtons(
                            appearance = appearance,
                            apply = onAppearanceChange,
                            onPickBackground = onPickBackground,
                            onClearBackground = onClearBackground,
                            tint = Color.White,
                            buttonBackground = Color.White.copy(alpha = 0.18f),
                        )

                        Surface(
                            onClick = onOpenMessages,
                            enabled = !busy,
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.18f),
                            modifier = Modifier.size(34.dp).semantics {
                                contentDescription = if (unreadCount > 0) "消息，有未读消息" else "消息"
                            },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                PortalVectorIcon(PortalIconKind.Envelope, Color.White, size = 17.dp)
                                if (unreadCount > 0) {
                                    UnreadBadge(
                                        unreadCount,
                                        Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-2).dp),
                                    )
                                }
                            }
                        }

                        PortalAvatar(
                            profile.field("avatarId"),
                            profile.field("initial"),
                            bitmap,
                            "当前头像",
                            Modifier
                                .size(32.dp)
                                .border(1.5.dp, Color.White.copy(alpha = 0.85f), CircleShape)
                                .clip(CircleShape)
                                .clickable(enabled = !busy, onClick = onOpenProfile),
                        )
                    }

                    // Row 2: Greeting
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "$greetingPeriod，$displayName",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.86f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (role == "RESIDENT") "社区一站式管家为您守护" else "${roleLabel}协作工作台",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    // Row 3: Quick Search Capsule
                    QuickSearchCapsule(
                        placeholder = "搜报修、助餐菜品、账单、家庭档案…",
                        onClick = onOpenSearch,
                    )
                }
            }
            Spacer(Modifier.height(42.dp))
        }

        QuickOverviewStrip(
            feedData = feedData,
            unreadCount = unreadCount,
            canOpenSchedule = canOpenSchedule,
            onOpenSchedule = onOpenSchedule,
            onOpenMessages = onOpenMessages,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp),
        )
    }
}

@Composable
private fun QuickSearchCapsule(
    placeholder: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val brand = LocalPortalBrandColors.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = Color.White,
        shadowElevation = 2.dp,
        modifier = modifier.fillMaxWidth().height(42.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(start = 14.dp, end = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PortalVectorIcon(PortalIconKind.Search, Color(0xFF9CA3AF), size = 16.dp)
            Text(
                text = placeholder,
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF9CA3AF),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = brand.softBg,
                border = BorderStroke(0.75.dp, brand.softBorder),
            ) {
                Text(
                    text = "直达",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}

private data class QuickDockItem(
    val label: String,
    val icon: PortalIconKind,
    val start: Color,
    val end: Color,
    val onClick: () -> Unit,
)

@Composable
private fun BigTechQuickDock(
    busy: Boolean,
    onOpenHealth: () -> Unit,
    onOpenMeals: () -> Unit,
    onOpenCalendar: () -> Unit,
    onOpenMutual: () -> Unit,
    onOpenRepairs: () -> Unit,
    onOpenBills: () -> Unit,
    onOpenPets: () -> Unit,
    onOpenHouseholds: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val entries = listOf(
        QuickDockItem("健康用药", PortalIconKind.Health, Color(0xFFF43F5E), Color(0xFFF97316), onOpenHealth),
        QuickDockItem("社区助餐", PortalIconKind.Meal, Color(0xFFF59E0B), Color(0xFFEA580C), onOpenMeals),
        QuickDockItem("家庭日历", PortalIconKind.Calendar, Color(0xFF3B82F6), Color(0xFF4F46E5), onOpenCalendar),
        QuickDockItem("邻里互助", PortalIconKind.Heart, Color(0xFF10B981), Color(0xFF0D9488), onOpenMutual),
        QuickDockItem("报修便民", PortalIconKind.Repair, Color(0xFF06B6D4), Color(0xFF2563EB), onOpenRepairs),
        QuickDockItem("水电账单", PortalIconKind.Bill, Color(0xFF38BDF8), Color(0xFF0284C7), onOpenBills),
        QuickDockItem("宠物照护", PortalIconKind.Pet, Color(0xFF8B5CF6), Color(0xFF7C3AED), onOpenPets),
        QuickDockItem("家庭档案", PortalIconKind.Community, Color(0xFF475569), Color(0xFF1E293B), onOpenHouseholds),
    )
    val cols = if (LocalElderMode.current) 3 else 4
    val rows = entries.chunked(cols)
    PortalCard(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            rows.forEach { rowEntries ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    rowEntries.forEach { entry ->
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(enabled = !busy, onClick = entry.onClick)
                                .padding(vertical = 4.dp, horizontal = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            PortalSquircleIconBadge(
                                icon = entry.icon,
                                startColor = entry.start,
                                endColor = entry.end,
                                sizeDp = 44,
                                cornerDp = 14,
                            )
                            Text(
                                text = entry.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                            )
                        }
                    }
                    repeat(cols - rowEntries.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun BigTechMedicationHeroCard(
    healthBoard: JSONObject?,
    busy: Boolean,
    onTakeDose: (Long, String) -> Unit,
    onOpenHealth: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val elderMode = LocalElderMode.current
    val doses = healthBoard?.optJSONArray("todayDoses")?.entries().orEmpty()
    val takenCount = healthBoard?.optInt("takenToday") ?: doses.count { it.optBoolean("taken", false) }
    val totalCount = healthBoard?.optInt("totalToday") ?: doses.size
    val nextDose = doses.firstOrNull { !it.optBoolean("taken", false) }
    val latestBp = healthBoard?.optJSONObject("latestBp")
    val ratio = if (totalCount > 0) (takenCount.toFloat() / totalCount.toFloat()).coerceIn(0f, 1f) else 0f

    PortalCard(modifier = modifier, onClick = onOpenHealth) {
        PortalSectionAccentHeader(
            title = "今日健康守护",
            badge = if (totalCount > 0) "$takenCount/$totalCount 已服" else null,
            trailing = {
                if (latestBp != null) {
                    val sys = latestBp.optInt("systolic")
                    val dia = latestBp.optInt("diastolic")
                    val level = latestBp.field("levelLabel").ifBlank { "血压" }
                    val bpTone = if (level.contains("正常")) PortalTone.Success else PortalTone.Warning
                    StatusPill("血压 $sys/$dia · $level", bpTone)
                } else {
                    Text(
                        text = "健康中心 ›",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            },
        )

        if (totalCount > 0) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(colors.surfaceVariant),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(ratio.coerceAtLeast(0.06f))
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(portalBrandBrush()),
                )
            }
        }

        if (nextDose != null) {
            val planId = nextDose.optLong("planId", 0L)
            val medName = nextDose.field("medicineName")
            val remindTime = nextDose.field("remindTime")
            val timing = nextDose.field("mealTimingLabel")
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = colors.surfaceVariant.copy(alpha = 0.55f),
                border = BorderStroke(0.5.dp, colors.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (elderMode) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(medName, style = MaterialTheme.typography.titleLarge, color = colors.onSurface)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (remindTime.isNotBlank()) MedicationMiniPill(remindTime)
                            if (timing.isNotBlank()) MedicationMiniPill(timing)
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(portalBrandBrush())
                                .clickable(enabled = !busy) {
                                    if (planId > 0L) onTakeDose(planId, medName) else onOpenHealth()
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("我已服药", color = Color.White, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = medName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = colors.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (remindTime.isNotBlank()) MedicationMiniPill(remindTime)
                                if (timing.isNotBlank()) MedicationMiniPill(timing)
                            }
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(portalBrandBrush())
                                .clickable(enabled = !busy) {
                                    if (planId > 0L) onTakeDose(planId, medName) else onOpenHealth()
                                }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("我已服药", color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        } else if (totalCount > 0) {
            Text(
                text = "今日 $totalCount 项用药均已完成",
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
            )
            Text(
                text = "继续保持规律作息，随时可在健康中心查看 7 天趋势",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = onOpenHealth,
                enabled = !busy,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(42.dp),
            ) { Text("查看用药与血压曲线") }
        } else {
            Text(
                text = if (healthBoard == null) "正在同步今日用药与体征…" else "今天还没有设置每日服药计划",
                style = MaterialTheme.typography.titleSmall,
                color = colors.onSurface,
            )
            Text(
                text = "支持按餐前后设置定时吃药提醒与 7 天血压血糖曲线",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MedicationMiniPill(text: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun ResidentServicesHub(
    busy: Boolean,
    onSearchClick: () -> Unit,
    onOpenMutual: () -> Unit,
    onOpenMeals: () -> Unit,
    onOpenRepairs: () -> Unit,
    onOpenBills: () -> Unit,
    onOpenPlans: () -> Unit,
    onOpenHealth: () -> Unit,
    onOpenHouseholds: () -> Unit,
    onOpenPets: () -> Unit,
    onOpenCalendar: () -> Unit,
    onOpenSquare: () -> Unit,
    onOpenIncidents: () -> Unit,
    onOpenProfile: () -> Unit,
) {
    val cols = if (LocalElderMode.current) 3 else 4

    QuickSearchCapsule(
        placeholder = "输入服务名称快速直达…",
        onClick = onSearchClick,
    )

    // Featured Promo / Activity Banner
    Surface(
        onClick = onOpenMutual,
        enabled = !busy,
        shape = RoundedCornerShape(18.dp),
        color = Color.Transparent,
        shadowElevation = if (LocalPortalDark.current) 0.dp else 3.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.horizontalGradient(listOf(Color(0xFF1E293B), Color(0xFF334155))))
                .padding(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color.White.copy(alpha = 0.16f),
                    ) {
                        Text(
                            text = "月度互助榜 · 进行中",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                    Text(
                        text = "当月互助前 5 名享社区好礼",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Text(
                        text = "月末自动核算排名并下发待领取提醒",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.78f),
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color.White,
                ) {
                    Text(
                        text = "看榜单",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF0F172A),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }
            }
        }
    }

    val groups = listOf(
        "高频便民服务" to listOf(
            QuickDockItem("社区助餐", PortalIconKind.Meal, Color(0xFFF59E0B), Color(0xFFEA580C), onOpenMeals),
            QuickDockItem("报修便民", PortalIconKind.Repair, Color(0xFF06B6D4), Color(0xFF2563EB), onOpenRepairs),
            QuickDockItem("水电账单", PortalIconKind.Bill, Color(0xFF38BDF8), Color(0xFF0284C7), onOpenBills),
            QuickDockItem("周期计划", PortalIconKind.Recurring, Color(0xFF6366F1), Color(0xFF4338CA), onOpenPlans),
        ),
        "健康与家庭守护" to listOf(
            QuickDockItem("健康用药", PortalIconKind.Health, Color(0xFFF43F5E), Color(0xFFF97316), onOpenHealth),
            QuickDockItem("家庭档案", PortalIconKind.Community, Color(0xFF475569), Color(0xFF1E293B), onOpenHouseholds),
            QuickDockItem("宠物照护", PortalIconKind.Pet, Color(0xFF8B5CF6), Color(0xFF7C3AED), onOpenPets),
            QuickDockItem("家庭日历", PortalIconKind.Calendar, Color(0xFF3B82F6), Color(0xFF4F46E5), onOpenCalendar),
        ),
        "社区邻里互动" to listOf(
            QuickDockItem("邻里广场", PortalIconKind.Square, Color(0xFFEC4899), Color(0xFFE11D48), onOpenSquare),
            QuickDockItem("邻里互助", PortalIconKind.Heart, Color(0xFF10B981), Color(0xFF0D9488), onOpenMutual),
            QuickDockItem("异常中心", PortalIconKind.Incident, Color(0xFFEF4444), Color(0xFFB91C1C), onOpenIncidents),
            QuickDockItem("个人设置", PortalIconKind.Monitor, Color(0xFF64748B), Color(0xFF334155), onOpenProfile),
        ),
    )

    groups.forEach { (groupTitle, items) ->
        PortalCard {
            PortalSectionAccentHeader(groupTitle)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items.chunked(cols).forEach { rowItems ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        rowItems.forEach { entry ->
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable(enabled = !busy, onClick = entry.onClick)
                                    .padding(vertical = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                PortalSquircleIconBadge(
                                    icon = entry.icon,
                                    startColor = entry.start,
                                    endColor = entry.end,
                                    sizeDp = 44,
                                    cornerDp = 14,
                                )
                                Text(
                                    text = entry.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                )
                            }
                        }
                        repeat(cols - rowItems.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickServiceSearchDialog(
    role: String,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val allEntries = remember(role) {
        when (role) {
            "RESIDENT" -> listOf(
                "健康与用药", "社区助餐", "家庭日历", "邻里互助", "报修与便民",
                "水电账单", "宠物照护", "家庭档案与授权", "周期计划", "异常中心",
                "邻里广场", "站内消息", "个人信息",
            )
            "ADMIN" -> listOf(
                "运营概览", "楼栋服务分布", "月度互助礼品", "水电管理", "户号关联",
                "报修与便民", "异常中心", "账号审核", "宠物照护审核", "拒绝派单申请",
                "社区基础资料", "合作人员", "家庭业务交接", "家庭归属核对",
                "帖子审核", "处理举报", "活动管理", "愿望清单", "站内消息", "个人信息",
            )
            else -> workspaceItems(role, WorkspacePage.Home) + listOf("站内消息", "个人信息")
        }.distinct()
    }
    val filtered = remember(query, allEntries) {
        val q = query.trim()
        if (q.isEmpty()) allEntries else allEntries.filter { it.contains(q, ignoreCase = true) }
    }
    Dialog(onDismissRequest = onDismiss) {
        PortalCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("快速直达服务", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                TextButton(onClick = onDismiss) { Text("关闭") }
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("输入关键字，如：报修、电费、健康、家庭…") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (filtered.isEmpty()) {
                    Text(
                        "未找到匹配的服务入口",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                } else {
                    filtered.forEach { name ->
                        val style = serviceStyle(name)
                        Surface(
                            onClick = { onSelect(name) },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                PortalIconBadge(style.icon, style.bg, style.fg, sizeDp = 32, cornerDp = 9)
                                Column(Modifier.weight(1f)) {
                                    Text(name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        style.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                PortalVectorIcon(PortalIconKind.ChevronRight, MaterialTheme.colorScheme.onSurfaceVariant, size = 15.dp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkbenchElderModeCard(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val dark = LocalPortalDark.current
    val hasBg = LocalHasBackground.current
    Surface(
        onClick = { onToggle(!enabled) },
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = if (enabled) colors.primaryContainer.copy(alpha = 0.55f) else colors.surface,
        shadowElevation = if (dark || hasBg) 0.dp else 1.dp,
        border = if (dark || hasBg || enabled) {
            BorderStroke(
                if (enabled) 1.dp else 0.5.dp,
                if (enabled) colors.primary.copy(alpha = 0.55f) else colors.outlineVariant,
            )
        } else null,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = if (enabled) "长辈模式已开启" else "开启长辈模式",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                )
                Text(
                    text = if (enabled) "全站字号与按钮热区已放大，点击可切回标准" else "一键放大字体与点击区域，阅读更清晰",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
            Switch(
                checked = enabled,
                onCheckedChange = onToggle,
            )
        }
    }
}

@Composable
private fun QuickOverviewStrip(
    feedData: JSONObject?,
    unreadCount: Long,
    canOpenSchedule: Boolean,
    onOpenSchedule: () -> Unit,
    onOpenMessages: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val taskCount = remember(feedData) {
        feedData?.optJSONArray("groups")?.entries().orEmpty().sumOf { group ->
            group.optJSONArray("items")?.entries().orEmpty().sumOf { it.optLong("count").toInt() }
        }
    }
    val upcomingCount = remember(feedData) {
        feedData?.optJSONArray("upcoming")?.length() ?: 0
    }
    val dark = LocalPortalDark.current
    val hasBg = LocalHasBackground.current
    val surfaceColor = MaterialTheme.colorScheme.surface.copy(alpha = if (hasBg) 0.94f else 1f)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = surfaceColor,
        shadowElevation = if (dark || hasBg) 0.dp else 4.dp,
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OverviewMetricTile(
                label = "待办事务",
                value = if (feedData == null) "—" else taskCount.toString(),
                highlightColor = if (taskCount > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            VerticalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
            OverviewMetricTile(
                label = "近期日程",
                value = if (feedData == null) "—" else upcomingCount.toString(),
                highlightColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                onClick = if (canOpenSchedule) onOpenSchedule else null,
            )
            VerticalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
            OverviewMetricTile(
                label = "未读消息",
                value = unreadCount.toString(),
                highlightColor = if (unreadCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                onClick = onOpenMessages,
            )
        }
    }
}

@Composable
private fun OverviewMetricTile(
    label: String,
    value: String,
    highlightColor: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    Surface(
        onClick = onClick ?: {},
        enabled = onClick != null,
        modifier = modifier,
        color = Color.Transparent,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                value,
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = highlightColor,
                maxLines = 1,
            )
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Heading(title: String) = Text(title, style = MaterialTheme.typography.headlineSmall)

@Composable
private fun Entry(
    label: String,
    value: String,
    update: (String) -> Unit,
    enabled: Boolean,
    secret: Boolean = false,
) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = update,
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(
            keyboardType = if (secret) KeyboardType.Password else KeyboardType.Text,
        ),
        visualTransformation = if (secret && !visible) PasswordVisualTransformation()
        else VisualTransformation.None,
        trailingIcon = if (secret) {
            {
                IconButton(
                    onClick = { visible = !visible },
                    enabled = enabled,
                    modifier = Modifier.semantics {
                        contentDescription = if (visible) "隐藏密码" else "显示密码"
                    },
                ) {
                    PortalVectorIcon(
                        if (visible) PortalIconKind.EyeOff else PortalIconKind.Eye,
                        MaterialTheme.colorScheme.onSurfaceVariant,
                        size = 19.dp,
                    )
                }
            }
        } else null,
    )
}

@Composable
private fun LoginForm(
    busy: Boolean,
    onLogin: (String, String) -> Unit,
    onRegister: () -> Unit,
    onConnection: () -> Unit,
) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    Spacer(Modifier.height(20.dp))
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val brand = LocalPortalBrandColors.current
        PortalSquircleIconBadge(
            icon = PortalIconKind.Community,
            startColor = brand.start,
            endColor = brand.end,
            sizeDp = 48,
            cornerDp = 15,
        )
        Text(
            "社区一站式服务",
            color = MaterialTheme.colorScheme.onBackground,
            style = MaterialTheme.typography.headlineMedium,
        )
        Text(
            "输入社区账号与密码，系统将自动识别对应服务工作台",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
    Spacer(Modifier.height(4.dp))
    PortalCard {
        Text("账号登录", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Entry("账号", username, { username = it }, !busy)
        Entry("密码", password, { password = it }, !busy, secret = true)
        Spacer(Modifier.height(4.dp))
        Button(
            onClick = { onLogin(username, password) },
            enabled = !busy,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            Text(
                if (busy) "正在登录..." else "登录",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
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
private fun RegisterForm(
    options: JSONObject?,
    busy: Boolean,
    retry: () -> Unit,
    cancel: () -> Unit,
    submit: (JSONObject) -> Unit,
) {
    var role by remember { mutableStateOf("") }
    var community by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var invitation by remember { mutableStateOf("") }
    if (options == null) {
        PortalCard {
            Text("注册选项加载中或未获取", style = MaterialTheme.typography.titleMedium)
            Button(
                onClick = retry,
                enabled = !busy,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(46.dp),
            ) { Text("重新加载注册选项") }
        }
    } else {
        val roles = options.getJSONArray("identities").entries().map { it.getString("id") to it.getString("label") }
        val communities = options.getJSONArray("communities").entries().map { it.getLong("id").toString() to it.getString("name") }
        PortalCard {
            Text("身份与社区", style = MaterialTheme.typography.titleMedium)
            ChoiceMenu("身份", role, roles, !busy) { role = it; if (it != "ADMIN") invitation = "" }
            ChoiceMenu("所属社区", community, communities, !busy) { community = it }
            Text(
                when (role) {
                    "ADMIN" -> "请填写所属社区发放的一次性管理员邀请。"
                    "RESIDENT" -> "注册后可直接登录。"
                    "" -> "居民可自助注册，工作人员须由所属社区审核。"
                    else -> "请等待所属社区审核。可联系社区查询结果。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (role == "ADMIN") Entry("管理员邀请", invitation, { invitation = it }, !busy)
        }
        PortalCard {
            Text("账号与密码", style = MaterialTheme.typography.titleMedium)
            Entry("账号", username, { username = it }, !busy)
            Entry("显示名称", name, { name = it }, !busy)
            Entry("密码", password, { password = it }, !busy, true)
            Entry("确认密码", confirm, { confirm = it }, !busy, true)
            Spacer(Modifier.height(2.dp))
            Button(
                enabled = !busy,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp),
                onClick = {
                    submit(
                        obj(
                            "identity" to role.takeIf { it.isNotBlank() },
                            "communityId" to community.toLongOrNull(),
                            "username" to username,
                            "displayName" to name,
                            "password" to password,
                            "confirmPassword" to confirm,
                            "invitation" to invitation,
                        ),
                    )
                },
            ) { Text("提交注册") }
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
        WorkspacePage.Home -> listOf("健康与用药", "家庭日历", "邻里互助", "社区助餐")
        WorkspacePage.Services -> listOf("报修与便民", "社区助餐", "宠物照护", "邻里互助", "健康与用药", "水电账单", "周期计划", "异常中心")
        WorkspacePage.Schedule -> listOf("家庭日历", "周期计划")
        else -> emptyList()
    }
    "ADMIN" -> when (page) {
        WorkspacePage.Home -> listOf("楼栋服务分布", "水电管理", "报修与便民", "月度互助礼品")
        WorkspacePage.Services -> listOf("水电管理", "户号关联", "报修与便民", "异常中心", "账号审核", "宠物照护审核", "拒绝派单申请")
        WorkspacePage.Operations -> listOf("运营概览", "楼栋服务分布", "月度互助礼品", "社区基础资料", "合作人员", "家庭业务交接", "家庭归属核对")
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
private fun WorkspaceHeading(
    profile: JSONObject,
    bitmap: Bitmap?,
    busy: Boolean,
    appearance: PortalAppearance,
    onAppearanceChange: (PortalAppearance) -> Unit,
    unreadCount: Long,
    openDrawer: () -> Unit,
    openProfile: () -> Unit,
    openMessages: () -> Unit,
    onPickBackground: (() -> Unit)? = null,
    onClearBackground: (() -> Unit)? = null,
    refresh: (() -> Unit)? = null,
    refreshEnabled: Boolean = true,
    brandHero: Boolean = false,
) {
    val hasBg = LocalHasBackground.current
    val hasUnread = unreadCount > 0
    val titleColor = if (brandHero) Color.White else MaterialTheme.colorScheme.onSurface
    val subColor = if (brandHero) Color.White.copy(alpha = 0.84f) else MaterialTheme.colorScheme.onSurfaceVariant
    val headerModifier = if (brandHero) {
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp))
            .background(portalBrandBrush())
    } else {
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface.copy(alpha = if (hasBg) 0.94f else 1f))
    }
    Box(modifier = headerModifier) {
        Column(Modifier.fillMaxWidth().statusBarsPadding()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = openDrawer,
                    enabled = !busy,
                    modifier = Modifier.semantics { contentDescription = "打开侧边栏" },
                ) {
                    PortalVectorIcon(PortalIconKind.Menu, subColor)
                }
                Surface(
                    onClick = openProfile,
                    enabled = !busy,
                    shape = RoundedCornerShape(12.dp),
                    color = Color.Transparent,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { contentDescription = "个人信息" },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PortalAvatar(
                            profile.field("avatarId"),
                            profile.field("initial"),
                            bitmap,
                            "当前头像",
                            Modifier
                                .size(34.dp)
                                .then(
                                    if (brandHero) Modifier.border(1.2.dp, Color.White.copy(alpha = 0.8f), CircleShape)
                                    else Modifier,
                                ),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                profile.field("displayName").ifBlank { "社区账号" },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = titleColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                profile.field("communityName") + " · " + profile.field("roleName"),
                                style = MaterialTheme.typography.labelSmall,
                                color = subColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                PortalAppearanceButtons(
                    appearance = appearance,
                    apply = onAppearanceChange,
                    onPickBackground = onPickBackground,
                    onClearBackground = onClearBackground,
                    tint = if (brandHero) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                    buttonBackground = if (brandHero) Color.White.copy(alpha = 0.18f) else Color.Transparent,
                )
                if (refresh != null) {
                    IconButton(
                        onClick = refresh,
                        enabled = refreshEnabled,
                        modifier = Modifier.semantics { contentDescription = "刷新广场" },
                    ) {
                        PortalVectorIcon(PortalIconKind.Refresh, subColor)
                    }
                }
                IconButton(
                    onClick = openMessages,
                    enabled = !busy,
                    modifier = Modifier.semantics {
                        contentDescription = if (hasUnread) "消息，有未读消息" else "消息"
                    },
                ) {
                    Box {
                        PortalVectorIcon(PortalIconKind.Envelope, if (brandHero) Color.White else subColor)
                        if (hasUnread) {
                            UnreadBadge(
                                unreadCount,
                                Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-5).dp),
                            )
                        }
                    }
                }
            }
            if (!brandHero) {
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

@Composable
private fun WorkspaceNavigation(
    pages: List<WorkspacePage>,
    activePage: WorkspacePage,
    enabled: Boolean,
    select: (WorkspacePage) -> Unit,
) {
    val hasBg = LocalHasBackground.current
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.surface.copy(alpha = if (hasBg) 0.94f else 1f),
        shadowElevation = if (LocalPortalDark.current) 0.dp else 6.dp,
    ) {
        Column {
            HorizontalDivider(thickness = 0.5.dp, color = colors.outlineVariant)
            NavigationBar(
                containerColor = Color.Transparent,
                tonalElevation = 0.dp,
            ) {
                pages.forEach { page ->
                    val selected = activePage == page
                    val ink = if (selected) colors.primary else colors.onSurfaceVariant
                    NavigationBarItem(
                        selected = selected,
                        onClick = { if (page != activePage) select(page) },
                        enabled = enabled,
                        icon = { PortalVectorIcon(page.icon, ink) },
                        label = {
                            Text(
                                page.label,
                                color = ink,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                            )
                        },
                        colors = NavigationBarItemDefaults.colors(
                            indicatorColor = colors.primaryContainer.copy(alpha = 0.78f),
                        ),
                    )
                }
            }
        }
    }
}

private data class ServiceStyle(val icon: PortalIconKind, val subtitle: String, val bg: Color, val fg: Color)

private fun serviceStyle(name: String): ServiceStyle = when (name) {
    "报修与便民" -> ServiceStyle(PortalIconKind.Repair, "报修 · 送水 · 疏通", Color(0xFFEBF5FE), Color(0xFF1D4ED8))
    "站内消息" -> ServiceStyle(PortalIconKind.Message, "工单进度与提醒", Color(0xFFEEF6F3), Color(0xFF1F6E58))
    "社区助餐" -> ServiceStyle(PortalIconKind.Meal, "订餐 · 配送 · 到店", Color(0xFFFFF4E6), Color(0xFFC86432))
    "宠物照护" -> ServiceStyle(PortalIconKind.Pet, "上门喂养 · 到场核验", Color(0xFFFEF6E8), Color(0xFFB45309))
    "水电账单" -> ServiceStyle(PortalIconKind.Bill, "缴费反馈与凭证", Color(0xFFF0F6EC), Color(0xFF3F6212))
    "家庭日历" -> ServiceStyle(PortalIconKind.Calendar, "月历议程 · 备忘录", Color(0xFFF4F0FB), Color(0xFF6D28D9))
    "周期计划" -> ServiceStyle(PortalIconKind.Recurring, "定期助餐与照护", Color(0xFFEEF6F3), Color(0xFF1F6E58))
    "异常中心" -> ServiceStyle(PortalIconKind.Incident, "服务异常跟踪与反馈", Color(0xFFFEF2F2), Color(0xFFB91C1C))
    "邻里广场" -> ServiceStyle(PortalIconKind.Square, "话题 · 活动 · 愿望清单", Color(0xFFEBF5FE), Color(0xFF1D4ED8))
    "邻里互助" -> ServiceStyle(PortalIconKind.Heart, "发布 · 认领 · 月度礼品", Color(0xFFFDF2F8), Color(0xFFBE185D))
    "健康与用药" -> ServiceStyle(PortalIconKind.Health, "血压血糖 · 吃药提醒", Color(0xFFE8F3EE), Color(0xFF1F6E58))
    "楼栋服务分布" -> ServiceStyle(PortalIconKind.BuildingMap, "楼栋热力与业务统计", Color.Unspecified, Color.Unspecified)
    "月度互助礼品" -> ServiceStyle(PortalIconKind.Gift, "互助排行与礼品发放", Color(0xFFFFF7ED), Color(0xFFB45309))
    "我的派单" -> ServiceStyle(PortalIconKind.Repair, "接单处理与提交结果", Color.Unspecified, Color.Unspecified)
    "助餐订单" -> ServiceStyle(PortalIconKind.Meal, "接单 · 备餐 · 分派配送", Color.Unspecified, Color.Unspecified)
    "我的配送" -> ServiceStyle(PortalIconKind.Meal, "取餐 · 配送 · 登记送达", Color.Unspecified, Color.Unspecified)
    "周期订单变更", "周期到访变更" -> ServiceStyle(PortalIconKind.Recurring, "审批居民单次变更", Color.Unspecified, Color.Unspecified)
    "照护需求与任务" -> ServiceStyle(PortalIconKind.Pet, "到访登记与清单完成", Color.Unspecified, Color.Unspecified)
    "账号审核" -> ServiceStyle(PortalIconKind.Community, "审批工作人员注册", Color.Unspecified, Color.Unspecified)
    "帖子审核" -> ServiceStyle(PortalIconKind.Square, "邻里广场内容审核", Color.Unspecified, Color.Unspecified)
    "活动管理" -> ServiceStyle(PortalIconKind.Calendar, "查看与管理社区活动", Color.Unspecified, Color.Unspecified)
    "愿望清单" -> ServiceStyle(PortalIconKind.Message, "登记与更新处理进度", Color.Unspecified, Color.Unspecified)
    "菜单和供餐" -> ServiceStyle(PortalIconKind.Meal, "餐厅时段与菜品目录", Color.Unspecified, Color.Unspecified)
    "户号关联" -> ServiceStyle(PortalIconKind.Bill, "审核居民提交的户号", Color.Unspecified, Color.Unspecified)
    "运营概览" -> ServiceStyle(PortalIconKind.Calendar, "查看社区业务统计", Color.Unspecified, Color.Unspecified)
    "水电管理" -> ServiceStyle(PortalIconKind.Bill, "账单核查与缴费审核", Color.Unspecified, Color.Unspecified)
    "宠物照护审核" -> ServiceStyle(PortalIconKind.Pet, "审批照护者接单资格", Color.Unspecified, Color.Unspecified)
    "拒绝派单申请" -> ServiceStyle(PortalIconKind.Incident, "审批照护拒绝派单", Color(0xFFFEF2F2), Color(0xFFB91C1C))
    "社区基础资料" -> ServiceStyle(PortalIconKind.Community, "餐厅 · 设施 · 检查费", Color.Unspecified, Color.Unspecified)
    "合作人员" -> ServiceStyle(PortalIconKind.Repair, "维修合作档案与状态", Color.Unspecified, Color.Unspecified)
    "家庭业务交接" -> ServiceStyle(PortalIconKind.Recurring, "撤权后在办事项交接", Color.Unspecified, Color.Unspecified)
    "家庭归属核对" -> ServiceStyle(PortalIconKind.Calendar, "成员冲突与在册家庭", Color.Unspecified, Color.Unspecified)
    "处理举报" -> ServiceStyle(PortalIconKind.Square, "邻里广场举报核查", Color.Unspecified, Color.Unspecified)
    else -> ServiceStyle(PortalIconKind.Default, "网页办理", Color.Unspecified, Color.Unspecified)
}

@Composable
private fun Workspace(
    role: String,
    page: WorkspacePage,
    busy: Boolean,
    openRepairs: () -> Unit,
    openMeals: () -> Unit,
    openPets: () -> Unit,
    openBills: () -> Unit,
    openCalendar: () -> Unit,
    openPlans: () -> Unit,
    openIncidents: () -> Unit,
    openMutual: () -> Unit,
    openHealth: () -> Unit,
    openStaff: (StaffModule) -> Unit,
    openOperations: () -> Unit,
) {
    val items = workspaceItems(role, page).mapNotNull { item ->
        val target: (() -> Unit)? = when (role) {
            "RESIDENT" -> when (item) {
                "报修与便民" -> openRepairs
                "社区助餐" -> openMeals
                "宠物照护" -> openPets
                "邻里互助" -> openMutual
                "健康与用药" -> openHealth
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
                "楼栋服务分布" -> { { openStaff(StaffModule.AdminCommunityMap) } }
                "月度互助礼品" -> { { openStaff(StaffModule.AdminMutualGifts) } }
                else -> null
            }
            else -> null
        }
        target?.let { item to it }
    }
    if (page == WorkspacePage.Home && items.isNotEmpty()) {
        PortalSectionAccentHeader("常用入口")
    }
    val dark = LocalPortalDark.current
    val hasBg = LocalHasBackground.current
    val surfaceColor = MaterialTheme.colorScheme.surface.copy(alpha = if (hasBg) 0.92f else 1f)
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
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = surfaceColor),
                        border = if (dark || hasBg) BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant) else null,
                        elevation = CardDefaults.cardElevation(defaultElevation = if (dark || hasBg) 0.dp else 1.dp),
                    ) {
                        Column(
                            Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PortalIconBadge(style.icon, style.bg, style.fg, sizeDp = 34, cornerDp = 9)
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

private enum class ProfileTab(val label: String) {
    Basic("基本资料"),
    Avatar("头像设置"),
    Security("账号安全"),
}

@Composable
private fun ProfileForm(
    profile: JSONObject,
    bitmap: Bitmap?,
    busy: Boolean,
    save: (JSONObject) -> Unit,
    chooseAvatar: (String) -> Unit,
    upload: () -> Unit,
    password: () -> Unit,
    serverSettings: () -> Unit,
    signOut: () -> Unit,
) {
    var activeTab by rememberSaveable { mutableStateOf(ProfileTab.Basic) }
    var name by remember(profile.field("displayName")) { mutableStateOf(profile.field("displayName")) }
    var phone by remember(profile.field("phone")) { mutableStateOf(profile.field("phone")) }
    var email by remember(profile.field("email")) { mutableStateOf(profile.field("email")) }
    val choices = profile.getJSONArray("avatars").entries().map { it.getString("id") to it.getString("label") }
    val currentAvatarId = profile.field("avatarId")
    val currentInitial = profile.field("initial")

    PortalCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PortalAvatar(
                currentAvatarId,
                currentInitial,
                bitmap,
                profile.getString("displayName"),
                Modifier
                    .size(58.dp)
                    .border(2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), CircleShape),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        profile.getString("displayName"),
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    StatusPill(profile.getString("roleName"), PortalTone.Primary)
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        PortalInfoRow("登录账号", profile.getString("username"))
        PortalInfoRow("所属社区", profile.getString("communityName"))
    }

    PortalSegmentedTabs(
        options = ProfileTab.entries.map { it to it.label },
        selected = activeTab,
        onSelect = { activeTab = it },
        enabled = !busy,
    )

    PortalTabContent(activeTab) { tab ->
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (tab) {
                ProfileTab.Basic -> {
                    PortalCard {
                        Text("基本资料", style = MaterialTheme.typography.titleMedium)
                        Entry("姓名", name, { name = it }, !busy)
                        Entry("手机号", phone, { phone = it }, !busy)
                        Entry("邮箱", email, { email = it }, !busy)
                        Button(
                            onClick = { save(obj("displayName" to name, "phone" to phone, "email" to email)) },
                            enabled = !busy,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(46.dp),
                        ) { Text("保存个人资料") }
                    }
                }
                ProfileTab.Avatar -> {
                    PortalCard {
                        Text("选择预设头像", style = MaterialTheme.typography.titleMedium)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            choices.chunked(3).forEach { rowChoices ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    rowChoices.forEach { (id, label) ->
                                        val selected = id == currentAvatarId
                                        Surface(
                                            onClick = { chooseAvatar(id) },
                                            enabled = !busy,
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                            border = BorderStroke(
                                                if (selected) 1.5.dp else 1.dp,
                                                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                            ),
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                PortalAvatar(id, currentInitial, null, label, Modifier.size(40.dp))
                                                Text(
                                                    label,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (selected) MaterialTheme.colorScheme.primary
                                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                    repeat(3 - rowChoices.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                        OutlinedButton(
                            onClick = upload,
                            enabled = !busy,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(46.dp),
                        ) { Text("上传自定义头像") }
                    }
                }
                ProfileTab.Security -> {
                    PortalCard {
                        Text("安全与连接设置", style = MaterialTheme.typography.titleMedium)
                        OutlinedButton(
                            onClick = password,
                            enabled = !busy,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(46.dp),
                        ) { Text("修改登录密码") }
                        OutlinedButton(
                            onClick = serverSettings,
                            enabled = !busy,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(46.dp),
                        ) { Text("设置后端服务器地址") }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        OutlinedButton(
                            onClick = signOut,
                            enabled = !busy,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth().height(46.dp),
                        ) { Text("退出登录") }
                    }
                }
            }
        }
    }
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
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().height(46.dp),
        ) { Text("保存新密码") }
    }
}
