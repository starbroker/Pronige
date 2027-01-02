package com.pronige.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pronige.app.PronigeViewModel
import com.pronige.app.ui.components.GlassButton
import com.pronige.app.ui.components.GlassCard
import com.pronige.app.ui.components.GlassSwitch
import com.pronige.app.ui.components.SectionHeader
import com.pronige.app.ui.components.StatusDot

@Composable
fun HomeScreen(vm: PronigeViewModel, onGoToSetup: () -> Unit) {
    val armed by vm.armed.collectAsState()
    val guarded by vm.guarded.collectAsState()
    val gatedCount by vm.gatedCount.collectAsState()
    val recent by vm.recent.collectAsState()
    val events by vm.events.collectAsState()
    val setup by vm.setup.collectAsState()
    val pausedUntil by vm.pausedUntil.collectAsState()
    // Refresh "resumes in N min" even while nothing else changes (StateFlow
    // dedupes equal values, so the tick alone may not recompose this screen).
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(15_000)
            nowMs = System.currentTimeMillis()
        }
    }
    val pausedMs = pausedUntil - nowMs
    val paused = armed && pausedMs > 0

    LazyColumn(
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 130.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(Modifier.padding(top = 12.dp)) {
                Text(
                    "pronige",
                    color = Color.White,
                    fontSize = 40.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.8).sp
                )
                Text(
                    "permissions live only while apps run or stay in your recents",
                    color = Color(0x73FFFFFF),
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 2.dp)
                )
                val excludedCount = guarded.count { vm.isExcluded(it) }
                if (excludedCount > 0) {
                    Text(
                        "$excludedCount excluded app(s) keep permissions in the background",
                        color = Color(0x73FFFFFF),
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }

        item {
            GlassCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(Color(0x1FFFFFFF)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Shield, null, tint = Color.White, modifier = Modifier.size(24.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Sentinel", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            when {
                                !armed -> "Idle — gate is off"
                                paused -> "Paused — gating resumes in ${pausedMs / 60_000L + 1} min (restores still work)"
                                guarded.isEmpty() -> "Armed — guard some apps in the Apps tab"
                                else -> "Armed — watching ${guarded.size} app(s), $gatedCount permission(s) gated"
                            },
                            color = if (armed) Color.White else Color(0x8CFFFFFF),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                    GlassSwitch(checked = armed, onCheckedChange = { vm.setArmed(it) })
                }
                if (armed && (paused || guarded.isNotEmpty())) {
                    Spacer(Modifier.height(12.dp))
                    if (paused) {
                        GlassButton("Resume now", filled = true, onClick = { vm.resume() })
                    } else {
                        GlassButton("Pause 30 min", onClick = { vm.pause30() })
                    }
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatCard("Guarded", guarded.size.toString(), Modifier.weight(1f))
                StatCard("Gated", gatedCount.toString(), Modifier.weight(1f))
                StatCard("Active now", recent.size.toString(), Modifier.weight(1f))
            }
        }

        item {
            GlassCard(corner = 22.dp, padding = 14.dp) {
                Text(
                    "GATE ENGINE",
                    color = Color(0x73FFFFFF),
                    fontSize = 11.sp,
                    letterSpacing = 2.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(10.dp))
                EngineRow("Usage access", setup.usageAccess)
                EngineRow("Accessibility gate", setup.accessibility)
                EngineRow("Root mode", setup.root || vm.activeMode() == "root")
                Spacer(Modifier.height(12.dp))
                GlassButton("Open Setup", Modifier.align(Alignment.CenterHorizontally), filled = true, onClick = onGoToSetup)
            }
        }

        item {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Activity", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                if (events.isNotEmpty()) {
                    GlassButton("Clear", onClick = { vm.clearEvents() })
                }
            }
        }

        if (events.isEmpty()) {
            item {
                GlassCard(corner = 22.dp, padding = 16.dp) {
                    Text(
                        "No activity yet. Arm the sentinel, guard a few apps, then close them — you will see the gate working here.",
                        color = Color(0x73FFFFFF),
                        fontSize = 13.sp
                    )
                }
            }
        } else {
            items(events.size) { i ->
                val e = events[i]
                GlassCard(corner = 20.dp, padding = 14.dp) {
                    Row {
                        Text(
                            e.time,
                            color = Color(0x59FFFFFF),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            e.message,
                            color = Color(0xD9FFFFFF),
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    GlassCard(modifier = modifier, corner = 22.dp, padding = 16.dp) {
        Text(value, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
        Text(label, color = Color(0x73FFFFFF), fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun EngineRow(label: String, ok: Boolean) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        StatusDot(ok)
        Spacer(Modifier.width(10.dp))
        Text(label, color = Color(0xD9FFFFFF), fontSize = 14.sp, modifier = Modifier.weight(1f))
        Text(
            if (ok) "OK" else "Missing",
            color = if (ok) Color.White else Color(0x73FFFFFF),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium
        )
    }
}
