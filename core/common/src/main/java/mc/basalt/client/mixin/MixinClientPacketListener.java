package mc.basalt.client.mixin;

import mc.basalt.client.system.commands.CommandManager;
import mc.basalt.client.worlddownload.WorldDownloadService;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 聊天命令拦截（加载器无关）：以 "." 开头的消息交给命令系统处理。
 */
@Mixin(ClientPacketListener.class)
public class MixinClientPacketListener {
    @Inject(method = "handlePlayerChat", at = @At("RETURN"))
    private void basalt$readAiChat(net.minecraft.network.protocol.game.ClientboundPlayerChatPacket packet, CallbackInfo ci) {
        if (net.minecraft.client.Minecraft.getInstance().isSameThread())
            mc.basalt.client.system.modules.ai.AIControl.receiveChat(packet.sender(), packet.body().content());
    }

    @Inject(method = "handleDisguisedChat", at = @At("RETURN"))
    private void basalt$readAiUnsignedChat(net.minecraft.network.protocol.game.ClientboundDisguisedChatPacket packet, CallbackInfo ci) {
        if (net.minecraft.client.Minecraft.getInstance().isSameThread())
            mc.basalt.client.system.modules.ai.AIControl.receiveChat(null, packet.message().getString());
    }

    @Inject(method = "handleSystemChat", at = @At("RETURN"))
    private void basalt$readAiServerChat(net.minecraft.network.protocol.game.ClientboundSystemChatPacket packet, CallbackInfo ci) {
        if (!packet.overlay() && net.minecraft.client.Minecraft.getInstance().isSameThread())
            mc.basalt.client.system.modules.ai.AIControl.receiveChat(null, packet.content().getString());
    }

    @Inject(method = "handleLevelChunkWithLight", at = @At("RETURN"))
    private void basalt$downloadChunk(ClientboundLevelChunkWithLightPacket packet, CallbackInfo ci) {
        WorldDownloadService.chunkPacket(packet);
    }

    @Inject(method = "handleBlockEntityData", at = @At("RETURN"))
    private void basalt$downloadBlockEntity(ClientboundBlockEntityDataPacket packet, CallbackInfo ci) {
        WorldDownloadService.blockEntityPacket(packet);
    }

    @Inject(method = "handleOpenScreen", at = @At("RETURN"))
    private void basalt$trackDownloadedContainer(CallbackInfo ci) { WorldDownloadService.openedContainer(); }

    @Inject(method = "handleContainerContent", at = @At("RETURN"))
    private void basalt$downloadContainerContents(net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket packet, CallbackInfo ci) {
        WorldDownloadService.containerChanged(packet.getContainerId(), true);
    }

    @Inject(method = "handleContainerSetSlot", at = @At("RETURN"))
    private void basalt$downloadContainerSlot(net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket packet, CallbackInfo ci) {
        WorldDownloadService.containerChanged(packet.getContainerId(), false);
    }

    @Inject(method = "handleMapItemData", at = @At("RETURN"))
    private void basalt$downloadMap(net.minecraft.network.protocol.game.ClientboundMapItemDataPacket packet, CallbackInfo ci) {
        WorldDownloadService.mapPacket(packet);
    }

    @Inject(method = "handleBlockUpdate", at = @At("HEAD"))
    private void basalt$invalidateDownloadedContainer(net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket packet, CallbackInfo ci) {
        WorldDownloadService.blockChanging(packet.getPos(), packet.getBlockState());
    }

    @Inject(method = "handleChunkBlocksUpdate", at = @At("HEAD"))
    private void basalt$invalidateDownloadedContainers(net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket packet, CallbackInfo ci) {
        if (net.minecraft.client.Minecraft.getInstance().isSameThread()) packet.runUpdates(WorldDownloadService::blockChanging);
    }
    @Inject(method = "sendChat", at = @At("HEAD"), cancellable = true)
    private void onSendChat(String message, CallbackInfo ci) {
        if (CommandManager.tryHandle(message)) {
            ci.cancel();
        }
    }
}
