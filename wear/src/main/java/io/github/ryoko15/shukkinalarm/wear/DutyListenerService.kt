package io.github.ryoko15.shukkinalarm.wear

import androidx.wear.tiles.TileService
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.WearableListenerService

/** スマホから配車の結果が届いたら、タイルを描き直してもらう */
class DutyListenerService : WearableListenerService() {

    override fun onDataChanged(events: DataEventBuffer) {
        TileService.getUpdater(this).requestUpdate(DutyTileService::class.java)
    }
}
