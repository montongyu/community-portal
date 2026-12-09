package com.community.portal.android

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime

private enum class MenuPage { Slots, Dishes, New, Edit }

internal data class MenuManagementTarget(val restaurant: Long, val kind: String, val id: Long, val title: String) {
    val path get() = "/staff/meals/menu/$restaurant/manage/$kind/$id"
}

private val supplyChoices = listOf("AVAILABLE" to "可订", "SOLD_OUT" to "售罄", "UNAVAILABLE" to "不可供")

@Composable
internal fun RestaurantMenuScreen(api: AccountApi, onBack: () -> Unit, onExpired: () -> Unit) {
    val scope = rememberCoroutineScope()
    var overview by remember { mutableStateOf<JSONObject?>(null) }
    var restaurantId by remember { mutableLongStateOf(0) }
    var slotId by remember { mutableStateOf<Long?>(null) }
    var dishId by remember { mutableLongStateOf(0) }
    var page by remember { mutableStateOf(MenuPage.Slots) }
    var attempt by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var management by remember { mutableStateOf<MenuManagementTarget?>(null) }
    var relatedOrderId by remember { mutableStateOf<Long?>(null) }
    var photoVersion by remember { mutableIntStateOf(0) }

    fun problem(failure: Exception): String {
        if (failure is CancellationException) throw failure
        if (failure is ApiError && failure.code == "SESSION_EXPIRED") onExpired()
        return if (failure is ApiError) failure.message.orEmpty() else "暂时无法连接服务器，请重试。"
    }

    fun back() {
        if (saving) return
        when (page) {
            MenuPage.Slots -> onBack()
            MenuPage.Dishes -> page = MenuPage.Slots
            MenuPage.New, MenuPage.Edit -> page = MenuPage.Dishes
        }
        error = ""
        notice = ""
    }

    val query = slotId?.let { "?slotId=$it" }.orEmpty()
    LaunchedEffect(query, attempt) {
        loading = true
        error = ""
        try {
            overview = api.get("/staff/meals/menu$query")
        } catch (failure: Exception) {
            error = problem(failure)
        } finally {
            loading = false
        }
    }
    val restaurants = overview?.optJSONArray("restaurants")?.entries().orEmpty()
    val restaurant = restaurants.firstOrNull { it.optLong("restaurantId") == restaurantId } ?: restaurants.firstOrNull()
    val restId = restaurant?.optLong("restaurantId") ?: 0L
    val activeSlot = restaurant?.optLong("activeSlotId")?.takeIf { it > 0 }
    val slots = restaurant?.optJSONArray("slots")?.entries().orEmpty()
    val dishes = restaurant?.optJSONArray("dishes")?.entries().orEmpty()
    val dish = dishes.firstOrNull { it.optLong("id") == dishId }
    val menuPath = "/staff/meals/menu/$restId"
    val dishPath = "$menuPath/dishes/$dishId"

    fun save(message: String, operation: suspend () -> JSONObject, done: () -> Unit = {}) {
        if (saving || loading) return
        saving = true
        error = ""
        notice = ""
        scope.launch {
            try {
                overview = operation()
                notice = message
                done()
            } catch (failure: Exception) {
                error = problem(failure)
            } finally {
                saving = false
            }
        }
    }

    relatedOrderId?.let {
        StaffWorkScreen(api, StaffModule.MealOrders, { relatedOrderId = null }, onExpired, initialId = it)
        return
    }

    BackHandler { back() }
    val enabled = !loading && !saving
    val title = when (page) {
        MenuPage.Slots -> "菜单维护"
        MenuPage.Dishes -> "菜品管理"
        MenuPage.New -> "新增菜品"
        MenuPage.Edit -> "编辑菜品"
    }
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().imePadding()) {
        PortalTopBar(title, when (page) {
            MenuPage.Slots -> "工作台"
            MenuPage.Dishes -> "菜单维护"
            else -> "菜品管理"
        }, ::back, !enabled, actionLabel = "刷新", onAction = { attempt++; photoVersion++ })
        if (page in listOf(MenuPage.Slots, MenuPage.Dishes)) {
            Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                PortalSegmentedTabs(
                    options = listOf(MenuPage.Slots to "菜单维护", MenuPage.Dishes to "菜品管理"),
                    selected = page,
                    onSelect = { page = it },
                    enabled = !saving,
                )
            }
        }
        if (notice.isNotBlank()) PortalBanner(notice, isError = false, modifier = Modifier.padding(horizontal = 16.dp))
        if (error.isNotBlank()) PortalBanner(error, isError = true, modifier = Modifier.padding(horizontal = 16.dp))
        key(restId) {
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
                .padding(16.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (overview != null && restaurant == null) PortalEmptyCard("当前账号暂未分配餐厅。")
                if (restaurant != null) {
                    if (page in listOf(MenuPage.Slots, MenuPage.Dishes)) PortalCard {
                        Text(restaurant.field("name"), style = MaterialTheme.typography.titleLarge)
                        if (restaurants.size > 1) {
                            ChoiceMenu("我的餐厅", restId.toString(), restaurants.map {
                                it.field("restaurantId") to it.field("name")
                            }, enabled) {
                                restaurantId = it.toLong()
                                slotId = null
                                notice = ""
                            }
                        }
                        if (!restaurant.optBoolean("enabled", true)) Text("餐厅已停用，现有订单仍可办理。")
                    }
                    if (page in listOf(MenuPage.Slots, MenuPage.Dishes)) {
                        PortalTabContent(page) { activeTab ->
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                when (activeTab) {
                                    MenuPage.Slots -> PortalCard {
                                        Text("服务日期与时段", style = MaterialTheme.typography.titleMedium)
                                        RestaurantSlotChoice(slots, activeSlot, "要维护的时段", enabled) { slotId = it }
                                        if (activeSlot != null) OutlinedButton(onClick = {
                                            error = ""
                                            management = MenuManagementTarget(restId, "SLOT", activeSlot, restaurant.field("activeSlotLabel"))
                                        }, enabled = enabled) { Text("管理当前时段") }
                                        if (slots.none { it.optBoolean("open") }) Text("暂无开放时段。")
                                        RestaurantNewSlotForm(enabled) { fields, close ->
                                            save("供餐时段已保存。", { api.send("$menuPath/slots", "POST", fields) }) {
                                                slotId = overview?.optJSONArray("restaurants")?.entries()
                                                    ?.firstOrNull { it.optLong("restaurantId") == restId }?.optLong("activeSlotId")?.takeIf { it > 0 }
                                                close()
                                            }
                                        }
                                    }
                                    MenuPage.Dishes -> {
                                        PortalCard {
                                            RestaurantSlotChoice(slots, activeSlot, "供餐范围", enabled) { slotId = it }
                                            Button(
                                                onClick = { page = MenuPage.New },
                                                enabled = enabled && activeSlot != null,
                                                modifier = Modifier.fillMaxWidth(),
                                            ) { Text("＋ 新增菜品") }
                                        }
                                        if (dishes.isEmpty()) PortalEmptyCard("这家餐厅还没有菜品。")
                                        dishes.forEach { item ->
                                            val id = item.getLong("id")
                                            key(id) {
                                                PortalCard {
                                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                        verticalAlignment = Alignment.CenterVertically) {
                                                        MenuThumbnail(api, restId, id, item, photoVersion)
                                                        Column(Modifier.weight(1f)) {
                                                            Text(item.field("name"), style = MaterialTheme.typography.titleMedium)
                                                            Text(dishStatus(item, slots, activeSlot), style = MaterialTheme.typography.bodySmall)
                                                        }
                                                    }
                                                    if (activeSlot != null) Text(stockSummary(item), style = MaterialTheme.typography.bodySmall)
                                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                        OutlinedButton(onClick = { dishId = id; page = MenuPage.Edit }, enabled = enabled) { Text("编辑菜品") }
                                                        TextButton(onClick = {
                                                            error = ""
                                                            management = MenuManagementTarget(restId, "DISH", id, item.field("name"))
                                                        }, enabled = enabled) { Text("删除菜品") }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    else -> Unit
                                }
                            }
                        }
                    } else when (page) {
                        MenuPage.New, MenuPage.Edit -> {
                            if (page == MenuPage.New) {
                                key(page, dishId) {
                                    RestaurantDishForm(api, restId, null,
                                        slots, activeSlot, enabled, photoVersion, { slotId = it }, { error = it }) {
                                            fields, photo, snapshot, clear ->
                                        save("菜品已保存。", { api.submitStaffDish("$menuPath/dishes", fields, photo, snapshot) }) {
                                            photoVersion++
                                            clear()
                                            page = MenuPage.Dishes
                                        }
                                    }
                                }
                            } else if (dish == null) {
                                if (enabled) PortalEmptyCard("此菜品已不存在。")
                            } else {
                                var editTab by rememberSaveable(dishId) { mutableStateOf("INFO") }
                                PortalSegmentedTabs(
                                    options = listOf("INFO" to "菜品资料", "SUPPLY" to "供餐与规格"),
                                    selected = editTab,
                                    onSelect = { editTab = it },
                                    enabled = enabled,
                                )
                                PortalTabContent(editTab) { tabKey ->
                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        if (tabKey == "INFO") {
                                            key(page, dishId) {
                                                RestaurantDishForm(api, restId, dish,
                                                    slots, activeSlot, enabled, photoVersion, { slotId = it }, { error = it }) {
                                                        fields, photo, snapshot, clear ->
                                                    save("菜品已保存。", { api.submitStaffDish("$menuPath/dishes", fields, photo, snapshot) }) {
                                                        photoVersion++
                                                        clear()
                                                    }
                                                }
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    error = ""
                                                    management = MenuManagementTarget(restId, "DISH", dishId, dish.field("name"))
                                                },
                                                enabled = enabled,
                                                modifier = Modifier.fillMaxWidth(),
                                            ) { Text("上架、下架或删除") }
                                        } else {
                                            RestaurantDishSupply(api, menuPath, dishPath, dish, activeSlot, slots, enabled,
                                                selectSlot = { slotId = it }, save = { path, fields, message ->
                                                    save(message, { api.send(path, "POST", fields) })
                                                }, saveBatch = { path, fields, done ->
                                                    save("已保存所选时段的供应状态。", { api.send(path, "POST", fields) }, done)
                                                }, manage = { id, label ->
                                                    error = ""
                                                    management = MenuManagementTarget(restId, "VARIANT", id, label)
                                                }, problem = ::problem)
                                        }
                                    }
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
    management?.let { target ->
        MenuManagementDialog(api, target, enabled, error, ::problem, close = { management = null },
            openOrder = { management = null; relatedOrderId = it }) { op ->
            save("菜单设置已保存。", { api.send(target.path + activeSlot?.let { "?slotId=$it" }.orEmpty(),
                "POST", JSONObject().put("operation", op)) }) {
                if (op == "DELETE" && target.kind == "SLOT") slotId = null
                if (op == "DELETE" && target.kind == "DISH" && page == MenuPage.Edit) page = MenuPage.Dishes
                management = null
            }
        }
    }
}

@Composable
private fun RestaurantSlotChoice(slots: List<JSONObject>, selected: Long?, label: String, enabled: Boolean,
    pick: (Long) -> Unit) {
    if (slots.isNotEmpty()) ChoiceMenu(label, selected?.toString().orEmpty(), slots.map {
        it.field("id") to slotLabel(it)
    }, enabled) { value -> value.toLongOrNull()?.let(pick) }
}

private fun slotLabel(slot: JSONObject) =
    slot.field("date") + " " + slot.field("window") + if (slot.optBoolean("open")) " · 已开放" else " · 已关闭"

private fun stockSummary(dish: JSONObject) =
    "总量 " + dish.field("stockTotal").ifBlank { "未设置" } + " · 已订 " + dish.optLong("stockBooked") +
        " · 剩余 " + dish.field("stockRemaining").ifBlank { "未设置" }

private fun dishStatus(dish: JSONObject, slots: List<JSONObject>, slot: Long?) = when {
    !dish.optBoolean("enabled") -> "已下架"
    dish.optBoolean("stockStopped") -> "停止供应"
    dish.optBoolean("soldOut") -> "已售罄"
    slot == null -> "未选时段"
    slots.none { it.optLong("id") == slot && it.optBoolean("open") } -> "时段未开放"
    dish.optJSONArray("variants")?.entries().orEmpty().any {
        it.optBoolean("enabled") && it.field("supply") == "AVAILABLE"
    } -> "当前可供"
    else -> "当前不可供"
}

@Composable
private fun RestaurantNewSlotForm(enabled: Boolean, submit: (JSONObject, () -> Unit) -> Unit) {
    var show by rememberSaveable { mutableStateOf(false) }
    var serviceDay by rememberSaveable { mutableStateOf("") }
    var startTime by rememberSaveable { mutableStateOf("11:00") }
    var endTime by rememberSaveable { mutableStateOf("13:00") }
    var open by rememberSaveable { mutableStateOf("true") }
    val today = portalToday()
    TextButton(onClick = { show = !show }, enabled = enabled) { Text(if (show) "收起新增时段" else "＋ 新增时段") }
    PortalExpandable(show) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val date = serviceDay.takeIf { it.isNotBlank() }?.let(LocalDate::parse)
            val start = LocalTime.parse(startTime)
            val end = LocalTime.parse(endTime)
            val validWindow = end.isAfter(start)
            PortalDateChoice("服务日期", serviceDay, enabled, earliest = today) { serviceDay = it }
            PortalTimeChoice("开始时间", startTime, enabled) { startTime = it }
            PortalTimeChoice("结束时间", endTime, enabled) { endTime = it }
            if (!validWindow) Text("结束时间须晚于开始时间。", color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall)
            ChoiceMenu("时段状态", open, listOf("true" to "开放", "false" to "关闭"), enabled) { open = it }
            Button(
                enabled = enabled && date != null && !date.isBefore(today) && validWindow,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    submit(JSONObject().put("serviceDate", date.toString()).put("startTime", start.toString())
                        .put("endTime", end.toString()).put("open", open == "true")) {
                        show = false
                        serviceDay = ""
                    }
                },
            ) { Text("保存时段") }
        }
    }
}

@Composable
private fun MenuField(label: String, value: String, change: (String) -> Unit, enabled: Boolean, multiline: Boolean = false) {
    OutlinedTextField(value, change, Modifier.fillMaxWidth(), label = { Text(label) },
        singleLine = !multiline, enabled = enabled)
}

@Composable
private fun MenuThumbnail(api: AccountApi, restaurant: Long, id: Long, data: JSONObject, version: Int) {
    var image by remember(id, version) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(id, version, data.optBoolean("hasPhoto")) {
        if (data.optBoolean("hasPhoto")) image = menuImage { api.staffDishPhoto(restaurant, id) }
    }
    val loaded = image
    if (loaded != null) Image(loaded.asImageBitmap(), data.field("name"),
        Modifier.size(66.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
    else Text("待补图", style = MaterialTheme.typography.labelSmall)
}

@Composable
private fun RestaurantDishForm(api: AccountApi, restaurant: Long, dish: JSONObject?, slots: List<JSONObject>,
    slot: Long?, enabled: Boolean, version: Int, pickSlot: (Long) -> Unit, onError: (String) -> Unit,
    save: (Map<String, String>, Uri?, Uri?, () -> Unit) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val id = dish?.optLong("id")
    val fieldLabels = remember { listOf("name" to "菜品名称", "price" to "基础价格（元／份）",
        "description" to "菜品介绍", "ingredients" to "主要食材", "proofNote" to "食材说明",
        "elderNote" to "老人适用说明", "childNote" to "儿童适用说明") }
    val fields = remember(id) { mutableStateMapOf<String, String>().apply {
        fieldLabels.forEach { (key, _) -> put(key, dish?.field(key).orEmpty()) }
    } }
    var elder by remember(id) { mutableStateOf(dish?.optBoolean("elderRecommended") ?: false) }
    var child by remember(id) { mutableStateOf(dish?.optBoolean("childRecommended") ?: false) }
    var total by remember { mutableStateOf("") }
    var portion by remember { mutableStateOf("标准份") }
    var texture by remember { mutableStateOf("适中") }
    var photo by remember { mutableStateOf<Uri?>(null) }
    var snapshot by remember { mutableStateOf<Uri?>(null) }
    var photoPreview by remember { mutableStateOf<Bitmap?>(null) }
    var proofPreview by remember { mutableStateOf<Bitmap?>(null) }
    var previewKind by remember { mutableStateOf<String?>(null) }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            try { photoPreview = loadPicture(context, uri).preview; photo = uri }
            catch (failure: CancellationException) { throw failure }
            catch (failure: Exception) { onError(failure.message.orEmpty().ifBlank { "无法打开菜品照片。" }) }
        }
    }
    val proofPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            try { proofPreview = loadPicture(context, uri).preview; snapshot = uri }
            catch (failure: CancellationException) { throw failure }
            catch (failure: Exception) { onError(failure.message.orEmpty().ifBlank { "无法打开食材快照。" }) }
        }
    }
    PortalCard {
        fieldLabels.forEach { (key, label) ->
            MenuField(label, fields[key].orEmpty(), { fields[key] = it }, enabled,
                multiline = key !in setOf("name", "price"))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = elder, onCheckedChange = { elder = it }, enabled = enabled)
            Text("老人推荐")
            Checkbox(checked = child, onCheckedChange = { child = it }, enabled = enabled)
            Text("儿童推荐")
        }
    }
    PortalCard {
        Text("菜品图片与食材快照", style = MaterialTheme.typography.titleMedium)
        OptionalMenuBitmap(photoPreview, "菜品图片预览")
        OutlinedButton(onClick = { photoPicker.launch("image/*") }, enabled = enabled) {
            Text(if (dish == null) "选择菜品图片（必填）" else "更换菜品图片")
        }
        if (photo != null) TextButton(onClick = { photo = null; photoPreview = null }, enabled = enabled) { Text("移除本次图片") }
        if (dish?.optBoolean("hasPhoto") == true) TextButton(onClick = { previewKind = "PHOTO" }) { Text("查看原菜品图片") }
        OptionalMenuBitmap(proofPreview, "食材快照预览")
        OutlinedButton(onClick = { proofPicker.launch("image/*") }, enabled = enabled) { Text("选择食材快照（选填）") }
        if (snapshot != null) TextButton(onClick = { snapshot = null; proofPreview = null }, enabled = enabled) { Text("移除本次快照") }
        if (dish?.optBoolean("hasProof") == true) TextButton(onClick = { previewKind = "PROOF" }) { Text("查看原食材快照") }
    }
    if (dish == null) PortalCard {
        Text("首次供餐", style = MaterialTheme.typography.titleMedium)
        RestaurantSlotChoice(slots, slot, "服务日期与时段", enabled, pickSlot)
        MenuField("总供应数量（份）", total, { total = it }, enabled)
        MenuField("规格", portion, { portion = it }, enabled)
        MenuField("口感", texture, { texture = it }, enabled)
    }
    Button(enabled = enabled && fields["name"].orEmpty().isNotBlank() && fields["price"].orEmpty().isNotBlank(),
        modifier = Modifier.fillMaxWidth(), onClick = {
            if (dish == null && (photo == null || slot == null || total.toIntOrNull() == null)) {
                onError("请选择菜品图片、供餐时段，并填写有效的总供应数量。")
            } else {
                val values = fields.mapValues { it.value.trim() }.toMutableMap()
                values["elderRecommended"] = elder.toString()
                values["childRecommended"] = child.toString()
                slot?.let { values["slotId"] = it.toString() }
                if (id != null) values["dishId"] = id.toString()
                else values.putAll(mapOf("total" to total.trim(), "portion" to portion.trim(), "texture" to texture.trim()))
                save(values, photo, snapshot) { photo = null; snapshot = null; photoPreview = null; proofPreview = null }
            }
        }) { Text("保存菜品") }
    val kind = previewKind
    if (kind != null && id != null) key(version, kind) {
        val isProof = kind == "PROOF"
        MenuImageDialog(if (isProof) "食材快照" else "菜品图片", "", { previewKind = null }) {
            if (isProof) api.staffDishProof(restaurant, id) else api.staffDishPhoto(restaurant, id)
        }
    }
}

