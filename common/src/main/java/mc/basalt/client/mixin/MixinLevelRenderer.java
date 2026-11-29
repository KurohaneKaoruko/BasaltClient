package mc.basalt.client.mixin;

import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import com.mojang.blaze3d.vertex.PoseStack;
import mc.basalt.client.BasaltClient;
import mc.basalt.client.event.EventBus;
import mc.basalt.client.event.events.Render3DEvent;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 26.3：世界渲染入口 render(GraphicsResourceAllocator, boolean, CameraRenderState, GpuBufferSlice, Vector4f, boolean, boolean)。
 * 渲染结束后用 CameraRenderState.viewRotationMatrix 构造矩阵栈发出 Render3DEvent（camera 字段留空）。
 */
@Mixin(LevelRenderer.class)
public class MixinLevelRenderer {
    @Inject(method = "render", at = @At("RETURN"))
    private void onRender(GraphicsResourceAllocator allocator, boolean renderBlockOutline, CameraRenderState cameraState,
            GpuBufferSlice bufferSlice, Vector4f fogColor, boolean renderFog, boolean renderSky, CallbackInfo ci) {
        DeltaTracker tickCounter = BasaltClient.MC == null ? null : BasaltClient.MC.getDeltaTracker();
        if (tickCounter != null && cameraState != null) {
            PoseStack matrixStack = new PoseStack();
            matrixStack.mulPose(cameraState.viewRotationMatrix);
            EventBus.post(new Render3DEvent(matrixStack, tickCounter.getGameTimeDeltaPartialTick(true), null));
        }
    }
}
