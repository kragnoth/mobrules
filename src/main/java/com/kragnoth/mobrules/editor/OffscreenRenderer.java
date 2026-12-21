package com.kragnoth.mobrules.editor;

import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.vertex.PoseStack;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Projection;
import net.minecraft.client.renderer.ProjectionMatrixBuffer;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4fStack;
import org.joml.Quaternionf;

/**
 * Renders entities and items into an off-screen texture using the game's own renderers, so modded
 * models, armor layers and the currently loaded resource packs all show exactly as in game.
 * Must be called on the render thread. The PNG arrives a frame or so later, once the GPU has copied the
 * texture back, so wait for the returned future on another thread.
 */
final class OffscreenRenderer {
    private static final int FULL_BRIGHT = 0xF000F0;
    private static TextureTarget target;
    private static Projection projection;
    private static ProjectionMatrixBuffer projectionBuffer;

    private OffscreenRenderer() {}

    private static TextureTarget target(int w, int h) {
        if (target == null) target = new TextureTarget("Mob Rules editor", w, h, true);
        else if (target.width != w || target.height != h) target.resize(w, h);
        return target;
    }

    private interface Draw {
        /** Submit to the dispatcher's node storage; capture() renders it. */
        void draw(PoseStack pose, FeatureRenderDispatcher features);
    }

    /** Same setup as vanilla's picture-in-picture GUI renderers, into our own target. */
    private static CompletableFuture<byte[]> capture(int w, int h, Draw draw) {
        Minecraft mc = Minecraft.getInstance();
        TextureTarget t = target(w, h);
        if (projection == null) {
            projection = new Projection();
            projectionBuffer = new ProjectionMatrixBuffer("Mob Rules editor");
        }
        RenderSystem.getDevice().createCommandEncoder().clearColorAndDepthTextures(t.getColorTexture(), 0, t.getDepthTexture(), 1.0);

        RenderSystem.backupProjectionMatrix();
        projection.setupOrtho(-1000f, 1000f, w, h, true);
        RenderSystem.setProjectionMatrix(projectionBuffer.getBuffer(projection), ProjectionType.ORTHOGRAPHIC);
        Matrix4fStack mv = RenderSystem.getModelViewStack();
        mv.pushMatrix();
        mv.identity();
        var oldColor = RenderSystem.outputColorTextureOverride;
        var oldDepth = RenderSystem.outputDepthTextureOverride;
        RenderSystem.outputColorTextureOverride = t.getColorTextureView();
        RenderSystem.outputDepthTextureOverride = t.getDepthTextureView();
        try {
            FeatureRenderDispatcher features = mc.gameRenderer.getFeatureRenderDispatcher();
            draw.draw(new PoseStack(), features);
            features.renderAllFeatures();
            mc.renderBuffers().bufferSource().endBatch();
        } finally {
            RenderSystem.outputColorTextureOverride = oldColor;
            RenderSystem.outputDepthTextureOverride = oldDepth;
            mv.popMatrix();
            RenderSystem.restoreProjectionMatrix();
            mc.gameRenderer.getLighting().setupFor(Lighting.Entry.ITEMS_3D);
        }
        return readPng(t.getColorTexture(), w, h);
    }

    /** Like Screenshot.takeScreenshot, but keeps the alpha channel. */
    private static CompletableFuture<byte[]> readPng(GpuTexture tex, int w, int h) {
        CompletableFuture<byte[]> out = new CompletableFuture<>();
        int pixel = tex.getFormat().pixelSize();
        GpuBuffer buffer = RenderSystem.getDevice().createBuffer(() -> "Mob Rules editor readback",
                GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST, (long) w * h * pixel);
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        encoder.copyTextureToBuffer(tex, buffer, 0L, () -> {
            try (NativeImage img = new NativeImage(w, h, false)) {
                try (GpuBuffer.MappedView read = encoder.mapBuffer(buffer, true, false)) {
                    for (int y = 0; y < h; y++) {
                        for (int x = 0; x < w; x++) img.setPixelABGR(x, h - y - 1, read.data().getInt((x + y * w) * pixel));
                    }
                }
                out.complete(png(img));
            } catch (Throwable ex) {
                out.completeExceptionally(ex);
            } finally {
                buffer.close();
            }
        }, 0);
        return out;
    }

    /** NativeImage only writes PNGs to files. */
    private static byte[] png(NativeImage img) throws IOException {
        Path tmp = Files.createTempFile("mobrules", ".png");
        try {
            img.writeToFile(tmp);
            return Files.readAllBytes(tmp);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    /**
     * @param yaw   degrees, 0 = facing the camera
     * @param pitch degrees, positive looks down on the mob
     */
    static CompletableFuture<byte[]> entity(LivingEntity e, int w, int h, float yaw, float pitch) {
        return capture(w, h, (pose, features) -> {
            float bbH = e.getBbHeight(), bbW = e.getBbWidth();
            float extent = Math.max(bbH, bbW * 1.3f);
            float scale = Math.min(w, h) * 0.62f / Math.max(0.3f, extent);
            e.yBodyRot = 180f + yaw;
            e.yBodyRotO = e.yBodyRot;
            e.setYRot(180f + yaw);
            e.yRotO = e.getYRot();
            e.setXRot(0f);
            e.xRotO = 0f;
            e.yHeadRot = e.getYRot();
            e.yHeadRotO = e.yHeadRot;
            Quaternionf rotation = new Quaternionf().rotateZ((float) Math.PI);
            Quaternionf tilt = new Quaternionf().rotateX(pitch * (float) (Math.PI / 180.0));
            rotation.mul(tilt);

            Minecraft mc = Minecraft.getInstance();
            var dispatcher = mc.getEntityRenderDispatcher();
            EntityRenderer<? super LivingEntity, ?> renderer = dispatcher.getRenderer(e);
            EntityRenderState state = renderer.createRenderState(e, 1f);
            state.shadowPieces.clear();
            state.outlineColor = 0;
            state.lightCoords = FULL_BRIGHT;

            mc.gameRenderer.getLighting().setupFor(Lighting.Entry.ENTITY_IN_UI);
            pose.translate(w / 2f, h * 0.56f, 0f);
            pose.scale(scale, scale, -scale);
            pose.translate(0f, bbH / 2f + 0.0625f, 0f);
            pose.mulPose(rotation);
            CameraRenderState camera = new CameraRenderState();
            camera.orientation = tilt.conjugate(new Quaternionf()).rotateY((float) Math.PI);
            dispatcher.submit(state, camera, 0.0, 0.0, 0.0, pose, features.getSubmitNodeStorage());
        });
    }

    static CompletableFuture<byte[]> item(ItemStack stack, int size) {
        return capture(size, size, (pose, features) -> {
            Minecraft mc = Minecraft.getInstance();
            ItemStackRenderState state = new ItemStackRenderState();
            mc.getItemModelResolver().updateForTopItem(state, stack, ItemDisplayContext.GUI, mc.level, null, 0);
            mc.gameRenderer.getLighting().setupFor(state.usesBlockLight() ? Lighting.Entry.ITEMS_3D : Lighting.Entry.ITEMS_FLAT);
            pose.translate(size / 2f, size / 2f, 0f);
            pose.scale(size, -size, size);
            state.submit(pose, features.getSubmitNodeStorage(), FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 0);
        });
    }
}
