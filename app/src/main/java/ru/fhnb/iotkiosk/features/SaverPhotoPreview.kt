package ru.fhnb.iotkiosk.features

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun PhotoPreview(
    activity: Activity,
    uri: String,
    index: Int,
    count: Int,
    translate: (String, String) -> String,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit
) {
    var bitmap by remember(uri) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(uri) {
        bitmap = withContext(Dispatchers.IO) { decodePhotoThumbnail(activity, uri) }
    }
    Card(Modifier.width(144.dp)) {
        Column(
            Modifier.fillMaxWidth().padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(Modifier.size(120.dp), contentAlignment = Alignment.Center) {
                if (bitmap == null) {
                    Text(
                        translate("Нет доступа к фото", "Photo unavailable"),
                        style = MaterialTheme.typography.bodySmall
                    )
                } else {
                    Image(
                        bitmap = requireNotNull(bitmap),
                        contentDescription = translate("Фото ${index + 1}", "Photo ${index + 1}"),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(120.dp)
                    )
                }
            }
            Text("${index + 1} / $count", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(
                    enabled = index > 0,
                    onClick = { onMove(-1) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        .semantics {
                            contentDescription = translate("Переместить выше", "Move earlier")
                        }
                ) { Text("↑") }
                OutlinedButton(
                    enabled = index < count - 1,
                    onClick = { onMove(1) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        .semantics {
                            contentDescription = translate("Переместить ниже", "Move later")
                        }
                ) { Text("↓") }
            }
            TextButton(
                onClick = onRemove,
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text(translate("Удалить", "Remove")) }
        }
    }
}

private fun decodePhotoThumbnail(activity: Activity, value: String): ImageBitmap? {
    val uri = Uri.parse(value)
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    try {
        activity.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        } ?: return null
    } catch (_: IOException) {
        return null
    } catch (_: SecurityException) {
        return null
    }
    if (bounds.outWidth < 1 || bounds.outHeight < 1) return null
    var sample = 1
    while (bounds.outWidth / sample > 240 || bounds.outHeight / sample > 240) sample *= 2
    val options = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.RGB_565
    }
    return try {
        activity.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)?.asImageBitmap()
        }
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }
}
