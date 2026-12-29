package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * Material 3 Expressive pop-up announcing the avatar & border pack and letting the user mix-and-match live.
 */
@Composable
fun AvatarUpdateDialog(
    currentAvatarId: String?,
    currentBorderId: String? = null,
    onSelectAvatar: (String) -> Unit,
    onSelectBorder: (String?) -> Unit = {},
    onDismiss: () -> Unit,
    isPromo: Boolean = true
) {
    var selectedId by remember(currentAvatarId) {
        mutableStateOf(currentAvatarId ?: MixtapeAvatars.all.first().id)
    }
    var selectedBorderId by remember(currentBorderId) {
        mutableStateOf(currentBorderId ?: "none")
    }
    var tab by remember { mutableIntStateOf(0) } // 0 = Avatars, 1 = Borders
    var category by remember { mutableStateOf(MixtapeAvatarCategory.ALL) }
    val selected = MixtapeAvatars.byId(selectedId) ?: MixtapeAvatars.all.first()
    val borderSpec = MixtapeBorders.byId(selectedBorderId)
    val filtered = remember(category) {
        if (category == MixtapeAvatarCategory.ALL) MixtapeAvatars.all
        else MixtapeAvatars.all.filter { it.category == category }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 24.dp)
                .heightIn(max = 660.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary) {
                        Text(
                            text = if (isPromo) "New in Mixtape" else "Avatar & Border",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close")
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Live framed hero preview
                MixtapeBorderFrame(
                    borderId = selectedBorderId,
                    shape = RoundedCornerShape(24.dp),
                    borderWidth = 4.dp,
                    modifier = Modifier.size(92.dp)
                ) {
                    MixtapeAvatarView(avatarId = selected.id, animated = true)
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    text = if (tab == 0) "${selected.name} \u2022 ${selected.animLabel}"
                    else "${borderSpec?.name ?: "None"} Border",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = selected.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                )

                Spacer(Modifier.height(12.dp))

                // One M3 pill split down the middle: round outer ends, small inner corners, a narrow gap
                Row(
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    listOf("Avatars", "Borders").forEachIndexed { idx, label ->
                        val active = tab == idx
                        val outer = 22.dp
                        val inner = 6.dp
                        Surface(
                            selected = active,
                            onClick = { tab = idx },
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(
                                topStart = if (idx == 0) outer else inner,
                                bottomStart = if (idx == 0) outer else inner,
                                topEnd = if (idx == 0) inner else outer,
                                bottomEnd = if (idx == 0) inner else outer
                            ),
                            color = if (active) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = if (active) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                if (tab == 0) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MixtapeAvatarCategory.entries.forEach { cat ->
                            val active = cat == category
                            Surface(
                                onClick = { category = cat },
                                shape = CircleShape,
                                color = if (active) MaterialTheme.colorScheme.secondaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerHigh
                            ) {
                                Text(
                                    text = cat.label,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (active) MaterialTheme.colorScheme.onSecondaryContainer
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))

                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .heightIn(max = 240.dp)
                    ) {
                        items(filtered, key = { it.id }) { spec ->
                            val active = spec.id == selectedId
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(
                                        if (active) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                        else MaterialTheme.colorScheme.surfaceContainerHigh
                                    )
                                    .border(
                                        width = if (active) 2.dp else 1.dp,
                                        color = if (active) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                        shape = RoundedCornerShape(16.dp)
                                    )
                                    .clickable { selectedId = spec.id }
                                    .padding(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .aspectRatio(1f)
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                ) {
                                    MixtapeAvatarView(avatarId = spec.id, animated = active)
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = spec.name,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .heightIn(max = 276.dp)
                    ) {
                        items(MixtapeBorders.all, key = { it.id }) { b ->
                            val active = b.id == selectedBorderId
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(
                                        if (active) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                        else MaterialTheme.colorScheme.surfaceContainerHigh
                                    )
                                    .border(
                                        width = if (active) 2.dp else 1.dp,
                                        color = if (active) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                        shape = RoundedCornerShape(16.dp)
                                    )
                                    .clickable { selectedBorderId = b.id }
                                    .padding(8.dp)
                            ) {
                                MixtapeBorderFrame(
                                    borderId = b.id,
                                    shape = RoundedCornerShape(16.dp),
                                    borderWidth = 3.dp,
                                    modifier = Modifier.size(56.dp)
                                ) {
                                    MixtapeAvatarView(avatarId = selected.id, animated = false)
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = b.name,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            selectedId = MixtapeAvatars.all.filter { it.id != selectedId }.random().id
                            selectedBorderId = MixtapeBorders.all.filter { it.id != "none" }.random().id
                        },
                        shape = CircleShape,
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Shuffle", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold))
                    }
                    Button(
                        onClick = {
                            onSelectAvatar(selectedId)
                            onSelectBorder(if (selectedBorderId == "none") null else selectedBorderId)
                        },
                        shape = CircleShape,
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Text("Apply", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
                    }
                }
            }
        }
    }
}
