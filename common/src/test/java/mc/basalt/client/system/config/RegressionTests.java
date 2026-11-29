package mc.basalt.client.system.config;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import mc.basalt.client.BasaltClient;
import mc.basalt.client.event.Event;
import mc.basalt.client.event.EventBus;
import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.KeyEvent;
import mc.basalt.client.event.events.MouseEvent;
import mc.basalt.client.platform.Platform;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.system.settings.ModeSetting;
import mc.basalt.client.ui.hud.HudElement;
import mc.basalt.client.ui.theme.ThemeManager;
import mc.basalt.client.ui.widget.ClickGuiLayout;
import mc.basalt.client.utils.ScaffoldPlacement;
import mc.basalt.client.utils.HotbarSelection;
import mc.basalt.client.utils.InventoryActions;
import mc.basalt.client.system.modules.player.AutoMine;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.Tool;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphics;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** 无游戏窗口、无额外测试依赖的共享回归检查，由两个加载器的 check 任务执行。 */
public final class RegressionTests {
    private static int checks;

    public static void main(String[] args) throws Exception {
        settings();
        theme();
        events();
        hud();
        layout();
        scaffold();
        hotbarSelection();
        inventorySelection();
        Path directory = Files.createTempDirectory("basalt-regression-");
        try {
            files(directory);
            modulesAndPresets(directory);
        } finally {
            try (var files = Files.walk(directory)) {
                for (Path path : files.sorted(Comparator.reverseOrder()).toList()) {
                    Files.delete(path);
                }
            }
        }
        System.out.println("Basalt regression checks passed: " + checks);
    }

    private static void settings() throws Exception {
        AtomicInteger changes = new AtomicInteger();
        BooleanSetting bool = new BooleanSetting("flag", false, null, value -> changes.incrementAndGet());
        AtomicInteger observed = new AtomicInteger();
        bool.onChange(observed::incrementAndGet);
        bool.set(false);
        bool.toggle();
        bool.set(true);
        check(changes.get() == 1 && observed.get() == 1, "Only actual changes notify observers");
        expect(NullPointerException.class, () -> bool.set(null));
        check(bool.get(), "A null value cannot replace a boolean");
        bool.reset();
        bool.reset();
        check(!bool.get() && changes.get() == 2 && observed.get() == 2, "Reset restores defaults and notifies only for an actual change");

        DoubleSetting number = new DoubleSetting("number", 2.0, 1, 5, 0.5);
        number.set(100.0);
        check(number.get() == 5, "Numbers clamp to the maximum");
        number.set(-100.0);
        check(number.get() == 1, "Numbers clamp to the minimum");
        number.set(2.26);
        check(number.get() == 2.5, "Numbers snap to the increment");
        expect(IllegalArgumentException.class, () -> number.set(Double.NaN));
        expect(IllegalArgumentException.class, () -> number.set(Double.POSITIVE_INFINITY));
        expect(IllegalArgumentException.class, () -> number.set(null));
        check(number.get() == 2.5, "Invalid numbers preserve the current value");
        number.reset();
        check(number.get() == 2, "Numeric settings reset through their validation");

        String[] modes = {"one", "two"};
        ModeSetting mode = new ModeSetting("mode", "one", modes);
        modes[1] = "modified";
        mode.cycle();
        check(mode.get().equals("two"), "Mode options are copied defensively");
        expect(IllegalArgumentException.class, () -> mode.set("unknown"));
        check(mode.get().equals("two"), "Invalid modes preserve the current value");
        mode.cycle();
        check(mode.get().equals("one"), "Mode cycling wraps after a failed update");
        mode.cycle();
        mode.reset();
        mode.cycle();
        check(mode.get().equals("two"), "Mode cycling remains synchronized after resetting");
        expect(IllegalArgumentException.class, () -> new ModeSetting("empty", "one"));
    }

    private static void theme() throws Exception {
        ThemeManager theme = ThemeManager.get();
        expect(IllegalArgumentException.class, () -> theme.setRainbowSpeed(Float.NaN));
        expect(IllegalArgumentException.class, () -> theme.setHudBackgroundAlpha(Float.POSITIVE_INFINITY));
        expect(IllegalArgumentException.class, () -> theme.setLanguage("unsupported"));
        theme.setListMode(999);
        check(theme.getListMode() == ThemeManager.LIST_RAINBOW, "Theme list mode stays in range");
        theme.setListMode(ThemeManager.LIST_ACCENT);
    }

