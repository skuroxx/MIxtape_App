package com.example.ui

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.ui.unit.IntOffset
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute

/**
 * Screen transitions (spring physics & smooth depth scaling):
 *  - tab <-> tab: directional slide + fade-through (direction follows the bottom bar order)
 *  - tab -> album / playlist / artist page: subtle depth zoom + fade for shared-cover fluidity
 *  - sub-screens (settings, stats...): smooth spring slide + fade, mirrored on back
 */
internal object NavTransitions {
    private val appleCurve = androidx.compose.animation.core.CubicBezierEasing(0.32f, 0.72f, 0f, 1f)
    private val slideSpring = spring<IntOffset>(
        dampingRatio = 0.92f,
        stiffness = Spring.StiffnessMedium,
        visibilityThreshold = IntOffset.VisibilityThreshold
    )

    private fun NavDestination?.isTab(): Boolean = this != null &&
        (hasRoute<DiscoverRoute>() || hasRoute<LibraryRoute>() || hasRoute<SearchRoute>() || hasRoute<CreateRoute>())

    /** Position of a tab in the bottom bar (Home, Search, Library), then the New playlist page; -1 for anything else. */
    private fun NavDestination?.tabOrder(): Int = when {
        this == null -> -1
        hasRoute<DiscoverRoute>() -> 0
        hasRoute<SearchRoute>() -> 1
        hasRoute<LibraryRoute>() -> 2
        hasRoute<CreateRoute>() -> 3
        else -> -1
    }

    /** +1 when the new tab is to the right of the old one, -1 when it is to the left. */
    private fun tabDirection(from: NavDestination?, to: NavDestination?): Int =
        if (to.tabOrder() >= from.tabOrder()) 1 else -1

    // Switching tabs: the old page leaves quickly with a short slide, the new one slides in from the side the tab
    // is on and fades up slightly after (fade-through), so pages feel like windows being swiped.
    private fun tabEnter(dir: Int): EnterTransition =
        fadeIn(tween(240, delayMillis = 70, easing = appleCurve)) +
            slideInHorizontally(tween(340, easing = appleCurve)) { dir * (it / 12) }

    private fun tabExit(dir: Int): ExitTransition =
        fadeOut(tween(110, easing = FastOutSlowInEasing)) +
            slideOutHorizontally(tween(260, easing = appleCurve)) { -dir * (it / 18) }

    private fun NavDestination?.isDetail(): Boolean = this != null && hasRoute<CollectionDetailRoute>()

    val enter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
        val from = initialState.destination
        val to = targetState.destination
        when {
            from.isTab() && to.isTab() -> tabEnter(tabDirection(from, to))
            to.isDetail() ->
                fadeIn(tween(240, easing = appleCurve)) +
                    scaleIn(tween(260, easing = appleCurve), initialScale = 0.965f)
            else ->
                slideInHorizontally(slideSpring) { it / 4 } +
                    fadeIn(tween(200, easing = appleCurve))
        }
    }

    val exit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
        val from = initialState.destination
        val to = targetState.destination
        when {
            from.isTab() && to.isTab() -> tabExit(tabDirection(from, to))
            to.isDetail() ->
                fadeOut(tween(190, easing = appleCurve)) +
                    scaleOut(tween(210, easing = appleCurve), targetScale = 0.985f)
            else ->
                slideOutHorizontally(slideSpring) { -it / 6 } +
                    fadeOut(tween(180, easing = FastOutSlowInEasing))
        }
    }

    val popEnter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
        val from = initialState.destination
        val to = targetState.destination
        when {
            from.isTab() && to.isTab() -> tabEnter(tabDirection(from, to))
            from.isDetail() ->
                fadeIn(tween(240, easing = FastOutSlowInEasing)) +
                    scaleIn(tween(260, easing = FastOutSlowInEasing), initialScale = 0.98f)
            else ->
                slideInHorizontally(slideSpring) { -it / 6 } +
                    fadeIn(tween(220, easing = FastOutSlowInEasing))
        }
    }

    val popExit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
        val from = initialState.destination
        val to = targetState.destination
        when {
            from.isTab() && to.isTab() -> tabExit(tabDirection(from, to))
            from.isDetail() ->
                fadeOut(tween(220, easing = FastOutSlowInEasing)) +
                    scaleOut(tween(220, easing = FastOutSlowInEasing), targetScale = 0.96f)
            else ->
                slideOutHorizontally(slideSpring) { it / 4 } +
                    fadeOut(tween(190, easing = FastOutSlowInEasing))
        }
    }
}
