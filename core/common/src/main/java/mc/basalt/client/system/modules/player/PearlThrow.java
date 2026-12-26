package mc.basalt.client.system.modules.player;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.KeyEvent;
import mc.basalt.client.system.config.MacroManager;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.system.modules.ai.AIControl;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.KeybindSetting;
import mc.basalt.client.utils.InstantItemUse;
import net.minecraft.world.item.Items;
import org.lwjgl.glfw.GLFW;

/** A press triggers one pearl use; vanilla cooldown and server inventory updates remain authoritative. */
public final class PearlThrow extends Module {
    private final KeybindSetting throwKey = new KeybindSetting("投掷按键", GLFW.GLFW_KEY_V);
    private final BooleanSetting offhand = new BooleanSetting("允许副手", true);

    public PearlThrow() {
        super("PearlThrow", "一键珍珠", "开启后按 V（可改绑）投掷快捷栏或副手珍珠，立即切回原栏位。", Category.Player);
        addSetting(throwKey);
        addSetting(offhand);
    }

    @EventHandler
    public void onKey(KeyEvent event) {
        if (!isEnabled() || event.isCancelled() || event.getAction() != GLFW.GLFW_PRESS
                || throwKey.get() < 0 || event.getKey() != throwKey.get() || shortcutConflicts(event)
                || !InstantItemUse.canInteract(mc)
                || mc.options.keyUse.isDown() || mc.options.keyAttack.isDown()) return;
        if (InstantItemUse.use(mc, stack -> stack.is(Items.ENDER_PEARL), offhand.get())) event.cancel();
    }

    private boolean shortcutConflicts(KeyEvent event) {
        int key = event.getKey();
        if (MacroManager.get().isKeyBound(key) || AIControl.hasShortcutBinding(key)) return true;
        for (Module module : Modules.get().getAll()) if (module.getKey() == key) return true;
        for (var mapping : mc.options.keyMappings) if (mapping.matches(key, event.getScanCode())) return true;
        return false;
    }
}