    private static void events() throws Exception {
        List<String> calls = new ArrayList<>();
        Object high = new Object() {
            @EventHandler(priority = 10)
            private void event(ProbeEvent event) { calls.add("high"); }
        };
        Object low = new Object() {
            @EventHandler(priority = -10)
            private void event(ProbeEvent event) { calls.add("low"); }
        };
        EventBus.subscribe(low);
        EventBus.subscribe(high);
        EventBus.subscribe(high);
        EventBus.post(new ProbeEvent());
        check(calls.equals(List.of("high", "low")), "Subscriptions are unique and respect priority");
        EventBus.unsubscribe(high);
        EventBus.unsubscribe(low);
        calls.clear();
        EventBus.post(new ProbeEvent());
        check(calls.isEmpty(), "Unsubscribed listeners no longer receive events");

        AtomicInteger count = new AtomicInteger();
        Object concurrent = new Object() {
            @EventHandler
            private void event(ProbeEvent event) { count.incrementAndGet(); }
        };
        try (var executor = Executors.newFixedThreadPool(8)) {
            for (int i = 0; i < 32; i++) {
                executor.submit(() -> EventBus.subscribe(concurrent));
            }
        }
        EventBus.post(new ProbeEvent());
        EventBus.unsubscribe(concurrent);
        check(count.get() == 1, "Concurrent subscriptions do not duplicate handlers");
    }

    private static void hud() {
        TestHud hud = new TestHud();
        int[][] positions = {{0, 0}, {150, 0}, {300, 0}, {0, 90}, {300, 90}, {0, 180}, {150, 180}, {300, 180}};
        HudElement.Anchor[] anchors = HudElement.Anchor.values();
        for (int i = 0; i < anchors.length; i++) {
            hud.dragTo(positions[i][0], positions[i][1], 320, 200);
            check(hud.getAnchor() == anchors[i], "HUD selects anchor " + anchors[i]);
        }
        hud.dragTo(300, 180, 320, 200);
        hud.updatePosition(640, 400);
        check(hud.getX() == 620 && hud.getY() == 380, "Bottom-right HUD follows window resizing");
        hud.setOffsetX(Integer.MAX_VALUE);
        hud.setOffsetY(Integer.MAX_VALUE);
        hud.updatePosition(320, 200);
        check(hud.getX() == 300 && hud.getY() == 180, "HUD stays entirely visible without integer overflow");
        hud.updatePosition(10, 10);
        check(hud.getX() == 0 && hud.getY() == 0, "Oversized HUD elements stay reachable");
    }

    private static void files(Path directory) throws Exception {
        Path file = directory.resolve("配置/config.json");
        JsonObject json = object("{\"中文参数\":\"挖矿预设\",\"value\":1}");
        JsonFileStore.write(file, json);
        check(JsonFileStore.read(file).equals(json), "UTF-8 configuration round-trips");
        json.addProperty("value", 2);
        JsonFileStore.write(file, json);
        check(JsonFileStore.read(file).get("value").getAsInt() == 2, "Existing files are replaced after writing");
        JsonObject invalid = new JsonObject();
        invalid.addProperty("value", Double.NaN);
        expect(IllegalArgumentException.class, () -> JsonFileStore.write(file, invalid));
        check(JsonFileStore.read(file).equals(json), "Failed serialization preserves the last complete file");
        try (var files = Files.list(file.getParent())) {
            check(files.noneMatch(path -> path.toString().endsWith(".tmp")), "Successful saves leave no temporary files");
        }
        for (String damaged : List.of("", "null", "[]", "{\"broken\":")) {
            Files.writeString(file, damaged, StandardCharsets.UTF_8);
            expect(IOException.class, () -> JsonFileStore.read(file));
        }
        expect(IllegalArgumentException.class, () -> ConfigValues.bool(object("{\"x\":\"false\"}").get("x")));
        expect(IllegalArgumentException.class, () -> ConfigValues.number(object("{\"x\":1e999}").get("x")));
        expect(IllegalArgumentException.class, () -> ConfigValues.integer(object("{\"x\":1.5}").get("x")));
        expect(IllegalArgumentException.class, () -> ConfigValues.integer(object("{\"x\":2147483648}").get("x")));
        expect(IllegalArgumentException.class, () -> ConfigValues.string(JsonNull.INSTANCE));
    }

