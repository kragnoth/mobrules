package com.kragnoth.mobrules.qa;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Runs {@link QaSuite} on a headless dedicated server a few seconds after start, then stops the server. */
@Mod("mobrules_qa")
public final class QaMod {
    private static QaSuite suite;
    private static int ticks;

    public QaMod(IEventBus modBus) {
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post e) -> {
            if (!e.getServer().isDedicatedServer()) return;
            if (++ticks == 60) suite = new QaSuite(e.getServer());
            if (suite != null && suite.tick()) {
                suite = null;
                e.getServer().halt(false);
            }
        });
    }
}
