package com.pronige.app.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import android.util.LruCache
import com.pronige.app.PronigeViewModel
import com.pronige.app.data.AppInfo
import com.pronige.app.data.AppScanner
import com.pronige.app.ui.components.GlassButton
import com.pronige.app.ui.components.GlassCard
import com.pronige.app.ui.components.GlassSwitch
import com.pronige.app.ui.components.StatusDot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun AppsScreen(vm: PronigeViewModel) {
    val apps by vm.apps.collectAsState()
    val guarded by vm.guarded.collectAsState()
    val excluded by vm.excluded.collectAsState()
    val foreground by vm.foreground.collectAsState()
    val recent by vm.recent.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 24.dp, top = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Apps", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp)
                Text(
                    "guard an app and pronige gates it when it's closed",
                    color = Color(0x73FFFFFF), fontSize = 12.sp
                )
            }
            Icon(
                Icons.Rounded.Refresh,
                null,
                tint = Color(0x8CFFFFFF),
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { vm.refreshApps() }
            )
        }

        Spacer(Modifier.height(12.dp))
        GlassSearchField(
            value = query,
            onChange = { query = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
        )
        Spacer(Modifier.height(12.dp))

        if (apps.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White)
            }
        } else {
            val filtered = apps.filter {
                query.isBlank() ||
                    it.label.contains(query, ignoreCase = true) ||
                    it.packageName.contains(query, ignoreCase = true)
            }
            LazyColumn(
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 130.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(filtered.size) { i ->
                    val app = filtered[i]
                    val running = app.packageName == foreground
                    val inRecents = recent.contains(app.packageName)
                    val isExcluded = excluded.contains(app.packageName)
                    AppRow(
                        app = app,
                        guarded = guarded.contains(app.packageName),
                        excluded = isExcluded,
                        running = running,
                        inRecents = inRecents,
                        onToggle = { vm.toggleGuard(app.packageName) },
                        onExclude = { vm.toggleExclude(app.packageName) },
                        onClick = { selected = app.packageName }
                    )
                }
            }
        }
    }

    selected?.let { pkg ->
        apps.firstOrNull { it.packageName == pkg }?.let { app ->
            AppDetailSheet(
                vm = vm,
                app = app,
                running = pkg == foreground,
                inRecents = recent.contains(pkg),
                onDismiss = { selected = null }
            )
        }
    }
}

@Composable
private fun AppRow(
    app: AppInfo,
    guarded: Boolean,
    excluded: Boolean,
    running: Boolean,
    inRecents: Boolean,
    onToggle: () -> Unit,
    onExclude: () -> Unit,
    onClick: () -> Unit
) {
    GlassCard(corner = 20.dp, padding = 12.dp) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClick
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AppIconImage(app.packageName, app.label, 42.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    app.label,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
                Text(
                    if (app.critical)
                        "System · protected from gating"
                    else
                        "${statusText(running, inRecents, guarded, excluded)} · ${app.granted.size} granted",
                    color = Color(0x73FFFFFF),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
            if (app.critical) {
                // OS-critical apps (default home/dialer/SMS, keyboard, core
                // system components) are never gateable — a static SYSTEM
                // badge instead of a switch makes that unmissable.
                SystemBadge()
            } else {
                if (guarded) {
                    // Exclude only makes sense for a guarded app: it's the
                    // "keep permissions in background" carve-out of the gate.
                    ExcludeBadge(on = excluded, onClick = onExclude)
                    Spacer(Modifier.width(10.dp))
                }
                GlassSwitch(checked = guarded, onCheckedChange = { onToggle() })
            }
        }
    }
}

/** Static marker for OS-protected apps — pronige never gates these. */
@Composable
private fun SystemBadge() {
    Box(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color(0x0DFFFFFF))
            .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(999.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            "SYSTEM",
            color = Color(0x8CFFFFFF),
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.sp
        )
    }
}

