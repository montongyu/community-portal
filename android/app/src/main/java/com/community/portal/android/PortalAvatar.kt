package com.community.portal.android

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

@Composable
internal fun PortalAvatar(avatarId: String, initial: String, bitmap: Bitmap?, label: String, modifier: Modifier) {
    val preset = when (avatarId) {
        "mountain" -> R.drawable.avatar_mountain
        "moon" -> R.drawable.avatar_moon
        "flower" -> R.drawable.avatar_flower
        "book" -> R.drawable.avatar_book
        "cloud" -> R.drawable.avatar_cloud
        "cat" -> R.drawable.avatar_cat
        else -> null
    }
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = modifier.semantics { contentDescription = label },
    ) {
        when {
            bitmap != null -> Image(bitmap.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            preset != null -> Image(painterResource(preset), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else -> Box(contentAlignment = Alignment.Center) {
                Text(initial.ifBlank { "邻" }, color = MaterialTheme.colorScheme.onPrimaryContainer,
                    style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
