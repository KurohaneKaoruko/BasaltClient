/* SPDX-License-Identifier: GPL-3.0-only
 * Adapted from Tandem's RenderContext by releaseofliability (GPL-3.0).
 * Ported to the pre-extraction Minecraft 1.21.1 renderer.
 */
package mc.basalt.client.session;

import com.mojang.blaze3d.vertex.VertexBuffer;
import mc.basalt.client.mixin.session.LevelRendererSessionAccess;
import mc.basalt.client.mixin.session.GameRendererSessionAccess;
import mc.basalt.client.mixin.session.MinecraftSessionAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.MapRenderer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.LevelRenderer;

final class SessionRenderContext implements AutoCloseable {
    final LevelRenderer renderer;
    private final MapRenderer maps;
    private final ItemInHandRenderer hands;
    private final boolean owned;
    private boolean closed;
    private int width;
    private int height;

    private SessionRenderContext(Minecraft mc, LevelRenderer renderer, MapRenderer maps, ItemInHandRenderer hands, boolean owned) {
        this.renderer = renderer;
        this.maps = maps;
        this.hands = hands;
        this.owned = owned;
        width = mc.getWindow().getWidth();
        height = mc.getWindow().getHeight();
    }

    static SessionRenderContext current(Minecraft mc) {
        return new SessionRenderContext(mc, mc.levelRenderer, mc.gameRenderer.getMapRenderer(), mc.gameRenderer.itemInHandRenderer, false);
    }

    static SessionRenderContext create(Minecraft mc) {
        LevelRenderer renderer = new LevelRenderer(mc, mc.getEntityRenderDispatcher(),
                mc.getBlockEntityRenderDispatcher(), mc.renderBuffers());
        SessionRenderContext result = new SessionRenderContext(mc, renderer,
                new MapRenderer(mc.getTextureManager(), mc.getMapDecorationTextures()),
                new ItemInHandRenderer(mc, mc.getEntityRenderDispatcher(), mc.getItemRenderer()), true);
        try {
            renderer.onResourceManagerReload(mc.getResourceManager());
            renderer.resize(result.width, result.height);
            return result;
        } catch (RuntimeException failure) {
            result.close();
            throw failure;
        }
    }

    void bind(Minecraft mc) {
        ((MinecraftSessionAccess) mc).basalt$sessionsRenderer(renderer);
        ((GameRendererSessionAccess) mc.gameRenderer).basalt$sessionsMaps(maps);
        ((GameRendererSessionAccess) mc.gameRenderer).basalt$sessionsHands(hands);
    }

    void resize(Minecraft mc) {
        int newWidth = mc.getWindow().getWidth();
        int newHeight = mc.getWindow().getHeight();
        if (width != newWidth || height != newHeight) {
            renderer.resize(newWidth, newHeight);
            width = newWidth;
            height = newHeight;
        }
    }

    void reload(Minecraft mc) {
        if (!closed) {
            renderer.onResourceManagerReload(mc.getResourceManager());
            renderer.allChanged();
        }
    }

    boolean owned() {
        return owned;
    }

    @Override
    public void close() {
        if (closed) return;
        // The launcher renderer is reusable, but its old world must still release chunk buffers.
        renderer.setLevel(null);
        maps.resetData();
        if (!owned) return;
        closed = true;
        // LevelRenderer.close alone does not dispose the 1.21.1 chunk dispatcher or sky VBOs.
        renderer.close();
        maps.close();
        LevelRendererSessionAccess access = (LevelRendererSessionAccess) renderer;
        closeBuffer(access.basalt$sessionsStars());
        closeBuffer(access.basalt$sessionsSky());
        closeBuffer(access.basalt$sessionsDarkSky());
        closeBuffer(access.basalt$sessionsClouds());
    }

    private static void closeBuffer(VertexBuffer buffer) {
        if (buffer != null) buffer.close();
    }
}