    private static void inventorySelection() {
        SimpleContainer inventory = new SimpleContainer(46);
        List<Slot> slots = new ArrayList<>();
        for (int i = 0; i < 46; i++) slots.add(new Slot(inventory, i, 0, 0));
        check(InventoryActions.bestArmorSlot(slots, EquipmentSlot.HEAD) == -1, "Empty inventory has no armor upgrade");
        for (int source : List.of(9, 35, 36, 44)) {
            inventory.setItem(source, new ItemStack(Items.DIAMOND_HELMET));
            check(InventoryActions.bestArmorSlot(slots, EquipmentSlot.HEAD) == source,
                    "Armor selection uses menu slot IDs in both main inventory and hotbar: " + source);
            inventory.setItem(source, ItemStack.EMPTY);
        }
        inventory.setItem(5, new ItemStack(Items.IRON_HELMET));
        inventory.setItem(44, new ItemStack(Items.DIAMOND_HELMET));
        check(InventoryActions.bestArmorSlot(slots, EquipmentSlot.HEAD) == 44, "Better armor replaces an occupied armor slot");
        inventory.setItem(5, new ItemStack(Items.DIAMOND_HELMET));
        check(InventoryActions.bestArmorSlot(slots, EquipmentSlot.HEAD) == -1, "Equal armor does not cause repeated swaps");
        inventory.setItem(5, new ItemStack(Items.NETHERITE_HELMET));
        check(InventoryActions.bestArmorSlot(slots, EquipmentSlot.HEAD) == -1, "Armor selection never downgrades an equipped piece");
        inventory.clearContent();
        for (int source : List.of(0, 1, 4, 5, 8, 45)) {
            inventory.setItem(source, new ItemStack(Items.DIAMOND_CHESTPLATE));
        }
        check(InventoryActions.bestArmorSlot(slots, EquipmentSlot.CHEST) == -1,
                "Crafting, equipped armor and offhand slots are never used as storage candidates");
        inventory.clearContent();
        for (var type : List.of(EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD)) {
            var armor = switch (type) {
                case FEET -> Items.DIAMOND_BOOTS;
                case LEGS -> Items.DIAMOND_LEGGINGS;
                case CHEST -> Items.DIAMOND_CHESTPLATE;
                default -> Items.DIAMOND_HELMET;
            };
            inventory.setItem(9, new ItemStack(armor));
            check(InventoryActions.bestArmorSlot(slots, type) == 9, "Recognize armor for " + type);
            inventory.setItem(InventoryActions.armorSlot(type), new ItemStack(armor));
            check(InventoryActions.bestArmorSlot(slots, type) == -1, "Compare the correct equipped menu slot for " + type);
            inventory.clearContent();
        }
        inventory.setItem(6, new ItemStack(Items.ELYTRA));
        inventory.setItem(36, new ItemStack(Items.NETHERITE_CHESTPLATE));
        check(InventoryActions.bestArmorSlot(slots, EquipmentSlot.CHEST) == -1, "Preserve an equipped elytra");
        inventory.setItem(5, new ItemStack(Items.CARVED_PUMPKIN));
        inventory.setItem(37, new ItemStack(Items.NETHERITE_HELMET));
        check(InventoryActions.bestArmorSlot(slots, EquipmentSlot.HEAD) == -1, "Preserve an intentionally equipped non-armor head item");
        inventory.clearContent();
        inventory.setItem(9, new ItemStack(Items.WOLF_ARMOR));
        check(InventoryActions.bestArmorSlot(slots, EquipmentSlot.FEET) == -1, "Animal body armor cannot be equipped as player boots");
        check(InventoryActions.bestArmorSlot(slots, EquipmentSlot.BODY) == -1, "Body armor is outside player armor slots");
    }

