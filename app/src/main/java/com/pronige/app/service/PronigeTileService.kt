package com.pronige.app.service

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.pronige.app.data.GuardedAppStore

/**
 * Quick Settings tile: arm or disarm the Sentinel straight from the shade,
 * without opening the app.
 *
 * Disarming is always safe (a plain stopService). Arming starts the
 * foreground service from a tile tap — allowed in practice on Android 12+;
 * if an exotic ROM still refuses it, the persisted armed flag makes the
 * Sentinel start the next time the app is opened, so the tile never lies
 * for long. Either way the outcome is logged in the activity feed.
 */
class PronigeTileService : TileService() {

    private lateinit var store: GuardedAppStore

    override fun onStartListening() {
        super.onStartListening()
        if (!::store.isInitialized) store = GuardedAppStore(this)
        refresh()
    }

    override fun onClick() {
        super.onClick()
        if (!::store.isInitialized) store = GuardedAppStore(this)
        // Never toggle security state from the lock screen.
        if (isLocked) return
        val turningOn = !store.armed
        store.armed = turningOn
        if (turningOn) {
            val ok = SentinelService.start(this)
            store.logEvent(
                if (ok) "Sentinel armed from Quick Settings"
                else "Could not start the Sentinel from the tile — open the app"
            )
        } else {
            SentinelService.stop(this)
            store.logEvent("Sentinel disarmed from Quick Settings")
        }
        refresh()
    }

    private fun refresh() {
        val tile = qsTile ?: return
        tile.state = if (store.armed) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = if (store.armed) "armed" else "idle"
        }
        tile.updateTile()
    }
}
