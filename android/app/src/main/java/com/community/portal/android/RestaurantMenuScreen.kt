package com.community.portal.android

import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private sealed interface MenuPage {
    data object Overview : MenuPage
    data class NewDish(val restaurantId: Long, val activeSlotId: Long) : MenuPage
    data class ManageDish(val restaurantId: Long, val dishId: Long) : MenuPage
}

@Composable
internal fun RestaurantMenuScreen(
    api: AccountApi,
    onBack: () -> Unit,
    onExpired: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    var page by remember { mutableStateOf<MenuPage>(MenuPage.Overview) }
    var data by remember { mutableStateOf<JSONObject?>(null) }
    var selectedSlotId by remember { mutableStateOf<Long?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var photoEpoch by remember { mutableIntStateOf(0) }

    // Slot creation inputs
    var showSlotForm by remember { mutableStateOf(false) }
    var slotDate by remember { mutableStateOf("") }
    var slotWindow by remember { mutableStateOf("11:00-13:00") }

    // Dish editor inputs
    var dishName by remember { mutableStateOf("") }
    var dishDesc by remember { mutableStateOf("") }
    var dishPrice by remember { mutableStateOf("") }
    var dishIngredients by remember { mutableStateOf("") }
    var dishProof by remember { mutableStateOf("") }
    var dishElder by remember { mutableStateOf("") }
    var dishChild by remember { mutableStateOf("") }
    var elderRec by remember { mutableStateOf(false) }
    var childRec by remember { mutableStateOf(false) }
    var initTotal by remember { mutableStateOf("20") }
    var initPortion by remember { mutableStateOf("标准份") }
    var initTexture by remember { mutableStateOf("适中") }
    var pickedPhotoUri by remember { mutableStateOf<Uri?>(null) }
    var pickedBitmap by remember { mutableStateOf<Bitmap?>(null) }

    // Stock & Variant inputs on ManageDish
    var stockTotalInput by remember { mutableStateOf("") }
    var newPortion by remember { mutableStateOf("") }
    var newTexture by remember { mutableStateOf("") }

    fun problem(failure: Exception, fallback: String = "暂时无法连接服务器，请重试。"): String {
        if (failure is CancellationException) throw failure
        if (failure is ApiError && failure.code == "SESSION_EXPIRED") onExpired()
        return if (failure is ApiError) failure.message.orEmpty() else fallback
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            pickedPhotoUri = uri
            scope.launch {
                pickedBitmap = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                }
            }
        }
    }

    fun back() {
        if (saving) return
        if (page != MenuPage.Overview) {
            page = MenuPage.Overview
            pickedPhotoUri = null
            pickedBitmap = null
            error = ""
            notice = ""
        } else {
            onBack()
        }
    }

    BackHandler { back() }

    LaunchedEffect(selectedSlotId, reload) {
        loading = true
        error = ""
        try {
            val query = selectedSlotId?.let { "?slotId=$it" }.orEmpty()
            data = api.get("/staff/meals/menu$query")
        } catch (failure: Exception) {
            error = problem(failure, "暂时无法加载菜单数据。")
        } finally {
            loading = false
        }
    }

    fun postJson(path: String, body: JSONObject, okMsg: String) {
        scope.launch {
            saving = true
            error = ""
            notice = ""
            try {
                data = api.send(path, "POST", body)
                notice = okMsg
            } catch (failure: Exception) {
                error = problem(failure, "操作失败，请检查输入。")
            } finally {
                saving = false
            }
        }
    }

    fun openNewDish(restId: Long, activeSlotId: Long) {
        dishName = ""
        dishDesc = ""
        dishPrice = ""
        dishIngredients = ""
        dishProof = ""
        dishElder = ""
        dishChild = ""
        elderRec = false
        childRec = false
        initTotal = "20"
        initPortion = "标准份"
        initTexture = "适中"
        pickedPhotoUri = null
        pickedBitmap = null
        error = ""
        notice = ""
        page = MenuPage.NewDish(restId, activeSlotId)
    }

    fun openManageDish(restId: Long, dish: JSONObject) {
        dishName = dish.field("name")
        dishDesc = dish.field("description")
        dishPrice = dish.opt("price")?.toString().orEmpty()
        dishIngredients = dish.field("ingredients")
        dishProof = dish.field("proofNote")
        dishElder = dish.field("elderNote")
        dishChild = dish.field("childNote")
        elderRec = dish.optBoolean("elderRecommended")
        childRec = dish.optBoolean("childRecommended")
        stockTotalInput = if (dish.isNull("stockTotal")) "" else dish.optInt("stockTotal").toString()
        newPortion = ""
        newTexture = ""
        pickedPhotoUri = null
        pickedBitmap = null
        error = ""
        notice = ""
        page = MenuPage.ManageDish(restId, dish.getLong("id"))
    }

    val restaurants = data?.optJSONArray("restaurants")?.entries().orEmpty()

    Column(Modifier.fillMaxSize()) {
        PortalTopBar(
            title = when (page) {
                MenuPage.Overview -> "菜单和供餐管理"
                is MenuPage.NewDish -> "新菜品上架"
                is MenuPage.ManageDish -> "菜品与库存管理"
            },
            backLabel = if (page == MenuPage.Overview) "工作台" else "菜单",
            onBack = ::back,
            busy = loading || saving,
            actionLabel = "刷新",
            onAction = { reload++; photoEpoch++ },
        )
        PortalPageTransition(page, modifier = Modifier.weight(1f), forward = page != MenuPage.Overview) { cur ->
        val pageScroll = if (cur == MenuPage.Overview) scroll else rememberScrollState()
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(pageScroll).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (notice.isNotEmpty()) PortalBanner(notice, isError = false)
            if (error.isNotEmpty()) PortalBanner(error, isError = true)

            when (cur) {
                MenuPage.Overview -> {
                    if (data != null && restaurants.isEmpty()) {
                        PortalCard { Text("当前账号暂未分配餐厅。", style = MaterialTheme.typography.bodyMedium) }
                    }
                    restaurants.forEach { r ->
                        val restId = r.getLong("restaurantId")
                        val activeSlotId = r.optLong("activeSlotId", 0L)
                        val activeSlotLabel = r.field("activeSlotLabel")
                        val slots = r.optJSONArray("slots")?.entries().orEmpty()
                        val dishes = r.optJSONArray("dishes")?.entries().orEmpty()

                        PortalCard {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(r.field("name"), style = MaterialTheme.typography.titleMedium)
                                    Text(r.field("address"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Button(
                                    onClick = { openNewDish(restId, activeSlotId) },
                                    enabled = !saving && activeSlotId > 0L,
                                ) { Text("+ 上架新菜") }
                            }
                            if (activeSlotLabel.isNotBlank()) PortalInfoRow("当前查看时段", activeSlotLabel)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("供餐时段（点击切换）", style = MaterialTheme.typography.titleSmall)
                                TextButton(onClick = { showSlotForm = !showSlotForm }, enabled = !saving) {
                                    Text(if (showSlotForm) "收起" else "+ 新增时段")
                                }
                            }
                            if (showSlotForm) {
                                OutlinedTextField(slotDate, { slotDate = it }, Modifier.fillMaxWidth(), enabled = !saving, singleLine = true, label = { Text("服务日期（如 2026-12-05）") })
                                OutlinedTextField(slotWindow, { slotWindow = it }, Modifier.fillMaxWidth(), enabled = !saving, singleLine = true, label = { Text("起止时间（如 11:00-13:00）") })
                                Button(
                                    onClick = {
                                        val parts = slotWindow.trim().split("-", "–", "~")
                                        postJson(
                                            "/staff/meals/menu/$restId/slots",
                                            JSONObject()
                                                .put("serviceDate", slotDate.trim())
                                                .put("startTime", parts.getOrNull(0)?.trim().orEmpty())
                                                .put("endTime", parts.getOrNull(1)?.trim().orEmpty()),
                                            "新供餐时段已创建。",
                                        )
                                        showSlotForm = false
                                    },
                                    enabled = !saving && slotDate.isNotBlank() && slotWindow.contains("-"),
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text("保存新时段") }
                            }
                            slots.take(10).forEach { s ->
                                val sid = s.getLong("id")
                                val isOpen = s.optBoolean("open")
                                val isCur = sid == activeSlotId
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    TextButton(
                                        onClick = { selectedSlotId = sid },
                                        enabled = !saving && !isCur,
                                    ) {
                                        Text(
                                            "${if (isCur) "● " else ""}${s.field("date")} ${s.field("window")}",
                                            color = if (isCur) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            postJson(
                                                "/staff/meals/menu/$restId/slots/$sid/toggle",
                                                JSONObject().put("enable", !isOpen),
                                                if (isOpen) "时段已关闭。" else "时段已开放。",
                                            )
                                        },
                                        enabled = !saving,
                                    ) { Text(if (isOpen) "关闭" else "开放") }
                                }
                            }
                        }

                        dishes.forEach { dish ->
                            val dishId = dish.getLong("id")
                            val dishEnabled = dish.optBoolean("enabled")
                            val hasPhoto = dish.optBoolean("hasPhoto")
                            val stockStopped = dish.optBoolean("stockStopped")
                            val stockText = when {
                                stockStopped -> "本时段已停供"
                                !dish.isNull("stockRemaining") -> "余 ${dish.optLong("stockRemaining")} / 共 ${dish.optInt("stockTotal")} 份"
                                else -> "未设库存"
                            }
                            var thumb by remember(restId, dishId, hasPhoto, photoEpoch) { mutableStateOf<Bitmap?>(null) }
                            LaunchedEffect(restId, dishId, hasPhoto, photoEpoch) {
                                if (hasPhoto) {
                                    thumb = runCatching { api.staffDishPhoto(restId, dishId) }.getOrNull()
                                }
                            }
                            PortalCard(onClick = { openManageDish(restId, dish) }) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (thumb != null) {
                                        Image(
                                            bitmap = thumb!!.asImageBitmap(),
                                            contentDescription = dish.field("name"),
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.size(68.dp).clip(RoundedCornerShape(12.dp)),
                                        )
                                    } else {
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = MaterialTheme.colorScheme.surfaceVariant,
                                            modifier = Modifier.size(68.dp),
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text(if (hasPhoto) "加载中" else "无图", style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Text(dish.field("name"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                            StatusPill(if (dishEnabled) "在售" else "已停售", if (dishEnabled) PortalTone.Success else PortalTone.Neutral)
                                        }
                                        Text("¥${dish.opt("price")} · $stockText", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                        Text("点击管理照片、编辑菜品、库存与规格 ›", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }

                is MenuPage.NewDish -> {
                    PortalCard {
                        Text("菜品照片（必填）", style = MaterialTheme.typography.titleMedium)
                        if (pickedBitmap != null) {
                            Image(
                                bitmap = pickedBitmap!!.asImageBitmap(),
                                contentDescription = "已选菜品图",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(14.dp)),
                            )
                        }
                        OutlinedButton(
                            onClick = { photoPicker.launch("image/*") },
                            enabled = !saving,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(if (pickedPhotoUri == null) "从相册选择菜品照片" else "重新选择菜品照片") }
                    }
                    PortalCard {
                        Text("菜品基本信息", style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(dishName, { dishName = it }, Modifier.fillMaxWidth(), enabled = !saving, singleLine = true, label = { Text("菜名 *") })
                        OutlinedTextField(dishPrice, { dishPrice = it }, Modifier.fillMaxWidth(), enabled = !saving, singleLine = true, label = { Text("价格（元）*") })
                        OutlinedTextField(dishDesc, { dishDesc = it }, Modifier.fillMaxWidth(), enabled = !saving, label = { Text("菜品介绍") })
                        OutlinedTextField(dishIngredients, { dishIngredients = it }, Modifier.fillMaxWidth(), enabled = !saving, label = { Text("主要食材 *") })
                        OutlinedTextField(dishProof, { dishProof = it }, Modifier.fillMaxWidth(), enabled = !saving, label = { Text("食材证明说明 *") })
                        OutlinedTextField(dishElder, { dishElder = it }, Modifier.fillMaxWidth(), enabled = !saving, label = { Text("老人适用说明 *") })
                        OutlinedTextField(dishChild, { dishChild = it }, Modifier.fillMaxWidth(), enabled = !saving, label = { Text("儿童适用说明 *") })
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("长者推荐", style = MaterialTheme.typography.bodyMedium)
                            Switch(checked = elderRec, onCheckedChange = { elderRec = it }, enabled = !saving)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("儿童推荐", style = MaterialTheme.typography.bodyMedium)
                            Switch(checked = childRec, onCheckedChange = { childRec = it }, enabled = !saving)
                        }
                    }
                    PortalCard {
                        Text("初始供应与规格", style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(initTotal, { initTotal = it }, Modifier.fillMaxWidth(), enabled = !saving, singleLine = true, label = { Text("本时段总供应份数 *") })
                        OutlinedTextField(initPortion, { initPortion = it }, Modifier.fillMaxWidth(), enabled = !saving, singleLine = true, label = { Text("初始规格（如 标准份）*") })
                        OutlinedTextField(initTexture, { initTexture = it }, Modifier.fillMaxWidth(), enabled = !saving, singleLine = true, label = { Text("初始口感（如 软糯/适中）*") })
                        Button(
                            onClick = {
                                if (pickedPhotoUri == null) {
                                    error = "新增菜品必须选择一张菜品照片。"
                                    return@Button
                                }
                                scope.launch {
                                    saving = true
                                    error = ""
                                    notice = ""
                                    try {
                                        data = api.submitStaffDish(
                                            "/staff/meals/menu/${cur.restaurantId}/dishes",
                                            mapOf(
                                                "name" to dishName.trim(),
                                                "description" to dishDesc.trim(),
                                                "price" to dishPrice.trim(),
                                                "ingredients" to dishIngredients.trim(),
                                                "proofNote" to dishProof.trim(),
                                                "elderNote" to dishElder.trim(),
                                                "childNote" to dishChild.trim(),
                                                "elderRecommended" to elderRec.toString(),
                                                "childRecommended" to childRec.toString(),
                                                "slotId" to cur.activeSlotId.toString(),
                                                "total" to initTotal.trim(),
                                                "portion" to initPortion.trim(),
                                                "texture" to initTexture.trim(),
                                            ),
                                            pickedPhotoUri,
                                        )
                                        photoEpoch++
                                        notice = "新菜品已上架！"
                                        page = MenuPage.Overview
                                    } catch (failure: Exception) {
                                        error = problem(failure, "上架失败，请检查必填项与图片。")
                                    } finally {
                                        saving = false
                                    }
                                }
                            },
                            enabled = !saving && dishName.isNotBlank() && dishPrice.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("确认上架新菜品") }
                    }
                }

                is MenuPage.ManageDish -> {
                    val rest = restaurants.firstOrNull { it.getLong("restaurantId") == cur.restaurantId }
                    val activeSlotId = rest?.optLong("activeSlotId", 0L) ?: 0L
                    val dish = rest?.optJSONArray("dishes")?.entries()?.firstOrNull { it.getLong("id") == cur.dishId }
                    if (dish != null) {
                        val dishEnabled = dish.optBoolean("enabled")
                        val hasPhoto = dish.optBoolean("hasPhoto")
                        val stockStopped = dish.optBoolean("stockStopped")
                        val variants = dish.optJSONArray("variants")?.entries().orEmpty()
                        var currentPhoto by remember(cur.restaurantId, cur.dishId, photoEpoch) { mutableStateOf<Bitmap?>(null) }
                        LaunchedEffect(cur.restaurantId, cur.dishId, hasPhoto, photoEpoch) {
                            if (hasPhoto) currentPhoto = runCatching { api.staffDishPhoto(cur.restaurantId, cur.dishId) }.getOrNull()
                        }

                        PortalCard {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("菜品照片与上下架", style = MaterialTheme.typography.titleMedium)
                                OutlinedButton(
                                    onClick = {
                                        val q = if (activeSlotId > 0L) "?slotId=$activeSlotId" else ""
                                        postJson(
                                            "/staff/meals/menu/${cur.restaurantId}/dishes/${cur.dishId}/toggle$q",
                                            JSONObject().put("enable", !dishEnabled),
                                            if (dishEnabled) "菜品已停售。" else "菜品已恢复上架。",
                                        )
                                    },
                                    enabled = !saving,
                                ) { Text(if (dishEnabled) "停售菜品" else "恢复上架") }
                            }
                            val displayBmp = pickedBitmap ?: currentPhoto
                            if (displayBmp != null) {
                                Image(
                                    bitmap = displayBmp.asImageBitmap(),
                                    contentDescription = dish.field("name"),
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(14.dp)),
                                )
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { photoPicker.launch("image/*") },
                                    enabled = !saving,
                                    modifier = Modifier.weight(1f),
                                ) { Text("选择新照片") }
                                if (pickedPhotoUri != null) {
                                    Button(
                                        onClick = {
                                            scope.launch {
                                                saving = true
                                                error = ""
                                                notice = ""
                                                try {
                                                    val fields = if (activeSlotId > 0L) mapOf("slotId" to activeSlotId.toString()) else emptyMap()
                                                    data = api.submitStaffDish("/staff/meals/menu/${cur.restaurantId}/dishes/${cur.dishId}/photo", fields, pickedPhotoUri)
                                                    pickedPhotoUri = null
                                                    pickedBitmap = null
                                                    photoEpoch++
                                                    notice = "菜品照片已更新。"
                                                } catch (failure: Exception) {
                                                    error = problem(failure, "照片上传失败。")
                                                } finally {
                                                    saving = false
                                                }
                                            }
                                        },
                                        enabled = !saving,
                                        modifier = Modifier.weight(1f),
                                    ) { Text("上传新照片") }
                                }
                            }
                        }

                        if (activeSlotId > 0L) {
                            PortalCard {
                                Text("当前时段库存管理", style = MaterialTheme.typography.titleMedium)
                                PortalInfoRow(
                                    "当前状态",
                                    if (stockStopped) "已停供" else if (!dish.isNull("stockRemaining")) "余 ${dish.optLong("stockRemaining")} / 共 ${dish.optInt("stockTotal")} 份（已订 ${dish.optLong("stockBooked")}）" else "未设限量",
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(
                                        value = stockTotalInput,
                                        onValueChange = { stockTotalInput = it },
                                        label = { Text("总供应份数") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                        enabled = !saving,
                                    )
                                    Button(
                                        onClick = {
                                            val total = stockTotalInput.trim().toIntOrNull()
                                            if (total == null || total < 0) error = "请输入非负整数。"
                                            else postJson(
                                                "/staff/meals/menu/${cur.restaurantId}/dishes/${cur.dishId}/stock",
                                                JSONObject().put("slotId", activeSlotId).put("total", total).put("stopped", false),
                                                "总供应数量已保存。",
                                            )
                                        },
                                        enabled = !saving && stockTotalInput.isNotBlank(),
                                    ) { Text("保存库存") }
                                }
                                OutlinedButton(
                                    onClick = {
                                        postJson(
                                            "/staff/meals/menu/${cur.restaurantId}/dishes/${cur.dishId}/stock",
                                            JSONObject().put("slotId", activeSlotId).put("total", JSONObject.NULL).put("stopped", !stockStopped),
                                            if (stockStopped) "已恢复该时段供应。" else "已停止该时段供应。",
                                        )
                                    },
                                    enabled = !saving,
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text(if (stockStopped) "恢复本时段供应" else "停止本时段供应") }
                            }
                        }

                        PortalCard {
                            Text("规格与供应状态（${variants.size}）", style = MaterialTheme.typography.titleMedium)
                            variants.forEach { v ->
                                val vid = v.getLong("id")
                                val avail = v.field("supply") == "AVAILABLE"
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("${v.field("portion")} · ${v.field("texture")} · ¥${v.opt("price")}（${v.field("supplyLabel")}）", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                    if (activeSlotId > 0L) {
                                        TextButton(
                                            onClick = {
                                                postJson(
                                                    "/staff/meals/menu/${cur.restaurantId}/supply",
                                                    JSONObject()
                                                        .put("slotId", activeSlotId)
                                                        .put("variantId", vid)
                                                        .put("supply", if (avail) "SOLD_OUT" else "AVAILABLE"),
                                                    if (avail) "已标记售罄。" else "已恢复可订。",
                                                )
                                            },
                                            enabled = !saving,
                                        ) { Text(if (avail) "标为售罄" else "恢复可订") }
                                    }
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Text("新增规格", style = MaterialTheme.typography.titleSmall)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(newPortion, { newPortion = it }, Modifier.weight(1f), enabled = !saving, singleLine = true, label = { Text("份量") })
                                OutlinedTextField(newTexture, { newTexture = it }, Modifier.weight(1f), enabled = !saving, singleLine = true, label = { Text("口感") })
                            }
                            OutlinedButton(
                                onClick = {
                                    val q = if (activeSlotId > 0L) "?slotId=$activeSlotId" else ""
                                    postJson(
                                        "/staff/meals/menu/${cur.restaurantId}/dishes/${cur.dishId}/variants$q",
                                        JSONObject().put("portion", newPortion.trim()).put("texture", newTexture.trim()),
                                        "新规格已添加。",
                                    )
                                    newPortion = ""
                                    newTexture = ""
                                },
                                enabled = !saving && newPortion.isNotBlank() && newTexture.isNotBlank(),
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("添加规格") }
                        }

                        PortalCard {
                            Text("编辑菜品信息", style = MaterialTheme.typography.titleMedium)
                            OutlinedTextField(dishName, { dishName = it }, Modifier.fillMaxWidth(), enabled = !saving, singleLine = true, label = { Text("菜名") })
                            OutlinedTextField(dishPrice, { dishPrice = it }, Modifier.fillMaxWidth(), enabled = !saving, singleLine = true, label = { Text("价格（元）") })
                            OutlinedTextField(dishDesc, { dishDesc = it }, Modifier.fillMaxWidth(), enabled = !saving, label = { Text("菜品介绍") })
                            OutlinedTextField(dishIngredients, { dishIngredients = it }, Modifier.fillMaxWidth(), enabled = !saving, label = { Text("主要食材") })
                            OutlinedTextField(dishProof, { dishProof = it }, Modifier.fillMaxWidth(), enabled = !saving, label = { Text("食材证明说明") })
                            OutlinedTextField(dishElder, { dishElder = it }, Modifier.fillMaxWidth(), enabled = !saving, label = { Text("老人适用说明") })
                            OutlinedTextField(dishChild, { dishChild = it }, Modifier.fillMaxWidth(), enabled = !saving, label = { Text("儿童适用说明") })
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("长者推荐", style = MaterialTheme.typography.bodyMedium)
                                Switch(checked = elderRec, onCheckedChange = { elderRec = it }, enabled = !saving)
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("儿童推荐", style = MaterialTheme.typography.bodyMedium)
                                Switch(checked = childRec, onCheckedChange = { childRec = it }, enabled = !saving)
                            }
                            Button(
                                onClick = {
                                    scope.launch {
                                        saving = true
                                        error = ""
                                        notice = ""
                                        try {
                                            val fields = mutableMapOf(
                                                "dishId" to cur.dishId.toString(),
                                                "name" to dishName.trim(),
                                                "description" to dishDesc.trim(),
                                                "price" to dishPrice.trim(),
                                                "ingredients" to dishIngredients.trim(),
                                                "proofNote" to dishProof.trim(),
                                                "elderNote" to dishElder.trim(),
                                                "childNote" to dishChild.trim(),
                                                "elderRecommended" to elderRec.toString(),
                                                "childRecommended" to childRec.toString(),
                                            )
                                            if (activeSlotId > 0L) fields["slotId"] = activeSlotId.toString()
                                            data = api.submitStaffDish("/staff/meals/menu/${cur.restaurantId}/dishes", fields, pickedPhotoUri)
                                            pickedPhotoUri = null
                                            pickedBitmap = null
                                            photoEpoch++
                                            notice = "菜品信息已保存。"
                                        } catch (failure: Exception) {
                                            error = problem(failure, "保存失败，请检查输入。")
                                        } finally {
                                            saving = false
                                        }
                                    }
                                },
                                enabled = !saving && dishName.isNotBlank() && dishPrice.isNotBlank(),
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("保存菜品修改") }
                        }
                    }
                }
            }
        }
        }
    }
}
