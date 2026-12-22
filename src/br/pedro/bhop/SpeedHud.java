package br.pedro.bhop;

import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;

final class SpeedHud extends CustomUIHud {
    static final String KEY = "PedroBHopSpeed";
    private int last;
    private double elapsed;

    SpeedHud(PlayerRef player) {
        super(player, KEY);
    }

    @Override protected void build(UICommandBuilder ui) {
        ui.append("Hud/BHopMeter.ui");
        last = 0;
    }

    void display(double dt, int speed) {
        elapsed += dt;
        boolean changedColor = !Physics.color(last).equals(Physics.color(speed));
        if (speed == last || (!changedColor && elapsed < 0.05)) return;
        elapsed = 0;
        String text = speed + " u/s";
        var ui = new UICommandBuilder().set("#BHopSpeed.Text", text).set("#BHopShadow.Text", text);
        if (changedColor) {
            ui.set("#BHopSpeed.Style.TextColor", Physics.color(speed));
        }
        update(false, ui);
        last = speed;
    }
}
