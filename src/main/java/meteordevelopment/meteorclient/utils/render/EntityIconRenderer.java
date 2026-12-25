/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.utils.render;

import com.mojang.blaze3d.systems.RenderSystem;
import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.utils.Utils;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.DiffuseLighting;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.passive.GoatEntity;
import net.minecraft.entity.passive.SquidEntity;
import net.minecraft.util.math.RotationAxis;
import org.joml.Quaternionf;
import org.lwjgl.opengl.GL11;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * Renders an arbitrary entity model as a small icon for GUI lists (for example the entity type
 * selector). This is a scaled-down variant of the entity rendering used by the entity tooltip:
 * the entity is rendered with its real model and renderer instead of a spawn egg or other item
 * stand-in, so entities that cannot be spawned with an egg still get a recognizable icon.
 */
public final class EntityIconRenderer {
    private EntityIconRenderer() {}

    public static void render(DrawContext context, Entity entity, double x, double y, double cellWidth, double cellHeight) {
        if (entity == null || mc.player == null || mc.world == null) return;

        // Clip the model to its icon cell in addition to scaling it down, so a tall/wide model
        // (ghast, squid, dragon, …) can never spill over neighbouring rows or the rest of the page.
        int[] previousScissor = new int[4];
        boolean scissorWasEnabled = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        if (scissorWasEnabled) GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, previousScissor);

        int clipX = (int) Math.round(x);
        int clipY = (int) Math.round(Utils.getWindowHeight() - y - cellHeight);
        int clipWidth = (int) Math.round(cellWidth);
        int clipHeight = (int) Math.round(cellHeight);
        if (scissorWasEnabled) {
            int x1 = Math.max(clipX, previousScissor[0]);
            int y1 = Math.max(clipY, previousScissor[1]);
            int x2 = Math.min(clipX + clipWidth, previousScissor[0] + previousScissor[2]);
            int y2 = Math.min(clipY + clipHeight, previousScissor[1] + previousScissor[3]);
            clipX = x1;
            clipY = y1;
            clipWidth = Math.max(0, x2 - x1);
            clipHeight = Math.max(0, y2 - y1);
        }
        // Entity rendering changes global GL state (depth test/mask, culling, blend, shader
        // colour). Save it and restore it afterwards, otherwise later GUI passes (notably the
        // vanilla-font text queue rendered in the next screen) can become invisible.
        boolean previousDepthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean previousDepthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        boolean previousCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        boolean previousBlend = GL11.glIsEnabled(GL11.GL_BLEND);

        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        GL11.glScissor(clipX, clipY, clipWidth, clipHeight);
        try {
            renderModel(context, entity, x, y, cellWidth, cellHeight);
        } finally {
            GL11.glScissor(previousScissor[0], previousScissor[1], previousScissor[2], previousScissor[3]);
            if (!scissorWasEnabled) GL11.glDisable(GL11.GL_SCISSOR_TEST);

            GL11.glDepthMask(previousDepthMask);
            if (previousDepthTest) GL11.glEnable(GL11.GL_DEPTH_TEST); else GL11.glDisable(GL11.GL_DEPTH_TEST);
            if (previousCull) GL11.glEnable(GL11.GL_CULL_FACE); else GL11.glDisable(GL11.GL_CULL_FACE);
            if (previousBlend) GL11.glEnable(GL11.GL_BLEND); else GL11.glDisable(GL11.GL_BLEND);
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        }
    }

    private static void renderModel(DrawContext context, Entity entity, double x, double y, double cellWidth, double cellHeight) {
        MatrixStack matrices = context.getMatrices();
        float base = (float) Math.min(cellWidth, cellHeight) * 0.80f;
        float maxDimension = Math.max(entity.getWidth(), entity.getHeight());
        boolean squid = entity instanceof SquidEntity;
        // Squids have a tall tentacle model that extends well beyond their 0.8x0.8 bounding box;
        // render them smaller and higher so the icon fits its cell. Other entities are sized by
        // their bounding box, with a minimum denominator so tiny fish/items remain recognizable.
        float scale = squid ? base / 2.1f : base / Math.max(0.40f, maxDimension);

        DiffuseLighting.disableGuiDepthLighting();
        matrices.push();

        matrices.translate(x + cellWidth / 2.0, y + cellHeight * (squid ? 0.66 : 0.84), 1050.0);
        matrices.scale(1f, 1f, -1f);
        matrices.translate(0, 0, 1000);
        matrices.scale(scale, scale, scale);

        Quaternionf rotation = RotationAxis.POSITIVE_Z.rotationDegrees(180f);
        Quaternionf tilt = RotationAxis.POSITIVE_X.rotationDegrees(-10f);
        rotation.mul(tilt);
        matrices.multiply(rotation);

        float yaw = 35f;
        entity.setYaw(yaw);
        entity.setHeadYaw(yaw);
        entity.setPitch(0f);
        entity.age = 0;
        if (entity instanceof LivingEntity living) {
            living.bodyYaw = yaw;
            living.headYaw = yaw;
            if (entity instanceof GoatEntity) living.headYaw = yaw;
        }

        EntityRenderDispatcher dispatcher = mc.getEntityRenderDispatcher();
        tilt.conjugate();
        dispatcher.setRotation(tilt);
        dispatcher.setRenderShadows(false);

        VertexConsumerProvider.Immediate immediate = mc.getBufferBuilders().getEntityVertexConsumers();
        try {
            dispatcher.render(entity, 0, 0, 0, 0f, 1f, matrices, immediate, 15728880);
            immediate.draw();
        } catch (Throwable t) {
            // Some entities cannot be rendered outside their normal environment; never let one
            // bad icon break the whole GUI screen.
            MeteorClient.LOG.debug("Could not render entity icon for {}: {}", entity.getType(), t.toString());
            immediate.draw();
        } finally {
            dispatcher.setRenderShadows(true);
        }

        matrices.pop();
        DiffuseLighting.enableGuiDepthLighting();
    }
}
