package com.community.portal.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalTime

internal data class PlanFormState(
    val editing: Boolean,
    val business: String,
    val planName: String = "",
    val itemId: String = "",
    val effectiveOn: String = "",
    val startsOn: String = "",
    val endsOn: String = "",
    val startTime: String = "",
    val endTime: String = "",
    val weekdays: Set<String> = emptySet(),
    val restaurantId: String = "",
    val mode: String = "DINE_IN",
    val contactName: String = "",
    val contactPhone: String = "",
    val quantities: Map<Long, String> = emptyMap(),
    val petType: String = "CAT",
    val durationMinutes: String = "30",
    val petItems: Set<String> = emptySet(),
    val fee: String = "",
    val feeBasis: String = "VISIT",
    val careCard: String = "",
    val hidePrivate: Boolean = false,
    val address: String = "",
    val contact: String = "",
    val handover: String = "",
)

internal fun initialCreateState(business: String, options: JSONObject): PlanFormState {
    val today = options.field("today")
    val firstTarget = options.optJSONArray("targets")?.entries()?.firstOrNull()?.optLong("id", 0L)
        ?.takeIf { it > 0L }?.toString().orEmpty()
    val firstRestaurant = options.optJSONArray("restaurants")?.entries()?.firstOrNull()?.optLong("id", 0L)
        ?.takeIf { it > 0L }?.toString().orEmpty()
    val firstMode = options.optJSONArray("modes")?.entries()?.firstOrNull()?.field("id").orEmpty()
        .ifBlank { "DINE_IN" }
    val firstKind = options.optJSONArray("petKinds")?.entries()?.firstOrNull()?.field("id").orEmpty()
        .ifBlank { "CAT" }
    val firstBasis = options.optJSONArray("feeBases")?.entries()?.firstOrNull()?.field("id").orEmpty()
        .ifBlank { "VISIT" }
    return PlanFormState(
        editing = false,
        business = business,
        itemId = firstTarget,
        startsOn = today,
        restaurantId = firstRestaurant,
        mode = firstMode,
        petType = firstKind,
        feeBasis = firstBasis,
    )
}

internal fun initialEditState(data: JSONObject): PlanFormState {
    val plan = data.getJSONObject("plan")
    val version = data.getJSONObject("version")
    val business = plan.field("business")
    val weekdays = version.optJSONArray("weekdays")?.let { arr ->
        buildSet { for (i in 0 until arr.length()) add(arr.optString(i)) }
    }.orEmpty()
    val meal = data.optJSONObject("meal")
    val pet = data.optJSONObject("pet")
    val quantities = buildMap<Long, String> {
        val obj = meal?.optJSONObject("quantities")
        if (obj != null) {
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val id = key.toLongOrNull() ?: continue
                val count = obj.optInt(key, 0)
                if (count > 0) put(id, count.toString())
            }
        }
    }
    val petItems = pet?.optJSONArray("items")?.let { arr ->
        buildSet { for (i in 0 until arr.length()) add(arr.optString(i)) }
    }.orEmpty()
    return PlanFormState(
        editing = true,
        business = business,
        planName = plan.field("name"),
        itemId = plan.optLong("itemId", 0L).toString(),
        effectiveOn = data.field("today"),
        startsOn = version.field("startsOn"),
        endsOn = version.field("endsOn"),
        startTime = shortTimeValue(version.field("startTime")),
        endTime = shortTimeValue(version.field("endTime")),
        weekdays = weekdays,
        restaurantId = meal?.optLong("restaurantId", 0L)?.takeIf { it > 0L }?.toString().orEmpty(),
        mode = meal?.field("mode").orEmpty().ifBlank { "DINE_IN" },
        contactName = meal?.field("contactName").orEmpty(),
        contactPhone = meal?.field("contactPhone").orEmpty(),
        quantities = quantities,
        petType = pet?.field("petType").orEmpty().ifBlank { "CAT" },
        durationMinutes = pet?.optInt("durationMinutes", 30)?.toString() ?: "30",
        petItems = petItems,
        fee = pet?.optString("fee")?.takeIf { it != "null" }.orEmpty(),
        feeBasis = pet?.field("feeBasis").orEmpty().ifBlank { "VISIT" },
        careCard = pet?.field("careCard").orEmpty(),
        hidePrivate = data.optBoolean("hidePrivate", false),
        address = pet?.field("address").orEmpty(),
        contact = pet?.field("contact").orEmpty(),
        handover = pet?.field("handover").orEmpty(),
    )
}

