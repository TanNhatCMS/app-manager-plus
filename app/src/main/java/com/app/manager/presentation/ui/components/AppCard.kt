package com.app.manager.presentation.ui.components

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.app.manager.R
import com.app.manager.domain.model.AppStatus
import com.app.manager.domain.model.RevancedApp
import com.app.manager.presentation.ui.theme.downloadColor
import com.app.manager.presentation.ui.theme.openColor
import com.app.manager.presentation.ui.theme.uninstallColor
import com.app.manager.presentation.ui.theme.updateColor

/**
 * Card component for displaying app information
 * Replaces the old AppInfoCard with cleaner structure
 */
@Composable
fun AppCard(
    app: RevancedApp,
    onDownloadClick: () -> Unit,
    onInstallClick: () -> Unit,
    onUninstallClick: () -> Unit,
    onOpenClick: () -> Unit,
    onReinstallClick: () -> Unit,
    isCompactMode: Boolean = false,
    isFavorite: Boolean = false,
    onFavoriteClick: () -> Unit = {},
    onCardClick: () -> Unit = {},
    /** The app needs MicroG and none is installed — offer the one-tap install. */
    showInstallMicrog: Boolean = false,
    onInstallMicrogClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .tvFocusBorder(shape = RoundedCornerShape(8.dp))
            .clickable(onClick = onCardClick),
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
        ) {
            // App header (icon, title, version)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Neutral tile while loading, Android glyph on error; plain AsyncImage inside
                // AppIcon instead of a per-row subcomposition (the slow path Coil warns about).
                AppIcon(
                    url = app.iconUrl,
                    packageName = app.packageName,
                    size = 48.dp,
                    cornerRadius = 10.dp
                )

                Spacer(modifier = Modifier.width(8.dp))
                
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = app.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        app.currentVersion?.let { currentVersion ->
                            Row {
                                Text(
                                    text = stringResource(R.string.installed_label),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                )
                                Text(
                                    text = "v${app.currentVersion}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        Row {
                            Text(
                                text = stringResource(R.string.latest_label),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                            )
                            Text(
                                text = "v${app.latestVersionName}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (app.status == AppStatus.INSTALLED_NEWER) {
                        Text(
                            text = stringResource(R.string.installed_newer_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF2196F3),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else if (app.status == AppStatus.OTHER_CHANNEL) {
                        Text(
                            text = stringResource(R.string.other_channel_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Favorite star button
                Icon(
                    imageVector = if (isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                    contentDescription = if (isFavorite) "Remove from favorites" else "Add to favorites",
                    tint = if (isFavorite) Color(0xFFFFC107) else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(28.dp)
                        .clickable { onFavoriteClick() }
                )

                // Status indicator
                AppStatusIndicator(
                    status = app.status,
                    progress = app.downloadProgress
                )
            }
            
            Spacer(modifier = Modifier.height(8.dp))
            
            // App description with read more functionality
            var isExpanded by remember { mutableStateOf(false) }
            val descInteractionSource = remember { MutableInteractionSource() }
            val isDescFocused by descInteractionSource.collectIsFocusedAsState()
            val showLessInteractionSource = remember { MutableInteractionSource() }
            val isShowLessFocused by showLessInteractionSource.collectIsFocusedAsState()

            Column {
                if (isExpanded) {
                    // Full description - clickable to collapse
                    Text(
                        text = app.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .border(
                                width = if (isDescFocused) 2.dp else 0.dp,
                                color = if (isDescFocused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primary.copy(alpha = 0f),
                                shape = RoundedCornerShape(4.dp)
                            )
                            .clickable(
                                interactionSource = descInteractionSource,
                                indication = LocalIndication.current
                            ) { isExpanded = false }
                    )

                    // Show less button
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = if (isShowLessFocused) 2.dp else 0.dp,
                                color = if (isShowLessFocused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primary.copy(alpha = 0f),
                                shape = RoundedCornerShape(4.dp)
                            )
                            .clickable(
                                interactionSource = showLessInteractionSource,
                                indication = LocalIndication.current
                            ) { isExpanded = false }
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.show_less),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium
                        )
                        Icon(
                            imageVector = Icons.Default.ExpandLess,
                            contentDescription = stringResource(R.string.show_less),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .size(16.dp)
                                .padding(start = 2.dp)
                        )
                    }
                } else {
                    // Collapsed description - clickable to expand
                    Text(
                        text = app.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .border(
                                width = if (isDescFocused) 2.dp else 0.dp,
                                color = if (isDescFocused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primary.copy(alpha = 0f),
                                shape = RoundedCornerShape(4.dp)
                            )
                            .clickable(
                                interactionSource = descInteractionSource,
                                indication = LocalIndication.current
                            ) {
                                if (app.description.length > 100) {
                                    isExpanded = true
                                }
                            }
                    )
                }
            }
            
            Spacer(modifier = Modifier.height(6.dp))

            if (app.requiresMicroG) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning, // Bạn có thể cần thêm icon Warning nếu chưa có
                        contentDescription = "MicroG Required",
                        modifier = Modifier.size(16.dp),
                        tint = Color(0xFFFFA726)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.requires_microg),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFFFA726)
                    )
                }
                Spacer(modifier = Modifier.height(4.dp)) // Thêm khoảng cách nhỏ
            }
            // Download progress indicator
            if (app.status == AppStatus.DOWNLOADING && app.downloadProgress > 0) {
                LinearProgressIndicator(
                    progress = { app.downloadProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp),
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(4.dp))
            }

            // One-tap fix for apps that need MicroG but have none installed
            if (showInstallMicrog) {
                CompactActionButton(
                    text = stringResource(R.string.install_microg_button),
                    icon = Icons.Default.Download,
                    onClick = onInstallMicrogClick,
                    color = Color(0xFF7E57C2),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(4.dp))
            }

            app.downloadAbi?.let { abi ->
                val name = when (abi) {
                    "arm64-v8a" -> "ARM64"
                    "armeabi-v7a" -> "ARMv7"
                    else -> stringResource(R.string.apk_universal)
                }
                val icon = stringResource(if (app.githubAssetNoicon) R.string.apk_no_icon else R.string.apk_with_icon)
                val context = androidx.compose.ui.platform.LocalContext.current
                val size = app.downloadSizeBytes?.let {
                    android.text.format.Formatter.formatShortFileSize(context, it)
                }
                Text(
                    text = stringResource(R.string.apk_auto_selected, listOfNotNull(name, icon, size).joinToString(" · ")),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
            }

            if (app.currentVersion != null && app.patchVersion != null) {
                Text(
                    text = stringResource(R.string.installed_patch_badge,
                        app.installedPatchVersion ?: stringResource(R.string.patch_version_unknown)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
            }

            // Patch-only update: same app version, newer patches — say so, an ordinary
            // "Update" without a version change looks like a bug.
            if (app.isPatchUpdate && app.patchVersion != null) {
                Text(
                    text = stringResource(R.string.new_patch_badge, app.patchVersion),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(4.dp))
            }
            
            // Action buttons - Compact design
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                when (app.status) {
                    AppStatus.NOT_INSTALLED -> {
                        CompactActionButton(
                            text = stringResource(R.string.download),
                            icon = Icons.Default.Download,
                            onClick = onDownloadClick,
                            color = MaterialTheme.colorScheme.downloadColor,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    AppStatus.UPDATE_AVAILABLE -> {
                        CompactActionButton(
                            text = stringResource(R.string.update),
                            icon = Icons.Default.Refresh,
                            onClick = onDownloadClick,
                            color = MaterialTheme.colorScheme.updateColor,
                            modifier = Modifier.weight(1f)
                        )
                        CompactActionButton(
                            text = stringResource(R.string.open),
                            icon =  Icons.Default.PlayArrow,
                            onClick = onOpenClick,
                            color = MaterialTheme.colorScheme.openColor,
                            modifier = Modifier.weight(1f)
                        )
                        // Uninstalling a build that has an update pending is a normal choice —
                        // e.g. freeing space or dropping an app that misbehaves (#15fe35e).
                        CompactActionButton(
                            text = stringResource(R.string.uninstall),
                            icon = Icons.Default.Delete,
                            onClick = onUninstallClick,
                            color = MaterialTheme.colorScheme.uninstallColor,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    AppStatus.UP_TO_DATE, AppStatus.INSTALLED_NEWER, AppStatus.OTHER_CHANNEL -> {
                        CompactActionButton(
                            text = stringResource(R.string.open),
                            icon = Icons.Default.PlayArrow,
                            onClick = onOpenClick,
                            color = MaterialTheme.colorScheme.openColor,
                            modifier = Modifier.weight(1f)
                        )
                        if (!isCompactMode || app.status == AppStatus.OTHER_CHANNEL) {
                            CompactActionButton(
                                text = stringResource(if (app.status == AppStatus.OTHER_CHANNEL) R.string.switch_channel else R.string.reinstall),
                                icon = Icons.Default.Sync,
                                onClick = onReinstallClick,
                                color = MaterialTheme.colorScheme.updateColor,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        CompactActionButton(
                            text = stringResource(R.string.uninstall),
                            icon = Icons.Default.Delete,
                            onClick = onUninstallClick,
                            color = MaterialTheme.colorScheme.uninstallColor,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    AppStatus.DOWNLOADING -> {
                        CompactActionButton(
                            text = stringResource(R.string.downloading_progress, (app.downloadProgress * 100).toInt()),
                            icon = Icons.Default.Download,
                            onClick = { },
                            enabled = false,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    AppStatus.INSTALLING -> {
                        CompactActionButton(
                            text = "${stringResource(R.string.installing)}...",
                            icon = Icons.Default.Download,
                            onClick = { },
                            enabled = false,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    AppStatus.UNINSTALLING -> {
                        CompactActionButton(
                            text = "${stringResource(R.string.uninstalling)}...",
                            icon = Icons.Default.Delete,
                            onClick = { },
                            enabled = false,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    AppStatus.READY_TO_INSTALL -> {
                        CompactActionButton(
                            text = stringResource(R.string.installing),
                            icon = Icons.Default.Download,
                            onClick = onDownloadClick, // Use same click handler to trigger installation
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    AppStatus.UNKNOWN -> {
                        CompactActionButton(
                            text = stringResource(R.string.unknown),
                            icon = Icons.Default.Download,
                            onClick = { },
                            enabled = false,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Status indicator component
 */
@Composable
private fun AppStatusIndicator(
    status: AppStatus,
    progress: Float,
    modifier: Modifier = Modifier
) {
    when (status) {
        AppStatus.UP_TO_DATE -> {
            Text(
                text = "✓",
                color = Color(0xFF4CAF50),
                style = MaterialTheme.typography.titleMedium,
                modifier = modifier
            )
        }
        AppStatus.INSTALLED_NEWER -> {
            Text(
                text = "✓",
                color = Color(0xFF2196F3),
                style = MaterialTheme.typography.titleMedium,
                modifier = modifier
            )
        }
        AppStatus.OTHER_CHANNEL -> {
            Text(text = "⇄", color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.titleMedium, modifier = modifier)
        }
        AppStatus.UPDATE_AVAILABLE -> {
            Text(
                text = "↑",
                color = Color(0xFFFF9800),
                style = MaterialTheme.typography.titleMedium,
                modifier = modifier
            )
        }
        AppStatus.DOWNLOADING, AppStatus.INSTALLING, AppStatus.UNINSTALLING -> {
            CircularProgressIndicator(
                modifier = modifier.size(16.dp),
                strokeWidth = 1.5.dp
            )
        }
        AppStatus.READY_TO_INSTALL -> {
            Text(
                text = "📦",
                style = MaterialTheme.typography.titleMedium,
                modifier = modifier
            )
        }
        else -> {
            // No indicator for NOT_INSTALLED or UNKNOWN
        }
    }
}

/**
 * Compact action button component with vibrant colors
 */
@Composable
private fun CompactActionButton(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = MaterialTheme.colorScheme.primary
) {
    Button(
        onClick = onClick,
        modifier = modifier.height(26.dp),
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(
            containerColor = color,
            contentColor = Color.White,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
        ),
        shape = RoundedCornerShape(4.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            horizontal = 3.dp,
            vertical = 2.dp
        )
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(12.dp)
        )
        Spacer(modifier = Modifier.width(2.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}


