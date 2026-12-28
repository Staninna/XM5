// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import io.github.staninna.xm5.R
import kotlinx.coroutines.delay

/** Headphones on a big shape that turns into the next one now and then. It stands still when Android's animations are off. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HeadphonesShape(modifier: Modifier = Modifier, size: Dp = 176.dp) {
    val morphs = remember { SHAPES.indices.map { Morph(SHAPES[it], SHAPES[(it + 1) % SHAPES.size]) } }
    var at by remember { mutableIntStateOf(0) }
    val progress = remember { Animatable(0f) }
    val spring = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    LaunchedEffect(Unit) {
        if (coroutineContext[MotionDurationScale]?.scaleFactor == 0f) return@LaunchedEffect
        while (true) {
            delay(REST_MS)
            progress.animateTo(1f, spring)
            at = (at + 1) % morphs.size
            progress.snapTo(0f)
        }
    }
    val color = MaterialTheme.colorScheme.primary
    val path = remember { Path() }
    Box(
        modifier.size(size).drawBehind {
            // The shape's corners spring past their end a little, which is the bounce.
            morphs[at].toPath(progress.value, path)
            rotate((at + progress.value) * TURN) {
                scale(this.size.width, this.size.height, pivot = androidx.compose.ui.geometry.Offset.Zero) { drawPath(path, color) }
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.ic_headphones), null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(size / 2))
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val SHAPES = listOf(MaterialShapes.Cookie9Sided, MaterialShapes.Clover8Leaf, MaterialShapes.Cookie7Sided, MaterialShapes.Sunny, MaterialShapes.Cookie12Sided)
private const val REST_MS = 1_400L

/** Degrees the shape turns with each change. */
private const val TURN = 24f
