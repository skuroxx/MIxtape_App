package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.example.ui.theme.Mx
import com.example.ui.theme.MxShape
import com.example.ui.theme.MxType
import kotlinx.coroutines.delay

/**
 * A centred popup that fades and scales in, and fades and scales out again when [visible] turns false.
 *
 * A plain `Dialog` loses its window the moment it leaves composition, so there is nothing left to animate. This one
 * stays composed until the exit animation has finished. The dim behind it is drawn here (and the system dim turned
 * off) so it fades together with the card instead of vanishing at once. Timings come from [MxMotion]: 280 ms in, 150 ms out.
 */
@Composable
fun AnimatedPopup(
    visible: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    dismissable: Boolean = true,
    content: @Composable () -> Unit
) {
    val state = remember { MutableTransitionState(false) }
    state.targetState = visible
    if (!state.currentState && !state.targetState) return

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            dismissOnBackPress = dismissable,
            dismissOnClickOutside = false,       // handled below, so the tap lands on our own scrim
            usePlatformDefaultWidth = false
        )
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.setDimAmount(0f) }

        AnimatedVisibility(
            visibleState = state,
            enter = EnterTransition.None,
            exit = ExitTransition.None
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        enabled = dismissable,
                        onClick = onDismissRequest
                    ),
                contentAlignment = Alignment.Center
            ) {
                // the dim: its own fade, so it does not pop in or out with the window
                Box(
                    Modifier
                        .fillMaxSize()
                        .animateEnterExit(
                            enter = fadeIn(MxMotion.screen()),
                            exit = fadeOut(MxMotion.small())
                        )
                        .background(Color.Black.copy(alpha = 0.6f))
                )
                // the card stays clear of the status bar, the navigation bar and the keyboard; the dim above does not
                Box(
                    modifier = modifier
                        .systemBarsPadding()
                        .imePadding()
                        .animateEnterExit(
                            enter = fadeIn(MxMotion.screen()) +
                                scaleIn(tween(MxMotion.SCREEN_MS, easing = FastOutSlowInEasing), initialScale = 0.9f) +
                                slideInVertically(tween(MxMotion.SCREEN_MS, easing = FastOutSlowInEasing)) { it / 14 },
                            exit = fadeOut(MxMotion.small()) +
                                scaleOut(tween(MxMotion.SMALL_MS, easing = FastOutSlowInEasing), targetScale = 0.94f)
                        )
                        .padding(horizontal = 24.dp)
                        // taps on the card itself must not reach the scrim and close it
                        .pointerInput(Unit) { detectTapGestures { } }
                ) {
                    content()
                }
            }
        }
    }
}

/** What the person typed, tidied: trimmed, and null when nothing is left (so the caller keeps what it had). */
internal fun cleanName(raw: String): String? = raw.trim().takeIf { it.isNotEmpty() }

private const val MAX_NAME_LENGTH = 30

/**
 * The "what should we call you?" card, used for the first-run question and for editing the name in Settings.
 * [initialName] fills the field each time the popup opens; Done on the keyboard confirms.
 */
@Composable
fun NamePopup(
    visible: Boolean,
    title: String,
    message: String?,
    initialName: String,
    confirmLabel: String,
    dismissLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    fieldTag: String = "name_field"
) {
    var text by remember { mutableStateOf(initialName) }
    val focus = remember { FocusRequester() }
    // refill on every opening; the text stays put while the popup animates out
    LaunchedEffect(visible) {
        if (visible) {
            text = initialName
            delay(MxMotion.SCREEN_MS.toLong())   // let the card settle before the keyboard comes up
            runCatching { focus.requestFocus() }
        }
    }
    val canConfirm = cleanName(text) != null

    AnimatedPopup(visible = visible, onDismissRequest = onDismiss, modifier = modifier) {
        Column(
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerHigh, androidx.compose.foundation.shape.RoundedCornerShape(28.dp))
                .padding(24.dp)
        ) {
            Text(text = title, style = androidx.compose.material3.MaterialTheme.typography.headlineSmall, color = Mx.ink)
            if (message != null) {
                Spacer(Modifier.height(6.dp))
                Text(text = message, style = MxType.secondary, color = Mx.mist)
            }
            Spacer(Modifier.height(20.dp))
            OutlinedTextField(
                value = text,
                onValueChange = { if (it.length <= MAX_NAME_LENGTH) text = it },
                label = { Text("Name") },
                singleLine = true,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { cleanName(text)?.let(onConfirm) }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Mx.ink,
                    unfocusedTextColor = Mx.ink,
                    unfocusedBorderColor = Mx.fog,
                    unfocusedLabelColor = Mx.mist
                ),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag(fieldTag)
            )
            Spacer(Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) { Text(dismissLabel, color = Mx.mist) }
                Spacer(Modifier.padding(horizontal = 4.dp))
                Button(
                    onClick = { cleanName(text)?.let(onConfirm) },
                    enabled = canConfirm,
                    shape = MxShape.pill,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) { Text(confirmLabel) }
            }
        }
    }
}
