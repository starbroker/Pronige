package com.pronige.app.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings

/**
 * The OS-safety net. pronige's whole job is revoking permissions, so the
 * one thing it must never do is break the phone itself: gating the default
 * launcher, dialer, SMS app or keyboard (or the telephony stack) could make
 * the system unusable — no home screen, no calls, no texts, no typing.
 *
 * This is defense in depth, enforced at every layer:
 *  - the app list marks these apps SYSTEM and disables the guard switch,
 *  - the ViewModel refuses to guard them (and says why in the log),
 *  - the Sentinel auto-releases and heals them if they somehow got guarded
 *    (e.g. the user made an already-guarded app the default SMS app),
 *  - the PermissionActor refuses any revoke for them as the final backstop.
 */
object SystemSafety {

    /** Non-launchable OS components that must never be touched, any ROM. */
    private val CRITICAL_STATIC = setOf(
        "com.android.systemui",          // status bar, lock screen, notifications
        "com.android.settings",
        "com.android.phone",             // telephony stack on most ROMs
        "com.android.server.telecom",    // telephony stack on newer ROMs
        "com.android.incallui",          // in-call screen
        "com.android.shell",
        "com.android.provision"
    )

    /** The four "default app" roles that keep the OS usable. */
    private data class Defaults(
        val home: String?,
        val dialer: String?,
        val sms: String?,
        val ime: String?
    )

    @Volatile
    private var cache: Pair<Defaults, Long>? = null

    /**
     * Current defaults, resolved at most once every 10 s — the Sentinel
     * loop would otherwise re-run the same four intent resolutions on
     * every tick. Any failure degrades to null (= role not protected by
     * the dynamic check; the static list still applies).
     */
    private fun defaults(context: Context): Defaults {
        val now = System.currentTimeMillis()
        cache?.let { (d, at) -> if (now - at < 10_000) return d }
        val pm = context.packageManager
        val d = Defaults(
            home = resolvePkg(
                pm, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            ),
            dialer = resolvePkg(pm, Intent(Intent.ACTION_DIAL, Uri.parse("tel:"))),
            sms = resolvePkg(pm, Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:"))),
            ime = runCatching {
                Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.DEFAULT_INPUT_METHOD
                )?.substringBefore('/') // "com.foo/.BarClass" -> "com.foo"
            }.getOrNull()
        )
        cache = d to now
        return d
    }

    private fun resolvePkg(pm: PackageManager, intent: Intent): String? =
        runCatching {
            pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
                ?.activityInfo?.packageName
        }.getOrNull()

    /** Every package that must not be gated right now. */
    fun criticalNow(context: Context): Set<String> {
        val d = defaults(context)
        val out = linkedSetOf<String>()
        out.addAll(CRITICAL_STATIC)
        d.home?.let { out.add(it) }
        d.dialer?.let { out.add(it) }
        d.sms?.let { out.add(it) }
        d.ime?.let { out.add(it) }
        return out
    }

    /**
     * Why [pkg] is critical, or null if it is safe to gate. Used for the
     * SYSTEM badge, the refusal log line and the Sentinel's auto-heal.
     */
    fun reasonFor(context: Context, pkg: String): String? = when {
        pkg in CRITICAL_STATIC -> "an OS system component"
        else -> {
            val d = defaults(context)
            when (pkg) {
                d.home -> "the default home app"
                d.dialer -> "the default dialer"
                d.sms -> "the default SMS app"
                d.ime -> "the default keyboard"
                else -> null
            }
        }
    }
}
