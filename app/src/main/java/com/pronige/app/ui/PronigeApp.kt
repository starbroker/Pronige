package com.pronige.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pronige.app.PronigeViewModel
import com.pronige.app.ui.components.LiquidBackground
import com.pronige.app.ui.screens.AppsScreen
import com.pronige.app.ui.screens.HomeScreen
import com.pronige.app.ui.screens.SetupScreen
import kotlin.math.roundToInt

@Composable
fun PronigeApp(vm: PronigeViewModel = viewModel()) {
    var tab by rememberSaveable { mutableStateOf(0) }

    Box(Modifier.fillMaxSize()) {
        LiquidBackground()
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            when (tab) {
                0 -> HomeScreen(vm, onGoToSetup = { tab = 2 })
                1 -> AppsScreen(vm)
                2 -> SetupScreen(vm)
            }
        }
        GlassTabBar(
            selected = tab,
            onSelect = { tab = it },
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}

/**
 * Frosted iOS-style dock. A glass pill slides behind the active card with a
 * spring animation — the classic iOS tab-bar treatment, monochrome edition.
 */
@Composable
fun GlassTabBar(selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val items = listOf(
        Triple(Icons.Rounded.Shield, "Sentinel", 0),
        Triple(Icons.Rounded.Apps, "Apps", 1),
        Triple(Icons.Rounded.Settings, "Setup", 2)
    )
    Box(
        modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 24.dp, end = 24.dp, bottom = 14.dp)
    ) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(64.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(Brush.verticalGradient(listOf(Color(0x1FFFFFFF), Color(0x0AFFFFFF))))
                .border(
                    1.dp,
                    Brush.verticalGradient(listOf(Color(0x40FFFFFF), Color(0x16FFFFFF))),
                    RoundedCornerShape(28.dp)
                )
                .padding(vertical = 8.dp)
        ) {
            val slotWidth = maxWidth / items.size
            val pillWidth = (slotWidth - 24.dp).coerceAtLeast(48.dp)
            val density = LocalDensity.current

            // The pill's resting x for the selected tab, sliding like iOS.
            val pillOffsetPx by animateFloatAsState(
                targetValue = with(density) { (slotWidth * selected + 12.dp).toPx() },
                animationSpec = spring(dampingRatio = 0.8f, stiffness = 380f),
                label = "dockPillOffset"
            )

            // Sliding glass pill behind the active card.
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .offset { IntOffset(pillOffsetPx.roundToInt(), 0) }
                    .width(pillWidth)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        Brush.verticalGradient(listOf(Color(0x3DFFFFFF), Color(0x14FFFFFF)))
                    )
                    .border(
                        1.dp,
                        Brush.verticalGradient(listOf(Color(0x8CFFFFFF), Color(0x2EFFFFFF))),
                        RoundedCornerShape(20.dp)
                    )
            ) {
                // Specular highlight along the pill's top edge.
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color.Transparent, Color(0x73FFFFFF), Color.Transparent)
                            )
                        )
                )
            }

            Row(Modifier.fillMaxWidth()) {
                items.forEach { (icon, label, idx) ->
                    val active = selected == idx
                    val iconScale by animateFloatAsState(
                        targetValue = if (active) 1.12f else 1f,
                        animationSpec = spring(dampingRatio = 0.55f, stiffness = 500f),
                        label = "dockIconScale"
                    )
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { onSelect(idx) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            icon,
                            null,
                            tint = if (active) Color.White else Color(0x73FFFFFF),
                            modifier = Modifier
                                .size(22.dp)
                                .graphicsLayer {
                                    scaleX = iconScale
                                    scaleY = iconScale
                                }
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            label,
                            fontSize = 10.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) Color.White else Color(0x73FFFFFF)
                        )
                    }
                }
            }
        }
    }
}
