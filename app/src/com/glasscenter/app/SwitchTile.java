package com.glasscenter.app;

import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** The same on/off switch as in the app, as a button for the phone's own quick panel. */
public class SwitchTile extends TileService {
    @Override public void onStartListening() { show(); }
    @Override public void onClick() { CoreService.turn(this, !Prefs.on(this)); show(); }
    private void show() {
        Tile t = getQsTile();
        if (t == null) return;
        t.setState(Prefs.on(this) ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        t.updateTile();
    }
}