    private static void layout() {
        List<Integer> sizes = List.of(8, 12, 0, -1, 6, 20);
        for (int width : List.of(120, 270, 320, 480, 640, 960, 1920)) {
            ClickGuiLayout.Layout layout = ClickGuiLayout.compute(width, sizes);
            check(layout.panels().size() == sizes.size(), "Every category remains accessible at width " + width);
            check(layout.panels().stream().allMatch(panel -> panel.x() >= 0 && panel.x() + panel.width() <= width),
                    "Category cards fit the viewport at width " + width);
            check(layout.height() == layout.panels().stream().mapToInt(panel -> panel.y() + panel.height()).max().orElse(0),
                    "Scroll extent includes the last module at width " + width);
            boolean overlap = false;
            for (int i = 0; i < layout.panels().size(); i++) {
                ClickGuiLayout.Panel a = layout.panels().get(i);
                for (ClickGuiLayout.Panel b : layout.panels().subList(i + 1, layout.panels().size())) {
                    overlap |= a.x() < b.x() + b.width() && a.x() + a.width() > b.x()
                            && a.y() < b.y() + b.height() && a.y() + a.height() > b.y();
                }
            }
            check(!overlap, "Category cards never overlap at width " + width);
        }
        ClickGuiLayout.Layout collapsed = ClickGuiLayout.compute(320, List.of(-1, 0));
        check(collapsed.panels().get(0).height() == ClickGuiLayout.HEADER, "Collapsed categories have no invisible module rows");
        check(collapsed.panels().get(1).height() > ClickGuiLayout.HEADER, "Empty categories leave room for their search message");
        check(ClickGuiLayout.compute(320, List.of()).height() == 0, "An empty layout does not create a scroll area");
    }

