package com.pronige.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pronige.app.PronigeViewModel
import com.pronige.app.data.UsageTracker
import com.pronige.app.ui.components.GlassButton
import com.pronige.app.ui.components.GlassCard
import com.pronige.app.ui.components.GlassChip
import com.pronige.app.ui.components.GlassSwitch
import com.pronige.app.ui.components.SectionHeader
import com.pronige.app.ui.components.StatusDot

@Composable
fun SetupScreen(vm: PronigeViewModel) {
    val ctx = LocalContext.current
    val setup by vm.setup.collectAsState()
    val useRoot by vm.useRoot.collectAsState()
    val interval by vm.interval.collectAsState()
    val window by vm.window.collectAsState()

    LazyColumn(
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 130.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Column(Modifier.padding(top = 12.dp)) {
                Text("Setup", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp)
                Text("two switches and pronige does the rest", color = Color(0x73FFFFFF), fontSize = 12.sp)
            }
        }

        item { SectionHeader("GATE ENGINE") }

        item {
            EngineCard(
                title = "Usage access",
                description = "Lets pronige see which apps are running or were used recently. Required.",
                ok = setup.usageAccess,
                action = "Open",
                onAction = { UsageTracker.openUsageAccessSettings(ctx) }
            )
        }

        item {
            EngineCard(
                title = "Accessibility gate",
                description = "Lets pronige flip the permission switches in Settings for you. Required without root.",
                ok = setup.accessibility,
                action = "Open",
                onAction = {
                    runCatching {
                        ctx.startActivity(
                            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
            )
        }

        item {
            GlassCard(corner = 22.dp, padding = 16.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Root mode", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            if (setup.root) "Instant gating via pm grant/revoke — most reliable."
                            else "No root detected. The accessibility gate handles it instead.",
                            color = Color(0x73FFFFFF),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                    GlassSwitch(checked = useRoot, onCheckedChange = { vm.setUseRoot(it) })
                }
            }
        }

        item {
            GlassCard(corner = 22.dp, padding = 16.dp) {
                Text("Battery exemption", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "Keeps the sentinel alive on aggressive ROMs. Optional.",
                    color = Color(0x73FFFFFF), fontSize = 12.sp,
                    modifier = Modifier.padding(top = 2.dp)
                )
                Spacer(Modifier.height(12.dp))
                GlassButton("Ignore battery optimizations") {
                    runCatching {
                        ctx.startActivity(
                            Intent(
                                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:${ctx.packageName}")
                            )
                        )
                    }
                }
            }
        }

        item { SectionHeader("TUNING") }

        item {
            GlassCard(corner = 22.dp, padding = 16.dp) {
                Text("Check every", color = Color(0xD9FFFFFF), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassChip("5s", interval == 5) { vm.setInterval(5) }
                    GlassChip("15s", interval == 15) { vm.setInterval(15) }
                    GlassChip("30s", interval == 30) { vm.setInterval(30) }
                    GlassChip("60s", interval == 60) { vm.setInterval(60) }
                }
                Text(
                    "How often the sentinel re-checks which apps are closed.",
                    color = Color(0x59FFFFFF), fontSize = 11.sp,
                    modifier = Modifier.padding(top = 10.dp)
                )
            }
        }

        item {
            GlassCard(corner = 22.dp, padding = 16.dp) {
                Text("Recents window", color = Color(0xD9FFFFFF), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassChip("5 min", window == 5) { vm.setWindow(5) }
                    GlassChip("15 min", window == 15) { vm.setWindow(15) }
                    GlassChip("60 min", window == 60) { vm.setWindow(60) }
                }
                Text(
                    "Android hides the real recents list, so 'in recents' means 'used within this window'.",
                    color = Color(0x59FFFFFF), fontSize = 11.sp,
                    modifier = Modifier.padding(top = 10.dp)
                )
            }
        }

        item { SectionHeader("ACTIVITY LOG") }

        item {
            GlassCard(corner = 22.dp, padding = 16.dp) {
                val events by vm.events.collectAsState()
                Text("Activity log", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "Every gate, restore and safety refusal, newest first. Stored only on this device.",
                    color = Color(0x73FFFFFF), fontSize = 12.sp,
                    modifier = Modifier.padding(top = 2.dp)
                )
                Spacer(Modifier.height(12.dp))
                if (events.isEmpty()) {
                    Text(
                        "Log is empty — arm the sentinel and guard a few apps.",
                        color = Color(0x59FFFFFF), fontSize = 13.sp
                    )
                } else {
                    events.take(5).forEach { e ->
                        Row(Modifier.padding(vertical = 5.dp)) {
                            Text(
                                e.time,
                                color = Color(0x59FFFFFF),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                e.message,
                                color = Color(0xD9FFFFFF),
                                fontSize = 13.sp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    if (events.size > 5) {
                        Text(
                            "${events.size - 5} older entries on the Home tab",
                            color = Color(0x59FFFFFF), fontSize = 11.sp,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    GlassButton("Clear log") { vm.clearEvents() }
                }
            }
        }

        item { SectionHeader("ABOUT") }

        item {
            GlassCard(corner = 22.dp, padding = 16.dp) {
                val ctx = LocalContext.current
                val version = remember {
                    runCatching {
                        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName
                    }.getOrNull() ?: ""
                }
                Text("pronige $version", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Liquid glass privacy gate by himank.J.\n\n" +
                        "MIT licensed, source on GitHub.\n\n" +
                        "pronige has no INTERNET permission — it cannot send anything anywhere, ever.\n\n" +
                        "Use at your own risk; verify gating on your ROM.",
                    color = Color(0x8CFFFFFF), fontSize = 12.sp, lineHeight = 18.sp
                )
            }
        }
    }
}

@Composable
private fun EngineCard(
    title: String,
    description: String,
    ok: Boolean,
    action: String,
    onAction: () -> Unit
) {
    GlassCard(corner = 22.dp, padding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(ok)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        title,
                        color = if (ok) Color.White else Color(0xB3FFFFFF),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    description,
                    color = Color(0x73FFFFFF),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        GlassButton(if (ok) "Reopen" else action, onClick = onAction)
    }
}
