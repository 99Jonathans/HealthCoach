package com.example.healthcoach.tile

import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import com.example.healthcoach.R
import com.example.healthcoach.data.AppDb
import com.example.healthcoach.data.Fast
import com.example.healthcoach.data.Repo
import com.example.healthcoach.data.fastGoalText
import com.example.healthcoach.data.waterGoalMl
import com.example.healthcoach.ui.hm
import kotlinx.coroutines.*
import java.time.LocalDate

/** Quick Settings tile: one tap = +250 ml of water, without opening the app. Shows today's progress. */
class WaterTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartListening() {
        super.onStartListening()
        scope.launch { runCatching { refresh() } }
    }

    override fun onClick() {
        super.onClick()
        scope.launch {
            // A failed tile action (e.g. locked storage) must never crash the app from the Quick Settings shade.
            val ml = runCatching {
                Repo.addWater(applicationContext, 250)
                todayMl()
            }.getOrNull() ?: return@launch
            runCatching { refresh() }
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(
                    applicationContext,
                    getString(R.string.tile_toast, "%,d".format(ml)),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private suspend fun todayMl() = AppDb.get(applicationContext).dao().waterTotalNow(LocalDate.now().toString())

    private suspend fun refresh() {
        val dao = AppDb.get(applicationContext).dao()
        val ml = todayMl()
        val goal = runCatching { waterGoalMl(applicationContext) }.getOrDefault(0)
        val fast = runCatching { dao.activeFastNow() }.getOrNull()
        render(ml, goal, fast)
    }

    private suspend fun render(ml: Int, goal: Int, fast: Fast? = null) {
        val fastText = fast?.let { f ->
            val elapsed = ((System.currentTimeMillis() - f.startTs) / 60_000L).coerceAtLeast(0L)
            getString(R.string.h2_tile_fast, "${hm(elapsed)} / ${fastGoalText(f.goalMin)}")
        }
        val subtitle = if (goal > 0) {
            val pct = (ml * 100 / goal).coerceAtLeast(0)
            getString(R.string.h2_tile_progress, "%,d".format(ml), "%,d".format(goal), pct) +
                (fastText?.let { " · $it" } ?: "")
        } else {
            getString(R.string.tile_subtitle, "%,d".format(ml)) + (fastText?.let { " · $it" } ?: "")
        }
        withContext(Dispatchers.Main) {
            qsTile?.let { tile ->
                tile.state = Tile.STATE_ACTIVE
                tile.label = getString(R.string.tile_label)
                if (Build.VERSION.SDK_INT >= 29) {
                    tile.subtitle = subtitle
                    tile.contentDescription = if (goal > 0) {
                        getString(R.string.h2_tile_progress, "%,d".format(ml), "%,d".format(goal), (ml * 100 / goal).coerceAtLeast(0))
                    } else subtitle
                }
                tile.updateTile()
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        /** Asks the system to call onStartListening again so the tile shows the new water progress. */
        fun requestUpdate(ctx: Context) {
            runCatching {
                TileService.requestListeningState(
                    ctx.applicationContext,
                    ComponentName(ctx.applicationContext, WaterTileService::class.java)
                )
            }
        }
    }
}
