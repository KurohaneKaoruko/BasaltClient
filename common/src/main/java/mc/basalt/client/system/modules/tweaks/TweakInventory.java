package mc.basalt.client.system.modules.tweaks;

import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.utils.HotbarSelection;
import mc.basalt.client.utils.InventoryActions;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ElytraItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.BlockHitResult;

import java.util.List;
import java.util.function.Consumer;

public final class TweakInventory {
    private static final Minecraft MC = Minecraft.getInstance();
    private static ItemStack main = ItemStack.EMPTY;
    private static ItemStack off = ItemStack.EMPTY;
    private static int selected = -1;
    private static int delay;
    private static boolean wasFlying;
    private static boolean automaticElytra;
    private static int scrollRow;

    private TweakInventory() { }

    public static void register(Consumer<Module> add) {
        add.accept(new TweakModule("HandRestock", "手持物品补货", "主副手即将耗尽或刚耗尽时补充相同组件的物品。", "Restocks matching main/offhand stacks before or immediately after depletion.", Category.Player)
                .number("补货阈值 / Threshold", 6, 1, 64, 1).mode("名单模式 / Filter", "None", "None", "Blacklist", "Whitelist")
                .text("物品名单 / Items", ""));
        add.accept(new TweakModule("ToolProtection", "工具耐久保护", "耐久过低时换入同类工具；无替代品时阻止继续使用。", "Swaps a nearly broken tool for a matching replacement; blocks use if none exists.", Category.Player)
                .number("剩余耐久 / Durability", 20, 1, 10000, 1).bool("无替代时暂停 / Stop without replacement", true));
        add.accept(new TweakModule("WeaponSwitch", "攻击切换武器", "普通攻击前选择快捷栏中的合适武器。", "Selects a suitable hotbar weapon before normal attacks.", Category.Player)
                .bool("优先单次伤害 / Single hit", true));
        add.accept(new TweakModule("PickBeforePlace", "放置前选方块", "放置前选择准星所指同类方块，支持背包与创造模式。", "Picks the targeted block before placement, from inventory or creative mode.", Category.World));
        add.accept(new TweakModule("HotbarCycle", "快捷栏循环", "每次成功放置后循环选择指定范围内非空栏位。", "Cycles through nonempty hotbar slots after successful placements.", Category.Player)
                .number("栏位范围 / Slots", 9, 1, 9, 1).bool("随机选择 / Random", false));
        add.accept(new TweakModule("HotbarSwap", "快捷栏整行交换", "按执行键与背包指定行交换；鼠标持物或容器打开时暂停。", "Swaps the hotbar with one inventory row on the action key.", Category.Player)
                .number("背包行 / Row", 1, 1, 3, 1).key("执行按键 / Action key", -1));
        add.accept(new TweakModule("HotbarScroll", "滚轮切换背包行", "按住修饰键滚轮，将快捷栏与背包各行轮换。", "Hold the modifier and scroll to rotate inventory rows through the hotbar.", Category.Player)
                .key("修饰键 / Modifier", org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_ALT));
        add.accept(new TweakModule("UnstackingProtection", "物品拆堆保护", "阻止使用会产生不同容器物品的堆叠桶和玻璃瓶。", "Prevents using stacked buckets/bottles that would create a different container item.", Category.Player)
                .text("保护物品 / Items", "minecraft:bucket,minecraft:glass_bottle"));
        add.accept(new TweakModule("ElytraSwap", "鞘翅胸甲切换", "按执行键安全交换鞘翅与胸甲，保留原槽位物品。", "Swaps the chestplate and elytra on the action key, returning the old item to its source slot.", Category.Player)
                .key("执行按键 / Action key", -1));
        add.accept(new TweakModule("AutoSwitchElytra", "自动切换鞘翅", "空中准备展开时装备鞘翅，落地后换回胸甲。", "Equips an elytra when preparing to glide; restores a chestplate on landing.", Category.Player));
        add.accept(new TweakModule("RepairMode", "经验修补换装", "将待修复的经验修补物品换入副手，让自然拾取的经验修补它。", "Equips damaged Mending items in the offhand to receive naturally collected XP.", Category.Player)
                .number("修补完成百分比 / Target percent", 100, 1, 100, 1));
    }

    public static void reset() {
        main = off = ItemStack.EMPTY;
        selected = -1;
        delay = 0;
        wasFlying = automaticElytra = false;
    }

    public static void tick() {
        if (!TweakRuntime.active()) {
            main = off = ItemStack.EMPTY;
            selected = -1;
            return;
        }
        if (delay > 0) delay--;
        if (TweakModule.enabled("ToolProtection")) {
            protect(InteractionHand.MAIN_HAND);
            protect(InteractionHand.OFF_HAND);
        }
        if (canSwap() && delay == 0) {
            if (TweakModule.enabled("HandRestock")) restock();
            if (TweakModule.enabled("HotbarSwap") && TweakInput.pressed("HotbarSwap", "Action key")) {
                swapRow(TweakModule.integer("HotbarSwap", "Row") - 1);
            }
            if (TweakModule.enabled("ElytraSwap") && TweakInput.pressed("ElytraSwap", "Action key")) swapChest();
            if (TweakModule.enabled("AutoSwitchElytra") || automaticElytra) autoElytra();
            if (TweakModule.enabled("RepairMode")) repair();
        }
        selected = MC.player.getInventory().selected;
        main = MC.player.getMainHandItem().copy();
        off = MC.player.getOffhandItem().copy();
        wasFlying = MC.player.isFallFlying();
    }

