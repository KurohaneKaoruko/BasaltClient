package mc.basalt.client.system.modules.tweaks;

import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.HoeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ShovelItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.function.Consumer;

public final class TweakPlacement {
    private static final Minecraft MC = Minecraft.getInstance();
    private static BlockPos placeOrigin, breakOrigin, replace;
    private static Direction placeFace, breakFace;
    private static ItemStack firstStack = ItemStack.EMPTY;
    private static String firstBlock = "";
    private static int count, replaceAge;
    private static boolean recursive;
    private static boolean fixedPlacement;
    private static boolean sneaking;
    private static boolean rotating;
    private static Placed placed;
    private record Placed(BlockPos pos, Direction face, ItemStack item) { }

    private TweakPlacement() { }

    /** Keep explicit client-thread placements on the requested block and slot. Filters still apply. */
    public static void withFixedPlacement(Runnable action) {
        boolean previous = fixedPlacement;
        fixedPlacement = true;
        try { action.run(); }
        finally { fixedPlacement = previous; }
    }

    public static void register(Consumer<Module> add) {
        for (boolean breaking : new boolean[]{false, true}) {
            String prefix = breaking ? "Breaking" : "Placement";
            String zh = breaking ? "挖掘" : "放置";
            add.accept(new TweakModule(prefix + "Restriction", zh + "范围限制", "按首次操作的面限制后续操作；松开对应按键后重置。",
                    "Restricts each held action burst relative to the first action's face and position.", Category.World)
                    .mode("模式 / Mode", "Face", "Face", "Plane", "Column", "Line", "Layer", "Diagonal")
                    .number("层高 / Height", 1, -1000, 1000, 1));
            add.accept(new TweakModule(prefix + "Grid", zh + "网格", "仅允许相对首次操作坐标符合网格步长的位置。",
                    "Allows actions only at grid-aligned positions relative to the first action.", Category.World)
                    .number("网格步长 / Grid", 3, 1, 1000, 1));
        }
        add.accept(new TweakModule("PlacementLimit", "单次放置数量", "限制一次按住使用键期间的成功放置数。", "Limits successful block placements per held-use burst.", Category.World)
                .number("最大数量 / Limit", 3, 1, 10000, 1));
        add.accept(new TweakModule("PlacementFirst", "同类方块连续放置", "一次按住期间仅放置与首块相同的物品。", "Restricts a held-use burst to the item used for its first placement.", Category.World));
        add.accept(new TweakModule("PlacementHand", "放置手限制", "限制用于放置方块的手。", "Restricts block placement to the chosen hand.", Category.World)
                .mode("使用手 / Hand", "Main", "Main", "Off", "Both"));
        add.accept(new TweakModule("BlockBreakFilter", "方块挖掘黑白名单", "按方块注册名保护或限制挖掘目标。", "Allows or denies block breaking by registry ID.", Category.World)
                .mode("名单模式 / Filter", "Blacklist", "Blacklist", "Whitelist").text("方块名单 / Blocks", "minecraft:budding_amethyst"));
        add.accept(new TweakModule("BlockTypeBreakRestriction", "同类方块连续挖掘", "按住挖掘期间只挖掘与首块相同类型的方块，松键重置。", "Restricts a held attack burst to the first block type; releases on key-up.", Category.World));
        add.accept(new TweakModule("EntityAttackFilter", "实体攻击黑白名单", "在发送攻击前按实体注册名过滤。", "Filters entity attacks before they are sent to the server.", Category.Player)
                .mode("名单模式 / Filter", "Blacklist", "Blacklist", "Whitelist").text("实体名单 / Entities", "minecraft:villager"));
        add.accept(new TweakModule("BreakReplace", "挖掘后替换", "挖空后使用手持方块替换，遵守距离与服务器确认。", "Replaces a just-broken block with a held building block within reach.", Category.World));
        add.accept(new TweakModule("AfterClicker", "放置后追加右键", "放置成功后对新方块追加交互，如调节中继器。", "Adds clicks on the newly placed block, for repeaters and similar blocks.", Category.World)
                .number("追加次数 / Count", 1, 1, 32, 1));
        add.accept(new TweakModule("FastBlockPlacement", "快速连续放置", "按住使用键时增加放置尝试，不跳过原版预测。", "Adds block placement attempts through the normal prediction pipeline.", Category.World)
                .number("每刻次数 / Count", 2, 1, 16, 1));
        add.accept(new TweakModule("FlexiblePlacement", "灵活放置", "通过命中面与半格位置选择放置朝向；可按修饰键偏移。", "Controls placement face and hit height, with an optional offset modifier.", Category.World)
                .mode("命中面 / Face", "Original", "Original", "Down", "Up", "North", "South", "West", "East")
                .mode("半格位置 / Half", "Original", "Original", "Bottom", "Top")
                .key("偏移修饰键 / Offset key", org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_CONTROL)
                .number("偏移格数 / Offset", 1, -8, 8, 1));
        add.accept(new TweakModule("AccuratePlacement", "精确朝向放置", "原版模式通过真实转向放置；协议模式需服务端准确放置支持。", "Uses real player rotation in Vanilla mode; protocol mode requires server support.", Category.World)
                .mode("朝向 / Facing", "Player", "Player", "Down", "Up", "North", "South", "West", "East")
                .bool("反向 / Reverse", false).mode("协议 / Protocol", "Vanilla", "Vanilla", "Carpet"));
        add.accept(new TweakModule("PlacementYMirror", "放置上下镜像", "镜像命中面与半格高度，可选围绕指定高度镜像位置。", "Mirrors the hit face and half-block height; optionally mirrors the target around a Y plane.", Category.World)
                .bool("镜像坐标 / Mirror position", false).number("镜像中心高度 / Y", 64, -64, 320, 0.5));
        add.accept(new TweakModule("FakeSneakPlacement", "免按潜行放置", "放置前短暂同步潜行，避免打开容器，之后恢复。", "Temporarily synchronizes sneak for placement on interactable blocks, then restores it.", Category.World));
        add.accept(new TweakModule("HangableBypass", "绕过展示实体", "持方块时右键绕过物品展示框等悬挂实体。", "Bypasses hanging entity interaction while holding a block.", Category.World));
        add.accept(new TweakModule("DisableAxeStripping", "防止斧头去皮", "阻止斧头右键树干、铜方块等目标。", "Prevents accidental axe stripping, scraping and waxing interactions.", Category.Player));
        add.accept(new TweakModule("DisableShovelPathing", "防止铲子造径", "阻止铲子右键将地面改成土径。", "Prevents accidental shovel path creation.", Category.Player));
        add.accept(new TweakModule("DisableBlockBreakCooldown", "取消挖掘间隔", "移除客户端完成挖掘后的额外等待。", "Removes the client's post-break cooldown.", Category.Player));
        add.accept(new TweakModule("AreaSelector", "区域选择", "准星指向方块后按两角按键选择区域；坐标也可直接输入。", "Selects two block corners with action keys, or by entering coordinates.", Category.World)
                .text("两角坐标 x y z;x y z / Corners", "").key("第一角 / First corner", -1).key("第二角 / Second corner", -1)
                .bool("限制操作到选区 / Restrict actions", false));
    }

