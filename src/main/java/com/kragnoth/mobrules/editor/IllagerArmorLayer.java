package com.kragnoth.mobrules.editor;

import com.kragnoth.mobrules.MobRules;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.monster.illager.IllagerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.ArmorModelSet;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.IllagerRenderer;
import net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.client.renderer.entity.state.IllagerRenderState;
import net.minecraft.client.resources.model.EquipmentClientInfo;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.util.context.ContextKey;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.monster.illager.AbstractIllager;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.renderstate.RegisterRenderStateModifiersEvent;

/**
 * Draws worn armor on illagers, which vanilla never does. An extra layer on every renderer that extends vanilla's
 * IllagerRenderer; villagers and witches have other renderers and are left alone.
 */
final class IllagerArmorLayer<S extends IllagerRenderState> extends RenderLayer<S, IllagerModel<S>> {
    private static final ContextKey<Worn> WORN = new ContextKey<>(Identifier.fromNamespaceAndPath(MobRules.MODID, "illager_armor"));

    private final ArmorModelSet<Fitted> models;
    private final EquipmentLayerRenderer equipment;

    private IllagerArmorLayer(IllagerRenderer<?, S> renderer, EntityRendererProvider.Context context) {
        super(renderer);
        models = ArmorModelSet.bake(ModelLayers.PLAYER_ARMOR, context.getModelSet(), root -> new Fitted(root, renderer.getModel()));
        equipment = context.getEquipmentRenderer();
    }

    static void register(IEventBus modBus) {
        modBus.addListener(EntityRenderersEvent.AddLayers.class, IllagerArmorLayer::addLayers);
        modBus.addListener(RegisterRenderStateModifiersEvent.class, IllagerArmorLayer::addState);
    }

    private static void addLayers(EntityRenderersEvent.AddLayers event) {
        for (var type : event.getEntityTypes()) {
            if (event.getRenderer(type) instanceof IllagerRenderer<?, ?> renderer) add(renderer, event.getContext());
        }
    }

    private static <S extends IllagerRenderState> void add(IllagerRenderer<?, S> renderer, EntityRendererProvider.Context context) {
        renderer.addLayer(new IllagerArmorLayer<>(renderer, context));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void addState(RegisterRenderStateModifiersEvent event) {
        event.<AbstractIllager, IllagerRenderState>registerEntityModifier((Class) IllagerRenderer.class, IllagerArmorLayer::extract);
    }

    private static void extract(AbstractIllager mob, IllagerRenderState state) {
        if (!MobRulesClientConfig.ILLAGER_ARMOR.get() || !wearsArmor(mob)) return;
        Worn worn = new Worn(state);
        HumanoidMobRenderer.extractHumanoidRenderState(mob, worn, state.partialTick, Minecraft.getInstance().getItemModelResolver());
        state.setRenderData(WORN, worn);
    }

    private static boolean wearsArmor(AbstractIllager mob) {
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            if (slot.getType() == EquipmentSlot.Type.HUMANOID_ARMOR && HumanoidArmorLayer.shouldRender(mob.getItemBySlot(slot), slot)) return true;
        }
        return false;
    }

    @Override
    public void submit(PoseStack pose, SubmitNodeCollector collector, int light, S state, float yRot, float xRot) {
        Worn worn = state.getRenderData(WORN);
        if (worn == null) return;
        // these may still change between reading the entity and drawing it
        worn.bodyRot = state.bodyRot;
        worn.yRot = yRot;
        worn.xRot = xRot;
        worn.lightCoords = state.lightCoords;
        worn.outlineColor = state.outlineColor;
        piece(pose, collector, light, worn, worn.chestEquipment, EquipmentSlot.CHEST);
        piece(pose, collector, light, worn, worn.legsEquipment, EquipmentSlot.LEGS);
        piece(pose, collector, light, worn, worn.feetEquipment, EquipmentSlot.FEET);
        piece(pose, collector, light, worn, worn.headEquipment, EquipmentSlot.HEAD);
    }