    private static void hotbarSelection() {
        for (var item : List.of(Items.BREAD, Items.STICK, Items.COBBLESTONE, Items.BOW, Items.SHIELD)) {
            check(!HotbarSelection.isWeapon(new ItemStack(item), "全部"), "Automatic weapon selection skips a non-melee item: " + item);
        }
        check(!HotbarSelection.isWeapon(ItemStack.EMPTY, "全部"), "Automatic weapon selection skips empty slots");
        for (var item : List.of(Items.WOODEN_SWORD, Items.DIAMOND_SWORD, Items.NETHERITE_AXE, Items.TRIDENT, Items.MACE)) {
            check(HotbarSelection.isWeapon(new ItemStack(item), "全部"), "Recognize melee attack attributes: " + item);
        }
        check(!HotbarSelection.isWeapon(new ItemStack(Items.NETHERITE_AXE), "仅剑"), "Sword restriction excludes an axe");
        check(!HotbarSelection.isWeapon(new ItemStack(Items.DIAMOND_SWORD), "仅斧"), "Axe restriction excludes a sword");
        AttributeInstance damage = new AttributeInstance(Attributes.ATTACK_DAMAGE, ignored -> { });
        damage.setBaseValue(1);
        AttributeInstance speed = new AttributeInstance(Attributes.ATTACK_SPEED, ignored -> { });
        speed.setBaseValue(4);
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        ItemStack axe = new ItemStack(Items.IRON_AXE);
        check(Math.abs(HotbarSelection.withItem(damage, sword) - 7) < 1.0E-6, "Diamond sword damage includes the player base exactly once");
        check(Math.abs(HotbarSelection.withItem(speed, sword) - 1.6) < 1.0E-6, "Sword attack speed uses its main-hand modifier");
        check(Math.abs(HotbarSelection.withItem(damage, axe) - 9) < 1.0E-6, "Axe single-hit damage exceeds sword damage");
        check(HotbarSelection.withItem(damage, sword) * HotbarSelection.withItem(speed, sword)
                        > HotbarSelection.withItem(damage, axe) * HotbarSelection.withItem(speed, axe),
                "Sword sustained damage exceeds the slower axe");
        check(damage.getValue() == 1 && speed.getValue() == 4, "Scoring candidates never changes the player's attribute snapshot");
        damage.addTransientModifier(new AttributeModifier(ResourceLocation.fromNamespaceAndPath("basalt", "test_strength"), 3,
                AttributeModifier.Operation.ADD_VALUE));
        check(Math.abs(HotbarSelection.withItem(damage, sword) - 10) < 1.0E-6, "Scoring preserves non-weapon attribute bonuses");
        ItemStack custom = new ItemStack(Items.STICK);
        custom.set(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.builder()
                .add(Attributes.ATTACK_DAMAGE, new AttributeModifier(ResourceLocation.fromNamespaceAndPath("basalt", "custom_damage"), 20,
                        AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND).build());
        check(HotbarSelection.isWeapon(custom, "全部"), "Custom melee attributes participate in automatic selection");
        check(HotbarSelection.withItem(damage, custom) == 24, "Custom item damage uses attribute data instead of a material ranking");
        ItemStack offhand = new ItemStack(Items.STICK);
        offhand.set(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.builder()
                .add(Attributes.ATTACK_DAMAGE, new AttributeModifier(ResourceLocation.fromNamespaceAndPath("basalt", "offhand_damage"), 100,
                        AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.OFFHAND).build());
        check(!HotbarSelection.isWeapon(offhand, "全部"), "Offhand-only damage does not make a main-hand weapon");
        check(HotbarSelection.withItem(damage, offhand) == 4, "Scoring excludes offhand-only modifiers");
        ItemStack harvest = new ItemStack(Items.STICK);
        harvest.set(DataComponents.TOOL, new Tool(List.of(Tool.Rule.minesAndDrops(List.of(Blocks.DIAMOND_ORE), 6)), 1, 1));
        check(HotbarSelection.canHarvest(harvest, Blocks.DIAMOND_ORE.defaultBlockState()), "Tool rules determine whether ore drops can be harvested");
        check(!HotbarSelection.canHarvest(ItemStack.EMPTY, Blocks.DIAMOND_ORE.defaultBlockState()), "A fast unsuitable item must not be treated as a harvesting tool");
        check(HotbarSelection.canHarvest(ItemStack.EMPTY, Blocks.DIRT.defaultBlockState()), "Blocks without a tool requirement allow hand harvesting");
        for (var block : List.of(Blocks.DIAMOND_ORE, Blocks.DEEPSLATE_IRON_ORE, Blocks.NETHER_GOLD_ORE,
                Blocks.NETHER_QUARTZ_ORE, Blocks.ANCIENT_DEBRIS)) {
            check(AutoMine.isOre(block.defaultBlockState()), "Recognize a vanilla ore without a name substring: " + block);
        }
        for (var block : List.of(Blocks.SPORE_BLOSSOM, Blocks.DIAMOND_BLOCK, Blocks.IRON_BLOCK, Blocks.STONE)) {
            check(!AutoMine.isOre(block.defaultBlockState()), "Ore-only mining excludes decorative and storage blocks: " + block);
        }
    }

    private static void scaffold() throws Exception {
        for (int offset = 1; offset <= 4; offset++) {
            for (int layers = 1; layers <= 4; layers++) {
                List<BlockPos> targets = ScaffoldPlacement.targets(-0.1, 64, -16.01, offset, layers);
                check(targets.size() == layers && targets.stream().distinct().count() == layers,
                        "Scaffold places exactly the configured number of layers: " + offset + "/" + layers);
                check(targets.getFirst().equals(new BlockPos(-1, 64 - offset, -17))
                                && targets.getLast().equals(new BlockPos(-1, 64 - offset - layers + 1, -17)),
                        "Scaffold respects depth and floors negative coordinates: " + offset + "/" + layers);
            }
        }
        check(ScaffoldPlacement.targets(0.99, -60, 15.99, 1, 1).equals(List.of(new BlockPos(0, -61, 15))),
                "One configured layer never plans extra blocks above or below the target");
        expect(IllegalArgumentException.class, () -> ScaffoldPlacement.targets(0, 64, 0, 0, 1));
        expect(IllegalArgumentException.class, () -> ScaffoldPlacement.targets(0, 64, 0, 1, 5));

        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        List<ItemStack> hotbar = List.of(new ItemStack(Items.DIAMOND_PICKAXE), ItemStack.EMPTY,
                new ItemStack(Items.TORCH), new ItemStack(Items.SAND), new ItemStack(Items.COBBLESTONE),
                new ItemStack(Items.OAK_PLANKS), ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY);
        check(ScaffoldPlacement.blockSlots(hotbar, 0, true).equals(List.of(4, 5)),
                "A tool in the first hotbar slot does not stop automatic block selection");
        check(ScaffoldPlacement.blockSlots(hotbar, 5, true).equals(List.of(5, 4)), "Prefer the selected usable stack before switching slots");
        check(ScaffoldPlacement.blockSlots(hotbar, 0, false).isEmpty(), "Disabling automatic selection preserves a selected tool");
        check(ScaffoldPlacement.blockSlots(hotbar, 5, false).equals(List.of(5)), "Manual selection can still place from the selected block stack");
        check(ScaffoldPlacement.blockSlots(List.of(), -1, true).isEmpty(), "An empty hotbar has no block candidates");
        for (var item : List.of(Items.STONE, Items.OAK_PLANKS, Items.GLASS, Items.WHITE_WOOL)) {
            check(ScaffoldPlacement.isBuildingBlock(new ItemStack(item)), "Accept a solid building block: " + item);
        }
        for (var item : List.of(Items.TORCH, Items.SAND, Items.GRAVEL, Items.TNT, Items.MAGMA_BLOCK,
                Items.CHEST, Items.OAK_SLAB, Items.WATER_BUCKET, Items.POWDER_SNOW_BUCKET,
                Items.CRAFTING_TABLE, Items.NOTE_BLOCK, Items.RESPAWN_ANCHOR)) {
            check(!ScaffoldPlacement.isBuildingBlock(new ItemStack(item)), "Skip an unsuitable building item: " + item);
        }
        check(!ScaffoldPlacement.isBuildingBlock(ItemStack.EMPTY), "An empty stack cannot be placed");

        BlockPos target = new BlockPos(-1, 63, -17);
        Vec3 eye = Vec3.atCenterOf(target).add(0, 2.12, 0);
        for (Direction direction : Direction.values()) {
            BlockPos support = target.relative(direction);
            List<BlockHitResult> hits = ScaffoldPlacement.supportFaces(new TestBlocks(Map.of(support, Blocks.STONE.defaultBlockState())), target, eye, 6);
            check(hits.size() == 1 && hits.getFirst().getBlockPos().equals(support)
                            && hits.getFirst().getDirection() == direction.getOpposite()
                            && hits.getFirst().getBlockPos().relative(hits.getFirst().getDirection()).equals(target),
                    "Click the supporting neighbor toward the target: " + direction);
            Vec3 expected = Vec3.atCenterOf(target).add(Vec3.atLowerCornerOf(direction.getNormal()).scale(0.5));
            check(hits.getFirst().getLocation().distanceToSqr(expected) < 1.0e-10, "Hit the shared face center: " + direction);
        }
        check(ScaffoldPlacement.supportFaces(new TestBlocks(Map.of()), target, eye, 6).isEmpty(), "Do not click empty space without supporting blocks");
        TestBlocks floor = new TestBlocks(Map.of(target.below(), Blocks.STONE.defaultBlockState()));
        check(ScaffoldPlacement.supportFaces(floor, target, eye, 2).isEmpty(), "Supporting faces outside interaction reach are rejected");
        for (var block : List.of(Blocks.CHEST, Blocks.CRAFTING_TABLE, Blocks.NOTE_BLOCK, Blocks.ANVIL, Blocks.SHORT_GRASS)) {
            check(ScaffoldPlacement.supportFaces(new TestBlocks(Map.of(target.below(), block.defaultBlockState())), target, eye, 6).isEmpty(),
                    "Skip replaceable or interactive support: " + block);
        }
        List<BlockHitResult> sorted = ScaffoldPlacement.supportFaces(new TestBlocks(Map.of(target.below(), Blocks.STONE.defaultBlockState(),
                target.above(), Blocks.STONE.defaultBlockState())), target, eye, 6);
        check(sorted.getFirst().getBlockPos().equals(target.above()), "Try the nearest valid supporting face first");
    }

    private record TestBlocks(Map<BlockPos, BlockState> blocks) implements BlockGetter {
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public BlockState getBlockState(BlockPos pos) { return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState()); }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public int getHeight() { return 384; }
        @Override public int getMinBuildHeight() { return -64; }
    }

    private static void modulesAndPresets(Path directory) throws Exception {
        Platform previousPlatform = BasaltClient.PLATFORM;
        List<Module> registry = Modules.get().getAll();
        List<Module> previousModules = new ArrayList<>(registry);
        TestModule first = new TestModule("First");
        TestModule second = new TestModule("Second");
        registry.clear();
        registry.add(first);
        registry.add(second);
        BasaltClient.PLATFORM = new TestPlatform(directory);
        try {
            Modules.get().onKey(new KeyEvent(GLFW.GLFW_KEY_UNKNOWN, 0, GLFW.GLFW_PRESS, 0));
            check(!first.isEnabled() && !second.isEnabled(), "Fn/unknown keys cannot toggle unbound modules");
            Modules.get().onKey(new KeyEvent(-104, 0, GLFW.GLFW_PRESS, 0));
            Modules.get().onMouse(new MouseEvent(-1, GLFW.GLFW_PRESS, 0));
            check(!first.isEnabled() && !second.isEnabled(), "Invalid input does not reach key or mouse bindings");
            ModuleConfig.applyPreset(object("{\"First\":{\"enabled\":true,\"key\":-104,\"settings\":{\"number\":4,\"mode\":\"two\"}}}"));
            check(first.isEnabled() && !second.isEnabled(), "Presets enable included modules and disable missing ones");
            check(first.numberAtEnable == 4 && first.getKey() == -104, "Settings and mouse bindings load before onEnable");
            JsonObject snapshot = ModuleConfig.capture();
            expect(IllegalArgumentException.class, () -> ModuleConfig.applyPreset(object(
                    "{\"First\":{\"enabled\":false},\"Second\":{\"enabled\":\"broken\"}}")));
            check(ModuleConfig.capture().equals(snapshot), "Invalid presets leave every module unchanged");

            ModuleConfig.loadConfig(object("{\"First\":{\"enabled\":true,\"settings\":{\"number\":\"NaN\",\"mode\":\"one\"}},\"Second\":false}"));
            check(first.number.get() == 4 && first.mode.get().equals("one"), "Configuration skips invalid fields and keeps valid settings");
            ModuleConfig.applyPreset(object("{\"First\":{\"enabled\":true}}"));
            check(first.getKey() == -104, "Old presets without key bindings keep existing bindings");
            Module.batchApplying = true;
            ModuleConfig.applyPreset(snapshot);
            check(Module.batchApplying, "Nested batch application restores the previous flag");
            Module.batchApplying = false;

            for (String invalid : List.of("../escape", "", "a/b", "NUL", "con", "COM1", "a".repeat(33))) {
                check(!PresetManager.isValidName(invalid) && !PresetManager.save(invalid)
                        && !PresetManager.apply(invalid) && !PresetManager.delete(invalid), "Reject invalid preset name: " + invalid);
            }
            check(PresetManager.save("挖矿"), "Save a Chinese preset name");
            check("挖矿".equals(PresetManager.getActivePreset()), "Successful saves mark the active preset");
            first.number.set(3.0);
            check(PresetManager.getActivePreset() == null, "Setting edits invalidate the active preset");
            check(PresetManager.apply("挖矿") && first.number.get() == 4, "Presets restore saved settings");
            first.setKey(65);
            check(PresetManager.getActivePreset() == null, "Key binding edits invalidate the active preset");
            check(PresetManager.apply("挖矿") && first.getKey() == -104, "Presets restore saved key bindings");

            Path presets = directory.resolve("basalt/presets");
            Files.createDirectory(presets.resolve("directory.json"));
            Files.writeString(presets.resolve(".json"), "{}");
            check(PresetManager.list().equals(List.of("挖矿")), "Lists exclude directories and invalid names");
            check(!PresetManager.save("directory"), "A file-system save failure is reported");
            check("挖矿".equals(PresetManager.getActivePreset()), "Failed saves preserve the previous active preset");
            Files.writeString(presets.resolve("bad.json"), "{\"modules\":[]}");
            check(!PresetManager.apply("bad") && "挖矿".equals(PresetManager.getActivePreset()), "Failed loads preserve the active preset");
            JsonObject beforeFailure = ModuleConfig.capture();
            Files.writeString(presets.resolve("failure.json"), "{\"modules\":{\"Second\":{\"enabled\":true}}}");
            second.failOnEnable = true;
            check(!PresetManager.apply("failure"), "Module activation failures are reported");
            check(!second.isEnabled() && second.cleanedUp, "A failed activation disables and cleans up the module");
            check(ModuleConfig.capture().equals(beforeFailure) && "挖矿".equals(PresetManager.getActivePreset()),
                    "Activation failures restore module state and the active preset marker");
            second.failOnEnable = false;
            check(PresetManager.delete("挖矿") && PresetManager.getActivePreset() == null, "Deleting the active preset clears its marker");
            check(!PresetManager.delete("挖矿"), "Deleting a missing preset reports failure");

            Path config = directory.resolve("basalt/config.json");
            JsonFileStore.write(config, object("{\"modules\":{\"First\":{\"enabled\":false,\"settings\":{\"number\":2}}},"
                    + "\"theme\":{\"rainbowSpeed\":\"invalid\",\"rainbow\":true,\"language\":\"en\"}}"));
            ConfigManager.load(config);
            check(!first.isEnabled() && first.number.get() == 2, "Configuration restores module state and parameters");
            check(ThemeManager.get().isRainbow() && ThemeManager.get().getLanguage().equals("en"),
                    "An invalid theme field does not prevent other fields from loading");
            check(!Module.batchApplying, "Configuration loading restores the batch flag");
            String damaged = "{\"modules\":";
            Files.writeString(config, damaged, StandardCharsets.UTF_8);
            ConfigManager.load(config);
            try (var backups = Files.list(config.getParent())) {
                List<Path> preserved = backups.filter(path -> path.getFileName().toString().startsWith("config.json.broken-")).toList();
                check(preserved.size() == 1 && Files.readString(preserved.getFirst()).equals(damaged),
                        "Damaged configuration is preserved before future saves");
            }
        } finally {
            Module.batchApplying = true;
            first.setEnabled(false);
            second.setEnabled(false);
            Module.batchApplying = false;
            registry.clear();
            registry.addAll(previousModules);
            BasaltClient.PLATFORM = previousPlatform;
            PresetManager.invalidateActive();
            ThemeManager.get().setRainbow(false);
            ThemeManager.get().setLanguage("zh");
        }
    }

    private static JsonObject object(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
        checks++;
    }

    private static void expect(Class<? extends Throwable> type, ThrowingRunnable action) throws Exception {
        try {
            action.run();
        } catch (Throwable failure) {
            if (!type.isInstance(failure)) {
                throw new AssertionError("Expected " + type.getSimpleName() + " but got " + failure, failure);
            }
            checks++;
            return;
        }
        throw new AssertionError("Expected " + type.getSimpleName());
    }

    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static final class ProbeEvent extends Event {
    }

    private static final class TestModule extends Module {
        final DoubleSetting number = new DoubleSetting("number", 1.0, 0, 10, 1);
        final ModeSetting mode = new ModeSetting("mode", "one", "one", "two");
        double numberAtEnable;
        boolean failOnEnable;
        boolean cleanedUp;

        TestModule(String name) {
            super(name, name, "Regression probe", Category.Misc);
            addSetting(number);
            addSetting(mode);
        }

        @Override
        public void onEnable() {
            numberAtEnable = number.get();
            if (failOnEnable) {
                throw new IllegalStateException("Expected activation failure");
            }
        }

        @Override
        public void onDisable() {
            cleanedUp = true;
        }
    }

    private static final class TestHud extends HudElement {
        TestHud() { super("probe", Anchor.TOP_LEFT, 0, 0); }
        @Override public void render(GuiGraphics context, float tickDelta) { }
        @Override public int getWidth() { return 20; }
        @Override public int getHeight() { return 20; }
    }

    private record TestPlatform(Path directory) implements Platform {
        @Override public String getLoaderName() { return "test"; }
        @Override public String getModVersion() { return "test"; }
        @Override public Path getGameDir() { return directory; }
        @Override public void registerKeyMapping(KeyMapping mapping) { }
    }
}