    public static void reset() {
        placeOrigin = breakOrigin = replace = null;
        placeFace = breakFace = null;
        count = replaceAge = 0;
        firstStack = ItemStack.EMPTY;
        firstBlock = "";
        recursive = sneaking = rotating = false;
        placed = null;
    }

    public static void tick() {
        if (!TweakRuntime.active()) { reset(); return; }
        if (!MC.options.keyUse.isDown()) { placeOrigin = null; placeFace = null; count = 0; firstStack = ItemStack.EMPTY; }
        if (!TweakInput.attackHeld(MC.options.keyAttack.isDown())) { breakOrigin = null; breakFace = null; firstBlock = ""; }
        selectArea();
        if (replace == null) return;
        if (++replaceAge > 10 || !TweakModule.enabled("BreakReplace")) { replace = null; return; }
        if (!MC.level.getBlockState(replace).isAir()) return;
        BlockPos target = replace;
        replace = null;
        if (MC.player.isUsingItem() || MC.player.getEyePosition().distanceToSqr(Vec3.atCenterOf(target)) > Math.pow(MC.player.blockInteractionRange(), 2)) return;
        for (InteractionHand hand : InteractionHand.values()) {
            if (!(MC.player.getItemInHand(hand).getItem() instanceof BlockItem)) continue;
            MC.gameMode.useItemOn(MC.player, hand, new BlockHitResult(Vec3.atCenterOf(target), Direction.UP, target, false));
            break;
        }
    }