internal fun buildPlanPayload(state: PlanFormState, options: JSONObject): Pair<JSONObject?, String?> {
    if (!state.editing && state.itemId.toLongOrNull() == null) {
        return null to "请选择家庭对象。"
    }
    val effective = if (state.editing) runCatching { LocalDate.parse(state.effectiveOn.trim()) }.getOrNull() else null
    if (state.editing && effective == null) {
        return null to "请填写有效的生效日期（YYYY-MM-DD）。"
    }
    val starts = runCatching { LocalDate.parse(state.startsOn.trim()) }.getOrNull()
    val ends = runCatching { LocalDate.parse(state.endsOn.trim()) }.getOrNull()
    if (starts == null || ends == null || ends.isBefore(starts)) {
        return null to "请填写有效的计划起止日期（YYYY-MM-DD），且结束日期不早于开始日期。"
    }
    if (effective != null && ends.isBefore(effective)) {
        return null to "计划结束日期不能早于生效日期。"
    }
    val start = runCatching { LocalTime.parse(state.startTime.trim()) }.getOrNull()
    val end = runCatching { LocalTime.parse(state.endTime.trim()) }.getOrNull()
    if (start == null || end == null || !end.isAfter(start)) {
        return null to "请填写有效的服务开始和结束时间（HH:mm）。"
    }
    if (state.weekdays.isEmpty()) {
        return null to "请至少选择一个重复星期。"
    }

    val payload = JSONObject()
        .put("business", state.business)
        .put("itemId", state.itemId.toLongOrNull() ?: JSONObject.NULL)
        .put("effectiveOn", effective?.toString() ?: JSONObject.NULL)
        .put("startsOn", starts.toString())
        .put("endsOn", ends.toString())
        .put("weekdays", JSONArray(state.weekdays.toList()))
        .put("startTime", start.toString())
        .put("endTime", end.toString())

    if (state.business == "MEAL") {
        val restId = state.restaurantId.toLongOrNull()
            ?: return null to "请选择餐厅。"
        if (state.contactName.trim().isEmpty() || state.contactPhone.trim().isEmpty()) {
            return null to "请填写联系人和联系方式。"
        }
        val validVariantIds = options.optJSONArray("mealOptions")?.entries().orEmpty()
            .filter { it.optLong("restaurantId") == restId }
            .map { it.optLong("variantId") }
            .toSet()
        val quantitiesObj = JSONObject()
        var totalQty = 0
        state.quantities.forEach { (variantId, raw) ->
            if (variantId !in validVariantIds) return@forEach
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed == "0") return@forEach
            val parsed = trimmed.toIntOrNull()
                ?: return null to "菜品份数须为 0 至 99 的整数。"
            if (parsed < 0 || parsed > 99) {
                return null to "菜品份数须在 0 至 99 之间。"
            }
            if (parsed > 0) {
                quantitiesObj.put(variantId.toString(), parsed)
                totalQty += parsed
            }
        }
        if (totalQty <= 0) {
            return null to "请至少为当前餐厅选择一份菜品。"
        }
        payload
            .put("restaurantId", restId)
            .put("mode", state.mode)
            .put("contactName", state.contactName.trim())
            .put("contactPhone", state.contactPhone.trim())
            .put("quantities", quantitiesObj)
    } else {
        val duration = state.durationMinutes.trim().toIntOrNull()
        if (duration == null || duration !in 15..180) {
            return null to "预计分钟须为 15 至 180 的整数。"
        }
        val fee = runCatching { BigDecimal(state.fee.trim()) }.getOrNull()
        if (fee == null || fee < BigDecimal.ZERO) {
            return null to "请填写有效的模拟报酬金额。"
        }
        if (state.petItems.isEmpty()) {
            return null to "请至少选择一项照护清单。"
        }
        if (state.careCard.trim().isEmpty()) {
            return null to "请填写照护卡。"
        }
        if (!state.hidePrivate &&
            (state.address.trim().isEmpty() || state.contact.trim().isEmpty() || state.handover.trim().isEmpty())
        ) {
            return null to "请填写精确地址、联系方式和交接说明。"
        }
        payload
            .put("petType", state.petType)
            .put("durationMinutes", duration)
            .put("items", JSONArray(state.petItems.toList()))
            .put("fee", fee)
            .put("feeBasis", state.feeBasis)
            .put("careCard", state.careCard.trim())
            .put("address", if (state.hidePrivate) JSONObject.NULL else state.address.trim())
            .put("contact", if (state.hidePrivate) JSONObject.NULL else state.contact.trim())
            .put("handover", if (state.hidePrivate) JSONObject.NULL else state.handover.trim())
    }
    return payload to null
}

