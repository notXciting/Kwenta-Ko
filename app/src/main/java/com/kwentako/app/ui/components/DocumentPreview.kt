@file:OptIn(ExperimentalMaterial3Api::class)

package com.kwentako.app.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.mutableStateOf
import com.kwentako.app.R

/**
 * Full-screen preview of a receipt or report, page by page, before sharing. Nothing is saved until
 * the owner taps one of the [actions]. Zoom buttons make small print readable.
 *
 * Shown while [pages] is not null: it slides up over the current screen, and Back or the X closes it.
 * It is drawn in the app's own window (not a separate dialog window) so it gets the same system-bar
 * insets as every other screen: the buttons always sit above the phone's navigation bar.
 * Call it last in the screen, after its Scaffold, so it covers the whole screen.
 *
 * @param naturalWidth how wide a page should look at 1× (a receipt is narrow, a report page fills the screen)
 */
@Composable
fun DocumentPreview(
    title: String,
    pages: List<ImageBitmap>?,
    onDismiss: () -> Unit,
    naturalWidth: Dp? = null,
    actions: @Composable RowScope.() -> Unit,
) {
    // Keep the last pages while the sheet slides away after closing.
    var shown by remember { mutableStateOf(pages) }
    if (pages != null) shown = pages
    BackHandler(enabled = pages != null, onBack = onDismiss)
    AnimatedVisibility(
        visible = pages != null,
        enter = slideInVertically(spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow)) { it / 3 } + fadeIn(tween(Motion.SHORT + 50)),
        exit = slideOutVertically(tween(Motion.MEDIUM - 50, easing = Motion.Accelerate)) { it / 3 } + fadeOut(tween(Motion.SHORT + 50)),
    ) {
        PreviewSheet(title, shown.orEmpty(), onDismiss, naturalWidth, actions)
    }
}

@Composable
private fun PreviewSheet(
    title: String,
    pages: List<ImageBitmap>,
    onDismiss: () -> Unit,
    naturalWidth: Dp?,
    actions: @Composable RowScope.() -> Unit,
) {
    var zoom by remember { mutableFloatStateOf(1f) }
    val pageZoom by animateFloatAsState(zoom, spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow), label = "zoom")
    run {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(title, style = MaterialTheme.typography.titleLarge) },
                    navigationIcon = { IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, stringResource(R.string.action_close)) } },
                    actions = {
                        IconButton(onClick = { zoom = (zoom - 0.5f).coerceAtLeast(1f) }, enabled = zoom > 1f) {
                            Icon(Icons.Default.ZoomOut, stringResource(R.string.action_zoom_out))
                        }
                        IconButton(onClick = { zoom = (zoom + 0.5f).coerceAtMost(3f) }, enabled = zoom < 3f) {
                            Icon(Icons.Default.ZoomIn, stringResource(R.string.action_zoom_in))
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                )
            },
            bottomBar = {
                Surface(tonalElevation = 3.dp, shadowElevation = 8.dp) {
                    Row(
                        Modifier.fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        content = actions,
                    )
                }
            },
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxSize(),
        ) { padding ->
            BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
                val screenWidth = maxWidth
                val base = (naturalWidth ?: screenWidth - 32.dp).coerceAtMost(screenWidth - 32.dp)
                val pageWidth = base * pageZoom
                Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
                    LazyColumn(
                        Modifier.width(maxOf(pageWidth + 32.dp, screenWidth)),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        itemsIndexed(pages) { i, page ->
                            Image(
                                bitmap = page,
                                contentDescription = stringResource(R.string.preview_page, i + 1, pages.size),
                                contentScale = ContentScale.FillWidth,
                                modifier = Modifier.width(pageWidth)
                                    .shadow(4.dp, RoundedCornerShape(8.dp))
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(androidx.compose.ui.graphics.Color.White),
                            )
                        }
                    }
                }
            }
        }
    }
}
