package com.example.comqydeantisnatch.ui

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class AntiSnatchTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    override fun onClick() {
        super.onClick()
        val isActive = IntrusionLogger.isIntrusionActive(this)
        if (isActive) {
            // Disarm intrusion monitoring
            IntrusionLogger.setIntrusionActive(this, false)
        } else {
            // Arm intrusion monitoring instantly!
            IntrusionLogger.setIntrusionActive(this, true)
        }
        updateTileState()
    }

    private fun updateTileState() {
        val tile = qsTile ?: return
        val isActive = IntrusionLogger.isIntrusionActive(this)
        if (isActive) {
            tile.state = Tile.STATE_ACTIVE
            tile.label = "Anti-Snatch ARMED"
        } else {
            tile.state = Tile.STATE_INACTIVE
            tile.label = "Arm Anti-Snatch"
        }
        tile.updateTile()
    }
}
