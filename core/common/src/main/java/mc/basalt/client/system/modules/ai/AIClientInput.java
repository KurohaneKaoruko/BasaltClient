package mc.basalt.client.system.modules.ai;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import org.lwjgl.glfw.GLFW;

/** An account keeps its controller when made foreground; human input always wins. */
final class AIClientInput {
    private Input previous;
    private LocalPlayer owner;
    private boolean aimed;
    private float yaw, pitch;

    boolean prepare(LocalPlayer player, Input automated, boolean working, boolean ownStorage) {
        Minecraft client = Minecraft.getInstance();
        boolean storageScreen = ownStorage && client.screen instanceof AbstractContainerScreen<?> screen
                && screen.getMenu() == player.containerMenu;
        if (!working || client.screen != null && !storageScreen) { release(automated); return false; }
        if (owner != null && owner != player) release(automated);
        if (previous == null) { previous = player.input; owner = player; }
        player.input = automated;
        return true;
    }

    boolean manualInput(LocalPlayer player) {
        Minecraft client = Minecraft.getInstance();
        if (!client.isWindowActive() || client.screen != null) return false;
        var options = client.options;
        for (KeyMapping key : new KeyMapping[]{options.keyUp, options.keyDown, options.keyLeft, options.keyRight,
                options.keyJump, options.keyShift, options.keySprint, options.keyDrop, options.keySwapOffhand}) {
            InputConstants.Key binding = InputConstants.getKey(key.saveString());
            if (binding.getType() == InputConstants.Type.KEYSYM && binding.getValue() >= 0
                    && InputConstants.isKeyDown(client.getWindow().getWindow(), binding.getValue())) return true;
        }
        return aimed && (Math.abs(net.minecraft.util.Mth.wrapDegrees(player.getYRot() - yaw)) > 3
                || Math.abs(player.getXRot() - pitch) > 3);
    }

    void aimed(LocalPlayer player) { yaw = player.getYRot(); pitch = player.getXRot(); aimed = true; }

    void release(Input automated) {
        if (owner != null && owner.input == automated && previous != null) owner.input = previous;
        previous = null; owner = null; aimed = false;
    }
}