@Composable
internal fun MenuImageDialog(title: String, text: String, close: () -> Unit, load: (suspend () -> Bitmap?)? = null) {
    var image by remember { mutableStateOf<Bitmap?>(null) }
    var loading by remember { mutableStateOf(load != null) }
    LaunchedEffect(Unit) {
        if (load != null) image = menuImage(load)
        loading = false
    }
    AlertDialog(onDismissRequest = close, title = { Text(title) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (text.isNotBlank()) Text(text)
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            OptionalMenuBitmap(image, title)
            if (!loading && load != null && image == null) Text("图片暂时无法读取。")
        }
    }, confirmButton = { TextButton(onClick = close) { Text("关闭") } })
}

@Composable
private fun OptionalMenuBitmap(image: Bitmap?, title: String) {
    if (image != null) Image(image.asImageBitmap(), title, Modifier.fillMaxWidth().heightIn(max = 220.dp),
        contentScale = ContentScale.Fit)
}

private suspend fun menuImage(load: suspend () -> Bitmap?): Bitmap? = try { load() }
catch (failure: CancellationException) { throw failure }
catch (_: Exception) { null }

@Composable
private fun RestaurantDishSupply(api: AccountApi, menuPath: String, dishPath: String, dish: JSONObject,
    slot: Long?, slots: List<JSONObject>, enabled: Boolean, selectSlot: (Long) -> Unit,
    save: (String, JSONObject, String) -> Unit, saveBatch: (String, JSONObject, () -> Unit) -> Unit,
    manage: (Long, String) -> Unit,
    problem: (Exception) -> String) {
    var total by remember(slot, dish.field("stockTotal")) { mutableStateOf(dish.field("stockTotal")) }
    var newPortion by remember { mutableStateOf("") }
    var newTexture by remember { mutableStateOf("") }
    val variants = dish.optJSONArray("variants")?.entries().orEmpty()
    val query = slot?.let { "?slotId=$it" }.orEmpty()
    PortalCard {
        Text("供餐与库存", style = MaterialTheme.typography.titleMedium)
        RestaurantSlotChoice(slots, slot, "供餐日期与时段", enabled, selectSlot)
        if (slot != null) {
            Text(stockSummary(dish))
            if (dish.optBoolean("stockStopped") || dish.optBoolean("soldOut")) {
                StatusPill(if (dish.optBoolean("stockStopped")) "停止供应" else "已售罄", PortalTone.Warning)
            }
            MenuField("总供应数量（份）", total, { total = it }, enabled)
            fun inventory(stopped: Boolean, quantity: Int?) =
                JSONObject().put("slotId", slot).put("stopped", stopped).put("total", quantity ?: JSONObject.NULL)
            val stopped = dish.optBoolean("stockStopped")
            Button(
                enabled = enabled && (total.trim().toIntOrNull() ?: -1) >= 0,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    save("$dishPath/stock", inventory(stopped, total.trim().toInt()), "供应数量已保存。")
                },
            ) { Text("保存供应数量") }
            OutlinedButton(
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    save("$dishPath/stock", inventory(!stopped, null), if (stopped) "已恢复供应。" else "已停止供应。")
                },
            ) { Text(if (stopped) "恢复供应" else "停止供应") }
        }
    }
    if (slot != null && variants.isNotEmpty()) PortalCard {
        Text("规格供应状态", style = MaterialTheme.typography.titleMedium)
        variants.forEach { variant ->
            val vid = variant.getLong("id")
            key(vid) {
                var state by remember(slot, variant.field("supply")) { mutableStateOf(variant.field("supply")) }
                ChoiceMenu(variantLabel(variant), state, supplyChoices, enabled) { state = it }
                TextButton(enabled = enabled, onClick = {
                    save("$menuPath/supply", JSONObject().put("slotId", slot).put("variantId", vid).put("supply", state),
                        "供应状态已保存。")
                }) { Text("保存供应状态") }
            }
        }
        RestaurantBatchSupply(api, dishPath, query, variants, enabled, saveBatch, problem)
    }
    PortalCard {
        Text("规格和口感", style = MaterialTheme.typography.titleMedium)
        variants.forEach { variant ->
            val vid = variant.getLong("id")
            key(vid) {
                var portion by remember(variant.field("portion")) { mutableStateOf(variant.field("portion")) }
                var texture by remember(variant.field("texture")) { mutableStateOf(variant.field("texture")) }
                var price by remember(variant.field("variantPrice")) { mutableStateOf(variant.field("variantPrice")) }
                HorizontalDivider()
                Text(variantLabel(variant) + " · ¥" + variant.field("price"))
                MenuField("规格", portion, { portion = it }, enabled)
                MenuField("口感", texture, { texture = it }, enabled)
                MenuField("规格价格（留空沿用基础价格）", price, { price = it }, enabled)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = enabled && portion.isNotBlank() && texture.isNotBlank() &&
                        (price.isBlank() || price.trim().toBigDecimalOrNull() != null), onClick = {
                        save("$dishPath/variants/$vid$query", JSONObject().put("portion", portion.trim())
                            .put("texture", texture.trim()).put("price", price.trim().toBigDecimalOrNull() ?: JSONObject.NULL),
                            "规格已保存。")
                    }) { Text("保存规格") }
                    TextButton(onClick = { manage(vid, variantLabel(variant)) }, enabled = enabled) { Text("启停或删除") }
                }
            }
        }
        MenuField("新规格", newPortion, { newPortion = it }, enabled)
        MenuField("新口感", newTexture, { newTexture = it }, enabled)
        OutlinedButton(
            enabled = enabled && newPortion.isNotBlank() && newTexture.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                save("$dishPath/variants$query", JSONObject().put("portion", newPortion.trim())
                    .put("texture", newTexture.trim()), "规格已添加。")
            },
        ) { Text("添加规格") }
    }
}