private fun shortTimeValue(value: String): String = if (value.length >= 5) value.take(5) else value

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlanFormView(
    state: PlanFormState,
    options: JSONObject,
    busy: Boolean,
    onChange: (PlanFormState) -> Unit,
    onSubmit: () -> Unit,
) {
    val isMeal = state.business == "MEAL"
    val targets = options.optJSONArray("targets")?.entries().orEmpty()
    val weekdays = options.optJSONArray("weekdays")?.entries().orEmpty()
        .map { it.field("id") to it.field("label") }

    Text(
        if (state.editing) {
            "修改后续${if (isMeal) "社区助餐" else "宠物照护"}计划"
        } else {
            "新建${if (isMeal) "社区助餐" else "宠物照护"}计划"
        },
        style = MaterialTheme.typography.titleLarge,
    )

    if (!state.editing && targets.isEmpty()) {
        OutlinedCard(Modifier.fillMaxWidth()) {
            Text(
                "暂无同时授权查看和创建的对象。请先在「个人信息 → 家庭档案与授权」中确认家庭档案与授权。",
                Modifier.padding(16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (state.editing) {
                Text("对象 · ${state.planName}", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = state.effectiveOn,
                    onValueChange = { onChange(state.copy(effectiveOn = it)) },
                    label = { Text("从哪天生效 YYYY-MM-DD") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                )
            } else {
                ChoiceMenu(
                    label = "家庭对象",
                    selected = state.itemId,
                    choices = targets.map { it.optLong("id").toString() to "${it.field("householdName")} · ${it.field("name")}" },
                    enabled = !busy,
                ) { onChange(state.copy(itemId = it)) }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = state.startsOn,
                    onValueChange = { onChange(state.copy(startsOn = it)) },
                    label = { Text("计划开始 YYYY-MM-DD") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    enabled = !busy,
                )
                OutlinedTextField(
                    value = state.endsOn,
                    onValueChange = { onChange(state.copy(endsOn = it)) },
                    label = { Text("计划结束 YYYY-MM-DD") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    enabled = !busy,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = state.startTime,
                    onValueChange = { onChange(state.copy(startTime = it)) },
                    label = { Text("服务开始 HH:mm") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    enabled = !busy,
                )
                OutlinedTextField(
                    value = state.endTime,
                    onValueChange = { onChange(state.copy(endTime = it)) },
                    label = { Text("服务结束 HH:mm") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    enabled = !busy,
                )
            }

            Text("每周重复", style = MaterialTheme.typography.titleSmall)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                weekdays.forEach { (id, label) ->
                    val selected = id in state.weekdays
                    FilterChip(
                        selected = selected,
                        enabled = !busy,
                        onClick = {
                            val updated = if (selected) state.weekdays - id else state.weekdays + id
                            onChange(state.copy(weekdays = updated))
                        },
                        label = { Text(label) },
                    )
                }
            }
        }
    }

    if (isMeal) {
        val restaurants = options.optJSONArray("restaurants")?.entries().orEmpty()
            .map { it.optLong("id").toString() to it.field("name") }
        val modes = options.optJSONArray("modes")?.entries().orEmpty()
            .map { it.field("id") to it.field("label") }
        val restId = state.restaurantId.toLongOrNull()
        val mealOptions = options.optJSONArray("mealOptions")?.entries().orEmpty()
            .filter { restId == null || it.optLong("restaurantId") == restId }

        OutlinedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("助餐设置", style = MaterialTheme.typography.titleMedium)
                ChoiceMenu("餐厅", state.restaurantId, restaurants, !busy) {
                    onChange(state.copy(restaurantId = it))
                }
                ChoiceMenu("就餐方式", state.mode, modes, !busy) {
                    onChange(state.copy(mode = it))
                }
                OutlinedTextField(
                    value = state.contactName,
                    onValueChange = { if (it.length <= 80) onChange(state.copy(contactName = it)) },
                    label = { Text("联系人") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                )
                OutlinedTextField(
                    value = state.contactPhone,
                    onValueChange = { if (it.length <= 80) onChange(state.copy(contactPhone = it)) },
                    label = { Text("联系方式") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                )
                Text(
                    "配送使用就餐人当前档案地址。生成订单时会核对当日开放时段、库存状态及饮食档案。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text("菜品规格和份数", style = MaterialTheme.typography.titleSmall)
                if (mealOptions.isEmpty()) {
                    Text(
                        "当前所选餐厅暂无可用菜品规格。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    mealOptions.forEach { opt ->
                        val variantId = opt.optLong("variantId")
                        val qtyText = state.quantities[variantId] ?: "0"
                        OutlinedTextField(
                            value = qtyText,
                            onValueChange = { raw ->
                                val digits = raw.filter { it.isDigit() }.take(2)
                                onChange(state.copy(quantities = state.quantities + (variantId to digits)))
                            },
                            label = { Text(opt.field("label")) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !busy,
                        )
                    }
                }
            }
        }
    } else {
        val kinds = options.optJSONArray("petKinds")?.entries().orEmpty()
            .map { it.field("id") to it.field("label") }
        val petItemOptions = options.optJSONArray("petItems")?.entries().orEmpty()
            .map { it.field("id") to it.field("label") }
        val feeBases = options.optJSONArray("feeBases")?.entries().orEmpty()
            .map { it.field("id") to it.field("label") }

        OutlinedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("宠物照护设置", style = MaterialTheme.typography.titleMedium)
                ChoiceMenu("宠物类型", state.petType, kinds, !busy) {
                    onChange(state.copy(petType = it))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = state.durationMinutes,
                        onValueChange = { onChange(state.copy(durationMinutes = it.filter { c -> c.isDigit() }.take(3))) },
                        label = { Text("预计分钟（15–180）") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                        enabled = !busy,
                    )
                    OutlinedTextField(
                        value = state.fee,
                        onValueChange = { onChange(state.copy(fee = it)) },
                        label = { Text("模拟报酬（元）") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                        enabled = !busy,
                    )
                }
                ChoiceMenu("计费方式", state.feeBasis, feeBases, !busy) {
                    onChange(state.copy(feeBasis = it))
                }
                Text("照护清单", style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    petItemOptions.forEach { (id, label) ->
                        val selected = id in state.petItems
                        FilterChip(
                            selected = selected,
                            enabled = !busy,
                            onClick = {
                                val updated = if (selected) state.petItems - id else state.petItems + id
                                onChange(state.copy(petItems = updated))
                            },
                            label = { Text(label) },
                        )
                    }
                }
                OutlinedTextField(
                    value = state.careCard,
                    onValueChange = { if (it.length <= 1200) onChange(state.copy(careCard = it)) },
                    label = { Text("照护卡") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                )
                if (state.hidePrivate) {
                    Text(
                        "当前账号无确认权限，精确地址、联系方式与交接说明保持原计划设置不变。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    OutlinedTextField(
                        value = state.address,
                        onValueChange = { if (it.length <= 250) onChange(state.copy(address = it)) },
                        label = { Text("精确地址") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                    )
                    OutlinedTextField(
                        value = state.contact,
                        onValueChange = { if (it.length <= 100) onChange(state.copy(contact = it)) },
                        label = { Text("联系方式") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                    )
                    OutlinedTextField(
                        value = state.handover,
                        onValueChange = { if (it.length <= 500) onChange(state.copy(handover = it)) },
                        label = { Text("交接说明") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                    )
                }
            }
        }
    }

    Button(onClick = onSubmit, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
        Text(if (state.editing) "预览影响" else "保存计划")
    }
}

@Composable
internal fun PlanPreviewView(
    preview: JSONObject,
    busy: Boolean,
    onOpenLinked: (LinkedKind, Long) -> Unit,
    onConfirm: () -> Unit,
) {
    val version = preview.getJSONObject("version")
    val impact = preview.optJSONArray("impact")?.entries().orEmpty()

    Text("核对后续变更", style = MaterialTheme.typography.titleLarge)
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "自 ${version.field("effectiveOn")} 起按新的规则安排尚未生成的日期，计划结束日为 ${version.field("endsOn")}。",
            )
            Text(
                "单次改约、暂停、取消和已生成的订单或任务继续保留。需要调整已有业务时，请在计划详情操作对应日期。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    Text("近期日期和已有关联记录", style = MaterialTheme.typography.titleMedium)
    if (impact.isEmpty()) {
        OutlinedCard(Modifier.fillMaxWidth()) {
            Text(
                "当前窗口没有受影响的日期，保存后在后续窗口按新规则计算。",
                Modifier.padding(16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    } else {
        impact.forEach { row ->
            val date = row.field("date")
            val retained = row.field("retained")
            val mealOrderId = row.optLong("mealOrderId", 0L)
            val petTaskId = row.optLong("petTaskId", 0L)
            val current = row.optJSONObject("current")
            val proposed = row.optJSONObject("proposed")
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(date, style = MaterialTheme.typography.titleSmall)
                    if (retained.isNotBlank()) {
                        Text("保留 · $retained", color = MaterialTheme.colorScheme.primary)
                        if (mealOrderId > 0) {
                            OutlinedButton(
                                onClick = { onOpenLinked(LinkedKind.MEAL, mealOrderId) },
                                enabled = !busy,
                            ) { Text("查看已有关联助餐订单 #$mealOrderId") }
                        } else if (petTaskId > 0) {
                            OutlinedButton(
                                onClick = { onOpenLinked(LinkedKind.PET, petTaskId) },
                                enabled = !busy,
                            ) { Text("查看已有关联宠物任务 #$petTaskId") }
                        }
                    } else {
                        val before = if (current == null) "原无安排"
                        else "原 ${shortTimeValue(current.field("start"))}–${shortTimeValue(current.field("end"))}"
                        val after = if (proposed == null) "不再生成"
                        else "${shortTimeValue(proposed.field("start"))}–${shortTimeValue(proposed.field("end"))}"
                        Text("$before → $after")
                    }
                }
            }
        }
    }

    Button(onClick = onConfirm, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
        Text("确认修改后续计划")
    }
}
