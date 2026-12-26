package mc.basalt.addons.tfc.station;

import mc.basalt.client.system.modules.ai.AIScriptTask;
import net.dries007.tfc.common.blockentities.CrucibleBlockEntity;
import net.dries007.tfc.common.container.CrucibleContainer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** One ordinary hotbar swap at a time. Never pick up a cursor stack or handle other menus. */
final class CrucibleTask extends StationTask<CrucibleBlockEntity> {
    private enum Phase { OPEN, OPENING, READY, PROCESS, RETRIEVE, VERIFY }
    private final boolean casting;
    private Phase phase = Phase.OPEN;
    private CrucibleBlockEntity pot;
    private CrucibleContainer menu;
    private ItemStack source;
    private StationAccess.Melt recipe;
    private Fluid fluid;
    private int selected, hotbar, before, units, heldCount;
    CrucibleTask(AIScriptTask.Config config, boolean casting) {
        super(config, CrucibleBlockEntity.class);
        this.casting = casting;
    }
    @Override public boolean owns(LocalPlayer player) {
        return pot != null && player.containerMenu instanceof CrucibleContainer current && current.getBlockEntity() == pot
                && (menu == current || menu == null && phase == Phase.OPENING);
    }
    @Override public void release(LocalPlayer player) {
        if (owns(player) && player.containerMenu.getCarried().isEmpty()) player.closeContainer();
        super.release(player);
        pot = null;
        menu = null;
    }
    @Override Progress work(ClientLevel level, LocalPlayer player, MultiPlayerGameMode mode, CrucibleBlockEntity machine, BlockHitResult hit) {
        if (phase == Phase.OPEN) {
            if (player.containerMenu != player.inventoryMenu) return stop("请先关闭其他容器。");
            selected = hotbar = player.getInventory().selected;
            source = player.getMainHandItem().copy();
            if (source.isEmpty()) return stop(casting ? "请手持一个空模具。" : "请手持需要冶炼的一组材料。");
            if (casting) {
                var mold = StationAccess.mold(source, null);
                if (source.getCount() != 1 || mold == null || mold.filled() != 0) return stop("请手持单个空模具。");
                units = mold.capacity();
            } else {
                recipe = StationAccess.melt(level, machine, source);
                if (recipe == null || recipe.units() <= 0 || !Float.isFinite(recipe.temperature())) return stop("此材料没有受支持的单一金属熔炼配方。");
                fluid = recipe.fluid();
                units = recipe.units();
            }
            pot = machine;
            phase = Phase.OPENING;
            if (!use(player, mode, hit)) return stop("无法打开坩埚。");
            return active("打开坩埚", "等待所选账号的坩埚界面。");
        }
        if (player.getInventory().selected != selected) return stop("已切换手持格，停止操作坩埚。");
        if (phase == Phase.OPENING) {
            if (player.containerMenu == player.inventoryMenu) return waitFor("打开坩埚", "等待服务器返回菜单。", 16);
            if (!owns(player)) return stop("打开的菜单与目标设备不同。");
            menu = (CrucibleContainer) player.containerMenu;
            phase = Phase.READY;
            waits = 0;
            return active("检查设备", "等待坩埚槽位和温度同步。");
        }
        if (!owns(player) || !menu.stillValid(player) || menu.slots.size() < CrucibleBlockEntity.SLOTS) return stop("坩埚界面已关闭或变化。");
        int slot = casting ? CrucibleBlockEntity.SLOT_OUTPUT : CrucibleBlockEntity.SLOT_INPUT_START;
        for (int i = 0; i < CrucibleBlockEntity.SLOTS; i++) {
            if (i != slot && menu.getSlot(i).hasItem()) return stop("其他坩埚槽位有物品，已停止以免混料或误灌。");
        }
        ItemStack loaded = menu.getSlot(slot).getItem();
        int amount = pot.getAlloy().getAmount();
        if (phase == Phase.READY) {
            if (!loaded.isEmpty()) return stop("目标槽位已有物品，已停止。");
            ItemStack held = player.getInventory().getItem(hotbar);
            if (!held.is(source.getItem())) return stop("快捷栏原料发生变化。");
            if (casting) {
                if (amount < units) return stop("坩埚余量不足以灌满一个模具。");
                Fluid current = StationAccess.liquid(pot);
                if (current == null) return active("等待熔化", "请持续供热，当前坩埚温度 " + (int) pot.getTemperature() + " °C。");
                if (fluid != null && current != fluid) return stop("坩埚的金属种类已变化。");
                fluid = current;
                var mold = StationAccess.mold(held, fluid);
                if (held.getCount() != 1 || mold == null || mold.filled() != 0 || mold.capacity() != units) return stop("模具不匹配或无法容纳这种金属。");
            } else {
                if (held.getCount() != source.getCount() - count) return stop("快捷栏原料数量已变化，已停止投料。");
                if (!recipe.equals(StationAccess.melt(level, pot, held))) return stop("材料的实际熔炼配方已变化。");
                if (amount > 0 && !StationAccess.pure(pot, fluid)) return stop("坩埚已有其他金属或合金，已停止以免混料。");
                if (!StationPolicy.fits(amount, StationAccess.capacity(pot), units)) return stop("坩埚容量不足。");
                if (!(pot.getTemperature() >= recipe.temperature())) return active("等待升温", "坩埚 " + (int) pot.getTemperature() + " °C，配方要求 " + recipe.temperature() + " °C。请保持供热。");
            }
            if (!menu.getSlot(slot).mayPlace(held) || menu.getSlot(slot).getMaxStackSize(held) != 1)
                return stop("该坩埚槽位不接受单件投料。");
            before = amount;
            heldCount = held.getCount();
            swap(mode, player, slot);
            phase = Phase.PROCESS;
            return active(casting ? "放入空模" : "单件投料", "等待服务器确认设备和快捷栏变化。");
        }
        ItemStack held = player.getInventory().getItem(hotbar);
        if (casting && amount > 0) {
            Fluid current = StationAccess.liquid(pot);
            if (current != null && current != fluid) return stop("灌模期间金属种类已变化。");
        }
        if (casting && (phase == Phase.RETRIEVE || phase == Phase.VERIFY)) {
            if (amount != before - units) return stop("取回模具时金属余量发生变化。");
            if (!loaded.isEmpty() || held.isEmpty()) {
                if (phase == Phase.VERIFY) return stop("模具取回结果已回滚，未重复操作。");
                return waitFor("取回模具", "等待灌满的模具回到快捷栏。", 16);
            }
            if (held.getCount() != 1 || !held.is(source.getItem())) return stop("取回模具时快捷栏物品发生变化。");
            var mold = StationAccess.mold(held, fluid);
            if (mold == null || mold.filled() != units || mold.capacity() != units) return stop("取回的模具金属或容量不符。");
            if (phase == Phase.RETRIEVE) {
                phase = Phase.VERIFY;
                return active("复核满模", "确认快捷栏和金属余量稳定。");
            }
            count++;
            if (count >= config.limit()) return done("已取回 " + count + " 个灌满的模具。");
            for (int i = 0; i < 9; i++) {
                ItemStack candidate = player.getInventory().getItem(i);
                if (!candidate.is(source.getItem()) || candidate.getCount() != 1) continue;
                var empty = StationAccess.mold(candidate, fluid);
                if (empty != null && empty.capacity() == units && empty.filled() == 0) {
                    hotbar = i;
                    phase = Phase.READY;
                    return active("准备下一模", "已取回满模，检查下一个空模具。");
                }
            }
            return done("快捷栏同类空模具已用完，已灌满 " + count + " 个。");
        }
        if (!loaded.isEmpty() && (!loaded.is(source.getItem()) || loaded.getCount() != 1)) return stop("设备槽位物品已变化。");
        if (!held.isEmpty() && !held.is(source.getItem())) return stop("投料后快捷栏被替换。");
        if (held.getCount() != heldCount - 1) {
            if (phase == Phase.VERIFY || held.getCount() != heldCount) return stop("投料后快捷栏数量异常。");
            return waitFor("核对投料", "等待快捷栏数量同步。", 16);
        }
        if (casting) {
            if (loaded.isEmpty()) return waitFor("核对模具", "等待空模具进入输出槽。", 16);
            var mold = StationAccess.mold(loaded, fluid);
            if (mold == null || mold.capacity() != units) return stop("模具容量或金属已变化。");
            var state = StationPolicy.poured(before, amount, units, mold.filled());
            if (state == StationPolicy.Result.CHANGED) return stop("灌模期间金属液数量发生异常变化。");
            if (state == StationPolicy.Result.WAIT) return active("灌模", "模具 " + mold.filled() + "/" + units + " 单位，请保持供热。");
            if (!menu.getSlot(slot).mayPickup(player)) return stop("无法安全取回模具。");
            swap(mode, player, slot);
            phase = Phase.RETRIEVE;
            return active("取回模具", "等待满模回到原快捷栏格。");
        }
        var state = StationPolicy.melted(before, amount, units, StationAccess.pure(pot, fluid), !loaded.isEmpty());
        if (state == StationPolicy.Result.CHANGED) return stop("金属种类或数量与配方不符，已停止投料。");
        if (state == StationPolicy.Result.WAIT) {
            if (phase == Phase.VERIFY) return stop("冶炼结果已回滚，未继续投料。");
            if (loaded.isEmpty()) return waitFor("核对金属增量", "等待坩埚液量同步。", 24);
            return active("冶炼", "正在加热单件原料，坩埚 " + (int) pot.getTemperature() + " °C，预计增加 " + units + " 单位。");
        }
        if (phase == Phase.PROCESS) {
            phase = Phase.VERIFY;
            return active("复核冶炼", "确认投料槽和金属增量稳定。");
        }
        count++;
        if (count >= config.limit() || held.isEmpty()) return done("已冶炼 " + count + " 件，坩埚现有 " + amount + " 单位金属。");
        phase = Phase.READY;
        return active("核对金属增量", "已确认本件增加 " + units + " 单位，准备下一件。");
    }
    private void swap(MultiPlayerGameMode mode, LocalPlayer player, int slot) {
        mode.handleInventoryMouseClick(menu.containerId, slot, hotbar, ClickType.SWAP, player);
        waits = 0;
    }
}
