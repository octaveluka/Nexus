package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.NexusBallisticOrange
import com.example.ui.theme.NexusSurface
import com.example.ui.theme.NexusSurfaceBorder
import com.example.ui.theme.NexusSurfaceHigh
import com.example.ui.theme.NexusTextPrimary
import com.example.ui.theme.NexusTextSecondary

@Composable
fun TacticalCard(
    modifier: Modifier = Modifier,
    borderColor: Color = NexusSurfaceBorder,
    containerColor: Color = NexusSurface,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = CutCornerShape(8.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 2.dp,
    ) {
        Box(modifier = Modifier.padding(14.dp)) {
            content()
        }
    }
}

@Composable
fun TacticalBadge(
    label: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .background(accentColor.copy(alpha = 0.14f), CutCornerShape(4.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = accentColor,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
fun MetricPill(
    label: String,
    value: String,
    accentColor: Color = NexusBallisticOrange,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .background(NexusSurfaceHigh, CutCornerShape(6.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = NexusTextSecondary,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            color = accentColor,
        )
    }
}

@Composable
fun MissingAssetNotice(
    icon: ImageVector,
    title: String,
    description: String,
    modifier: Modifier = Modifier,
) {
    TacticalCard(
        modifier = modifier.fillMaxWidth(),
        borderColor = NexusBallisticOrange.copy(alpha = 0.45f),
        containerColor = NexusSurfaceHigh.copy(alpha = 0.7f),
    ) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = NexusBallisticOrange,
                modifier = Modifier.size(26.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge, color = NexusTextPrimary)
                Text(description, style = MaterialTheme.typography.bodyMedium, color = NexusTextSecondary)
            }
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(22.dp)
                    .background(NexusBallisticOrange)
            )
            Spacer(Modifier.width(10.dp))
            Column {
                Text(title.uppercase(), style = MaterialTheme.typography.titleLarge, color = NexusTextPrimary)
                if (!subtitle.isNullOrBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.labelSmall, color = NexusTextSecondary)
                }
            }
        }
        trailing?.invoke()
    }
}

fun formatBytes(bytes: Long): String = when {
    bytes >= 1_073_741_824L -> "%.2f Go".format(bytes / 1_073_741_824.0)
    bytes >= 1_048_576L -> "%.1f Mo".format(bytes / 1_048_576.0)
    bytes >= 1024L -> "%.1f Ko".format(bytes / 1024.0)
    else -> "$bytes o"
}
