package mc.basalt.client.system.modules.world;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.system.modules.ai.AIControl;
import mc.basalt.client.system.modules.combat.Killaura;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.utils.HotbarSelection;
import mc.basalt.client.utils.InstantItemUse;
import mc.basalt.client.utils.TreeHarvest;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Chops visible stems via normal block breaking. Never holds the attack key or digs through obstacles. */
public final class AutoTree extends Module {
    private final DoubleSetting range = new DoubleSetting("砍树范围 / Range", 4.5, 1, 6, 0.5);
    private final BooleanSetting switchAxe = new BooleanSetting("自动选斧 / Select axe", true);
    private final BooleanSetting leaves = new BooleanSetting("要求天然树叶 / Require natural leaves", true);
    private final DoubleSetting reserve = new DoubleSetting("保留耐久 / Durability reserve", 5, 0, 64, 1);
    private BlockPos target;
    private Block log;
    private LocalPlayer owner;
    private int selected = -1, original = -1, wait, elapsed;

    public AutoTree() {
        super("AutoTree", "自动砍树", "用斧头砍伐附近可见的原木，优先树干底部。默认检查天然树叶并保留工具耐久。", Category.World);
        addSetting(range); addSetting(switchAxe); addSetting(leaves); addSetting(reserve);
    }

    @Override public void onDisable() { stop(); wait = 0; }

    public static boolean mining() {
        return Modules.initialized() && Modules.get().getByName("AutoTree") instanceof AutoTree tree
                && tree.isEnabled() && tree.target != null && tree.owner == tree.mc.player;
    }

    private void stop() {
        if (owner != null && owner == mc.player && mc.gameMode != null) {
            if (target != null && mc.gameMode.isDestroying()) mc.gameMode.stopDestroyBlock();
            if (original >= 0 && mc.player.getInventory().selected == selected) HotbarSelection.selectSlot(mc, original);
        }
        owner = null; target = null; log = null; original = selected = -1; elapsed = 0;
    }

    @EventHandler(priority = -20)
    public void tick(TickEvent.Pre event) {
        if (mc.player == null || mc.gameMode == null || mc.level == null || mc.screen != null
                || !mc.player.isAlive() || !mc.player.mayBuild() || mc.player.isSpectator() || mc.player.isPassenger()
                || mc.player.isUsingItem() || mc.options.keyUse.isDown() || mc.options.keyAttack.isDown()
                || mc.player.containerMenu != mc.player.inventoryMenu || !mc.player.inventoryMenu.getCarried().isEmpty()
                || AIControl.isMouseDetached() || AIControl.isMiningActive() || Killaura.isCombatActive()
                || InstantItemUse.moduleEnabled("Freecam") || InstantItemUse.moduleEnabled("Blink")) {
            stop(); return;
        }
        if (owner != null && (owner != mc.player || mc.player.getInventory().selected != selected)) {
            stop(); wait = 12; return;
        }
        if (wait > 0) { wait--; return; }
        double reach = Math.min(mc.player.blockInteractionRange(), range.get());
        if (target == null) {
            if (mc.gameMode.isDestroying()) return;
            int slot = axeSlot();
            if (slot < 0 || (target = findLog(reach)) == null) { stop(); wait = 5; return; }
            owner = mc.player;
            original = owner.getInventory().selected;
            selected = slot;
            log = mc.level.getBlockState(target).getBlock();
            HotbarSelection.selectSlot(mc, slot);
        }
        BlockHitResult hit = visible(target, reach);
        if (hit == null || !mc.level.getBlockState(target).is(log) || !usableAxe(mc.player.getMainHandItem())
                || ++elapsed > 400 || !mc.gameMode.continueDestroyBlock(target, hit.getDirection())) {
            stop(); wait = 4; return;
        }
        mc.player.swing(InteractionHand.MAIN_HAND);
        if (!mc.level.getBlockState(target).is(log)) { stop(); wait = 2; }
    }

    private int axeSlot() {
        if (usableAxe(mc.player.getMainHandItem())) return mc.player.getInventory().selected;
        if (switchAxe.get()) for (int slot = 0; slot < 9; slot++) {
            if (usableAxe(mc.player.getInventory().getItem(slot))) return slot;
        }
        return -1;
    }

    private boolean usableAxe(ItemStack item) {
        return TreeHarvest.usableAxe(item, reserve.get());
    }

    private BlockPos findLog(double reach) {
        int r = (int)Math.ceil(reach);
        BlockPos base = mc.player.blockPosition();
        BlockPos best = null;
        double score = Double.POSITIVE_INFINITY;
        for (BlockPos p : BlockPos.betweenClosed(base.offset(-r, -2, -r), base.offset(r, r + 1, r))) {
            if (!mc.level.hasChunkAt(p) || mc.level.isOutsideBuildHeight(p)) continue;
            BlockState state = mc.level.getBlockState(p);
            if (state.isAir() || !TreeHarvest.isTrunk(state)) continue;
            double distance = mc.player.distanceToSqr(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
            if (distance >= score || visible(p, reach) == null || leaves.get() && !TreeHarvest.hasCanopy(mc.level, p, state.getBlock())) continue;
            score = distance;
            best = p.immutable();
        }
        return best;
    }

    private BlockHitResult visible(BlockPos pos, double reach) {
        if (!mc.level.hasChunkAt(pos) || !mc.level.getWorldBorder().isWithinBounds(pos)
                || pos.equals(mc.player.blockPosition().below()) || mc.level.getBlockState(pos).getDestroySpeed(mc.level, pos) < 0) return null;
        Vec3 eye = mc.player.getEyePosition();
        BlockHitResult hit = mc.level.clip(new ClipContext(eye, Vec3.atCenterOf(pos), ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, mc.player));
        return hit.getType() == HitResult.Type.BLOCK && pos.equals(hit.getBlockPos())
                && eye.distanceToSqr(hit.getLocation()) <= reach * reach ? hit : null;
    }
}
