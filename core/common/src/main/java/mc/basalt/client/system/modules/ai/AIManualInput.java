package mc.basalt.client.system.modules.ai;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.concurrent.atomic.AtomicReference;

/** One local takeover. Only the integrated server touches the live player and inventory. */
final class AIManualInput {
    record Keys(float yaw, float pitch, int forward, int left, boolean jump, boolean sneak,
                boolean sprint, boolean attack, boolean use, int slot, long time) { }
    record Inventory(ItemStack[] items, int selected, float health, int food) { }
    volatile Keys keys;
    volatile Inventory inventory;
    record Swap(int source, int slot, Inventory expected) { }
    final AtomicReference<Swap> swap = new AtomicReference<>();
    volatile boolean failed;
    private BlockHitResult mining;
    private float progress;
    private int useDelay;
    private boolean using;

    void release(AIPlayerEntity player) {
        player.xxa = player.zza = 0;
        player.setJumping(false);
        player.setShiftKeyDown(false);
        player.setSprinting(false);
        stopMining(player);
        if (using && player.isUsingItem()) player.releaseUsingItem();
        using = false;
    }

    void tick(AIPlayerEntity player) {
        var inv = player.getInventory();
        Keys input = keys;
        if (input == null || System.nanoTime() - input.time() > 350_000_000L || !player.isAlive()) {
            release(player);
        } else {
            if (input.slot() >= 0 && input.slot() < 9 && inv.selected != input.slot()) {
                release(player);
                inv.selected = input.slot();
            }
            player.setYRot(input.yaw()); player.setYHeadRot(input.yaw()); player.setXRot(input.pitch());
            player.setShiftKeyDown(input.sneak());
            player.setSprinting(input.sprint() && input.forward() > 0 && !input.sneak() && player.getFoodData().getFoodLevel() > 6);
            float speed = input.sneak() ? 0.3f : player.isUsingItem() ? 0.2f : 1f;
            player.zza = input.forward() * speed; player.xxa = input.left() * speed;
            player.setJumping(input.jump());
            if (input.jump() && player.onGround()) player.jumpFromGround();
            if (!input.use()) {
                if (using && player.isUsingItem()) player.releaseUsingItem();
                using = false; useDelay = 0;
            }
            if (input.attack() && !player.isUsingItem()) attack(player);
            else {
                stopMining(player);
                if (input.use() && !player.isUsingItem() && useDelay-- <= 0) use(player);
            }
        }
        Swap move = swap.getAndSet(null);
        if (move != null && move.source() >= 9 && move.source() < 36 && move.slot() >= 0 && move.slot() < 9
                && player.containerMenu == player.inventoryMenu && player.inventoryMenu.getCarried().isEmpty() && player.isAlive()
                && ItemStack.matches(move.expected().items()[move.source()], inv.getItem(move.source()))
                && ItemStack.matches(move.expected().items()[move.slot()], inv.getItem(move.slot()))) {
            player.inventoryMenu.clicked(move.source(), move.slot(), ClickType.SWAP, player);
            player.inventoryMenu.broadcastChanges();
        }
        if (inventory == null || move != null || player.tickCount % 4 == 0 || inventory.selected() != inv.selected) {
            ItemStack[] copy = new ItemStack[36];
            for (int i = 0; i < copy.length; i++) copy[i] = inv.getItem(i).copy();
            inventory = new Inventory(copy, inv.selected, player.getHealth(), player.getFoodData().getFoodLevel());
        }
    }

    private void use(AIPlayerEntity player) {
        useDelay = 4;
        var level = player.serverLevel();
        var stack = player.getMainHandItem();
        BlockHitResult hit = AIPlayerActor.sight(player);
        if (hit.getType() == HitResult.Type.BLOCK && AIPlayerPlatform.canReach(player, hit.getBlockPos())
                && level.mayInteract(player, hit.getBlockPos()) && level.getWorldBorder().isWithinBounds(hit.getBlockPos())) {
            var result = player.gameMode.useItemOn(player, level, stack, InteractionHand.MAIN_HAND, hit);
            // A simulated player has no client menu connection. Do not strand items in an unseen menu.
            if (player.containerMenu != player.inventoryMenu) player.closeContainer();
            if (result.consumesAction()) {
                player.swing(InteractionHand.MAIN_HAND); using = player.isUsingItem(); return;
            }
        }
        if (!stack.isEmpty()) {
            player.gameMode.useItem(player, level, stack, InteractionHand.MAIN_HAND);
            using = player.isUsingItem();
        }
    }

    private void attack(AIPlayerEntity player) {
        BlockHitResult hit = AIPlayerActor.sight(player);
        Vec3 eye = player.getEyePosition(), end = eye.add(player.getLookAngle().scale(3));
        LivingEntity closest = null;
        double distance = Math.min(9, eye.distanceToSqr(hit.getLocation()));
        for (var entity : player.serverLevel().getEntities(player, player.getBoundingBox().expandTowards(end.subtract(eye)).inflate(1))) {
            if (!(entity instanceof LivingEntity living) || !living.isAlive() || !living.isPickable()) continue;
            var point = entity.getBoundingBox().inflate(entity.getPickRadius()).clip(eye, end);
            if (point.isPresent() && eye.distanceToSqr(point.get()) < distance) {
                closest = living; distance = eye.distanceToSqr(point.get());
            }
        }
        if (closest != null) {
            stopMining(player);
            if (!(closest instanceof Player) && player.getAttackStrengthScale(0.5f) >= 1 && player.hasLineOfSight(closest)) {
                player.attack(closest); player.swing(InteractionHand.MAIN_HAND);
            }
            return;
        }
        BlockPos pos = hit.getBlockPos();
        var level = player.serverLevel();
        var state = level.getBlockState(pos);
        if (hit.getType() != HitResult.Type.BLOCK || !AIPlayerPlatform.canReach(player, pos) || !level.mayInteract(player, pos)
                || !level.getWorldBorder().isWithinBounds(pos) || state.getDestroySpeed(level, pos) < 0) {
            stopMining(player); return;
        }
        if (mining == null || !pos.equals(mining.getBlockPos())) {
            stopMining(player); mining = hit;
            dig(player, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK);
        }
        player.swing(InteractionHand.MAIN_HAND);
        progress += state.getDestroyProgress(player, level, pos);
        if (level.getBlockState(pos) != state) { mining = null; progress = 0; }
        else if (progress >= 1) {
            dig(player, ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK);
            mining = null; progress = 0;
        }
    }

    private void stopMining(AIPlayerEntity player) {
        if (mining != null) dig(player, ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK);
        mining = null; progress = 0;
    }

    private void dig(AIPlayerEntity player, ServerboundPlayerActionPacket.Action action) {
        player.gameMode.handleBlockBreakAction(mining.getBlockPos(), action, mining.getDirection(), player.serverLevel().getMaxBuildHeight(), 0);
    }
}
