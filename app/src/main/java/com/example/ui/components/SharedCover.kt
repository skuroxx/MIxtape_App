@file:OptIn(ExperimentalSharedTransitionApi::class)

package com.example.ui.components

import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed

/**
 * Cover-art shared element transition: tapping an album / playlist / artist card morphs its artwork into the detail
 * page header (and back on return), so the user keeps their spatial context.
 *
 * Only the tapped card carries the shared modifier ("armed"), so lists pay nothing while scrolling.
 * Flip [ENABLED] to false to switch the whole effect off.
 */
object SharedCover {
    const val ENABLED = true

    /** Key of the card that was just tapped; the detail header uses the same key. */
    var armedKey by mutableStateOf<String?>(null)

    private var counter = 0
    fun newKey(id: String): String = "cover/$id/${counter++}"
}

val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }
val LocalNavAnimatedScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

/** Wraps the NavHost so screens can share elements across destinations. */
@Composable
fun SharedCoverHost(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    SharedTransitionLayout(modifier = modifier) {
        CompositionLocalProvider(LocalSharedTransitionScope provides this) { content() }
    }
}

/** Call at the top of each NavHost destination that takes part in the transition. */
@Composable
fun AnimatedContentScope.ProvideNavScope(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalNavAnimatedScope provides this) { content() }
}

/** Marks this element as the shared cover [key]. A no-op outside a NavHost destination or when disabled. */
fun Modifier.sharedCover(key: String): Modifier = composed {
    val shared = LocalSharedTransitionScope.current
    val visibility = LocalNavAnimatedScope.current
    if (!SharedCover.ENABLED || shared == null || visibility == null) {
        this
    } else {
        with(shared) {
            this@composed.sharedElement(
                sharedContentState = rememberSharedContentState(key = key),
                animatedVisibilityScope = visibility
            )
        }
    }
}