private fun variantLabel(variant: JSONObject) =
    variant.field("portion") + " · " + variant.field("texture") + if (variant.optBoolean("enabled")) "" else " · 已停用"

@Composable
private fun RestaurantBatchSupply(api: AccountApi, dishPath: String, query: String, variants: List<JSONObject>,
    enabled: Boolean, save: (String, JSONObject, () -> Unit) -> Unit, problem: (Exception) -> String) {
    val scope = rememberCoroutineScope()
    val today = remember { portalToday() }
    var expanded by remember { mutableStateOf(false) }
    var variant by remember { mutableStateOf(variants.first().field("id")) }
    var start by remember { mutableStateOf(today.toString()) }
    var end by remember { mutableStateOf(today.plusDays(30).toString()) }
    var supply by remember { mutableStateOf("AVAILABLE") }
    var results by remember { mutableStateOf<List<JSONObject>?>(null) }
    var fetchedVariant by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val picked = remember { mutableStateListOf<Long>() }
    TextButton(onClick = { expanded = !expanded }, enabled = enabled) {
        Text(if (expanded) "收起批量设置" else "批量设置供应状态")
    }
    if (!expanded) return
    var queryKey by remember { mutableIntStateOf(0) }
    fun reset() { results = null; picked.clear(); fetchedVariant = null; error = ""; queryKey++ }
    ChoiceMenu("菜品规格", variant, variants.map { it.field("id") to variantLabel(it) }, enabled && !loading) {
        if (variant != it) { variant = it; reset() }
    }
    PortalDateChoice("起始日期", start, enabled && !loading) { start = it; reset() }
    PortalDateChoice("截止日期", end, enabled && !loading) { end = it; reset() }
    Button(enabled = enabled && !loading && variant.isNotBlank(), onClick = {
        val from = runCatching { LocalDate.parse(start.trim()) }.getOrNull()
        val to = runCatching { LocalDate.parse(end.trim()) }.getOrNull()
        if (from == null || to == null || to < from) {
            error = "请输入有效的查询日期范围。"
        } else {
            reset()
            val key = queryKey
            val currentVariant = variant
            loading = true
            scope.launch {
                try {
                    val response = api.get("$dishPath/availability?variantId=$currentVariant&from=$from&to=$to")
                    if (key == queryKey) {
                        results = response.optJSONArray("slots")?.entries().orEmpty()
                        fetchedVariant = currentVariant
                    }
                } catch (failure: Exception) {
                    error = problem(failure)
                } finally {
                    loading = false
                }
            }
        }
    }) { Text("查看时段") }
    if (error.isNotBlank()) PortalBanner(error, isError = true)
    results?.let { data ->
        if (data.isEmpty()) Text("所选日期内没有营业时段。")
        else {
            data.forEach { slot ->
                val id = slot.getLong("id")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = id in picked, onCheckedChange = { if (it) picked.add(id) else picked.remove(id) },
                        enabled = enabled && !loading)
                    Text(slotLabel(slot) + " · 规格" + slot.field("supplyLabel"),
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                }
            }
            ChoiceMenu("应用供应状态", supply, supplyChoices, enabled && !loading) { supply = it }
            Button(enabled = enabled && picked.isNotEmpty() && fetchedVariant == variant, onClick = {
                val applied = picked.toSet()
                val status = supplyChoices.first { it.first == supply }.second
                save("$dishPath/availability$query", JSONObject().put("variantId", variant.toLong())
                    .put("slots", JSONArray(picked.toList())).put("supply", supply)) {
                    results = data.map { slot ->
                        if (slot.getLong("id") in applied) JSONObject(slot.toString()).put("supplyLabel", status) else slot
                    }
                    picked.clear()
                }
            }) { Text("保存所选时段") }
        }
    }
}

