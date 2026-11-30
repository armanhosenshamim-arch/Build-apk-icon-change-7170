package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.ApkMetadata
import com.example.ui.theme.MonoCodeStyle

@Composable
fun ApkInfoCard(
    apk: ApkMetadata,
    modifier: Modifier = Modifier
) {
    val notAvailable = stringResource(R.string.not_available)
    val versionSummary = when {
        apk.versionName != null && apk.versionCode != null ->
            "${apk.versionName} (${apk.versionCode})"
        apk.versionName != null -> apk.versionName
        apk.versionCode != null -> "Code ${apk.versionCode}"
        else -> notAvailable
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("apk_info_card"),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 1.dp
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.apk_information_header),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            InfoMetadataRow(
                label = stringResource(R.string.apk_info_app_name),
                value = apk.appName ?: notAvailable,
                isMonospace = false
            )
            InfoMetadataRow(
                label = stringResource(R.string.apk_info_package_name),
                value = apk.packageName ?: notAvailable,
                isMonospace = true
            )
            InfoMetadataRow(
                label = stringResource(R.string.apk_info_version),
                value = versionSummary,
                isMonospace = true
            )
            InfoMetadataRow(
                label = stringResource(R.string.apk_info_version_name),
                value = apk.versionName ?: notAvailable,
                isMonospace = true
            )
            InfoMetadataRow(
                label = stringResource(R.string.apk_info_version_code),
                value = apk.versionCode?.toString() ?: notAvailable,
                isMonospace = true
            )
            InfoMetadataRow(
                label = stringResource(R.string.apk_info_apk_size),
                value = apk.formattedSize,
                isMonospace = true
            )
            InfoMetadataRow(
                label = stringResource(R.string.apk_info_min_sdk),
                value = apk.minSdk?.let { "API $it" } ?: notAvailable,
                isMonospace = true
            )
            InfoMetadataRow(
                label = stringResource(R.string.apk_info_target_sdk),
                value = apk.targetSdk?.let { "API $it" } ?: notAvailable,
                isMonospace = true
            )
        }
    }
}

@Composable
private fun InfoMetadataRow(
    label: String,
    value: String,
    isMonospace: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.42f)
        )
        Text(
            text = value,
            style = if (isMonospace) MonoCodeStyle else MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.58f)
        )
    }
}
