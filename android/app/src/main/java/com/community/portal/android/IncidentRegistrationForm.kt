package com.community.portal.android

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import org.json.JSONObject

@Composable
internal fun IncidentRegistrationForm(
    options: JSONObject,
    enabled: Boolean,
    save: (Map<String, String>, Uri?) -> Unit,
) {
    fun choices(key: String) = options.getJSONArray(key).entries().map { it.field("id") to it.field("label") }
    val now = options.field("localTime")
    var category by remember(options) { mutableStateOf(options.field("defaultCategory")) }
    var severity by remember(options) { mutableStateOf("NORMAL") }
    var detected by remember(options) {
        mutableStateOf(PortalDateTimeInput(now.substringBefore('T'), now.substringAfter('T', "").take(5)))
    }
    var description by remember(options) { mutableStateOf("") }
    var attachment by remember(options) { mutableStateOf<Uri?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { photo ->
        if (photo != null) attachment = photo
    }
    val timestamp = detected.timestamp()
    PortalCard {
        ChoiceMenu("异常类型", category, choices("categories"), enabled) { category = it }
        PortalDateTimeChoice("发现", detected, enabled) { detected = it }
        ChoiceMenu("严重程度", severity, choices("severities"), enabled) { severity = it }
        BillField("异常描述（居民可见）", description, { description = it.take(1000) }, enabled, multiline = true)
        Text("附件（可选，居民可见）", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = enabled, onClick = {
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }) { Text(if (attachment == null) "选择照片" else "更换照片") }
            if (attachment != null) {
                OutlinedButton(enabled = enabled, onClick = { attachment = null }) { Text("移除照片") }
            }
        }
        Button(
            enabled = enabled && description.isNotBlank() && timestamp != null,
            onClick = {
                save(mapOf(
                    "category" to category,
                    "severity" to severity,
                    "detectedAt" to timestamp.toString(),
                    "description" to description.trim(),
                ), attachment)
            },
        ) { Text("登记异常") }
    }
}