    private void piece(PoseStack pose, SubmitNodeCollector collector, int light, Worn worn, ItemStack stack, EquipmentSlot slot) {
        if (!HumanoidArmorLayer.shouldRender(stack, slot)) return;
        var asset = stack.get(DataComponents.EQUIPPABLE).assetId().orElseThrow();
        var type = slot == EquipmentSlot.LEGS ? EquipmentClientInfo.LayerType.HUMANOID_LEGGINGS : EquipmentClientInfo.LayerType.HUMANOID;
        equipment.renderLayers(type, asset, models.get(slot), worn, stack, pose, collector, light, worn.outlineColor);
    }

    /** What armor models, vanilla's or another mod's, expect to be given, plus the illager it was made from. */
    static final class Worn extends HumanoidRenderState {
        final IllagerRenderState illager;

        Worn(IllagerRenderState from) {
            illager = from;
            entityType = from.entityType;
            x = from.x;
            y = from.y;
            z = from.z;
            ageInTicks = from.ageInTicks;
            boundingBoxWidth = from.boundingBoxWidth;
            boundingBoxHeight = from.boundingBoxHeight;
            eyeHeight = from.eyeHeight;
            distanceToCameraSq = from.distanceToCameraSq;
            isInvisible = from.isInvisible;
            isDiscrete = from.isDiscrete;
            partialTick = from.partialTick;
            bodyRot = from.bodyRot;
            yRot = from.yRot;
            xRot = from.xRot;
            deathTime = from.deathTime;
            walkAnimationPos = from.walkAnimationPos;
            walkAnimationSpeed = from.walkAnimationSpeed;
            scale = from.scale;
            ageScale = from.ageScale;
            ticksSinceKineticHitFeedback = from.ticksSinceKineticHitFeedback;
            isUpsideDown = from.isUpsideDown;
            isFullyFrozen = from.isFullyFrozen;
            isInWater = from.isInWater;
            hasRedOverlay = from.hasRedOverlay;
            isInvisibleToPlayer = from.isInvisibleToPlayer;
            pose = from.pose;
        }
    }

    /** Player armor in the illager's pose, stretched over its taller head and its deeper body with the robe. */
    static final class Fitted extends HumanoidModel<HumanoidRenderState> {
        private final IllagerModel<IllagerRenderState> wearer;
        private final ModelPart wearerBody, wearerRightArm, wearerLeftArm, wearerRightLeg, wearerLeftLeg;

        @SuppressWarnings("unchecked")
        Fitted(ModelPart root, IllagerModel<? extends IllagerRenderState> wearer) {
            super(root);
            this.wearer = (IllagerModel<IllagerRenderState>) wearer;
            wearerBody = wearer.root().getChild("body");
            wearerRightArm = wearer.root().getChild("right_arm");
            wearerLeftArm = wearer.root().getChild("left_arm");
            wearerRightLeg = wearer.root().getChild("right_leg");
            wearerLeftLeg = wearer.root().getChild("left_leg");
        }

        @Override
        public void setupAnim(HumanoidRenderState state) {
            resetPose();
            if (!(state instanceof Worn worn)) return;
            wearer.setupAnim(worn.illager);
            follow(head, wearer.getHead(), 1.02F, 1.25F, 1.02F);
            follow(body, wearerBody, 1.08F, 1, 1.5F);
            // folded arms are one separate part; the two real arms are hidden then, and their armor with them
            follow(rightArm, wearerRightArm, 1, 1, 1);
            follow(leftArm, wearerLeftArm, 1, 1, 1);
            follow(rightLeg, wearerRightLeg, 1, 1, 1);
            follow(leftLeg, wearerLeftLeg, 1, 1, 1);
        }

        private static void follow(ModelPart armor, ModelPart part, float scaleX, float scaleY, float scaleZ) {
            armor.visible = part.visible;
            armor.x = part.x;
            armor.y = part.y;
            armor.z = part.z;
            armor.xRot = part.xRot;
            armor.yRot = part.yRot;
            armor.zRot = part.zRot;
            armor.xScale = part.xScale * scaleX;
            armor.yScale = part.yScale * scaleY;
            armor.zScale = part.zScale * scaleZ;
        }
    }
}
