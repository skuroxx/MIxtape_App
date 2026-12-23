package com.example.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * "Take me to that exact setting": settings search stores the title it wants, the page opens, scrolls until a row with
 * that title is on screen, and the row flashes. Rows report themselves here while they are composed; pages opt in with
 * [SettingsFocusEffect]. If a page has no row with that title the page simply opens at the top.
 */
object SettingsFocus {
    private val _target = MutableStateFlow<String?>(null)
    val target: StateFlow<String?> = _target.asStateFlow()

    private val _highlight = MutableStateFlow<String?>(null)
    val highlight: StateFlow<String?> = _highlight.asStateFlow()

    /** Titles of the rows that are composed right now. */
    internal val composed: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Lets the page scroll a composed row fully into view (works for LazyColumn and scrolling Column pages). */
    @OptIn(ExperimentalFoundationApi::class)
    internal val requesters = ConcurrentHashMap<String, BringIntoViewRequester>()

    fun request(title: String) { _target.value = title }
    internal fun consume() { _target.value = null }
    internal fun flash(title: String) { _highlight.value = title }
    internal fun stopFlash() { _highlight.value = null }
}

/**
 * Makes anything that is not a [SettingRow] (a feature card, a button, a section header) a search destination: it
 * registers [title], can be scrolled to and flashes like a row does.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.settingAnchor(title: String): Modifier {
    val requester = remember { BringIntoViewRequester() }
    DisposableEffect(title) {
        SettingsFocus.composed.add(title)
        SettingsFocus.requesters[title] = requester
        onDispose { SettingsFocus.composed.remove(title); SettingsFocus.requesters.remove(title) }
    }
    val highlight by SettingsFocus.highlight.collectAsState()
    val flash by animateColorAsState(
        if (highlight == title) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f) else Color.Transparent,
        tween(350),
        label = "anchorFlash"
    )
    return bringIntoViewRequester(requester).drawWithContent {
        drawContent()
        drawRoundRect(flash, cornerRadius = CornerRadius(16.dp.toPx()))
    }
}

/**
 * Put this on the page. For a LazyColumn pass its [state] (the same one the LazyColumn uses); for a plain scrolling
 * Column pass null.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SettingsFocusEffect(state: LazyListState?) {
    val target by SettingsFocus.target.collectAsState()
    LaunchedEffect(target) {
        val wanted = target ?: return@LaunchedEffect
        withFrameNanos { }                      // let the first rows register themselves
        if (state != null && wanted !in SettingsFocus.composed) {
            // Walk the list a page at a time until the row shows up (rows off screen are not composed).
            val count = state.layoutInfo.totalItemsCount
            var index = 0
            while (index < count && wanted !in SettingsFocus.composed) {
                state.scrollToItem(index)
                withFrameNanos { }
                withFrameNanos { }
                index += (state.layoutInfo.visibleItemsInfo.size - 1).coerceAtLeast(1)
            }
        }
        if (wanted in SettingsFocus.composed) {
            // Ask for room below the row too, so it does not land at the very bottom under the floating mini player
            runCatching { SettingsFocus.requesters[wanted]?.bringIntoView(Rect(0f, 0f, 1f, 700f)) }
            SettingsFocus.flash(wanted)
            delay(2000)
            SettingsFocus.stopFlash()
        }
        SettingsFocus.consume()
    }
}
