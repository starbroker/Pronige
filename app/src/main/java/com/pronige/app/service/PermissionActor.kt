package com.pronige.app.service

import android.content.Context
import com.pronige.app.access.PronigeAccessibilityService
import com.pronige.app.data.GuardedAppStore
import com.pronige.app.data.SystemSafety
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.DataOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Performs the actual permission changes for guarded apps.
 *
 * - Root mode: instant, reliable `pm grant` / `pm revoke` via su.
 * - Accessibility mode (default, no root): drives the Android Settings app so
 *   the permission switches get flipped for you. Locale-aware, best-effort.
 *
 * A per-package in-flight TTL (45s) prevents the Sentinel from enqueuing the
 * same command over and over while Settings is still catching up.
 */
class PermissionActor(private val context: Context) {

    private val store = GuardedAppStore(context)

    @Volatile
    private var rootAvailable: Boolean? = null

    private val inFlight: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val ttlScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Forget the cached root probe result (e.g. user just granted Magisk). */
    fun invalidateRootCache() {
        rootAvailable = null
    }

    /**
     * Probes for root at most once. Hard 3-second timeout: on Magisk a `su`
     * probe blocks until the user answers the grant dialog — an unbounded
     * waitFor() could hang a caller forever. Failing fast and caching "no"
     * is always safe (root mode can be re-evaluated by relaunching setup).
     */
    fun hasRoot(): Boolean {
        rootAvailable?.let { return it }
        val ok = runCatching {
            val p = Runtime.getRuntime().exec("su -c id")
            try {
                val out = p.inputStream.bufferedReader().readText()
                // Give the su dialog a moment, then give up — never hang.
                p.waitFor(3, TimeUnit.SECONDS) && out.contains("uid=0")
            } finally {
                runCatching { p.destroyForcibly() }
            }
        }.getOrDefault(false)
        rootAvailable = ok
        return ok
    }

    /**
     * Pure status read — NEVER triggers a root probe. Called from Compose
     * composition on the main thread, where exec("su") could block/ANR.
     * The probe itself runs once on Dispatchers.IO (see the ViewModel).
     */
    fun activeMode(): String =
        if (store.useRoot && rootAvailable == true) "root" else "accessibility"

    suspend fun revoke(pkg: String, perms: List<String>) = apply(pkg, perms, grant = false)
    suspend fun grant(pkg: String, perms: List<String>, fromOpen: Boolean = false) =
        apply(pkg, perms, grant = true, fromOpen = fromOpen)

    private suspend fun apply(pkg: String, perms: List<String>, grant: Boolean, fromOpen: Boolean = false) {
        if (perms.isEmpty()) return
        if (pkg in inFlight) return // previous command still settling
        // A revoke for an excluded app must never run — exclusion can be
        // flipped on while a gate command is still queued.
        if (!grant && store.isExcluded(pkg)) {
            store.logEvent("Skip gating $pkg — excluded")
            return
        }
        // OS-safety backstop: a revoke for a critical package must never
        // fire, no matter which path queued it. Grants (restores) stay
        // allowed so a wrongly gated critical app is always healed.
        if (!grant && pkg in SystemSafety.criticalNow(context)) {
            store.logEvent(
                "Blocked gating $pkg — OS-critical package (${SystemSafety.reasonFor(context, pkg)})"
            )
            return
        }
        val verb = if (grant) "Restore" else "Gate"

        if (store.useRoot && hasRoot()) {
            val allOk = withContext(Dispatchers.IO) {
                perms.map { pmViaRoot(pkg, it, grant) }.all { it }
            }
            store.logEvent(
                "$verb ${perms.size} permission(s) of $pkg via root — " +
                    if (allOk) "ok" else "partial"
            )
        } else if (PronigeAccessibilityService.isRunning()) {
            if (PronigeAccessibilityService.enqueue(pkg, perms, grant, fromOpen)) {
                markInFlight(pkg)
                store.logEvent("$verb ${perms.size} permission(s) of $pkg via settings automation")
            } else {
                store.logEvent("Could not queue gate command for $pkg")
            }
        } else {
            store.logEvent(
                "Cannot $verb $pkg: enable the accessibility gate in Setup (or root mode)"
            )
        }
    }

    private fun markInFlight(pkg: String) {
        inFlight.add(pkg)
        ttlScope.launch {
            delay(45_000)
            inFlight.remove(pkg)
        }
    }

    private fun pmViaRoot(pkg: String, permission: String, grant: Boolean): Boolean =
        runCatching {
            val p = Runtime.getRuntime().exec("su")
            try {
                DataOutputStream(p.outputStream).use { os ->
                    os.writeBytes("pm ${if (grant) "grant" else "revoke"} $pkg $permission\n")
                    os.writeBytes("exit\n")
                    os.flush()
                }
                // Bounded wait — a wedged su shell must not stall the loop.
                p.waitFor(15, TimeUnit.SECONDS)
            } finally {
                runCatching { p.destroyForcibly() }
            }
        }.getOrDefault(false)
}
