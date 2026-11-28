package com.community.portal.android

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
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
    val amounts = remember { mutableStateMapOf<Long, String>() }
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

    fun review() {
        if (saving) return
        val slotTiming = menu?.entries("slots")?.find { it.field("id") == slot }?.field("timing")
        val selections = JSONObject()
        for ((id, value) in amounts) {
            if (value.isBlank() || value == "0") continue
            val quantity = value.toIntOrNull()
            if (quantity == null || quantity !in 1..99) {
                error = "每个规格的订单数量须为 1 至 99 份。"
                return
            }
            selections.put(id.toString(), quantity)
        }
        if (slotTiming == null || selections.length() == 0) {
            error = "请选择可订时段并填写菜品份数。"
            return
        }
        val form = JSONObject()
            .put("itemId", diner.toLongOrNull()).put("slotId", slot.toLongOrNull()).put("mode", mode)
            .put("bookingKind", (if (mode == "DELIVERY") "DELIVERY_" else "PICKUP_") + slotTiming)
            .put("contactName", contact).put("contactPhone", phone).put("deliveryAddress", address)
            .put("quantities", selections)
        saving = true
        error = ""
        scope.launch {
            try {
                quote = api.send("/meals/restaurants/$restaurant/review", "POST", form)
                navigate(MealPage.Review)
            } catch (failure: Exception) {
                error = problem(failure)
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
                amounts.clear()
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
                PortalPageTransition(page, modifier = Modifier.weight(1f)) { activePage ->
                when (activePage) {
                MealPage.Menu -> LazyColumn(state = menuScroll, contentPadding = PaddingValues(vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        PortalCard {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                            ) {
                                Text("选择餐厅与时段", style = MaterialTheme.typography.titleMedium)
                                OutlinedButton(onClick = { navigate(MealPage.Orders) }) { Text("我的订单") }
                            }
                            val restaurants = choices?.entries("restaurants").orEmpty()
                            val diners = choices?.entries("diners").orEmpty()
                            if (choices != null && restaurants.isEmpty()) Text("本社区暂无开放餐厅。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (choices != null && diners.isEmpty()) Text("暂无可代订的就餐人，请核对家庭档案及授权。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (restaurants.isNotEmpty()) ChoiceMenu("餐厅", restaurant, mealChoices(restaurants, "name"), !saving) {
                                if (restaurant != it) { restaurant = it; slot = ""; menu = null; amounts.clear() }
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
                                if (slot != it) { slot = it; amounts.clear() }
                            }
                            if (menu != null && slots.isEmpty()) Text("暂无可订时段。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (menuError.isNotBlank()) PortalBanner(menuError, isError = true)
                            if (menu?.optBoolean("similarBooking") == true) {
                                PortalBanner("该就餐人在同一餐厅同时段已有可见订单，请核对后再决定是否继续。", isError = false)
                            }
                        }
                    }
                    val dishes = menu?.entries("dishes").orEmpty()
                    items(dishes, key = { it.getLong("id") }) { dish ->
                        MealDish(api, restaurant.toLongOrNull(), dish, amounts, !loadingMenu && !saving, onExpired)
                    }
                    if (menu != null && !loadingMenu && dishes.isEmpty() && slot.isNotBlank()) {
                        item { Text("该时段暂无菜品。") }
                    }
                    if (dishes.isNotEmpty() && diner.isNotBlank()) item {
                        PortalCard {
                            Text("就餐与联系信息", style = MaterialTheme.typography.titleMedium)
                            ChoiceMenu("取餐方式", mode, listOf("DINE_IN" to "到店取餐", "DELIVERY" to "送餐到家"), !saving) { mode = it }
                            OutlinedTextField(contact, { contact = it }, Modifier.fillMaxWidth(), enabled = !loadingDiner && !saving,
                                label = { Text("联系人") }, singleLine = true)
                            OutlinedTextField(phone, { phone = it }, Modifier.fillMaxWidth(), enabled = !loadingDiner && !saving,
                                label = { Text("联系方式") }, singleLine = true)
                            if (mode == "DELIVERY") OutlinedTextField(address, { address = it }, Modifier.fillMaxWidth(),
                                enabled = !loadingDiner && !saving, label = { Text("本次送餐地址") })
                            else PortalInfoRow("到店地址", menu?.optJSONObject("restaurant")?.field("address").orEmpty())
                            val dishesForTotal = menu?.entries("dishes").orEmpty()
                            val selectedCount = dishesForTotal.flatMap { it.entries("options") }
                                .sumOf { amounts[it.getLong("id")]?.toIntOrNull() ?: 0 }
                            val selectedTotal = dishesForTotal.flatMap { it.entries("options") }
                                .sumOf { opt ->
                                    val q = amounts[opt.getLong("id")]?.toIntOrNull() ?: 0
                                    q * (opt.field("price").toDoubleOrNull() ?: 0.0)
                                }
                            Button(
                                onClick = ::review,
                                enabled = !saving && !loadingDiner && !loadingMenu && dinerInfo != null && selectedCount > 0,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().height(46.dp),
                            ) {
                                Text(
                                    if (selectedCount > 0) {
                                        "核对订单（已选 $selectedCount 份 · ¥" + String.format(Locale.ROOT, "%.2f", selectedTotal) + "）"
                                    } else {
                                        "请先选择菜品份数"
                                    },
                                )
                            }
                        }
                    }
                }
                MealPage.Review -> quote?.let { quote ->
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
                                Button(onClick = ::reserve, enabled = !saving, modifier = Modifier.fillMaxWidth()) {
                                    Text(if (uncertain) "使用本次核对重试" else "确认提交订单")
                                }
                            }
                        }
                    }
                }
                MealPage.Orders -> LazyColumn(state = ordersScroll, contentPadding = PaddingValues(vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            TextButton(enabled = !loadingOrder && current > 1, onClick = {
                                orderPage = current - 1
                                scope.launch { ordersScroll.scrollToItem(0) }
                            }) { Text("上一页") }
                            Text("$current / $last", Modifier.padding(top = 12.dp))
                            TextButton(enabled = !loadingOrder && current < last, onClick = {
                                orderPage = current + 1
                                scope.launch { ordersScroll.scrollToItem(0) }
                            }) { Text("下一页") }
                        }
                    }
                }
                MealPage.Order -> order?.let { value ->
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
                                            modifier = Modifier.fillMaxWidth(),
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
                            item { Text("办理进度", style = MaterialTheme.typography.titleMedium) }
                            items(value.entries("events")) { event ->
                                PortalCard {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(event.field("statusLabel"), style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            event.field("occurredAt").replace("T", " ").take(16),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Text(event.field("operator"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    if (event.field("note").isNotBlank()) Text(event.field("note"))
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

private fun mealChoices(rows: List<JSONObject>, label: String) = rows.map { it.field("id") to it.field(label) }

@Composable
private fun textIfPresent(label: String, value: String) {
    if (value.isNotBlank()) Text("$label · $value")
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
private fun MealDish(api: AccountApi, restaurant: Long?, dish: JSONObject, amounts: MutableMap<Long, String>,
    enabled: Boolean, onExpired: () -> Unit) {
    val dishId = dish.getLong("id")
    val soldOut = dish.optBoolean("soldOut") || dish.field("unavailable").contains("售罄")
    var showProof by remember(restaurant, dishId) { mutableStateOf(false) }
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
                // Menu text and booking remain usable if the thumbnail cannot load.
            }
        }
    }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(dish.field("name"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (soldOut) StatusPill("已售罄", PortalTone.Danger)
            }
            bitmap?.let { Image(it.asImageBitmap(), dish.field("name"), Modifier.fillMaxWidth().heightIn(max = 160.dp),
                contentScale = ContentScale.Fit) }
            if (dish.field("description").isNotBlank()) Text(dish.field("description"))
            textIfPresent("食材", dish.field("ingredients"))
            if (!soldOut) textIfPresent("当前供应", dish.field("unavailable"))
            if (dish.optBoolean("hasProof") || dish.field("proofNote").isNotBlank()) {
                TextButton(onClick = { showProof = true }) { Text("食材快照与证明") }
            }
            textIfPresent("余量", dish.field("remaining"))
            val maxQty = if (dish.isNull("remaining")) 99 else dish.optInt("remaining", 99).coerceIn(1, 99)
            dish.entries("options").forEach { option ->
                val id = option.getLong("id")
                val label = option.field("portion") + "／" + option.field("texture")
                val supply = option.field("supply")
                val available = option.optBoolean("available")
                val canStep = dish.field("unavailable").isBlank() && available || amounts.containsKey(id)
                val qty = amounts[id]?.toIntOrNull() ?: 0
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "$label · ¥" + option.field("price"),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        if (!soldOut && supply.isNotBlank()) {
                            Text(
                                supply,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (canStep) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = {
                                        if (qty <= 1) amounts.remove(id) else amounts[id] = (qty - 1).toString()
                                    },
                                    enabled = enabled && qty > 0,
                                    modifier = Modifier.size(34.dp).semantics { contentDescription = "减少 $label 份数" },
                                ) {
                                    PortalVectorIcon(
                                        PortalIconKind.Minus,
                                        if (enabled && qty > 0) MaterialTheme.colorScheme.onSurface
                                        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                                        size = 15.dp,
                                    )
                                }
                                Text(
                                    qty.toString(),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 8.dp),
                                )
                                IconButton(
                                    onClick = {
                                        if (qty < maxQty) amounts[id] = (qty + 1).toString()
                                    },
                                    enabled = enabled && available && qty < maxQty,
                                    modifier = Modifier.size(34.dp).semantics { contentDescription = "增加 $label 份数" },
                                ) {
                                    PortalVectorIcon(
                                        PortalIconKind.Plus,
                                        if (enabled && available && qty < maxQty) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                                        size = 15.dp,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (showProof && restaurant != null) {
        MenuImageDialog("食材快照与证明", dish.field("proofNote"), { showProof = false },
            load = if (dish.optBoolean("hasProof")) {{ api.mealProof(restaurant, dishId) }} else null)
    }
}
