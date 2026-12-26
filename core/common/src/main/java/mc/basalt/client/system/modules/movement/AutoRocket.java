package mc.basalt.client.system.modules.movement;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.utils.InstantItemUse;
import mc.basalt.client.utils.RocketItems;
import net.minecraft.world.item.Items;

/** Automatically boosts an existing elytra glide, without changing abilities or flight physics. */
public final class AutoRocket extends Module {
    private final DoubleSetting interval = new DoubleSetting("补推间隔tick", 40, 10, 200, 1);
    private final BooleanSetting onlySlow = new BooleanSetting("仅低速补推", true);
    private final DoubleSetting speed = new DoubleSetting("低速阈值(格/tick)", 1.0, 0.1, 3.0, 0.1);
    private final BooleanSetting safeRockets = new BooleanSetting("仅无爆炸烟花", true);
    private final BooleanSetting offhand = new BooleanSetting("允许副手", true);
    private Object owner;
    private Object world;
    private int cooldown;

    public AutoRocket() {
        super("AutoRocket", "鞘翅自动烟花", "鞘翅滑翔时自动使用烟花补推；支持间隔、低速触发和原栏位恢复。", Category.Movement);
        addSetting(interval);
        addSetting(onlySlow);
        addSetting(speed);
        addSetting(safeRockets);
        addSetting(offhand);
    }

    @Override
    public void onEnable() {
        reset();
    }

    @Override
    public void onDisable() {
        reset();
    }

    @EventHandler
    public void onTick(TickEvent.Pre event) {
        if (owner != mc.player || world != mc.level) {
            reset();
            owner = mc.player;
            world = mc.level;
        }
        if (cooldown > 0) cooldown--;
        if (cooldown > 0 || !InstantItemUse.canInteract(mc) || !mc.player.isFallFlying()
                || ElytraFly.isControlling(mc.player)
                || mc.player.onGround() || mc.player.isInWater() || mc.player.isInLava()
                || mc.options.keyUse.isDown() || mc.options.keyAttack.isDown()) return;
        double limit = speed.get();
        if (onlySlow.get() && mc.player.getDeltaMovement().lengthSqr() >= limit * limit) return;
        InstantItemUse.use(mc, stack -> stack.is(Items.FIREWORK_ROCKET)
                && (!safeRockets.get() || RocketItems.isNonExplosiveRocket(stack)), offhand.get());
        cooldown = interval.get().intValue();
    }

    private void reset() {
        owner = null;
        world = null;
        cooldown = 0;
    }
}
