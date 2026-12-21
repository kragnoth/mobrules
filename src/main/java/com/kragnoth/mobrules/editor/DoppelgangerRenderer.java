package com.kragnoth.mobrules.editor;

import com.kragnoth.mobrules.entity.Doppelganger;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.ArmorModelSet;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.layers.CustomHeadLayer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.entity.layers.WingsLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemStack;

/** Draws a doppelganger with its owner's skin (slim or wide arms) and the player's armor layers. */
public class DoppelgangerRenderer extends MobRenderer<Doppelganger, AvatarRenderState, PlayerModel> {
    private final PlayerModel wide;
    private final PlayerModel slim;

    public DoppelgangerRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, new PlayerModel(ctx.bakeLayer(ModelLayers.PLAYER), false), 0.5F);
        wide = model;
        slim = new PlayerModel(ctx.bakeLayer(ModelLayers.PLAYER_SLIM), true);
        addLayer(new CustomHeadLayer<>(this, ctx.getModelSet(), ctx.getPlayerSkinRenderCache()));
        addLayer(new WingsLayer<>(this, ctx.getModelSet(), ctx.getEquipmentRenderer()));
        addLayer(new ItemInHandLayer<>(this));
        addLayer(new HumanoidArmorLayer<>(this,
                ArmorModelSet.bake(ModelLayers.PLAYER_ARMOR, ctx.getModelSet(), part -> new PlayerModel(part, false)),
                ctx.getEquipmentRenderer()));
    }

    static PlayerSkin skin(Doppelganger d) {
        UUID id = d.getOwnerUUID();
        if (id == null) id = d.getUUID();
        ClientPacketListener conn = Minecraft.getInstance().getConnection();
        PlayerInfo info = conn == null ? null : conn.getPlayerInfo(id);
        return info != null ? info.getSkin() : DefaultPlayerSkin.get(id);
    }

    @Override
    public AvatarRenderState createRenderState() {
        return new AvatarRenderState();
    }

    @Override
    public void extractRenderState(Doppelganger d, AvatarRenderState state, float partialTick) {
        super.extractRenderState(d, state, partialTick);
        HumanoidMobRenderer.extractHumanoidRenderState(d, state, partialTick, itemModelResolver);
        state.skin = skin(d);
        state.id = d.getId();
        HumanoidModel.ArmPose main = d.isAggressive() && d.getMainHandItem().getItem() instanceof BowItem
                ? HumanoidModel.ArmPose.BOW_AND_ARROW : pose(d.getMainHandItem());
        HumanoidModel.ArmPose off = pose(d.getOffhandItem());
        boolean right = d.getMainArm() == HumanoidArm.RIGHT;
        state.rightArmPose = right ? main : off;
        state.leftArmPose = right ? off : main;
    }

    private static HumanoidModel.ArmPose pose(ItemStack held) {
        if (held.isEmpty()) return HumanoidModel.ArmPose.EMPTY;
        return held.is(ItemTags.SPEARS) ? HumanoidModel.ArmPose.SPEAR : HumanoidModel.ArmPose.ITEM;
    }

    @Override
    public void submit(AvatarRenderState state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        model = state.skin.model() == PlayerModelType.SLIM ? slim : wide;
        super.submit(state, pose, collector, camera);
    }

    @Override
    public Identifier getTextureLocation(AvatarRenderState state) {
        return state.skin.body().texturePath();
    }
}
