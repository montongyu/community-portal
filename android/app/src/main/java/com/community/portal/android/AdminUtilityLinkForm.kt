package com.community.portal.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import org.json.JSONObject

@Composable
internal fun AdminUtilityLinkForm(
    households: List<JSONObject>,
    kinds: List<JSONObject>,
    enabled: Boolean,
    save: (JSONObject, () -> Unit) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    var household by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("") }
    var number by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    val householdChoices = households.map {
        it.field("id") to (it.field("name") + " · 负责人 " + it.field("ownerName"))
    }
    val kindChoices = kinds.map { it.field("id") to it.field("label") }
    val householdId = householdChoices.firstOrNull { it.first == household }?.first?.toLongOrNull()
    val hasKind = kindChoices.any { it.first == kind }
    PortalCard {
        OutlinedButton(enabled = enabled, onClick = { expanded = !expanded }) {
            Text(if (expanded) "收起手动关联" else "手动关联户号")
        }
        PortalExpandable(expanded) {
            if (householdChoices.isEmpty()) {
                Text("本社区暂无可关联户号的家庭档案。")
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ChoiceMenu("选择家庭", household, householdChoices, enabled) { household = it }
                    ChoiceMenu("费用类型", kind, kindChoices, enabled) { kind = it }
                    BillField("户号", number, { number = it.take(80) }, enabled)
                    BillField("服务地址", address, { address = it.take(250) }, enabled, multiline = true)
                    Button(
                        enabled = enabled && householdId != null && hasKind && number.isNotBlank() && address.isNotBlank(),
                        onClick = {
                            val body = JSONObject()
                                .put("householdId", householdId)
                                .put("kind", kind)
                                .put("number", number.trim())
                                .put("address", address.trim())
                            save(body) {
                                household = ""
                                kind = ""
                                number = ""
                                address = ""
                                expanded = false
                            }
                        },
                    ) { Text("关联户号") }
                }
            }
        }
    }
}
