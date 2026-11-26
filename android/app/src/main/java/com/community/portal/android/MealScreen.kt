package com.community.portal.android

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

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

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 20.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = ::back, enabled = !saving) {
                    Text(when (page) {
                        MealPage.Menu -> "返回工作台"
                        MealPage.Review -> if (uncertain) "查看我的订单" else "返回修改"
                        MealPage.Orders -> if (uncertain) "返回本次核对" else "返回菜单"
                        MealPage.Order -> if (initialOrderId != null) "返回家庭日历" else "返回订单"
                    })
                }
                if (page != MealPage.Review) {
                    TextButton(enabled = !saving && !loadingOrder && !loadingMenu, onClick = { error = ""; refresh++ }) {
                        Text("刷新")
                    }
                }
            }
            HorizontalDivider()
            if (saving || loadingDiner || loadingMenu || loadingOrder) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (notice.isNotBlank()) Text(notice, Modifier.padding(vertical = 8.dp))
            if (error.isNotBlank()) Text(error, Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.error)
            when (page) {
                MealPage.Menu -> LazyColumn(state = menuScroll, contentPadding = PaddingValues(vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("社区助餐", style = MaterialTheme.typography.headlineSmall)
                            OutlinedButton(onClick = { navigate(MealPage.Orders) }) { Text("我的助餐订单") }
                            val restaurants = choices?.entries("restaurants").orEmpty()
                            val diners = choices?.entries("diners").orEmpty()
                            if (choices != null && restaurants.isEmpty()) Text("本社区暂无开放餐厅。")
                            if (choices != null && diners.isEmpty()) Text("暂无可代订的就餐人，请核对家庭档案及授权。")
                            if (restaurants.isNotEmpty()) ChoiceMenu("餐厅", restaurant, mealChoices(restaurants, "name"), !saving) {
                                if (restaurant != it) { restaurant = it; slot = ""; menu = null; amounts.clear() }
                            }
                            if (diners.isNotEmpty()) ChoiceMenu("就餐人", diner, mealChoices(diners, "name"), !saving) {
                                if (diner != it) diner = it
                            }
                            dinerInfo?.let { textIfPresent("偏好", it.field("preferences")); textIfPresent("忌口", it.field("restrictions")) }
                            if (dinerError.isNotBlank()) Text(dinerError, color = MaterialTheme.colorScheme.error)
                            val slots = menu?.entries("slots").orEmpty()
                            if (slots.isNotEmpty()) ChoiceMenu("供餐时段", slot, slots.map {
                                it.field("id") to (it.field("time") + if (it.field("timing") == "IMMEDIATE") " · 供餐中" else " · 可预约")
                            }, !saving) {
                                if (slot != it) { slot = it; amounts.clear() }
                            }
                            if (menu != null && slots.isEmpty()) Text("暂无可订时段。")
                            if (menuError.isNotBlank()) Text(menuError, color = MaterialTheme.colorScheme.error)
                            if (menu?.optBoolean("similarBooking") == true) Text("该就餐人在同一餐厅同时段已有可见订单，请核对后再决定是否继续。")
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
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("就餐与联系信息", style = MaterialTheme.typography.titleMedium)
                            ChoiceMenu("取餐方式", mode, listOf("DINE_IN" to "到店取餐", "DELIVERY" to "送餐到家"), !saving) { mode = it }
                            OutlinedTextField(contact, { contact = it }, Modifier.fillMaxWidth(), enabled = !loadingDiner && !saving,
                                label = { Text("联系人") }, singleLine = true)
                            OutlinedTextField(phone, { phone = it }, Modifier.fillMaxWidth(), enabled = !loadingDiner && !saving,
                                label = { Text("联系方式") }, singleLine = true)
                            if (mode == "DELIVERY") OutlinedTextField(address, { address = it }, Modifier.fillMaxWidth(),
                                enabled = !loadingDiner && !saving, label = { Text("本次送餐地址") })
                            else textIfPresent("到店地址", menu?.optJSONObject("restaurant")?.field("address").orEmpty())
                            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                            Button(onClick = ::review, enabled = !saving && !loadingDiner && !loadingMenu && dinerInfo != null) {
                                Text("核对订单")
                            }
                        }
                    }
                }
                MealPage.Review -> quote?.let { quote ->
                    LazyColumn(contentPadding = PaddingValues(vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        item {
                            Text("核对助餐订单", style = MaterialTheme.typography.headlineSmall)
                            if (quote.getBoolean("similarBooking")) Text("该就餐人在同一餐厅同时段已有订单。请核对后确认是否继续。")
                            MealInformation(quote)
                        }
                        lineItems(quote)
                        item {
                            Text("合计 ¥" + quote.field("total"), style = MaterialTheme.typography.titleMedium)
                            Button(onClick = ::reserve, enabled = !saving) {
                                Text(if (uncertain) "使用本次核对重试" else "确认提交订单")
                            }
                        }
                    }
                }
                MealPage.Orders -> LazyColumn(state = ordersScroll, contentPadding = PaddingValues(vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item { Text("我的助餐订单", style = MaterialTheme.typography.headlineSmall) }
                    val entries = orders?.entries("entries").orEmpty()
                    if (orders != null && entries.isEmpty() && !loadingOrder) item { Text("暂无可查看的订单。") }
                    items(entries, key = { it.getLong("id") }) { entry ->
                        val id = entry.getLong("id")
                        OutlinedCard(onClick = {
                            selectedOrder = id
                            order = null
                            navigate(MealPage.Order)
                        }, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("订单 #$id · " + entry.field("name"))
                                textIfPresent("菜品", entry.field("dishes"))
                                Text(entry.field("time") + " · " + entry.field("modeLabel"))
                                Text(entry.field("statusLabel"))
                            }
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
                                Text("助餐订单 #$selectedOrder", style = MaterialTheme.typography.headlineSmall)
                                Text(value.field("statusLabel"), style = MaterialTheme.typography.titleMedium)
                                if (value.getBoolean("canConfirm")) {
                                    Button(enabled = !saving && !loadingOrder, onClick = ::confirmReceipt) { Text("确认收餐") }
                                }
                                MealInformation(value)
                            }
                            lineItems(value)
                            item { Text("合计 ¥" + value.field("total")); Text("办理进度", style = MaterialTheme.typography.titleMedium) }
                            items(value.entries("events")) { event ->
                                OutlinedCard(Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(event.field("statusLabel"))
                                        Text(event.field("operator") + " · " + event.field("occurredAt").replace("T", " ").take(16))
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

private fun mealChoices(rows: List<JSONObject>, label: String) = rows.map { it.field("id") to it.field(label) }

@Composable
private fun textIfPresent(label: String, value: String) {
    if (value.isNotBlank()) Text("$label · $value")
}

@Composable
private fun MealInformation(detail: JSONObject) {
    listOf("餐厅" to "restaurant", "用餐时间" to "time", "取餐方式" to "modeLabel", "预约类型" to "timingLabel",
        "就餐人" to "diner", "偏好" to "preferences", "忌口" to "restrictions", "地址" to "address",
        "联系人" to "contact", "联系方式" to "phone").forEach { (label, name) -> textIfPresent(label, detail.field(name)) }
}

private fun LazyListScope.lineItems(detail: JSONObject) {
    items(detail.entries("lines")) { line ->
        OutlinedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(line.field("dishName") + " · " + line.field("portion") + "／" + line.field("texture"))
                textIfPresent("食材", line.field("ingredients"))
                Text(line.field("quantity") + " 份 × ¥" + line.field("unitPrice") + " · ¥" + line.field("total"))
            }
        }
    }
}

@Composable
private fun MealDish(api: AccountApi, restaurant: Long?, dish: JSONObject, amounts: MutableMap<Long, String>,
    enabled: Boolean, onExpired: () -> Unit) {
    val dishId = dish.getLong("id")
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
            Text(dish.field("name"), style = MaterialTheme.typography.titleMedium)
            bitmap?.let { Image(it.asImageBitmap(), dish.field("name"), Modifier.fillMaxWidth().heightIn(max = 160.dp),
                contentScale = ContentScale.Fit) }
            if (dish.field("description").isNotBlank()) Text(dish.field("description"))
            textIfPresent("食材", dish.field("ingredients"))
            textIfPresent("当前供应", dish.field("unavailable"))
            textIfPresent("余量", dish.field("remaining"))
            dish.entries("options").forEach { option ->
                val id = option.getLong("id")
                val label = option.field("portion") + "／" + option.field("texture")
                val supply = option.field("supply")
                Text("$label · ¥" + option.field("price") + " · $supply")
                val available = option.optBoolean("available")
                if (dish.field("unavailable").isBlank() && available || amounts.containsKey(id)) {
                    OutlinedTextField(amounts[id].orEmpty(), { value ->
                        if (value.length <= 2 && value.all { it in '0'..'9' }) {
                            if (value.isEmpty()) amounts.remove(id) else amounts[id] = value
                        }
                    }, Modifier.fillMaxWidth(), enabled = enabled && (available || amounts.containsKey(id)),
                        label = { Text("$label 份数") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
            }
        }
    }
}
