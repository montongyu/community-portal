package com.community.portal.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

internal enum class ConvenienceType(val title: String) {
    WATER_DELIVERY("预约送桶装水"),
    PRIVATE_DRAINAGE("预约住户下水疏通"),
}

internal class ConvenienceDraft {
    var subject by mutableStateOf("")
    var address by mutableStateOf("")
    var day by mutableStateOf("")
    var start by mutableStateOf("09:00")
    var end by mutableStateOf("11:00")
    var spec by mutableStateOf("")
    var quantity by mutableStateOf("")
    var exchange by mutableStateOf(false)
    var obstruction by mutableStateOf("")
    var symptoms by mutableStateOf("")
    var fee by mutableStateOf<String?>(null)
    var reviewed by mutableStateOf(false)
    var token by mutableStateOf<String?>(null)

    fun clear() {
        subject = ""; address = ""; day = ""; start = "09:00"; end = "11:00"
        spec = ""; quantity = ""; exchange = false; obstruction = ""; symptoms = ""
        reviewed = false; token = null
    }
}

@Composable
internal fun ConvenienceBooking(api: AccountApi, type: ConvenienceType, draft: ConvenienceDraft,
    refresh: Int, onExpired: () -> Unit, onWorking: (Boolean) -> Unit, onBooked: (Long, Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    var options by remember { mutableStateOf<JSONObject?>(null) }
    var working by remember { mutableStateOf(false) }
    var fetching by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val water = type == ConvenienceType.WATER_DELIVERY

    fun error(failure: Exception, fallback: String): String = when (failure) {
        is CancellationException -> throw failure
        is ApiError -> {
            if (failure.code == "SESSION_EXPIRED") onExpired()
            failure.message.orEmpty()
        }
        else -> fallback
    }

    LaunchedEffect(refresh) {
        fetching = true
        try {
            val data = api.get("/repairs/bookings/options")
            options = data
            if (draft.token == null) {
                val fee = data.field("checkFee").ifBlank { null }
                if (!water && fee != draft.fee) {
                    draft.fee = fee
                    draft.reviewed = false
                }
                if (draft.day.isBlank()) draft.day = LocalDate.parse(data.field("today")).plusDays(1).toString()
            }
            message = ""
        } catch (failure: Exception) {
            message = error(failure, "暂时无法读取预约资料，请刷新。")
        } finally { fetching = false }
    }

    fun submit() {
        if (working || fetching || !water && !draft.reviewed) return
        val form = try {
            val day = LocalDate.parse(draft.day.trim())
            val start = day.atTime(LocalTime.parse(draft.start.trim()))
            val end = day.atTime(LocalTime.parse(draft.end.trim()))
            if (!end.isAfter(start)) {
                message = "预约结束时间须晚于开始时间。"
                return
            }
            JSONObject().put("itemId", draft.subject.toLongOrNull()).put("address", draft.address)
                .put("startsAt", start.toString())
                .put("endsAt", end.toString())
                .put("spec", draft.spec).put("quantity", draft.quantity.toIntOrNull())
                .put("exchangeBucket", draft.exchange).put("obstruction", draft.obstruction)
                .put("symptoms", draft.symptoms)
        } catch (_: java.time.DateTimeException) {
            message = "请选择预约日期和开始、结束时间。"
            return
        }
        val token = draft.token ?: UUID.randomUUID().toString()
        working = true
        onWorking(true)
        message = ""
        scope.launch {
            try {
                val result = api.send("/repairs/bookings/${type.name}", "POST", JSONObject()
                    .put("submissionId", token).put("form", form)
                    .put("expectedCheckFee", if (water) null else draft.fee))
                draft.clear()
                onBooked(result.getLong("id"), result.getBoolean("canView"))
            } catch (failure: Exception) {
                message = error(failure, "提交结果未知。请先返回工单列表刷新，或使用原预约重试。")
                if (failure is ApiError && failure.code == "CHECK_FEE_CHANGED") {
                    draft.fee = failure.response?.field("currentCheckFee")?.ifBlank { null }
                    draft.reviewed = false
                    draft.token = null
                } else if (failure !is ApiError || failure.status >= 500) {
                    draft.token = token
                    message = "提交结果未知。请先返回工单列表刷新，或使用原预约重试。"
                } else {
                    draft.token = null
                }
            } finally {
                working = false
                onWorking(false)
            }
        }
    }

    PortalCard {
        Text(type.title, style = MaterialTheme.typography.titleLarge)
        Text(
            if (water) "派单后会展示本次送水总价，确认后方可履约。"
            else "适用于住户室内或私人下水堵塞。先确认检查费，现场报价及追加费用分别确认，完成后由居民验收。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box(Modifier.fillMaxWidth().height(3.dp)) {
            if (working || fetching) LinearProgressIndicator(Modifier.fillMaxSize())
        }
        if (options != null && !water && draft.fee == null) {
            PortalEmptyCard("该社区暂未开通此项预约服务，请联系社区。")
            if (message.isNotBlank() && message != "社区暂未开通，请联系社区。") {
                PortalBanner(message, isError = true)
            }
        } else {
            val data = options
            if (data == null) {
                if (message.isNotBlank()) PortalBanner(message, isError = true)
            } else {
                val enabled = !working && !fetching && draft.token == null
                val subjects = listOf("" to "我本人") + data.getJSONArray("subjects").entries().map {
                    it.field("itemId") to (it.field("householdName") + " · " + it.field("name"))
                }
                ChoiceMenu("服务对象", draft.subject, subjects, enabled) { draft.subject = it }
                ConvenienceField("服务地址", draft.address, { draft.address = it }, enabled, 250)
                PortalDateChoice("预约日期", draft.day, enabled, earliest = LocalDate.parse(data.field("today"))) { draft.day = it }
                PortalTimeChoice("预约开始", draft.start, enabled) { draft.start = it }
                PortalTimeChoice("预约结束", draft.end, enabled) { draft.end = it }
                if (water) {
                    ConvenienceField("品牌和规格", draft.spec, { draft.spec = it }, enabled, 120)
                    ConvenienceField("数量（桶）", draft.quantity, { draft.quantity = it }, enabled, 2, KeyboardType.Number)
                    Check("需要换空桶", draft.exchange, enabled) { draft.exchange = it }
                } else {
                    ConvenienceField("住户堵塞位置", draft.obstruction, { draft.obstruction = it }, enabled, 160)
                    ConvenienceField("堵塞现象", draft.symptoms, { draft.symptoms = it }, enabled, 1200, multiline = true)
                    PortalInfoRow("上门检查费", "¥${draft.fee}（现场报价另行确认）")
                    Check("我已核对上门检查费", draft.reviewed, enabled) { draft.reviewed = it }
                }
                if (message.isNotBlank()) PortalBanner(message, isError = true)
                Button(
                    enabled = !working && !fetching && (water || draft.reviewed),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    onClick = ::submit,
                ) {
                    Text(if (draft.token == null) "提交预约" else "使用原预约重试")
                }
            }
        }
    }
}

private data class RepairAction(val title: String, val path: String, val decision: String? = null,
    val quote: String? = null)

@Composable
internal fun ConvenienceDetails(api: AccountApi, order: JSONObject, quoteId: Long?, onExpired: () -> Unit,
    onWorking: (Boolean) -> Unit, onSaved: () -> Unit) {
    val booking = order.getJSONObject("booking")
    val id = order.getLong("id")
    val scope = rememberCoroutineScope()
    var action by remember(id) { mutableStateOf<RepairAction?>(null) }
    var note by remember(id) { mutableStateOf("") }
    var problem by remember(id) { mutableStateOf("") }
    var saving by remember(id) { mutableStateOf(false) }
    val requester = remember(id, quoteId) { BringIntoViewRequester() }
    val quotes = order.getJSONArray("quotes").entries()

    PortalCard {
        Text("预约信息", style = MaterialTheme.typography.titleMedium)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        PortalInfoRow("服务地址", booking.field("address"))
        PortalInfoRow("预约时段", "${timeValue(booking.field("startsAt"))} 至 ${timeValue(booking.field("endsAt"))}")
        if (booking.field("waterSpec").isNotBlank()) {
            PortalInfoRow("品牌和规格", "${booking.field("waterSpec")} · ${booking.field("waterQuantity")} 桶")
            PortalInfoRow("空桶需求", if (booking.optBoolean("exchangeBucket")) "需要换空桶" else "不需要换空桶")
        }
    }
    Text("费用确认", style = MaterialTheme.typography.titleMedium)
    if (quotes.isEmpty()) PortalEmptyCard("暂无报价记录。")
    for (quote in quotes) {
        val number = quote.getLong("id")
        val label = quote.field("label") + " ¥" + quote.field("amount")
        val focused = number == quoteId
        PortalCard(Modifier.then(if (focused) Modifier.bringIntoViewRequester(requester) else Modifier)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("#$number · $label", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(end = 8.dp))
                StatusPill(quote.field("status"), statusTone(quote.field("status")))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusPill("第 ${quote.field("round")} 轮", PortalTone.Neutral)
                if (focused) StatusPill("通知中的报价", PortalTone.Warning)
            }
            if (quote.field("note").isNotBlank()) Text(quote.field("note"), style = MaterialTheme.typography.bodyMedium)
            PortalInfoRow("报价提交", "${quote.field("proposer").ifBlank { "平台配置" }}（${timeValue(quote.field("proposedAt"))}）")
            if (quote.field("decidedAt").isNotBlank()) {
                PortalInfoRow("处理记录", "${quote.field("reviewer")}（${timeValue(quote.field("decidedAt"))}）")
            }
            if (quote.optBoolean("actionable")) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            problem = ""
                            action = RepairAction("确认费用", "/quotes/$number/decide", "APPROVED", label)
                        },
                        enabled = !saving,
                        modifier = Modifier.weight(1f),
                    ) { Text("确认费用") }
                    OutlinedButton(
                        onClick = {
                            problem = ""
                            action = RepairAction("拒绝报价", "/quotes/$number/decide", "REJECTED", label)
                        },
                        enabled = !saving,
                        modifier = Modifier.weight(1f),
                    ) { Text("拒绝报价") }
                }
            }
        }
    }
    if (quoteId != null && quotes.any { it.getLong("id") == quoteId }) {
        LaunchedEffect(quoteId) { withFrameNanos { }; requester.bringIntoView() }
    }
    if (order.optBoolean("canInspect")) {
        Button(
            onClick = { note = ""; problem = ""; action = RepairAction("验收服务", "/inspect") },
            enabled = !saving,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().height(46.dp),
        ) { Text("验收服务") }
    }
    if (order.field("status") == "COMPLETED") {
        Text(
            "评价、投诉或请求重新处理请前往网页原工单。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    action?.let { choice ->
        AlertDialog(onDismissRequest = { if (!saving) action = null }, title = { Text(choice.title) }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                choice.quote?.let { Text(it) }
                if (choice.decision == null) ConvenienceField("验收说明", note, { note = it }, !saving, 1200, multiline = true)
                if (problem.isNotBlank()) Text(problem, color = MaterialTheme.colorScheme.error)
            }
        }, confirmButton = {
            Button(enabled = !saving && (choice.decision != null || note.isNotBlank()), onClick = {
                problem = ""
                saving = true
                onWorking(true)
                scope.launch {
                    try {
                        val body = if (choice.decision == null) JSONObject().put("note", note)
                        else JSONObject().put("decision", choice.decision)
                        api.send("/repairs/$id" + choice.path, "POST", body)
                        action = null
                        onSaved()
                    } catch (failure: Exception) {
                        if (failure is CancellationException) throw failure
                        if (failure is ApiError && failure.code == "SESSION_EXPIRED") onExpired()
                        problem = if (failure is ApiError) failure.message.orEmpty()
                            else "无法确认处理结果，请先关闭并刷新工单。"
                    } finally {
                        saving = false
                        onWorking(false)
                    }
                }
            }) { Text("确认办理") }
        }, dismissButton = { TextButton(enabled = !saving, onClick = { action = null }) { Text("返回") } })
    }
}

private fun timeValue(value: String) = value.replace('T', ' ').take(16)

@Composable
private fun Check(text: String, checked: Boolean, enabled: Boolean, changed: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, enabled, Role.Checkbox, onValueChange = changed),
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, null, Modifier.padding(horizontal = 12.dp), enabled)
        Text(text)
    }
}

@Composable
private fun ConvenienceField(label: String, value: String, onChange: (String) -> Unit,
    enabled: Boolean, max: Int, keyboard: KeyboardType = KeyboardType.Text, multiline: Boolean = false) {
    OutlinedTextField(value, { if (it.length <= max) onChange(it) }, Modifier.fillMaxWidth(),
        label = { Text(label) }, enabled = enabled, singleLine = !multiline, minLines = if (multiline) 2 else 1,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard))
}
