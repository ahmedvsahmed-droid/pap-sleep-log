package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.AdvisoryCategory
import com.example.domain.model.ClinicalMessages
import com.example.domain.model.DataQualityStatus
import com.example.domain.model.DataSourceType
import com.example.ui.theme.HealthEmerald
import com.example.ui.theme.HealthSapphire
import com.example.ui.theme.StatusCriticalRed
import com.example.ui.theme.StatusEffectiveGreen
import com.example.ui.theme.StatusInfoBlue
import com.example.ui.theme.StatusWarningAmber
import java.util.Locale

fun categoryAccentColor(category: AdvisoryCategory): Color = when (category) {
    AdvisoryCategory.KEEP_CURRENT_SETTINGS -> StatusEffectiveGreen
    AdvisoryCategory.POSSIBLE_MAX_PRESSURE_LIMIT,
    AdvisoryCategory.POSSIBLE_MIN_PRESSURE_TOO_LOW,
    AdvisoryCategory.LEAK_MUST_BE_FIXED_FIRST -> StatusWarningAmber
    AdvisoryCategory.CENTRAL_EVENTS_DO_NOT_INCREASE -> StatusCriticalRed
    AdvisoryCategory.INSUFFICIENT_DATA -> StatusInfoBlue
}

@Composable
fun StatusPillBadge(
    category: AdvisoryCategory,
    modifier: Modifier = Modifier
) {
    val fg = categoryAccentColor(category)
    val icon = when (category) {
        AdvisoryCategory.KEEP_CURRENT_SETTINGS -> Icons.Rounded.CheckCircle
        AdvisoryCategory.POSSIBLE_MAX_PRESSURE_LIMIT,
        AdvisoryCategory.POSSIBLE_MIN_PRESSURE_TOO_LOW,
        AdvisoryCategory.LEAK_MUST_BE_FIXED_FIRST -> Icons.Rounded.WarningAmber
        AdvisoryCategory.CENTRAL_EVENTS_DO_NOT_INCREASE -> Icons.Rounded.ErrorOutline
        AdvisoryCategory.INSUFFICIENT_DATA -> Icons.Rounded.Info
    }

    Surface(
        color = fg.copy(alpha = 0.14f),
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, fg.copy(alpha = 0.40f)),
        modifier = modifier.testTag("status_pill_${category.name.lowercase()}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = category.statusLabel,
                tint = fg,
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = category.statusLabel,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = fg
            )
        }
    }
}

/**
 * Displays the real data source provenance pill (BLE Device, SD Card, Manual Screen Verification, etc.).
 */
@Composable
fun DataSourceBadge(
    sourceTypes: Set<DataSourceType>,
    qualityStatus: DataQualityStatus = DataQualityStatus.VALID,
    modifier: Modifier = Modifier
) {
    val label = sourceTypes
        .filter { it.isProductionAllowed }
        .joinToString(" + ") { it.displayName }
        .ifBlank { ClinicalMessages.UNAVAILABLE }
    val tint = when {
        qualityStatus == DataQualityStatus.DATA_INCONSISTENT -> StatusCriticalRed
        sourceTypes.contains(DataSourceType.SD_CARD) -> HealthEmerald
        sourceTypes.contains(DataSourceType.BLE_DEVICE) -> HealthSapphire
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        color = tint.copy(alpha = 0.12f),
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.30f)),
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
        ) {
            Icon(
                imageVector = if (qualityStatus == DataQualityStatus.DATA_INCONSISTENT) {
                    Icons.Rounded.WarningAmber
                } else {
                    Icons.Rounded.VerifiedUser
                },
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = if (qualityStatus == DataQualityStatus.DATA_INCONSISTENT) {
                    "$label • DATA_INCONSISTENT"
                } else {
                    label
                },
                style = MaterialTheme.typography.labelSmall,
                color = tint,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

/**
 * Obvious TEST MODE watermark banner shown ONLY if synthetic data are ever intentionally displayed
 * in a test/dev environment. Production builds block TEST_SYNTHETIC data at the repository & report layers.
 */
@Composable
fun TestModeWatermarkBanner(
    detail: String = "Synthetic / test dataset active — blocked from production clinical reports.",
    modifier: Modifier = Modifier
) {
    Surface(
        color = StatusCriticalRed.copy(alpha = 0.14f),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.5.dp, StatusCriticalRed.copy(alpha = 0.55f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("test_mode_watermark_banner")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(StatusCriticalRed.copy(alpha = 0.20f))
            ) {
                Icon(
                    imageVector = Icons.Rounded.Science,
                    contentDescription = "TEST MODE",
                    tint = StatusCriticalRed,
                    modifier = Modifier.size(17.dp)
                )
            }
            Spacer(Modifier.width(10.dp))
            Column {
                Text(
                    text = "TEST MODE • SYNTHETIC DATA — NOT FOR CLINICAL USE",
                    style = MaterialTheme.typography.labelSmall,
                    color = StatusCriticalRed,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.6.sp
                )
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

fun formatDurationHoursOrUnavailable(hours: Double?): String {
    if (hours == null || hours < 0.0) return ClinicalMessages.UNAVAILABLE
    val totalMin = (hours * 60.0).toInt()
    return "${totalMin / 60}h ${totalMin % 60}m"
}

fun fmt1OrUnavailable(v: Double?): String =
    v?.let { String.format(Locale.US, "%.1f", it) } ?: ClinicalMessages.UNAVAILABLE

fun fmt0OrUnavailable(v: Double?): String =
    v?.let { String.format(Locale.US, "%.0f", it) } ?: ClinicalMessages.UNAVAILABLE

fun fmt1(v: Double): String = String.format(Locale.US, "%.1f", v)
fun fmt2(v: Double): String = String.format(Locale.US, "%.2f", v)
