package com.pronige.app.access

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.pronige.app.data.AppScanner
import com.pronige.app.data.GuardedAppStore
import com.pronige.app.service.SentinelService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.LinkedHashSet

/**
 * pronige's no-root gate engine. When the Sentinel decides an app must be
 * gated (or un-gated), this service opens the app's permission page in
 * Android Settings and flips the matching switches.
 *
 * It only ever looks at the Settings pages it opens itself. It has no
 * internet permission, so nothing it sees can ever leave the device.
 */
class PronigeAccessibilityService : AccessibilityService() {

    data class GateCommand(
        val packageName: String,
        val permissions: List<String>,
        val grant: Boolean,
        /** Restore was triggered by the app being opened — return to it. */
        val fromOpen: Boolean = false
    )

    private data class ToggleHit(val node: AccessibilityNodeInfo, val checked: Boolean)

    private val commandQueue = Channel<GateCommand>(Channel.UNLIMITED)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var store: GuardedAppStore

    /** The guarded app whose Settings page we last opened (to go back to). */
    @Volatile
    private var lastTargetApp: String? = null

    /**
     * Where the user actually is right now — the app a heal should return
     * them to. The Settings pages this service drives never count.
     */
    @Volatile
    private var lastUserApp: String? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        store = GuardedAppStore(this)
        instance = this
        scope.launch {
            for (cmd in commandQueue) {
                runCatching { execute(cmd) }
                    .onFailure { store.logEvent("Gate command failed: ${it.message}") }
            }
        }
        runCatching { store.logEvent("Accessibility gate connected") }
    }

    override fun onDestroy() {
        instance = null
        scope.cancel()
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Window events are the Sentinel's eyes on the outside world: when a
        // guarded app surfaces, wake the loop so its permissions go live
        // immediately instead of waiting for the next scheduled check.
        if (event == null) return
        if (!::store.isInitialized) return // some ROMs deliver events early
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        // Track where the user is so a heal can return them there. The
        // Settings screens this service opens do not count — those are ours.
        if (!isSettingsPackage(pkg)) lastUserApp = pkg
        if (pkg == this.packageName) return
        runCatching {
            if (store.isGuarded(pkg)) {
                SentinelService.wake()
            }
        }
    }

    private fun isSettingsPackage(pkg: String): Boolean =
        pkg == "com.android.settings" ||
            pkg == "com.samsung.android.settings" ||
            pkg.endsWith(".settings")

    override fun onInterrupt() {
        // Nothing to interrupt.
    }

    // ------------------------------------------------------------------ flow

    private suspend fun execute(cmd: GateCommand) {
        // Exclusion may have been flipped on after this command was queued;
        // a stale revoke for an excluded app must never fire.
        if (!cmd.grant && store.isExcluded(cmd.packageName)) {
            store.logEvent("Dropped stale gate for ${cmd.packageName} — now excluded")
            return
        }
        lastTargetApp = cmd.packageName
        openAppDetails(cmd.packageName)
        if (!waitFor(8000) { findPermissionsEntry() != null }) {
            store.logEvent("Permissions entry not found for ${cmd.packageName} (ROM/locale?)")
            returnToApp(openRestore = false)
            return
        }
        findPermissionsEntry()?.let { clickAncestor(it) }
        delay(1200)

        var done = 0
        for (perm in cmd.permissions) {
            runCatching { setPermissionState(perm, cmd.grant) }
                .onFailure { store.logEvent("Toggle failed for ${cmd.packageName}: ${it.message}") }
                .onSuccess { if (it) done++ }
        }

        store.logEvent(
            (if (cmd.grant) "Restored " else "Gated ") + "$done of ${cmd.permissions.size} permission(s) for ${cmd.packageName}"
        )
        returnToApp(cmd.grant && cmd.fromOpen)
    }

    /**
     * After flipping switches, leave Settings. An open-triggered restore goes
     * straight back into the app that was just opened (that is the whole
     * point of "running -> allow"); a background heal returns the user to
     * wherever they actually were; a gate just falls back to home.
     */
    private fun returnToApp(openRestore: Boolean) {
        runCatching {
            val target = if (openRestore) lastTargetApp else lastUserApp
            if (target != null) {
                packageManager.getLaunchIntentForPackage(target)?.let {
                    startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    return
                }
            }
            performGlobalAction(GLOBAL_ACTION_HOME)
        }
        lastTargetApp = null
    }

    private fun openAppDetails(pkg: String) {
        runCatching {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData(Uri.fromParts("package", pkg, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure {
            store.logEvent("Could not open Settings for $pkg (uninstalled?)")
        }
    }

    // ------------------------------------------------------------- node work

    private suspend fun waitFor(timeoutMs: Long, check: () -> Boolean): Boolean {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < timeoutMs) {
            if (check()) return true
            delay(250)
        }
        return check()
    }

    private fun root(): AccessibilityNodeInfo? = rootInActiveWindow

    /** Click a node or its nearest clickable ancestor. */
    private fun clickAncestor(node: AccessibilityNodeInfo): Boolean {
        var n: AccessibilityNodeInfo? = node
        while (n != null) {
            if (n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            n = n.parent
        }
        return false
    }

    private fun findPermissionsEntry(): AccessibilityNodeInfo? {
        val candidates = listOf(
            "Permissions", "Permission", "Permisos", "Permis", "Berechtigungen",
            "Autorisations", "Autorizzazioni", "Permissões", "Permissões",
            "権限", "권한", "权限", "Разрешения", "Разрешение", "अनुमतियाँ"
        )
        var node: AccessibilityNodeInfo? = null

        // findAccessibilityNodeInfosByText itself can throw on some ROMs —
        // the whole method is one guarded block so a flaky a11y tree never
        // takes the worker down.
        runCatching {
            val r = root() ?: return null
            for (t in candidates) {
                val hits = r.findAccessibilityNodeInfosByText(t)
                val hit = hits.firstOrNull {
                    it.text?.toString()?.trim()
                        ?.equals(t, ignoreCase = true) == true ||
                        it.text?.toString()?.contains(t, ignoreCase = true) == true
                }
                if (hit != null) {
                    node = hit
                    break
                }
            }
            if (node == null) {
                val ids = listOf(
                    "com.android.settings:id/permissions",
                    "com.android.settings:id/permission_link",
                    "com.android.settings:id/perms_summary"
                )
                for (id in ids) {
                    node = root()?.findAccessibilityNodeInfosByViewId(id)?.firstOrNull()
                    if (node != null) break
                }
            }
        }
        // Climb to the clickable row.
        var n: AccessibilityNodeInfo? = node
        while (n != null && !n.isClickable) n = n.parent
        return n
    }

    private fun labelsFor(permission: String): List<String> {
        val out = LinkedHashSet<String>()
        out.add(AppScanner.shortLabel(permission)) // "Camera", "Microphone", ...
        runCatching {
            val pm = packageManager
            val pi = pm.getPermissionInfo(permission, 0)
            pi.group?.let { g ->
                out.add(pm.getPermissionGroupInfo(g, 0).loadLabel(pm).toString())
            }
            out.add(pi.loadLabel(pm).toString())
        }
        // A few extra locales, best-effort.
        when {
            permission.contains("CAMERA") -> out.addAll(
                listOf("Kamera", "Cámara", "Caméra", "カメラ", "相机", "相机", "камера")
            )
            permission.contains("RECORD_AUDIO") -> out.addAll(
                listOf("Mikrofon", "Micrófono", "Micro", "マイク", "麦克风", "микрофон")
            )
            permission.contains("LOCATION") -> out.addAll(
                listOf("Standort", "Ubicación", "Localisation", "位置情報", "위치", "位置", "местоположение")
            )
            permission.contains("CONTACTS") -> out.addAll(
                listOf("Kontakte", "Contactos", "Contacts", "連絡先", "연락처", "联系人", "контакты")
            )
        }
        return out.toList()
    }

    private suspend fun setPermissionState(permission: String, grant: Boolean): Boolean {
        val labels = labelsFor(permission)
        var attempts = 0
        while (attempts < 12) {
            val hit = findToggle(labels)
            if (hit != null) {
                if (hit.checked != grant) {
                    clickAncestor(hit.node)
                    delay(600)
                }
                return true
            }
            if (!scrollForward()) break
            delay(400)
            attempts++
        }
        store.logEvent(
            "Switch not found for ${AppScanner.shortLabel(permission)} — ROM/locale layout not recognized"
        )
        return false
    }

    /** Find the switch belonging to a permission row, matching by label. */
    private fun findToggle(labels: List<String>): ToggleHit? {
        val r = root() ?: return null
        for (label in labels) {
            val nodes = runCatching { r.findAccessibilityNodeInfosByText(label) }.getOrNull()
                ?: continue
            for (node in nodes) {
                if (node.text == null) continue
                val sw = runCatching { findCheckableAncestorOrChild(node) }.getOrNull()
                    ?: continue
                return ToggleHit(sw, sw.isChecked)
            }
        }
        return null
    }

    /**
     * Given a label node, locate its switch: Settings usually nests the
     * checkable switch inside the row (descendant), or the row is a sibling.
     */
    private fun findCheckableAncestorOrChild(start: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        // 1) checkable ancestor (row itself is a toggle)
        var n: AccessibilityNodeInfo? = start
        while (n != null) {
            if (n.isCheckable) return n
            n = n.parent
        }
        // 2) checkable descendant of the clickable row
        var row: AccessibilityNodeInfo? = start
        while (row != null && !row.isClickable) row = row.parent
        if (row != null) {
            findCheckableDeep(row, 0)?.let { return it }
        }
        // 3) sibling switches of the label's parent
        val parent = start.parent ?: return null
        for (i in 0 until parent.childCount) {
            parent.getChild(i)?.let { c ->
                if (c.isCheckable) return c
                findCheckableDeep(c, 0)?.let { return it }
            }
        }
        return null
    }

    private fun findCheckableDeep(node: AccessibilityNodeInfo, depth: Int): AccessibilityNodeInfo? {
        if (depth > 6) return null
        if (node.isCheckable) return node
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { c ->
                findCheckableDeep(c, depth + 1)?.let { return it }
            }
        }
        return null
    }

    private fun scrollForward(): Boolean {
        val r = root() ?: return false
        var n: AccessibilityNodeInfo? = r
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(r)
        var guard = 0
        while (stack.isNotEmpty() && guard < 200) {
            guard++
            n = stack.removeFirstOrNull() ?: break
            val scrollable = runCatching { n.isScrollable }.getOrDefault(false)
            if (scrollable) {
                val ok = runCatching {
                    n.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                }.getOrDefault(false)
                if (ok) return true
            }
            val count = runCatching { n.childCount }.getOrDefault(0)
            for (i in 0 until count) {
                runCatching { n.getChild(i) }.getOrNull()?.let { stack.addLast(it) }
            }
        }
        return false
    }

    companion object {
        @Volatile
        private var instance: PronigeAccessibilityService? = null

        fun isRunning(): Boolean = instance != null

        fun enqueue(
            packageName: String,
            permissions: List<String>,
            grant: Boolean,
            fromOpen: Boolean = false
        ): Boolean {
            val s = instance ?: return false
            return s.commandQueue.trySend(
                GateCommand(packageName, permissions, grant, fromOpen)
            ).isSuccess
        }
    }
}
