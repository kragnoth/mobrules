package com.kragnoth.mobrules.editor;

import com.kragnoth.mobrules.MobRules;
import com.mojang.brigadier.Command;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Client-only setup: the /mobrules_editor command, the editor's lifetime, the doppelganger and armor on illagers. */
public final class MobRulesClient {
    private MobRulesClient() {}

    public static void init(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, MobRulesClientConfig.SPEC);
        modBus.addListener(net.neoforged.neoforge.client.event.EntityRenderersEvent.RegisterRenderers.class,
                e -> e.registerEntityRenderer(com.kragnoth.mobrules.entity.MobRulesEntities.DOPPELGANGER.get(), DoppelgangerRenderer::new));
        IllagerArmorLayer.register(modBus);
        NeoForge.EVENT_BUS.addListener(RegisterClientCommandsEvent.class, e -> e.getDispatcher().register(
                Commands.literal("mobrules_editor").executes(c -> {
                    open();
                    return Command.SINGLE_SUCCESS;
                })));
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, e -> EditorBridge.stop());
        if (Boolean.getBoolean("mobrules.editor.autostart")) {
            // development/testing only: start on join and log the full link
            NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingIn.class, e -> {
                try {
                    MobRules.LOGGER.info("[Mob Rules] Editor autostart: {}", EditorBridge.start());
                } catch (Exception ex) {
                    MobRules.LOGGER.error("[Mob Rules] editor autostart failed", ex);
                }
            });
        }
    }

    private static void open() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        if (!MobRulesClientConfig.ENABLED.get()) {
            mc.player.sendSystemMessage(Component.literal("The Mob Rules editor is turned off in mobrules-client.toml.").withStyle(ChatFormatting.RED));
            return;
        }
        if (mc.getSingleplayerServer() == null) {
            mc.player.sendSystemMessage(Component.literal("The Mob Rules editor works in singleplayer or when hosting a LAN world. "
                    + "Build rules there, then copy the datapack to your server.").withStyle(ChatFormatting.YELLOW));
            return;
        }
        try {
            String url = EditorBridge.start();
            mc.player.sendSystemMessage(Component.literal("Mob Rules editor: ").withStyle(ChatFormatting.GOLD)
                    .append(Component.literal("[open in browser]").withStyle(Style.EMPTY.withColor(ChatFormatting.AQUA).withUnderlined(true)
                            .withClickEvent(new ClickEvent.OpenUrl(java.net.URI.create(url)))
                            .withHoverEvent(new HoverEvent.ShowText(Component.literal(url))))));
            mc.player.sendSystemMessage(Component.literal("Only this computer can use it, and the link stops working when you leave the world.")
                    .withStyle(ChatFormatting.GRAY));
        } catch (Exception ex) {
            MobRules.LOGGER.error("[Mob Rules] could not start the editor", ex);
            mc.player.sendSystemMessage(Component.literal("Could not start the editor: " + ex.getMessage()).withStyle(ChatFormatting.RED));
        }
    }
}