    private static boolean canSwap() {
        return TweakRuntime.active() && MC.player.containerMenu == MC.player.inventoryMenu
                && MC.player.inventoryMenu.getCarried().isEmpty() && !MC.player.isUsingItem();
    }

    public static boolean swap(int source, int target) {
        if (!canSwap() || source < 9 || source > 44 || target < 5 || target > 45 || source == target) return false;
        InventoryMenu menu = MC.player.inventoryMenu;
        var from = menu.getSlot(source);
        var to = menu.getSlot(target);
        if (!from.mayPickup(MC.player) || !to.mayPickup(MC.player)
                || !to.mayPlace(from.getItem()) || !from.mayPlace(to.getItem())) return false;
        if (EnchantmentHelper.has(to.getItem(), EnchantmentEffectComponents.PREVENT_ARMOR_CHANGE)) return false;
        click(source);
        click(target);
        if (!menu.getCarried().isEmpty()) click(source);
        delay = 4;
        return menu.getCarried().isEmpty();
    }

    private static void click(int slot) {
        MC.gameMode.handleInventoryMouseClick(MC.player.inventoryMenu.containerId, slot, 0, ClickType.PICKUP, MC.player);
    }

    private static int menuSlot(int index) { return index < 9 ? index + 36 : index; }

    private static void restock() {
        ItemStack held = MC.player.getMainHandItem();
        if (selected == MC.player.getInventory().selected && refill(held, main, menuSlot(selected))) return;
        refill(MC.player.getOffhandItem(), off, 45);
    }

    private static boolean refill(ItemStack held, ItemStack previous, int target) {
        if (target < 36 || target > 45) return false;
        ItemStack template = held.isEmpty() ? previous : held;
        if (template.isEmpty() || !template.isStackable() || held.getCount() > TweakModule.integer("HandRestock", "Threshold")) return false;
        String id = BuiltInRegistries.ITEM.getKey(template.getItem()).toString();
        if (!TweakFilters.allows(TweakModule.string("HandRestock", "Filter"), TweakModule.string("HandRestock", "Items"), id)) return false;
        for (int slot = 9; slot < 36; slot++) {
            ItemStack candidate = MC.player.getInventory().getItem(slot);
            if (!same(template, candidate)) continue;
            if (held.isEmpty()) return swap(slot, target);
            click(slot);
            click(target);
            if (!MC.player.inventoryMenu.getCarried().isEmpty()) click(slot);
            delay = 4;
            return true;
        }
        return false;
    }

    public static boolean same(ItemStack left, ItemStack right) {
        return !left.isEmpty() && !right.isEmpty() && ItemStack.matches(left.copyWithCount(1), right.copyWithCount(1));
    }

    public static boolean worn(ItemStack stack) {
        return !stack.isEmpty() && stack.isDamageableItem()
                && stack.getMaxDamage() - stack.getDamageValue() <= TweakModule.integer("ToolProtection", "Durability");
    }

    public static boolean protect(InteractionHand hand) {
        ItemStack held = MC.player.getItemInHand(hand);
        if (!TweakModule.enabled("ToolProtection") || !worn(held)) return false;
        if (canSwap()) {
            int target = hand == InteractionHand.MAIN_HAND ? menuSlot(MC.player.getInventory().selected) : 45;
            for (int slot = 0; slot < 36; slot++) {
                ItemStack candidate = MC.player.getInventory().getItem(slot);
                if (candidate.is(held.getItem()) && !worn(candidate) && candidate.getDamageValue() < held.getDamageValue()) {
                    if (hand == InteractionHand.MAIN_HAND && slot < 9) HotbarSelection.selectSlot(MC, slot);
                    else if (!swap(menuSlot(slot), target)) continue;
                    return false;
                }
            }
        }
        return TweakModule.bool("ToolProtection", "Stop without replacement");
    }

    public static boolean preventUnstack(InteractionHand hand) {
        if (!TweakModule.enabled("UnstackingProtection") || MC.player == null) return false;
        ItemStack held = MC.player.getItemInHand(hand);
        return held.getCount() > 1 && TweakFilters.matches(TweakModule.string("UnstackingProtection", "Items"),
                BuiltInRegistries.ITEM.getKey(held.getItem()).toString());
    }

    public static void weapon(LivingEntity target) {
        if (!TweakModule.enabled("WeaponSwitch") || !TweakRuntime.active() || MC.player.isUsingItem()) return;
        int slot = HotbarSelection.bestWeapon(MC.player, target, "全部", false, TweakModule.bool("WeaponSwitch", "Single hit"));
        if (slot >= 0) HotbarSelection.selectSlot(MC, slot);
    }