    private static void selectArea() {
        if (!TweakModule.enabled("AreaSelector") || !(MC.hitResult instanceof BlockHitResult hit)) return;
        var box = PlacementPolicy.selection(TweakModule.string("AreaSelector", "Corners"));
        boolean first = TweakInput.pressed("AreaSelector", "First corner");
        boolean second = TweakInput.pressed("AreaSelector", "Second corner");
        if (!first && !second) return;
        if (box == null) box = new BlockPos[]{hit.getBlockPos(), hit.getBlockPos()};
        box[first ? 0 : 1] = hit.getBlockPos();
        String value = coords(box[0]) + ";" + coords(box[1]);
        for (var setting : mc.basalt.client.system.modules.Modules.get().getByName("AreaSelector").getSettings()) {
            if (setting instanceof mc.basalt.client.system.settings.StringSetting text) text.set(value);
        }
    }

    private static String coords(BlockPos pos) { return pos.getX() + " " + pos.getY() + " " + pos.getZ(); }

    private static boolean inArea(BlockPos pos) {
        if (!TweakModule.enabled("AreaSelector") || !TweakModule.bool("AreaSelector", "Restrict actions")) return true;
        return PlacementPolicy.inside(pos, PlacementPolicy.selection(TweakModule.string("AreaSelector", "Corners")));
    }

    public static boolean canBreak(BlockPos pos, Direction face) {
        if (!TweakRuntime.active()) return true;
        if (TweakInventory.protect(InteractionHand.MAIN_HAND) || !inArea(pos)) return false;
        if (TweakModule.enabled("BlockBreakFilter") && !TweakFilters.allows(TweakModule.string("BlockBreakFilter", "Filter"),
                TweakModule.string("BlockBreakFilter", "Blocks"), BuiltInRegistries.BLOCK.getKey(MC.level.getBlockState(pos).getBlock()).toString())) return false;
        if (!allowed("Breaking", pos, face, breakOrigin, breakFace)) return false;
        if (TweakModule.enabled("BlockTypeBreakRestriction")) {
            String block = BuiltInRegistries.BLOCK.getKey(MC.level.getBlockState(pos).getBlock()).toString();
            if (!firstBlock.isEmpty() && !firstBlock.equals(block)) return false;
            firstBlock = block;
        }
        return true;
    }

    public static void broke(BlockPos pos, Direction face, boolean accepted) {
        if (!accepted || !TweakRuntime.active()) return;
        if (breakOrigin == null) { breakOrigin = pos.immutable(); breakFace = face; }
        if (!fixedPlacement && TweakModule.enabled("BreakReplace")) { replace = pos.immutable(); replaceAge = 0; }
    }

    private static boolean allowed(String prefix, BlockPos pos, Direction face, BlockPos origin, Direction first) {
        String mode = TweakModule.enabled(prefix + "Restriction") ? TweakModule.string(prefix + "Restriction", "Mode") : "None";
        int grid = TweakModule.enabled(prefix + "Grid") ? TweakModule.integer(prefix + "Grid", "Grid") : 1;
        return PlacementPolicy.allows(pos, face, origin, first, mode, grid, TweakModule.integer(prefix + "Restriction", "Height"));
    }

