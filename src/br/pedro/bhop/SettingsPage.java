package br.pedro.bhop;

import br.pedro.bhop.BunnyHop.Options;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.function.Consumer;

final class SettingsPage extends InteractiveCustomUIPage<SettingsPage.Form> {
    private final Options current;
    private final Consumer<Options> apply;

    SettingsPage(PlayerRef player, Options current, Consumer<Options> apply) {
        super(player, CustomPageLifetime.CanDismiss, Form.CODEC);
        this.current = current;
        this.apply = apply;
    }

    @Override public void build(Ref<EntityStore> ref, UICommandBuilder ui, UIEventBuilder events,
                                Store<EntityStore> store) {
        populate(ui, events, current);
    }

    static void populate(UICommandBuilder ui, UIEventBuilder events, Options options) {
        ui.append("Pages/BHopSettings.ui")
                .set("#Enabled.Value", options.enabled())
                .set("#Strafe.Value", options.strafe())
                .set("#Meter.Value", options.meter());
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Apply",
                EventData.of("Action", "Apply").append("@Enabled", "#Enabled.Value")
                        .append("@Strafe", "#Strafe.Value")
                        .append("@Meter", "#Meter.Value"), true);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Cancel",
                EventData.of("Action", "Cancel"), true);
    }

    @Override public void handleDataEvent(Ref<EntityStore> ref, Store<EntityStore> store, Form data) {
        if ("Apply".equals(data.action)) apply.accept(data.options());
        close();
    }

    static final class Form {
        String action;
        boolean enabled, strafe, meter;

        Options options() { return new Options(enabled, strafe, meter); }

        static final BuilderCodec<Form> CODEC = BuilderCodec.builder(Form.class, Form::new)
                .append(new KeyedCodec<>("Action", Codec.STRING), (f, v) -> f.action = v, f -> f.action).add()
                .append(new KeyedCodec<>("@Enabled", Codec.BOOLEAN), (f, v) -> f.enabled = v, f -> f.enabled).add()
                .append(new KeyedCodec<>("@Strafe", Codec.BOOLEAN), (f, v) -> f.strafe = v, f -> f.strafe).add()
                .append(new KeyedCodec<>("@Meter", Codec.BOOLEAN), (f, v) -> f.meter = v, f -> f.meter).add()
                .build();
    }
}