/** Small pill toggle: guarded app excluded from gating (permissions stay live). */
@Composable
private fun ExcludeBadge(on: Boolean, onClick: () -> Unit) {
    val bg = if (on) Color(0xFFFFFFFF) else Color(0x14FFFFFF)
    val fg = if (on) Color(0xFF0B0B0D) else Color(0x8CFFFFFF)
    Box(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .border(1.dp, if (on) Color.White else Color(0x24FFFFFF), RoundedCornerShape(999.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            if (on) "EXCLUDED" else "EXCLUDE",
            color = fg,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.sp
        )
    }
}

private fun statusText(running: Boolean, inRecents: Boolean, guarded: Boolean, excluded: Boolean): String = when {
    excluded -> "Excluded · permissions live in background"
    running -> "Running now"
    inRecents -> "In recents"
    guarded -> "Closed · gated"
    else -> "Closed"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppDetailSheet(
    vm: PronigeViewModel,
    app: AppInfo,
    running: Boolean,
    inRecents: Boolean,
    onDismiss: () -> Unit
) {
    val guardedSet by vm.guarded.collectAsState()
    val excluded by vm.excluded.collectAsState()
    val gatedCount by vm.gatedCount.collectAsState()
    val guarded = guardedSet.contains(app.packageName)
    // gatedCount as a key: a manual "Gate now" grows the snapshot, and the
    // sheet must re-read it on the next tick instead of showing stale text.
    val snapshot = remember(app.packageName, guarded, excluded, gatedCount) {
        vm.snapshot(app.packageName)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xF20B0B0D),
        scrimColor = Color(0x99000000),
        dragHandle = null,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .heightIn(max = 480.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIconImage(app.packageName, app.label, 46.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(app.label, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(app.packageName, color = Color(0x59FFFFFF), fontSize = 12.sp, maxLines = 1)
                }
                Text(
                    when {
                        excluded.contains(app.packageName) -> "EXCLUDED"
                        running -> "RUNNING"
                        inRecents -> "IN RECENTS"
                        else -> "CLOSED"
                    },
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.sp
                )
            }

            Spacer(Modifier.height(16.dp))
            GlassCard(corner = 22.dp, padding = 16.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Guard this app", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            when {
                                app.critical -> "Protected: this app keeps the OS working (home, dialer, SMS or keyboard). pronige never gates it."
                                guarded -> "pronige gates its permissions when closed"
                                else -> "turn on to gate permissions when closed"
                            },
                            color = Color(0x73FFFFFF),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                    GlassSwitch(
                        checked = guarded,
                        onCheckedChange = { vm.toggleGuard(app.packageName) },
                        enabled = !app.critical
                    )
                }
            }

            if (guarded) {
                Spacer(Modifier.height(10.dp))
                GlassCard(corner = 22.dp, padding = 16.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Exclude from gating", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                if (excluded.contains(app.packageName))
                                    "keeps its permissions even when closed"
                                else
                                    "allow this app to use its permissions in the background",
                                color = Color(0x73FFFFFF),
                                fontSize = 12.sp,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                        GlassSwitch(
                            checked = excluded.contains(app.packageName),
                            onCheckedChange = { vm.toggleExclude(app.packageName) }
                        )
                    }
                }
            }

            if (guarded && !app.critical) {
                Spacer(Modifier.height(10.dp))
                GlassCard(corner = 22.dp, padding = 16.dp) {
                    Text("Gate now", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        when {
                            excluded.contains(app.packageName) ->
                                "Excluded apps keep their permissions — turn the exclusion off first."
                            running ->
                                "This app is open right now — its permissions stay live while you use it."
                            app.granted.isEmpty() ->
                                "No dangerous permissions are granted to this app right now."
                            else ->
                                "Revoke its granted permissions immediately — skip the recents window and the confirmation wait. They return the moment you open it."
                        },
                        color = Color(0x73FFFFFF),
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    GlassButton(
                        "Gate now",
                        filled = true,
                        enabled = !excluded.contains(app.packageName) &&
                            !running && app.granted.isNotEmpty(),
                        onClick = { vm.gateNow(app.packageName) }
                    )
                }
            }

            if (snapshot.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    if (excluded.contains(app.packageName))
                        "${snapshot.size} gated permission(s) — restoring now, excluded apps keep permissions live"
                    else
                        "${snapshot.size} gated permission(s) will return the moment you open this app",
                    color = Color(0x99FFFFFF),
                    fontSize = 12.sp
                )
            }

            Spacer(Modifier.height(14.dp))
            Text("PERMISSIONS", color = Color(0x73FFFFFF), fontSize = 11.sp, letterSpacing = 2.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))

            app.requested.forEach { perm ->
                val inSnapshot = snapshot.contains(perm)
                val granted = app.granted.contains(perm)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusDot(on = granted || inSnapshot)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(AppScanner.shortLabel(perm), color = Color(0xD9FFFFFF), fontSize = 14.sp)
                        Text(
                            when {
                                inSnapshot -> "Gated — auto-restores on open"
                                granted -> "Granted"
                                else -> "Not granted"
                            },
                            color = Color(0x73FFFFFF),
                            fontSize = 11.sp
                        )
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
            Box(Modifier.height(24.dp))
        }
    }
}

/**
 * App icons decoded once and reused. ~120 entries × a 96×96 ARGB bitmap
 * ≈ 1 MB (at most 96 entries × 4 KB = tiny), so low-RAM devices are safe.
 */
private val iconCache = LruCache<String, ImageBitmap>(96)

@Composable
private fun AppIconImage(pkg: String, label: String, size: Dp) {
    val context = LocalContext.current
    var icon by remember(pkg) { mutableStateOf<ImageBitmap?>(iconCache.get(pkg)) }
    LaunchedEffect(pkg) {
        if (icon == null) {
            val bmp = withContext(Dispatchers.IO) {
                runCatching {
                    context.packageManager.getApplicationIcon(pkg).toBitmap(96, 96)
                }.getOrNull()?.asImageBitmap()
            }
            if (bmp != null) {
                iconCache.put(pkg, bmp)
                icon = bmp
            }
        }
    }
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x14FFFFFF))
            .border(1.dp, Color(0x26FFFFFF), RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center
    ) {
        val bmp = icon
        if (bmp != null) {
            Image(bmp, null, Modifier.fillMaxSize())
        } else {
            Text(
                label.take(1).uppercase(),
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun GlassSearchField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
        cursorBrush = SolidColor(Color.White),
        decorationBox = { inner ->
            Row(
                modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0x0DFFFFFF))
                    .border(1.dp, Color(0x24FFFFFF), RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Search, null, tint = Color(0x80FFFFFF), modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f)) {
                    inner()
                    if (value.isEmpty()) {
                        Text("Search apps", color = Color(0x59FFFFFF), fontSize = 15.sp)
                    }
                }
            }
        },
        modifier = Modifier.fillMaxWidth()
    )
}
