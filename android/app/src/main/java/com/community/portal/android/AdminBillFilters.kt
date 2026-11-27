package com.community.portal.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import org.json.JSONObject

internal data class AdminBillFilter(
    val kind: String = "",
    val account: String = "",
    val month: String = "",
    val status: String = "",
) {
    private fun parameters() = listOf("kind" to kind, "accountId" to account, "month" to month, "status" to status)
        .filter { it.second.isNotBlank() }

    val count: Int get() = parameters().size
    val pendingOnly: Boolean get() = status == "PENDING"

    fun path(page: Int): String =
        (listOf("page" to page.toString()) + parameters()).joinToString("&", "/admin/bills?") { (key, value) ->
            "$key=$value"
        }
}

@Composable
internal fun AdminBillFilters(
    options: JSONObject,
    draft: AdminBillFilter,
    applied: AdminBillFilter,
    expanded: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
    onChange: (AdminBillFilter) -> Unit,
    onApply: () -> Unit,
    onClear: () -> Unit,
    onTogglePending: () -> Unit,
) {
    fun optionsFor(key: String, all: String) = listOf("" to all) +
        options.getJSONArray(key).entries().map { it.field("id") to it.field("label") }
    val accounts = options.getJSONArray("accounts").entries()
    val visibleAccounts = accounts.filter { draft.kind.isBlank() || it.field("kind") == draft.kind }
    PortalCard {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onToggle, enabled = enabled) {
                val label = if (expanded) "收起筛选" else "筛选账单"
                Text(if (applied.count == 0) label else "$label（" + applied.count + "）")
            }
            FilterChip(
                selected = applied.pendingOnly,
                onClick = onTogglePending,
                enabled = enabled,
                label = { Text("待核对") },
            )
        }
        PortalExpandable(expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ChoiceMenu("费用类型", draft.kind, optionsFor("kinds", "全部类型"), enabled) { kind ->
                    val accountMatches = kind.isBlank() || accounts.any {
                        it.field("id") == draft.account && it.field("kind") == kind
                    }
                    onChange(draft.copy(kind = kind, account = draft.account.takeIf { accountMatches }.orEmpty()))
                }
                ChoiceMenu("户号", draft.account, listOf("" to "全部户号") + visibleAccounts.map {
                    it.field("id") to (it.field("kindLabel") + " · " + it.field("accountNumber"))
                }, enabled) { onChange(draft.copy(account = it)) }
                PortalMonthChoice("账期月份", draft.month, enabled, clearable = true) {
                    onChange(draft.copy(month = it))
                }
                ChoiceMenu("状态", draft.status, optionsFor("statuses", "全部状态"), enabled) {
                    onChange(draft.copy(status = it))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = enabled, onClick = onApply) { Text("应用筛选") }
                    OutlinedButton(enabled = enabled && (draft.count > 0 || applied.count > 0),
                        onClick = onClear) { Text("清除筛选") }
                }
            }
        }
    }
}