@Composable
private fun MenuManagementDialog(api: AccountApi, target: MenuManagementTarget, enabled: Boolean, saveError: String,
    problem: (Exception) -> String, close: () -> Unit, openOrder: (Long) -> Unit, apply: (String) -> Unit) {
    var data by remember(target) { mutableStateOf<JSONObject?>(null) }
    var error by remember(target) { mutableStateOf("") }
    var confirmingDelete by remember(target) { mutableStateOf(false) }
    LaunchedEffect(target) {
        try { data = api.get(target.path) }
        catch (failure: Exception) { error = problem(failure) }
    }
    val impact = data
    val entry = impact?.optJSONObject("entry")
    val active = entry?.optBoolean("enabled") == true
    val operationLabel = when (target.kind) {
        "SLOT" -> if (active) "确认关闭" else "确认开放"
        "VARIANT" -> if (active) "确认停用" else "确认启用"
        else -> if (active) "确认下架" else "确认上架"
    }
    AlertDialog(onDismissRequest = { if (enabled) close() }, title = {
        Text(if (confirmingDelete) "确认删除" else "管理 · " + target.title)
    }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (saveError.isNotBlank()) Text(saveError, color = MaterialTheme.colorScheme.error)
            if (error.isNotBlank()) Text(error)
            else if (impact == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else {
                Text("关联订单 " + impact.optInt("orders") + " 笔、周期计划 " + impact.optInt("plans") +
                    " 个、替换提案 " + impact.optInt("proposals") + " 份。")
                if (impact.optBoolean("referenced")) Text("已有业务引用，可以调整后续供应，原记录会保留。")
                else if (confirmingDelete) Text("确认后，将删除管理项和专属供应设置。")
                else Text("当前没有业务引用，可以删除。")
                if (!confirmingDelete) {
                    impact.optJSONArray("relatedOrders")?.entries().orEmpty().forEach { order ->
                        TextButton(onClick = { openOrder(order.optLong("id")) }) {
                            Text("订单 #" + order.optLong("id") + " · " + order.field("date") + " · " + order.field("status"))
                        }
                    }
                    if (!impact.optBoolean("referenced")) OutlinedButton(onClick = { confirmingDelete = true },
                        enabled = enabled) { Text("删除") }
                }
            }
        }
    }, confirmButton = {
        if (entry != null) TextButton(enabled = enabled, onClick = {
            apply(if (confirmingDelete) "DELETE" else if (active) "DISABLE" else "ENABLE")
        }) { Text(if (confirmingDelete) "确认删除" else operationLabel) }
    }, dismissButton = {
        TextButton(enabled = enabled, onClick = { if (confirmingDelete) confirmingDelete = false else close() }) { Text("取消") }
    })
}
