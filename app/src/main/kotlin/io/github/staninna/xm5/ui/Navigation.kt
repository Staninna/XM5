// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch

/** The pages behind home, each with the page it goes back to. */
enum class Page(val parent: Page?) {
    HOME(null), EQ(HOME), DEVICES(HOME), SETTINGS(HOME), LOG(SETTINGS);

    val depth: Int get() = generateSequence(parent) { it.parent }.count()
}

/**
 * Shows one page at a time. A page slides in over the one it came from, which stays in place behind it. The back
 * gesture shows that page coming up under the finger, and each page keeps its scroll position while another covers it.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Pages(content: @Composable (Page, open: (Page) -> Unit, back: () -> Unit) -> Unit) {
    var page by rememberSaveable { mutableStateOf(Page.HOME) }
    var gesture by remember { mutableStateOf(false) }
    val seek = remember { SeekableTransitionState(page) }
    val transition = rememberTransition(seek, label = "page")
    val holder = rememberSaveableStateHolder()
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntOffset>()
    val scale = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val settle = MaterialTheme.motionScheme.fastSpatialSpec<Float>()

    PredictiveBackHandler(enabled = page.parent != null) { progress ->
        val parent = page.parent
        gesture = true
        try {
            progress.collect { if (parent != null) seek.seekTo(it.progress * GESTURE_SHARE, parent) }
            if (parent != null) page = parent
        } finally {
            gesture = false
        }
    }
    LaunchedEffect(page, gesture) {
        if (gesture) return@LaunchedEffect
        if (seek.currentState != page) {
            seek.animateTo(page)
        } else if (seek.targetState != page) {
            // Let go before the end: the page comes back from where the finger left it.
            animate(seek.fraction, 0f, animationSpec = settle) { value, _ ->
                launch { if (value > 0f) seek.seekTo(value.coerceAtMost(1f)) else seek.snapTo(page) }
            }
        }
    }
    transition.AnimatedContent(
        // Shows around the page behind, which is a little smaller while another slides over it.
        modifier = Modifier.background(MaterialTheme.colorScheme.surface),
        transitionSpec = {
            val deeper = targetState.depth > initialState.depth
            if (deeper) {
                slideIntoContainer(SlideDirection.Start, spatial) togetherWith (fadeOut(effects, targetAlpha = BEHIND_ALPHA) + scaleOut(scale, BEHIND_SCALE))
            } else {
                (fadeIn(effects, initialAlpha = BEHIND_ALPHA) + scaleIn(scale, BEHIND_SCALE)) togetherWith slideOutOfContainer(SlideDirection.End, spatial)
            }.apply { targetContentZIndex = targetState.depth.toFloat() }
        },
    ) { p ->
        holder.SaveableStateProvider(p) {
            content(p, { page = it }, { p.parent?.let { page = it } })
        }
    }
}

/** How far the finger takes the page; the rest of the way it goes by itself. */
private const val GESTURE_SHARE = 0.6f
private const val BEHIND_SCALE = 0.94f
private const val BEHIND_ALPHA = 0.5f
