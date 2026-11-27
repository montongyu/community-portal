package com.community.portal.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

private const val originEndpoint = "/admin/incidents/origins"
private enum class OriginDestination { Incident, Bill, Repair }
private data class OriginTarget(val destination: OriginDestination, val id: Long)
internal data class BusinessIncidentOrigin(val source: String, val id: Long)

@Composable
internal fun AdminIncidentOriginScreen(
    api: AccountApi,
    sources: List<Pair<String, String>>,
    onBack: () -> Unit,
    onExpired: () -> Unit,
    initialOrigin: BusinessIncidentOrigin? = null,
    returnToIncidentId: Long? = null,
) {
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    var source by remember(initialOrigin) { mutableStateOf(initialOrigin?.source.orEmpty()) }
    var number by remember(initialOrigin) { mutableStateOf(initialOrigin?.id?.toString().orEmpty()) }
    var result by remember { mutableStateOf<JSONObject?>(null) }
    var destination by remember { mutableStateOf<OriginTarget?>(null) }
    var refreshOnReturn by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val id = number.toLongOrNull()?.takeIf { it > 0L }
    val path = "$originEndpoint/$source/$id"

    fun perform(work: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = ""
        scope.launch {
            try {
                work()
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                if (failure is ApiError && failure.code == "SESSION_EXPIRED") onExpired()
                error = if (failure is ApiError) failure.message.orEmpty() else "暂时无法连接服务器，请重试。"
            } finally {
                busy = false
            }
        }
    }

    destination?.let { target ->
        val backToResult: () -> Unit = {
            destination = null
            if (refreshOnReturn) {
                refreshOnReturn = false
                perform { result = api.get(path) }
            }
        }
        when (target.destination) {
            OriginDestination.Incident -> AdminExtraWorkScreen(api, StaffModule.AdminIncidents, backToResult,
                onExpired, initialId = target.id, onOpenBusinessOrigin = backToResult)
            OriginDestination.Bill -> AdminBillsScreen(api, backToResult, onExpired, initialId = target.id,
                initialIssueId = id)
            OriginDestination.Repair -> StaffWorkScreen(api, StaffModule.AdminRepairs, backToResult,
                onExpired, initialId = target.id)
        }
        return
    }

    val back: () -> Unit = { if (!busy) onBack() }
    BackHandler(onBack = back)
    LaunchedEffect(initialOrigin) {
        if (initialOrigin != null && result == null) perform { result = api.get(path) }
    }
    Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
        PortalTopBar(
            if (initialOrigin == null) "按编号查找原业务" else "原业务记录",
            if (initialOrigin == null) "异常中心" else "返回异常", back, busy,
            actionLabel = if (initialOrigin != null) "刷新" else null,
            onAction = { perform { result = api.get(path) } },
        )
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (initialOrigin == null) PortalCard {
                ChoiceMenu("业务类型", source, sources, !busy) {
                    source = it
                    result = null
                    error = ""
                }
                if (source == "UTILITY_BILL") {
                    Text("请输入账单时间线里的信息反馈编号。", style = MaterialTheme.typography.bodySmall)
                } else if (source == "RECURRING") {
                    Text("请输入周期发生记录编号。", style = MaterialTheme.typography.bodySmall)
                }
                OutlinedTextField(
                    value = number,
                    onValueChange = {
                        number = it.filter { character -> character in '0'..'9' }.take(19)
                        result = null
                        error = ""
                    },
                    label = { Text("原记录编号") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                    singleLine = true,
                    isError = number.isNotEmpty() && id == null,
                )
                Button(enabled = !busy && id != null && source.isNotEmpty(), onClick = {
                    perform { result = api.get(path) }
                }) { Text("查找原记录") }
            }
            if (error.isNotBlank()) PortalBanner(error, isError = true)
            result?.let { origin ->
                val originalId = origin.getLong("sourceId")
                val billId = origin.optLong("billId", 0L)
                PortalCard {
                    Text(origin.field("sourceLabel") + " #$originalId", style = MaterialTheme.typography.titleLarge)
                    PortalInfoRow("原记录状态", origin.field("status"))
                    if (origin.field("planId").isNotBlank()) {
                        PortalInfoRow("周期计划", "#" + origin.field("planId") + " · " + origin.field("originalDate"))
                    }
                    if (origin.field("failure").isNotBlank()) PortalInfoRow("生成失败原因", origin.field("failure"))
                    if (billId > 0L) {
                        OutlinedButton(enabled = !busy, onClick = {
                            destination = OriginTarget(OriginDestination.Bill, billId)
                        }) { Text("查看原账单 #$billId · 第 " + origin.field("billVersion") + " 版") }
                    } else if (origin.field("source") == "REPAIR") {
                        OutlinedButton(enabled = !busy, onClick = {
                            destination = OriginTarget(OriginDestination.Repair, originalId)
                        }) { Text("查看原工单 #$originalId") }
                    }
                    origin.getJSONArray("incidents").entries().forEach { link ->
                        val incidentId = link.getLong("id")
                        OutlinedButton(enabled = !busy, onClick = {
                            if (incidentId == returnToIncidentId) onBack()
                            else destination = OriginTarget(OriginDestination.Incident, incidentId)
                        }) { Text("异常 #$incidentId · " + link.field("categoryLabel")) }
                    }
                    if (origin.field("blockedReason").isNotBlank()) {
                        Text(origin.field("blockedReason"), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                origin.optJSONObject("form")?.let { form ->
                    IncidentRegistrationForm(form, !busy) { fields, photo ->
                        perform {
                            val created = api.registerIncident(path, fields, photo)
                            val incidentId = created.getLong("incidentId")
                            if (incidentId == returnToIncidentId) onBack()
                            else {
                                refreshOnReturn = true
                                destination = OriginTarget(OriginDestination.Incident, incidentId)
                            }
                        }
                    }
                }
            }
        }
    }
}
