package com.community.portal.android

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.Locale

private enum class MealPage { Menu, Review, Orders, Order }

private fun JSONObject.entries(name: String): List<JSONObject> = optJSONArray(name)?.entries().orEmpty()

@Composable
internal fun MealScreen(api: AccountApi, onBack: () -> Unit, onExpired: () -> Unit, initialOrderId: Long? = null) {
    val scope = rememberCoroutineScope()
    var page by remember { mutableStateOf(if (initialOrderId == null) MealPage.Menu else MealPage.Order) }
    var choices by remember { mutableStateOf<JSONObject?>(null) }
    var menu by remember { mutableStateOf<JSONObject?>(null) }
    var dinerInfo by remember { mutableStateOf<JSONObject?>(null) }
    var order by remember { mutableStateOf<JSONObject?>(null) }
    var orders by remember { mutableStateOf<JSONObject?>(null) }
    var quote by remember { mutableStateOf<JSONObject?>(null) }
    var restaurant by remember { mutableStateOf("") }
    var slot by remember { mutableStateOf("") }
    var diner by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf("DINE_IN") }
    var contact by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var detailDish by remember { mutableStateOf<JSONObject?>(null) }
    var bookingDish by remember { mutableStateOf<JSONObject?>(null) }
    var selectedOrder by remember { mutableLongStateOf(initialOrderId ?: 0L) }
    var orderPage by remember { mutableIntStateOf(1) }
    var refresh by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    var loadingMenu by remember { mutableStateOf(false) }
    var loadingDiner by remember { mutableStateOf(false) }
    var loadingOrder by remember { mutableStateOf(false) }
    var uncertain by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var dinerError by remember { mutableStateOf("") }
    var menuError by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    val menuScroll = rememberLazyListState()
    val ordersScroll = rememberLazyListState()

    fun problem(failure: Exception, fallback: String = "暂时无法连接服务器，请重试。"): String {
        if (failure is CancellationException) throw failure
        if (failure is ApiError && failure.code == "SESSION_EXPIRED") onExpired()
        return if (failure is ApiError) failure.message.orEmpty() else fallback
    }

    fun navigate(target: MealPage) {
        error = ""
        page = target
    }

    fun back() {
        if (saving) return
        when (page) {
            MealPage.Menu -> onBack()
            MealPage.Review -> if (uncertain) navigate(MealPage.Orders) else navigate(MealPage.Menu)
            MealPage.Orders -> navigate(if (uncertain) MealPage.Review else MealPage.Menu)
            MealPage.Order -> if (initialOrderId != null) onBack() else navigate(MealPage.Orders)
        }
    }

    BackHandler { back() }

    LaunchedEffect(refresh) {
        if (initialOrderId != null || (choices != null && page != MealPage.Menu)) return@LaunchedEffect
        try {
            val result = api.get("/meals")
            choices = result
            if (restaurant.isBlank()) restaurant = result.entries("restaurants").firstOrNull()?.field("id").orEmpty()
            if (diner.isBlank()) diner = result.entries("diners").firstOrNull()?.field("id").orEmpty()
        } catch (failure: Exception) {
            error = problem(failure)
        }
    }

    LaunchedEffect(diner, refresh) {
        if (diner.isBlank()) return@LaunchedEffect
        loadingDiner = true
        dinerError = ""
        try {
            val previous = dinerInfo
            val current = api.get("/meals/diners/$diner")
            dinerInfo = current
            if (previous?.field("id") != current.field("id")) {
                address = current.field("address")
                contact = choices?.field("accountName").orEmpty()
                phone = choices?.field("accountPhone").orEmpty().ifBlank { current.field("contact") }
            }
        } catch (failure: Exception) {
            dinerError = problem(failure)
            dinerInfo = null
        } finally {
            loadingDiner = false
        }
    }

    LaunchedEffect(restaurant, slot, diner, refresh) {
        if (restaurant.isEmpty()) return@LaunchedEffect
        loadingMenu = true
        menuError = ""
        try {
            val result = api.get("/meals/restaurants/$restaurant/menu?x=1" +
                (if (slot.isNotEmpty()) "&slotId=$slot" else "") +
                (if (diner.isNotEmpty()) "&dinerId=$diner" else ""))
            menu = result
            if (slot.isBlank()) slot = result.field("selectedSlot")
        } catch (failure: Exception) {
            menuError = problem(failure)
            menu = null
        } finally {
            loadingMenu = false
        }
    }

    LaunchedEffect(page, selectedOrder, orderPage, refresh) {
        if (page != MealPage.Orders && page != MealPage.Order) return@LaunchedEffect
        loadingOrder = true
        try {
            if (page == MealPage.Orders) orders = api.get("/meals/orders?page=$orderPage")
            else order = api.get("/meals/orders/$selectedOrder")
        } catch (failure: Exception) {
            error = problem(failure)
            if (failure is ApiError && failure.status in listOf(403, 404)) {
                if (page == MealPage.Order) order = null else orders = null
            }
        } finally {
            loadingOrder = false
        }
    }

    fun reviewSingleDish(
        variantId: Long,
        quantity: Int,
        bookingMode: String,
        bookingContact: String,
        bookingPhone: String,
        bookingAddress: String,
        onModalError: (String) -> Unit,
    ) {
        if (saving) return
        val slotTiming = menu?.entries("slots")?.find { it.field("id") == slot }?.field("timing")
        if (slotTiming == null) {
            onModalError("请选择可订时段。")
            return
        }
        if (bookingContact.isBlank() || bookingPhone.isBlank()) {
            onModalError("请填写联系人和联系方式。")
            return
        }
        if (bookingMode == "DELIVERY" && bookingAddress.isBlank()) {
            onModalError("送餐到家需要填写本次送餐地址。")
            return
        }
        val selections = JSONObject().put(variantId.toString(), quantity)
        val form = JSONObject()
            .put("itemId", diner.toLongOrNull()).put("slotId", slot.toLongOrNull()).put("mode", bookingMode)
            .put("bookingKind", (if (bookingMode == "DELIVERY") "DELIVERY_" else "PICKUP_") + slotTiming)
            .put("contactName", bookingContact.trim())
            .put("contactPhone", bookingPhone.trim())
            .put("deliveryAddress", bookingAddress.trim())
            .put("quantities", selections)
        saving = true
        error = ""
        scope.launch {
            try {
                quote = api.send("/meals/restaurants/$restaurant/review", "POST", form)
                mode = bookingMode
                contact = bookingContact.trim()
                phone = bookingPhone.trim()
                address = bookingAddress.trim()
                bookingDish = null
                navigate(MealPage.Review)
            } catch (failure: Exception) {
                onModalError(problem(failure))
            } finally {
                saving = false
            }
        }
    }

    fun reserve() {
        val token = quote?.field("token") ?: return
        if (saving) return
        saving = true
        error = ""
        scope.launch {
            try {
                val result = api.send("/meals/reserve", "POST", JSONObject().put("token", token))
                selectedOrder = result.getLong("id")
                notice = "订单 #$selectedOrder 已提交。"
                uncertain = false
                quote = null
                order = null
                navigate(if (result.getBoolean("canView")) MealPage.Order else MealPage.Orders)
            } catch (failure: Exception) {
                error = problem(failure)
                if (failure !is ApiError || failure.status >= 500) {
                    uncertain = true
                    error = "提交结果未知。请先查看我的订单，或使用本次核对重试。"
                }
            } finally {
                saving = false
            }
        }
    }

    fun confirmReceipt() {
        if (saving) return
        saving = true
        error = ""
        scope.launch {
            try {
                api.send("/meals/orders/$selectedOrder/confirm", "POST")
                notice = "已确认收餐。"
                refresh++
            } catch (failure: Exception) {
                error = problem(failure)
            } finally {
                saving = false
            }
        }
    }

    val mealBusy = saving || loadingDiner || loadingMenu || loadingOrder
    val mealTitle = when (page) {
        MealPage.Menu -> "社区助餐"
        MealPage.Review -> "核对订单"
        MealPage.Orders -> "助餐订单"
        MealPage.Order -> "订单详情"
    }
    val mealBack = when (page) {
        MealPage.Menu -> "工作台"
        MealPage.Review -> if (uncertain) "我的订单" else "修改"
        MealPage.Orders -> if (uncertain) "本次核对" else "菜单"
        MealPage.Order -> if (initialOrderId != null) "返回" else "订单"
    }
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().imePadding()) {
            PortalTopBar(
                title = mealTitle,
                backLabel = mealBack,
                onBack = ::back,
                busy = mealBusy,
                actionLabel = if (page != MealPage.Review) "刷新" else null,
                onAction = if (page != MealPage.Review) { { error = ""; refresh++ } } else null,
            )
            Column(Modifier.weight(1f).padding(horizontal = 16.dp).navigationBarsPadding()) {
                if (notice.isNotBlank()) PortalBanner(notice, isError = false, modifier = Modifier.padding(top = 10.dp))
                if (error.isNotBlank()) PortalBanner(error, isError = true, modifier = Modifier.padding(top = 10.dp))
                val isRootTab = page == MealPage.Menu || page == MealPage.Orders
                val pageKey = if (isRootTab) "ROOT_TABS" else page.name
                PortalPageTransition(pageKey, modifier = Modifier.weight(1f), forward = !isRootTab) { activeKey ->
                when (activeKey) {
                "ROOT_TABS" -> Column(Modifier.fillMaxSize()) {
                    if (!uncertain || page == MealPage.Menu) {
                        PortalSegmentedTabs(
                            options = listOf(MealPage.Menu to "社区菜单", MealPage.Orders to "我的订单"),
                            selected = page,
                            onSelect = { next -> if (next != page) navigate(next) },
                            enabled = !saving,
                            modifier = Modifier.padding(top = 14.dp, bottom = 2.dp),
                        )
                    }
                    PortalTabContent(targetState = page, modifier = Modifier.weight(1f).fillMaxWidth()) { activeTab ->
                        if (activeTab == MealPage.Menu) {
                            LazyColumn(
                                state = menuScroll,
                                contentPadding = PaddingValues(vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                item {
                                    PortalCard {
                                        Text("选择餐厅与时段", style = MaterialTheme.typography.titleMedium)
                                        val restaurants = choices?.entries("restaurants").orEmpty()
                                        val diners = choices?.entries("diners").orEmpty()
                                        if (choices != null && restaurants.isEmpty()) Text("本社区暂无开放餐厅。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        if (choices != null && diners.isEmpty()) Text("暂无可代订的就餐人，请核对家庭档案及授权。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        if (restaurants.isNotEmpty()) ChoiceMenu("餐厅", restaurant, mealChoices(restaurants, "name"), !saving) {
                                            if (restaurant != it) { restaurant = it; slot = "" }
                                        }
                                        if (diners.isNotEmpty()) ChoiceMenu("就餐人", diner, mealChoices(diners, "name"), !saving) {
                                            if (diner != it) diner = it
                                        }
                                        dinerInfo?.let {
                                            PortalInfoRow("饮食偏好", it.field("preferences"))
                                            PortalInfoRow("饮食忌口", it.field("restrictions"))
                                        }
                                        if (dinerError.isNotBlank()) PortalBanner(dinerError, isError = true)
                                        val slots = menu?.entries("slots").orEmpty()
                                        if (slots.isNotEmpty()) ChoiceMenu("供餐时段", slot, slots.map {
                                            it.field("id") to (it.field("time") + if (it.field("timing") == "IMMEDIATE") " · 供餐中" else " · 可预约")
                                        }, !saving) {
                                            if (slot != it) { slot = it }
                                        }
                                        if (menu != null && slots.isEmpty()) Text("暂无可订时段。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        if (menuError.isNotBlank()) PortalBanner(menuError, isError = true)
                                        if (menu?.optBoolean("similarBooking") == true) {
                                            PortalBanner("该就餐人在同一餐厅同时段已有可见订单，请核对后再决定是否继续。", isError = false)
                                        }
                                    }
                                }
                                val dishes = menu?.entries("dishes").orEmpty()
                                val contextBookable = !loadingMenu && !saving && !loadingDiner && dinerInfo != null &&
                                    menu?.entries("slots").orEmpty().isNotEmpty()
                                item(key = "dishes-transition-$restaurant-$slot") {
                                    val menuAlpha by animateFloatAsState(
                                        targetValue = if (loadingMenu) 0.48f else 1f,
                                        animationSpec = tween(150),
                                        label = "menu-fade",
                                    )
                                    PortalTabContent(
                                        targetState = "$restaurant:$slot:${dishes.size}",
                                        modifier = Modifier.graphicsLayer { alpha = menuAlpha },
                                    ) { _ ->
                                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                            dishes.forEach { dish ->
                                                MealDishCard(
                                                    api = api,
                                                    restaurant = restaurant.toLongOrNull(),
                                                    dish = dish,
                                                    contextBookable = contextBookable,
                                                    onExpired = onExpired,
                                                    onOpenDetail = { detailDish = dish },
                                                    onOpenBook = { bookingDish = dish },
                                                )
                                            }
                                        }
                                    }
                                }
                                if (menu != null && !loadingMenu && dishes.isEmpty() && slot.isNotBlank()) {
                                    item { PortalEmptyCard("该时段暂无菜品。") }
                                }
                            }
                        } else {
                            LazyColumn(
                                state = ordersScroll,
                                contentPadding = PaddingValues(vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                val entries = orders?.entries("entries").orEmpty()
                                if (orders != null && entries.isEmpty() && !loadingOrder) item { PortalEmptyCard("暂无可查看的助餐订单。") }
                                items(entries, key = { it.getLong("id") }) { entry ->
                                    val id = entry.getLong("id")
                                    PortalCard(onClick = {
                                        selectedOrder = id
                                        order = null
                                        navigate(MealPage.Order)
                                    }) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("订单 #$id · " + entry.field("name"), style = MaterialTheme.typography.titleMedium)
                                            StatusPill(entry.field("statusLabel"), statusTone(entry.field("statusLabel")))
                                        }
                                        if (entry.field("dishes").isNotBlank()) {
                                            Text(entry.field("dishes"), style = MaterialTheme.typography.bodyMedium)
                                        }
                                        Text(
                                            entry.field("time") + " · " + entry.field("modeLabel"),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                val last = orders?.optInt("lastPage", 1) ?: 1
                                if (last > 1) item {
                                    val current = orders?.optInt("page", 1) ?: 1
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(enabled = !loadingOrder && current > 1, onClick = {
                                            orderPage = current - 1
                                            scope.launch { ordersScroll.scrollToItem(0) }
                                        }) { Text("上一页") }
                                        Text("$current / $last")
                                        TextButton(enabled = !loadingOrder && current < last, onClick = {
                                            orderPage = current + 1
                                            scope.launch { ordersScroll.scrollToItem(0) }
                                        }) { Text("下一页") }
                                    }
                                }
                            }
                        }
                    }
                }
                MealPage.Review.name -> quote?.let { quote ->
                    LazyColumn(contentPadding = PaddingValues(vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        item {
                            PortalCard {
                                if (quote.getBoolean("similarBooking")) {
                                    PortalBanner("该就餐人在同一餐厅同时段已有订单，请核对后确认是否继续。", isError = false)
                                }
                                MealInformation(quote)
                            }
                        }
                        lineItems(quote)
                        item {
                            PortalCard {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("订单合计", style = MaterialTheme.typography.titleMedium)
                                    Text("¥" + quote.field("total"), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                                }
                                Button(
                                    onClick = ::reserve,
                                    enabled = !saving,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth().height(48.dp),
                                ) {
                                    Text(if (uncertain) "使用本次核对重试" else "确认提交订单")
                                }
                            }
                        }
                    }
                }
                MealPage.Order.name -> order?.let { value ->
                    key(selectedOrder) {
                        LazyColumn(contentPadding = PaddingValues(vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            item {
                                PortalCard {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("助餐订单 #$selectedOrder", style = MaterialTheme.typography.titleLarge)
                                        StatusPill(value.field("statusLabel"), statusTone(value.field("statusLabel")))
                                    }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    MealInformation(value)
                                    if (value.getBoolean("canConfirm")) {
                                        Button(
                                            enabled = !saving && !loadingOrder,
                                            onClick = ::confirmReceipt,
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.fillMaxWidth().height(46.dp),
                                        ) { Text("确认收餐") }
                                    }
                                }
                            }
                            lineItems(value)
                            item {
                                PortalCard {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("合计金额", style = MaterialTheme.typography.titleMedium)
                                        Text("¥" + value.field("total"), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                            val timeline = value.entries("events")
                            if (timeline.isNotEmpty()) {
                                item {
                                    PortalCard {
                                        Text("办理进度", style = MaterialTheme.typography.titleMedium)
                                        timeline.forEachIndexed { idx, event ->
                                            if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                    Text(event.field("statusLabel"), style = MaterialTheme.typography.titleSmall)
                                                    Text(
                                                        event.field("occurredAt").replace("T", " ").take(16),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                                Text(event.field("operator"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                if (event.field("note").isNotBlank()) Text(event.field("note"), style = MaterialTheme.typography.bodyMedium)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                }
            }
            }
        }
    }

    detailDish?.let { activeDetail ->
        MealDishDetailSheet(
            api = api,
            restaurant = restaurant.toLongOrNull(),
            dish = activeDetail,
            dinerRestrictions = dinerInfo?.field("restrictions").orEmpty(),
            canBook = !loadingMenu && !saving && !loadingDiner && dinerInfo != null &&
                isDishBookable(activeDetail),
            onExpired = onExpired,
            onDismiss = { detailDish = null },
            onBook = {
                detailDish = null
                bookingDish = activeDetail
            },
        )
    }

    bookingDish?.let { activeBookDish ->
        val slotLabel = menu?.entries("slots")?.find { it.field("id") == slot }?.field("time").orEmpty()
        MealBookingSheet(
            restaurantName = menu?.optJSONObject("restaurant")?.field("name").orEmpty(),
            restaurantAddress = menu?.optJSONObject("restaurant")?.field("address").orEmpty(),
            dinerName = dinerInfo?.field("name").orEmpty(),
            slotTime = slotLabel,
            similarBooking = menu?.optBoolean("similarBooking") == true,
            dish = activeBookDish,
            initialMode = mode,
            initialContact = contact,
            initialPhone = phone,
            initialAddress = address,
            saving = saving,
            onDismiss = { if (!saving) bookingDish = null },
            onConfirm = { variantId, qty, bMode, bContact, bPhone, bAddr, onModalError ->
                reviewSingleDish(variantId, qty, bMode, bContact, bPhone, bAddr, onModalError)
            },
        )
    }
}

private fun mealChoices(rows: List<JSONObject>, label: String) = rows.map { it.field("id") to it.field(label) }

private fun isDishBookable(dish: JSONObject): Boolean {
    val soldOut = dish.optBoolean("soldOut") || dish.field("unavailable").contains("售罄")
    val hasAvailableOption = dish.entries("options").any { it.optBoolean("available") }
    return !soldOut && dish.field("unavailable").isBlank() && hasAvailableOption
}

private fun referencePrice(dish: JSONObject): String {
    val explicit = dish.field("price").trim()
    if (explicit.isNotBlank()) return explicit
    val minOption = dish.entries("options")
        .mapNotNull { it.field("price").toDoubleOrNull() }
        .minOrNull()
    return if (minOption != null) String.format(Locale.ROOT, "%.2f", minOption) else "0.00"
}

@Composable
private fun MealInformation(detail: JSONObject) {
    listOf("餐厅" to "restaurant", "用餐时间" to "time", "取餐方式" to "modeLabel", "预约类型" to "timingLabel",
        "就餐人" to "diner", "偏好" to "preferences", "忌口" to "restrictions", "地址" to "address",
        "联系人" to "contact", "联系方式" to "phone").forEach { (label, name) -> PortalInfoRow(label, detail.field(name)) }
}

private fun LazyListScope.lineItems(detail: JSONObject) {
    items(detail.entries("lines")) { line ->
        PortalCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(line.field("dishName"), style = MaterialTheme.typography.titleSmall)
                Text("¥" + line.field("total"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            }
            Text(
                line.field("portion") + " · " + line.field("texture") + " · " + line.field("quantity") + " 份 × ¥" + line.field("unitPrice"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (line.field("ingredients").isNotBlank()) {
                Text("食材：" + line.field("ingredients"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun MealDishCard(
    api: AccountApi,
    restaurant: Long?,
    dish: JSONObject,
    contextBookable: Boolean,
    onExpired: () -> Unit,
    onOpenDetail: () -> Unit,
    onOpenBook: () -> Unit,
) {
    val dishId = dish.getLong("id")
    val soldOut = dish.optBoolean("soldOut") || dish.field("unavailable").contains("售罄")
    val dishBookable = isDishBookable(dish)
    val canBook = contextBookable && dishBookable
    var bitmap by remember(restaurant, dishId) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(restaurant, dishId) {
        if (restaurant != null && dish.optBoolean("hasPhoto")) {
            try {
                bitmap = api.mealPhoto(restaurant, dishId)
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: ApiError) {
                if (failure.code == "SESSION_EXPIRED") onExpired()
            } catch (_: Exception) {
                // Keep text card usable when image cannot load.
            }
        }
    }

    PortalCard(onClick = onOpenDetail) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = dish.field("name"),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(176.dp)
                    .clip(RoundedCornerShape(12.dp)),
                contentScale = ContentScale.Crop,
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(108.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    PortalVectorIcon(PortalIconKind.Meal, MaterialTheme.colorScheme.onSurfaceVariant, size = 24.dp)
                    Text(
                        if (dish.optBoolean("hasPhoto")) "加载图片中..." else "暂无菜品图片",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                dish.field("name"),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (soldOut) {
                StatusPill("已售罄", PortalTone.Danger)
            } else if (!dishBookable) {
                StatusPill("暂不可订", PortalTone.Warning)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val statusText = when {
                soldOut -> "当前时段已售罄"
                dish.field("unavailable").isNotBlank() -> dish.field("unavailable")
                !dishBookable -> "当前时段暂无可订规格"
                else -> "¥" + referencePrice(dish) + "／份起 · 点卡片看详情"
            }
            Text(
                statusText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = onOpenBook,
                enabled = canBook,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 6.dp),
            ) {
                Text("预订")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MealDishDetailSheet(
    api: AccountApi,
    restaurant: Long?,
    dish: JSONObject,
    dinerRestrictions: String,
    canBook: Boolean,
    onExpired: () -> Unit,
    onDismiss: () -> Unit,
    onBook: () -> Unit,
) {
    val dishId = dish.getLong("id")
    var bitmap by remember(restaurant, dishId) { mutableStateOf<Bitmap?>(null) }
    var showProof by remember(restaurant, dishId) { mutableStateOf(false) }
    var proofBitmap by remember(restaurant, dishId) { mutableStateOf<Bitmap?>(null) }
    var proofLoading by remember(restaurant, dishId) { mutableStateOf(false) }

    LaunchedEffect(restaurant, dishId) {
        if (restaurant != null && dish.optBoolean("hasPhoto")) {
            try {
                bitmap = api.mealPhoto(restaurant, dishId)
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: ApiError) {
                if (failure.code == "SESSION_EXPIRED") onExpired()
            } catch (_: Exception) {
                // Keep detail text readable if image loading fails.
            }
        }
    }

    LaunchedEffect(showProof, restaurant, dishId) {
        if (showProof && proofBitmap == null && restaurant != null && dish.optBoolean("hasProof")) {
            proofLoading = true
            try {
                proofBitmap = api.mealProof(restaurant, dishId)
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: ApiError) {
                if (failure.code == "SESSION_EXPIRED") onExpired()
            } catch (_: Exception) {
                // Leave fallback text visible.
            } finally {
                proofLoading = false
            }
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    dish.field("name"),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) { Text("关闭") }
            }

            bitmap?.let { bmp ->
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = dish.field("name"),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .clip(RoundedCornerShape(12.dp)),
                    contentScale = ContentScale.Fit,
                )
            }

            if (dish.field("description").isNotBlank()) {
                Text(dish.field("description"), style = MaterialTheme.typography.bodyMedium)
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            PortalInfoRow("参考单价", "¥" + referencePrice(dish) + " / 份")
            PortalInfoRow("主要食材", dish.field("ingredients"))
            val elderText = buildString {
                if (dish.optBoolean("elderRecommended")) append("老人推荐 ")
                append(dish.field("elderNote"))
            }.trim()
            PortalInfoRow("老人适用", elderText)
            val childText = buildString {
                if (dish.optBoolean("childRecommended")) append("儿童推荐 ")
                append(dish.field("childNote"))
            }.trim()
            PortalInfoRow("儿童适用", childText)
            PortalInfoRow("就餐人忌口", dinerRestrictions)
            if (!dish.isNull("remaining")) {
                PortalInfoRow("本时段余量", "余 ${dish.optInt("remaining")} 份")
            }
            PortalInfoRow("食材证明说明", dish.field("proofNote"))

            val options = dish.entries("options")
            if (options.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text("规格与价格", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                options.forEach { opt ->
                    val supply = opt.field("supply")
                    val label = "${opt.field("portion")} · ${opt.field("texture")} · ¥${opt.field("price")}" +
                        if (supply.isNotBlank() && !opt.optBoolean("available")) "（$supply）" else ""
                    Text("• $label", style = MaterialTheme.typography.bodyMedium)
                }
            }

            if (dish.optBoolean("hasProof") || dish.field("proofNote").isNotBlank()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Surface(
                    onClick = { showProof = !showProof },
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("食材快照与证明", style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (showProof) "收起" else "展开查看",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                PortalExpandable(showProof) {
                    Column(Modifier.padding(top = 6.dp)) {
                        if (proofLoading) {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        } else if (proofBitmap != null) {
                            Image(
                                bitmap = proofBitmap!!.asImageBitmap(),
                                contentDescription = "食材证明",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 260.dp)
                                    .clip(RoundedCornerShape(12.dp)),
                                contentScale = ContentScale.Fit,
                            )
                        } else if (!dish.optBoolean("hasProof")) {
                            Text(
                                dish.field("proofNote").ifBlank { "暂无证明图片。" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Text(
                                "暂无法加载证明图片。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).height(46.dp),
                ) { Text("关闭") }
                Button(
                    onClick = onBook,
                    enabled = canBook,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).height(46.dp),
                ) { Text("立即预订") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MealBookingSheet(
    restaurantName: String,
    restaurantAddress: String,
    dinerName: String,
    slotTime: String,
    similarBooking: Boolean,
    dish: JSONObject,
    initialMode: String,
    initialContact: String,
    initialPhone: String,
    initialAddress: String,
    saving: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (
        variantId: Long,
        qty: Int,
        mode: String,
        contact: String,
        phone: String,
        address: String,
        onModalError: (String) -> Unit,
    ) -> Unit,
) {
    val availableOptions = dish.entries("options").filter { it.optBoolean("available") }
    var selectedOptId by remember(dish) {
        mutableStateOf(availableOptions.firstOrNull()?.field("id").orEmpty())
    }
    val maxQty = if (dish.isNull("remaining")) 99 else dish.optInt("remaining", 99).coerceIn(1, 99)
    var qty by remember(dish) { mutableIntStateOf(1) }
    var bookingMode by remember { mutableStateOf(initialMode) }
    var bookingContact by remember { mutableStateOf(initialContact) }
    var bookingPhone by remember { mutableStateOf(initialPhone) }
    var bookingAddress by remember { mutableStateOf(initialAddress) }
    var modalError by remember { mutableStateOf("") }

    val selectedOpt = availableOptions.firstOrNull { it.field("id") == selectedOptId }
        ?: availableOptions.firstOrNull()
    val unitPrice = selectedOpt?.field("price")?.toDoubleOrNull() ?: 0.0
    val estTotal = String.format(Locale.ROOT, "%.2f", unitPrice * qty)

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "助餐预订 · ${dish.field("name")}",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                TextButton(onClick = onDismiss, enabled = !saving) { Text("关闭") }
            }

            if (modalError.isNotBlank()) PortalBanner(modalError, isError = true)
            if (similarBooking) {
                PortalBanner("此就餐人在该时段已有助餐订单，请核对后按需继续预约。", isError = false)
            }

            PortalCard {
                PortalInfoRow("餐厅", restaurantName)
                PortalInfoRow("就餐人", dinerName)
                PortalInfoRow("供餐时段", slotTime)
                if (!dish.isNull("remaining")) {
                    PortalInfoRow("本时段余量", "余 ${dish.optInt("remaining")} 份")
                }
                if (bookingMode == "DINE_IN") {
                    PortalInfoRow("到店地址", restaurantAddress)
                }
            }

            if (availableOptions.size > 1) {
                ChoiceMenu(
                    label = "规格",
                    selected = selectedOptId,
                    choices = availableOptions.map { opt ->
                        opt.field("id") to "${opt.field("portion")} · ${opt.field("texture")} · ¥${opt.field("price")}"
                    },
                    enabled = !saving,
                ) { selectedOptId = it }
            } else if (selectedOpt != null) {
                PortalInfoRow(
                    "已选规格",
                    "${selectedOpt.field("portion")} · ${selectedOpt.field("texture")} · ¥${selectedOpt.field("price")}",
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("购买份数", style = MaterialTheme.typography.titleSmall)
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { if (qty > 1) qty-- },
                            enabled = !saving && qty > 1,
                            modifier = Modifier.size(36.dp).semantics { contentDescription = "减少份数" },
                        ) {
                            PortalVectorIcon(
                                PortalIconKind.Minus,
                                if (!saving && qty > 1) MaterialTheme.colorScheme.onSurface
                                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                                size = 15.dp,
                            )
                        }
                        Text(
                            qty.toString(),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp),
                        )
                        IconButton(
                            onClick = { if (qty < maxQty) qty++ },
                            enabled = !saving && qty < maxQty,
                            modifier = Modifier.size(36.dp).semantics { contentDescription = "增加份数" },
                        ) {
                            PortalVectorIcon(
                                PortalIconKind.Plus,
                                if (!saving && qty < maxQty) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                                size = 15.dp,
                            )
                        }
                    }
                }
            }

            ChoiceMenu(
                label = "取餐方式",
                selected = bookingMode,
                choices = listOf("DINE_IN" to "到店取餐", "DELIVERY" to "送餐到家"),
                enabled = !saving,
            ) { bookingMode = it }

            if (bookingMode == "DELIVERY") {
                OutlinedTextField(
                    value = bookingAddress,
                    onValueChange = { bookingAddress = it; modalError = "" },
                    label = { Text("本次送餐地址") },
                    enabled = !saving,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            OutlinedTextField(
                value = bookingContact,
                onValueChange = { bookingContact = it; modalError = "" },
                label = { Text("联系人") },
                singleLine = true,
                enabled = !saving,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = bookingPhone,
                onValueChange = { bookingPhone = it; modalError = "" },
                label = { Text("联系方式") },
                singleLine = true,
                enabled = !saving,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text("预计合计", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("¥$estTotal", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = {
                        val optId = selectedOpt?.getLong("id")
                        if (optId == null) {
                            modalError = "暂无可订规格。"
                        } else {
                            modalError = ""
                            onConfirm(optId, qty, bookingMode, bookingContact, bookingPhone, bookingAddress) { msg ->
                                modalError = msg
                            }
                        }
                    },
                    enabled = !saving && selectedOpt != null,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.height(48.dp),
                ) { Text(if (saving) "提交核对中..." else "提交预约") }
            }
        }
    }
}
