package com.example.ui.settings

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AppShortcut
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.ui.theme.Mx

/**
 * Settings > Appearance > App logo. A row that expands into a horizontally scrolling strip of
 * launcher icons. Picking one swaps the launcher activity-alias (see AppLogos.kt).
 */
@Composable
fun AppLogoPickerRow(
    selectedName: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    val selected = appLogoByName(selectedName)

    // Keep the launcher in step with the stored choice (first run after an update, restored backup).
    LaunchedEffect(selected.alias) {
        runCatching { applyAppLogo(context, selected) }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        SettingRow(
            title = "App logo",
            description = "Choose the icon shown on your home screen",
            leadingIcon = Icons.Default.AppShortcut,
            onClick = { expanded = !expanded },
            trailing = {
                Text(
                    text = selected.name,
                    style = MaterialTheme.typography.labelLarge,
                    color = Mx.accentText,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
                Icon(
                    imageVector = Icons.Filled.ArrowDropDown,
                    contentDescription = null,
                    tint = Mx.accentText,
                    modifier = Modifier.rotate(if (expanded) 180f else 0f)
                )
            }
        )
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                contentPadding = PaddingValues(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(AppLogos, key = { it.name }) { logo ->
                    LogoTile(
                        logo = logo,
                        isSelected = logo.name == selected.name,
                        onClick = {
                            if (logo.name != selected.name) {
                                runCatching { applyAppLogo(context, logo) }
                                    .onSuccess {
                                        onSelect(logo.name)
                                        Toast.makeText(
                                            context,
                                            "${logo.name} icon applied. Your launcher may take a moment to refresh.",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                    .onFailure {
                                        Toast.makeText(context, "Could not change the icon", Toast.LENGTH_SHORT).show()
                                    }
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun LogoTile(logo: AppLogo, isSelected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(96.dp)
            .clip(shape)
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp)
    ) {
        Surface(
            shape = shape,
            color = androidx.compose.ui.graphics.Color.Transparent,
            border = if (isSelected) BorderStroke(2.5.dp, MaterialTheme.colorScheme.primary)
            else BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)),
            modifier = Modifier.size(80.dp)
        ) {
            Image(
                painter = painterResource(logo.preview),
                contentDescription = "${logo.name} app icon",
                modifier = Modifier
                    .padding(4.dp)
                    .clip(RoundedCornerShape(18.dp))
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = logo.name,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold
            ),
            color = if (isSelected) MaterialTheme.colorScheme.primary else Mx.ink,
            maxLines = 1,
            textAlign = TextAlign.Center, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
        )
        Text(
            text = logo.tagline,
            style = MaterialTheme.typography.labelSmall,
            color = Mx.mist,
            maxLines = 1,
            textAlign = TextAlign.Center, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
        )
    }
}
