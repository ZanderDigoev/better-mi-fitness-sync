package com.bettermifitness.sync

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.work.WorkManager
import com.bettermifitness.sync.sync.ManualSyncWork
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Show the state of queued or running launcher/tile sync work. */
class SyncTileService : TileService() {
    private var observer: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        observer?.cancel()
        observer = CoroutineScope(Dispatchers.Main.immediate).launch {
            WorkManager.getInstance(applicationContext)
                .getWorkInfosByTagFlow(ManualSyncWork.WORK_TAG)
                .collect { infos -> updateTile(infos.any { !it.state.isFinished }) }
        }
    }

    override fun onStopListening() {
        observer?.cancel()
        observer = null
        super.onStopListening()
    }

    override fun onDestroy() {
        observer?.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        super.onClick()
        val sync = ManualSyncWork.prepare(applicationContext)
        if (isLocked) unlockAndRun(sync) else sync.run()
    }

    private fun updateTile(running: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (running) getString(R.string.sync_now_tile_syncing) else null
        }
        tile.updateTile()
    }
}