    public static boolean canUse(InteractionHand hand, BlockHitResult hit) {
        if (!TweakRuntime.active()) return true;
        if (TweakInventory.protect(hand) || TweakInventory.preventUnstack(hand)) return false;
        ItemStack stack = MC.player.getItemInHand(hand);
        if (stack.getItem() instanceof AxeItem && TweakModule.enabled("DisableAxeStripping")) return false;
        if (stack.getItem() instanceof ShovelItem && TweakModule.enabled("DisableShovelPathing")) return false;
        if (!(stack.getItem() instanceof BlockItem)) return true;
        BlockPos target = new BlockPlaceContext(MC.player, hand, stack, hit).getClickedPos();
        return allowedPlacement(hand, stack, target, hit.getDirection());
    }

    /** Check the intended cell before a creative break, while it is still occupied. */
    public static boolean canPlaceMainHandAt(BlockPos target, Direction face) {
        return TweakRuntime.active() && !TweakInventory.preventUnstack(InteractionHand.MAIN_HAND)
                && allowedPlacement(InteractionHand.MAIN_HAND, MC.player.getMainHandItem(), target, face);
    }

    private static boolean allowedPlacement(InteractionHand hand, ItemStack stack, BlockPos target, Direction face) {
        if (!inArea(target) || !allowed("Placement", target, face, placeOrigin, placeFace)) return false;
        if (TweakModule.enabled("PlacementLimit") && count >= TweakModule.integer("PlacementLimit", "Limit")) return false;
        if (TweakModule.enabled("PlacementFirst") && !firstStack.isEmpty() && !stack.is(firstStack.getItem())) return false;
        if (TweakModule.enabled("PlacementHand")) {
            String chosen = TweakModule.string("PlacementHand", "Hand");
            if (chosen.equals("Main") && hand != InteractionHand.MAIN_HAND || chosen.equals("Off") && hand != InteractionHand.OFF_HAND) return false;
        }
        return true;
    }

    public static BlockHitResult transform(InteractionHand hand, BlockHitResult hit) {
        if (!TweakRuntime.active() || recursive || fixedPlacement) return hit;
        if (hand == InteractionHand.MAIN_HAND) TweakInventory.pick(hit);
        if (!(MC.player.getItemInHand(hand).getItem() instanceof BlockItem)) return hit;
        BlockPos pos = hit.getBlockPos();
        Vec3 point = hit.getLocation();
        Direction side = hit.getDirection();
        if (TweakModule.enabled("FlexiblePlacement")) {
            String configured = TweakModule.string("FlexiblePlacement", "Face");
            if (!configured.equals("Original")) side = direction(configured, side);
            String half = TweakModule.string("FlexiblePlacement", "Half");
            if (!half.equals("Original")) point = new Vec3(point.x, pos.getY() + (half.equals("Top") ? 0.75 : 0.25), point.z);
            if (TweakInput.heldKey(TweakModule.integer("FlexiblePlacement", "Offset key"))) {
                BlockPos offset = pos.relative(side, TweakModule.integer("FlexiblePlacement", "Offset"));
                point = point.add(offset.getX() - pos.getX(), offset.getY() - pos.getY(), offset.getZ() - pos.getZ());
                pos = offset;
            }
        }
        if (TweakModule.enabled("PlacementYMirror")) {
            if (side.getAxis() == Direction.Axis.Y) side = side.getOpposite();
            double localY = point.y - pos.getY();
            if (TweakModule.bool("PlacementYMirror", "Mirror position")) {
                pos = new BlockPos(pos.getX(), (int) Math.floor(2 * TweakModule.number("PlacementYMirror", "Y") - pos.getY()), pos.getZ());
            }
            point = new Vec3(point.x, pos.getY() + 1 - localY, point.z);
        }
        return new BlockHitResult(point, side, pos, hit.isInside());
    }

