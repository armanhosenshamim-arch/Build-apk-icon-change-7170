package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.domain.model.ApkMetadata
import com.example.domain.model.IconBackgroundOption
import com.example.domain.model.IconShapeOption
import com.example.domain.model.SelectedIconInfo
import java.io.File

@Composable
fun IconPreviewCard(
    apk: ApkMetadata?,
    selectedIcon: SelectedIconInfo?,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("icon_preview_card"),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 1.dp
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.icon_preview_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        text = stringResource(R.string.icon_editor_before_after),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Left: Current APK Icon
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    CurrentApkIconBox(apk = apk, sizeDp = 84)
                    Text(
                        text = stringResource(R.string.icon_preview_current),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = apk?.appName ?: apk?.fileName ?: "No APK",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }

                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(bottom = 24.dp)
                        .size(22.dp)
                )

                // Right: New Customized Icon
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    NewIconThumbnailBox(selectedIcon = selectedIcon, sizeDp = 84)
                    Text(
                        text = stringResource(R.string.icon_preview_new),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (selectedIcon?.processedIconPath != null) {
                            "${selectedIcon.processedSizePx}×${selectedIcon.processedSizePx}px"
                        } else {
                            stringResource(R.string.icon_preview_placeholder)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
            }

            // Simulated Launcher Tile Preview when new icon is saved
            if (selectedIcon?.processedIconPath != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.icon_editor_launcher_preview),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            NewIconThumbnailBox(selectedIcon = selectedIcon, sizeDp = 56)
                            Text(
                                text = apk?.appName ?: apk?.fileName?.removeSuffix(".apk") ?: "App",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CurrentApkIconBox(
    apk: ApkMetadata?,
    sizeDp: Int = 84
) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp)),
        contentAlignment = Alignment.Center
    ) {
        val iconPath = apk?.extractedIconPath
        if (iconPath != null) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(File(iconPath))
                    .size(256, 256)
                    .crossfade(false)
                    .build(),
                contentDescription = stringResource(R.string.icon_preview_current),
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(6.dp)
            )
        } else {
            Icon(
                imageVector = Icons.Filled.Android,
                contentDescription = stringResource(R.string.icon_preview_current),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size((sizeDp * 0.44f).dp)
            )
        }
    }
}

@Composable
fun NewIconThumbnailBox(
    selectedIcon: SelectedIconInfo?,
    sizeDp: Int = 84
) {
    val processedPath = selectedIcon?.processedIconPath
    val shape = when (selectedIcon?.editOptions?.shapeOption) {
        IconShapeOption.CIRCLE -> CircleShape
        IconShapeOption.ROUNDED_SQUARE,
        IconShapeOption.ADAPTIVE_SAFE -> RoundedCornerShape((sizeDp * 0.22f).dp)
        IconShapeOption.SQUARE -> RectangleShape
        IconShapeOption.ORIGINAL, null -> RoundedCornerShape(16.dp)
    }

    val backgroundColor = when (selectedIcon?.editOptions?.backgroundOption) {
        IconBackgroundOption.WHITE -> Color.White
        IconBackgroundOption.TRANSPARENT -> Color.Transparent
        IconBackgroundOption.CUSTOM -> runCatching {
            Color(android.graphics.Color.parseColor(selectedIcon.editOptions.customBackgroundHex))
        }.getOrElse { MaterialTheme.colorScheme.primaryContainer }
        IconBackgroundOption.GRADIENT -> runCatching {
            Color(android.graphics.Color.parseColor(selectedIcon.editOptions.gradientStartHex))
        }.getOrElse { MaterialTheme.colorScheme.primaryContainer }
        IconBackgroundOption.BLUR,
        IconBackgroundOption.SIMPLIFIED,
        IconBackgroundOption.ORIGINAL,
        null -> MaterialTheme.colorScheme.surfaceVariant
    }

    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(shape)
            .background(if (processedPath != null) Color.Transparent else backgroundColor)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
        contentAlignment = Alignment.Center
    ) {
        when {
            processedPath != null -> {
                // Processed 512x512 PNG already includes shape, background, crop, zoom, and rotation
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(File(processedPath))
                        .setParameter("ts", File(processedPath).lastModified(), memoryCacheKey = null)
                        .size(256, 256)
                        .crossfade(false)
                        .build(),
                    contentDescription = stringResource(R.string.icon_preview_new),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
            selectedIcon != null -> {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(selectedIcon.uriString)
                        .size(256, 256)
                        .crossfade(false)
                        .build(),
                    contentDescription = stringResource(R.string.icon_preview_new),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(shape)
                )
            }
            else -> {
                Icon(
                    imageVector = Icons.Outlined.AddPhotoAlternate,
                    contentDescription = stringResource(R.string.icon_preview_placeholder),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(30.dp)
                )
            }
        }
    }
}