    public static void pick(BlockHitResult hit) {
        if (!TweakModule.enabled("PickBeforePlace") || !canSwap()) return;
        var block = MC.level.getBlockState(hit.getBlockPos()).getBlock();
        if (MC.player.getMainHandItem().is(block.asItem())) return;
        for (int index = 0; index < 36; index++) {
            if (!MC.player.getInventory().getItem(index).is(block.asItem())) continue;
            if (index < 9) HotbarSelection.selectSlot(MC, index);
            else swap(index, menuSlot(MC.player.getInventory().selected));
            return;
        }
        if (MC.player.getAbilities().instabuild && block.asItem() instanceof BlockItem) {
            ItemStack stack = new ItemStack(block);
            MC.player.getInventory().setItem(MC.player.getInventory().selected, stack);
            MC.gameMode.handleCreativeModeItemAdd(stack, menuSlot(MC.player.getInventory().selected));
        }
    }

    public static void cycle() {
        if (!TweakModule.enabled("HotbarCycle") || !TweakRuntime.active()) return;
        int max = TweakModule.integer("HotbarCycle", "Slots");
        int start = MC.player.getInventory().selected;
        int offset = TweakModule.bool("HotbarCycle", "Random") ? 1 + MC.player.getRandom().nextInt(max) : 1;
        for (int step = 0; step < max; step++) {
            int slot = Math.floorMod(start + offset + step, max);
            if (!MC.player.getInventory().getItem(slot).isEmpty()) {
                HotbarSelection.selectSlot(MC, slot);
                return;
            }
        }
    }

    public static void swapRow(int row) {
        if (!canSwap() || row < 0 || row > 2) return;
        for (int slot = 0; slot < 9; slot++) {
            MC.gameMode.handleInventoryMouseClick(MC.player.inventoryMenu.containerId,
                    9 + row * 9 + slot, slot, ClickType.SWAP, MC.player);
        }
        delay = 4;
    }

    private static void swapChest() {
        boolean wearingElytra = MC.player.getItemBySlot(EquipmentSlot.CHEST).getItem() instanceof ElytraItem;
        equipChest(!wearingElytra);
    }

    private static boolean equipChest(boolean elytra) {
        int best = -1;
        double score = -1;
        for (int index = 0; index < 36; index++) {
            ItemStack stack = MC.player.getInventory().getItem(index);
            if (stack.isEmpty() || EnchantmentHelper.has(stack, EnchantmentEffectComponents.PREVENT_ARMOR_CHANGE)) continue;
            boolean candidate = elytra ? stack.getItem() instanceof ElytraItem && stack.getDamageValue() < stack.getMaxDamage() - 1
                    : stack.getItem() instanceof ArmorItem armor && armor.getEquipmentSlot() == EquipmentSlot.CHEST;
            if (!candidate) continue;
            double value = elytra ? stack.getMaxDamage() - stack.getDamageValue()
                    : ((ArmorItem) stack.getItem()).getDefense() * 10 + ((ArmorItem) stack.getItem()).getToughness();
            if (value > score) { score = value; best = index; }
        }
        return best >= 0 && swap(menuSlot(best), 6);
    }

    private static void autoElytra() {
        if (TweakModule.enabled("AutoSwitchElytra") && !MC.player.onGround() && !MC.player.isFallFlying() && MC.options.keyJump.isDown()
                && MC.player.getDeltaMovement().y < 0 && !MC.player.isInWater() && !MC.player.isPassenger()) {
            if (!(MC.player.getItemBySlot(EquipmentSlot.CHEST).getItem() instanceof ElytraItem)) automaticElytra = equipChest(true);
        } else if (MC.player.onGround() && automaticElytra && equipChest(false)) {
            automaticElytra = false;
        }
    }

    public static boolean scroll(double amount) {
        if (amount == 0 || !TweakModule.enabled("HotbarScroll") || !TweakInput.heldKey(TweakModule.integer("HotbarScroll", "Modifier")) || !canSwap()) return false;
        if (delay == 0) {
            scrollRow = Math.floorMod(scrollRow + (amount > 0 ? 1 : -1), 3);
            swapRow(scrollRow);
        }
        return true;
    }

    private static void repair() {
        ItemStack held = MC.player.getOffhandItem();
        double target = TweakModule.number("RepairMode", "Target percent");
        if (needsRepair(held, target)) return;
        for (int index = 0; index < 36; index++) {
            if (needsRepair(MC.player.getInventory().getItem(index), target) && swap(menuSlot(index), 45)) return;
        }
    }

    private static boolean needsRepair(ItemStack stack, double target) {
        if (!stack.isDamageableItem() || 100.0 * (stack.getMaxDamage() - stack.getDamageValue()) / stack.getMaxDamage() >= target) return false;
        return stack.getEnchantments().entrySet().stream().anyMatch(entry -> entry.getKey().is(Enchantments.MENDING));
    }
}