    public static void before(InteractionHand hand) {
        if (!recursive) placed = null;
        if (!TweakRuntime.active() || recursive || !(MC.player.getItemInHand(hand).getItem() instanceof BlockItem)) return;
        if (TweakModule.enabled("FakeSneakPlacement") && !MC.player.isShiftKeyDown()) {
            MC.player.connection.send(new ServerboundPlayerCommandPacket(MC.player, ServerboundPlayerCommandPacket.Action.PRESS_SHIFT_KEY));
            MC.player.setShiftKeyDown(true);
            sneaking = true;
        }
        if (!fixedPlacement && TweakModule.enabled("AccuratePlacement")) {
            Direction facing = direction(TweakModule.string("AccuratePlacement", "Facing"), MC.player.getDirection());
            if (TweakModule.bool("AccuratePlacement", "Reverse")) facing = facing.getOpposite();
            float yaw = facing.getAxis().isHorizontal() ? facing.toYRot() + 180 : MC.player.getYRot();
            float pitch = facing == Direction.UP ? -90 : facing == Direction.DOWN ? 90 : MC.player.getXRot();
            MC.player.connection.send(new ServerboundMovePlayerPacket.Rot(yaw, pitch, MC.player.onGround()));
            rotating = true;
        }
    }

    public static BlockHitResult protocol(BlockHitResult hit) {
        if (!rotating || !TweakModule.string("AccuratePlacement", "Protocol").equals("Carpet")) return hit;
        Direction facing = direction(TweakModule.string("AccuratePlacement", "Facing"), MC.player.getDirection());
        if (TweakModule.bool("AccuratePlacement", "Reverse")) facing = facing.getOpposite();
        return new BlockHitResult(new Vec3(hit.getBlockPos().getX() + 2 + facing.get3DDataValue() * 2,
                hit.getLocation().y, hit.getLocation().z), hit.getDirection(), hit.getBlockPos(), hit.isInside());
    }

    public static void after(InteractionHand hand, BlockHitResult hit, InteractionResult result) {
        if (sneaking) {
            MC.player.setShiftKeyDown(false);
            MC.player.connection.send(new ServerboundPlayerCommandPacket(MC.player, ServerboundPlayerCommandPacket.Action.RELEASE_SHIFT_KEY));
            sneaking = false;
        }
        if (rotating) {
            MC.player.connection.send(new ServerboundMovePlayerPacket.Rot(MC.player.getYRot(), MC.player.getXRot(), MC.player.onGround()));
            rotating = false;
        }
        Placed actual = placed;
        placed = null;
        if (!result.consumesAction() || recursive || actual == null || !TweakRuntime.active()) return;
        if (placeOrigin == null) { placeOrigin = actual.pos; placeFace = actual.face; }
        count++;
        if (firstStack.isEmpty()) firstStack = actual.item;
        if (fixedPlacement) return;
        if (TweakModule.enabled("AfterClicker")) {
            recursive = true;
            try {
                BlockPos target = actual.pos;
                BlockHitResult next = new BlockHitResult(Vec3.atCenterOf(target).add(Vec3.atLowerCornerOf(hit.getDirection().getNormal()).scale(0.5)), hit.getDirection(), target, false);
                for (int i = 0; i < TweakModule.integer("AfterClicker", "Count"); i++) MC.gameMode.useItemOn(MC.player, hand, next);
            } finally { recursive = false; }
        }
        TweakInventory.cycle();
    }

    /** Called only after BlockItem.placeBlock confirms an actual client placement. */
    public static void placed(BlockPlaceContext context) {
        if (!recursive && context.getLevel().isClientSide && context.getPlayer() == MC.player && TweakRuntime.active())
            placed = new Placed(context.getClickedPos().immutable(), context.getClickedFace(), context.getItemInHand().copy());
    }

    private static Direction direction(String value, Direction fallback) {
        try { return Direction.valueOf(value.toUpperCase(java.util.Locale.ROOT)); }
        catch (IllegalArgumentException ignored) { return fallback; }
    }

    public static boolean canAttack(Entity entity) {
        return !TweakModule.enabled("EntityAttackFilter") || TweakFilters.allows(TweakModule.string("EntityAttackFilter", "Filter"),
                TweakModule.string("EntityAttackFilter", "Entities"), BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString());
    }
}
