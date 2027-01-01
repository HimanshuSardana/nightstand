package com.nightstand.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items as lazyItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.nightstand.app.data.LibraryLayout

@Composable
private fun skeletonAlpha(): Float {
    if (rememberReducedMotion()) return 0.75f
    val transition = rememberInfiniteTransition(label = "skeletonPulse")
    val alpha by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(850, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "skeletonAlpha",
    )
    return alpha
}

@Composable
private fun SkeletonBox(modifier: Modifier = Modifier, alpha: Float) {
    Box(
        modifier = modifier.background(
            MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = alpha),
            ereaderAwareShape(RoundedCornerShape(8.dp)),
        ),
    )
}

@Composable
fun BooksSkeleton(layout: LibraryLayout) {
    val alpha = skeletonAlpha()
    if (layout == LibraryLayout.List) {
      Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            userScrollEnabled = false,
            modifier = Modifier.responsiveListWidth().clearAndSetSemantics { contentDescription = "Loading" },
        ) {
            lazyItems((0 until 8).toList()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                ) {
                    SkeletonBox(Modifier.width(52.dp).aspectRatio(2f / 3f), alpha)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        SkeletonBox(Modifier.fillMaxWidth(0.8f).height(14.dp), alpha)
                        Spacer(Modifier.height(6.dp))
                        SkeletonBox(Modifier.fillMaxWidth(0.45f).height(11.dp), alpha)
                        Spacer(Modifier.height(10.dp))
                        SkeletonBox(Modifier.fillMaxWidth().height(3.dp), alpha)
                    }
                }
            }
        }
      }
    } else {
        LazyVerticalGrid(
            columns = GridCells.Fixed(responsiveGridColumns()),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            userScrollEnabled = false,
            modifier = Modifier.fillMaxSize().clearAndSetSemantics { contentDescription = "Loading" },
        ) {
            items((0 until 9).toList()) {
                Column {
                    SkeletonBox(
                        Modifier.fillMaxWidth().aspectRatio(2f / 3f),
                        alpha,
                    )
                    Spacer(Modifier.height(6.dp))
                    SkeletonBox(Modifier.fillMaxWidth(0.9f).height(12.dp), alpha)
                    Spacer(Modifier.height(4.dp))
                    SkeletonBox(Modifier.fillMaxWidth(0.55f).height(10.dp), alpha)
                    Spacer(Modifier.height(6.dp))
                    SkeletonBox(Modifier.fillMaxWidth(0.7f).height(3.dp), alpha)
                }
            }
        }
    }
}

@Composable
fun RssPostsSkeleton() {
    val alpha = skeletonAlpha()
    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        userScrollEnabled = false,
        modifier = Modifier.fillMaxSize().clearAndSetSemantics { contentDescription = "Loading" },
    ) {
        lazyItems((0 until 8).toList()) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
            ) {
                SkeletonBox(Modifier.fillMaxWidth(0.88f).height(14.dp), alpha)
                Spacer(Modifier.height(6.dp))
                SkeletonBox(Modifier.fillMaxWidth(0.6f).height(14.dp), alpha)
                Spacer(Modifier.height(6.dp))
                SkeletonBox(Modifier.fillMaxWidth(0.42f).height(10.dp), alpha)
                Spacer(Modifier.height(10.dp))
                SkeletonBox(Modifier.fillMaxWidth().height(11.dp), alpha)
                Spacer(Modifier.height(6.dp))
                SkeletonBox(Modifier.fillMaxWidth().height(11.dp), alpha)
                Spacer(Modifier.height(6.dp))
                SkeletonBox(Modifier.fillMaxWidth(0.65f).height(11.dp), alpha)
            }
        }
    }
}

@Composable
fun MangaSkeleton(layout: LibraryLayout) {
    val alpha = skeletonAlpha()
    if (layout == LibraryLayout.List) {
      Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            userScrollEnabled = false,
            modifier = Modifier.responsiveListWidth().clearAndSetSemantics { contentDescription = "Loading" },
        ) {
            lazyItems((0 until 8).toList()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                ) {
                    SkeletonBox(Modifier.width(52.dp).aspectRatio(2f / 3f), alpha)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        SkeletonBox(Modifier.fillMaxWidth(0.8f).height(14.dp), alpha)
                        Spacer(Modifier.height(6.dp))
                        SkeletonBox(Modifier.fillMaxWidth(0.45f).height(11.dp), alpha)
                    }
                }
            }
        }
      }
    } else {
        LazyVerticalGrid(
            columns = GridCells.Fixed(responsiveGridColumns()),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            userScrollEnabled = false,
            modifier = Modifier.fillMaxSize().clearAndSetSemantics { contentDescription = "Loading" },
        ) {
            items((0 until 12).toList()) {
                Column {
                    SkeletonBox(
                        Modifier.fillMaxWidth().aspectRatio(2f / 3f),
                        alpha,
                    )
                    Spacer(Modifier.height(6.dp))
                    SkeletonBox(Modifier.fillMaxWidth(0.9f).height(12.dp), alpha)
                    Spacer(Modifier.height(4.dp))
                    SkeletonBox(Modifier.fillMaxWidth(0.55f).height(10.dp), alpha)
                }
            }
        }
    }
}
