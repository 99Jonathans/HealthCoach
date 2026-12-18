package com.example.healthcoach.tile

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.Repo
import kotlinx.coroutines.*
import java.time.LocalDate

/** Quick Settings tile: one tap = +250 ml of water, without opening the app. */
class WaterTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartListening() {
        super.onStartListening()
        scope.launch { render(todayMl()) }
    }

    override fun onClick() {
        super.onClick()
        scope.launch {
            Repo.addWater(applicationContext, 250)
            val ml = todayMl()
            render(ml)
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(applicationContext, "+250 ml \u00B7 %,d ml today".format(ml), Toast.LENGTH_SHORT).show()
            }
        }
    }

    private suspend fun todayMl() = AppDb.get(applicationContext).dao().waterTotalNow(LocalDate.now().toString())

    private suspend fun render(ml: Int) {
        withContext(Dispatchers.Main) {
            qsTile?.let { tile ->
                tile.state = Tile.STATE_ACTIVE
                tile.label = "Log Water"
                if (Build.VERSION.SDK_INT >= 29) tile.subtitle = "%,d ml today".format(ml)
                tile.updateTile()
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
