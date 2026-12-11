package mc.basalt.client.system.modules.tweaks;

import com.mojang.blaze3d.platform.NativeImage;
import mc.basalt.client.event.EventBus;
import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.Render3DEvent;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.ui.theme.Lang;
import mc.basalt.client.ui.widget.UiKit;
import mc.basalt.client.utils.RenderUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Files;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

public final class TweakDisplay {
    private static final Minecraft MC = Minecraft.getInstance();
    private static final TweakDisplay INSTANCE = new TweakDisplay();
    private static final Set<Integer> ITEMS = new HashSet<>(), XP = new HashSet<>();
    private static final Set<String> WARNED = new HashSet<>();
    private static String draft = "";
    private static boolean deathReported;
    private static int tick;
    private static ResourceLocation mapTexture;
    private static String mapKey = "";
    private static List<ItemStack> preview = List.of();
    private static volatile List<ItemStack> serverPreview = List.of();
    private static volatile Object previewWorld;

    private TweakDisplay() { }

    public static void register(Consumer<Module> add) {
        add.accept(new TweakModule("ChatTimestamp", "聊天时间戳", "给收到的聊天消息添加本地时间，不更改签名或发送内容。", "Prefixes displayed messages with local time, preserving signed message data.", Category.Misc)
                .text("时间格式 / Format", "[HH:mm:ss] "));
        add.accept(new TweakModule("ChatPersistentText", "聊天草稿保留", "按 ESC 关闭聊天后保留草稿，发送后清空。", "Keeps a draft when chat is closed; clears it after sending.", Category.Misc));
        add.accept(new TweakModule("ChatBackground", "聊天背景颜色", "设置聊天背景的透明度和颜色。", "Overrides the color and alpha of the chat background.", Category.Render)
                .number("透明度 / Alpha", 128, 0, 255, 1).number("红 / Red", 0, 0, 255, 1).number("绿 / Green", 0, 0, 255, 1).number("蓝 / Blue", 0, 0, 255, 1));
        add.accept(new TweakModule("ShulkerPreview", "潜影盒内容预览", "悬停物品时预览已同步的容器内容。", "Shows synchronized shulker-box contents in item tooltips.", Category.Render).bool("需要 Shift / Require shift", true));
        add.accept(new TweakModule("BundlePreview", "收纳袋内容预览", "悬停收纳袋时以物品网格显示内容。", "Displays bundle contents as an item grid.", Category.Render).bool("需要 Shift / Require shift", true));
        add.accept(new TweakModule("MapPreview", "地图预览", "悬停地图时显示客户端已有的地图数据。", "Previews map data already received by the client.", Category.Render)
                .bool("需要 Shift / Require shift", true).number("预览大小 / Size", 128, 32, 256, 1));
        add.accept(new TweakModule("MapExport", "导出地图图片", "按执行键将主手地图已有数据保存为 PNG。", "Saves the held map's received pixels to a PNG on the action key.", Category.Misc).key("执行按键 / Action key", -1));
        add.accept(new TweakModule("InventoryPeek", "玩家背包速览", "按住预览键显示自己的主背包。", "Hold the preview key to display your main inventory.", Category.Render).key("预览按键 / Preview key", GLFW.GLFW_KEY_LEFT_ALT));
        add.accept(new TweakModule("InventoryPreview", "目标库存预览", "预览本地已知库存；单人世界可读取所指容器，不伪造远端库存。", "Previews known inventories; singleplayer can inspect targeted server containers.", Category.Render).key("预览按键 / Preview key", GLFW.GLFW_KEY_LEFT_ALT));
        add.accept(new TweakModule("PotionWarning", "药效到期提醒", "有益药效接近结束时提醒一次，刷新药效后重新提醒。", "Warns once when a beneficial effect is about to expire.", Category.Player)
                .number("提前秒数 / Seconds", 30, 1, 3600, 1).bool("仅有益药效 / Beneficial only", true));
        add.accept(new TweakModule("DeathCoordinates", "死亡坐标", "死亡时在本地聊天记录坐标和维度。", "Records death coordinates and dimension in local chat.", Category.Player));
        add.accept(new TweakModule("SignCopy", "告示牌文本复制", "保存上次编辑内容并可粘贴到新告示牌；支持指定复制键。", "Remembers sign text and can paste it onto blank signs.", Category.World)
                .bool("自动粘贴 / Auto paste", true).key("复制准星告示牌 / Copy key", -1));
        add.accept(new TweakModule("InventoryGuiScale", "库存界面缩放", "打开库存类界面时使用独立 GUI 缩放，关闭时恢复。", "Uses a separate GUI scale for inventory screens and restores it afterward.", Category.Render)
                .number("缩放倍率 / Scale", 2, 1, 10, 1));
        add.accept(new TweakModule("EntityRenderLimit", "实体渲染数量限制", "每帧分别限制掉落物和经验球绘制，实体仍正常更新。", "Limits rendered items/XP per frame without stopping their updates.", Category.Render)
                .number("掉落物上限 / Items", 100, 0, 10000, 1).number("经验球上限 / XP", 100, 0, 10000, 1));
        add.accept(new TweakModule("SelectiveRendering", "选择性方块渲染", "按注册名或已选区域过滤方块绘制；关闭后重建区块。", "Filters block rendering by registry ID or selected area; rebuilds chunks on change.", Category.Render)
                .mode("名单模式 / Filter", "Blacklist", "None", "Blacklist", "Whitelist").text("方块名单 / Blocks", "")
                .bool("仅显示选区 / Area only", false).bool("选区轮廓 / Outline", true).bool("隐藏块不选中 / No hidden hit", true));
        String[][] toggles = {
                {"InvisibleEntities", "显示隐形实体", "Render invisible entities."},
                {"PlayerListAlways", "常显玩家列表", "Keep the player list visible."},
                {"F3Cursor", "调试方向准星", "Always show the debug direction cursor."},
                {"RenderEdgeChunks", "渲染边缘区块", "Render loaded edge chunks without waiting for neighbors."},
                {"ReducedExplosionParticles", "精简爆炸粒子", "Reduces explosion particle density."},
                {"DisableArmorStandRendering", "隐藏盔甲架", "Hide armor stands."},
                {"DisableBeaconBeams", "隐藏信标光柱", "Hide beacon beams."},
                {"DisableBlockBreakParticles", "隐藏方块破坏粒子", "Hide block-breaking particles."},
                {"DisableBossBar", "隐藏 Boss 血条", "Hide boss bars."},
                {"DisableBossFog", "禁用 Boss 雾", "Disable boss fog."},
                {"DisableDeadMobRendering", "隐藏死亡生物", "Hide dead mobs."},
                {"DisableDeadMobTargeting", "不选中死亡生物", "Do not target dead mobs."},
                {"DisableEntityRendering", "隐藏实体", "Skip entity rendering."},
                {"DisableFallingBlockRendering", "隐藏下落方块", "Hide falling-block entities."},
                {"DisableFirstPersonEffectParticles", "隐藏自身药效粒子", "Hide first-person effect particles."},
                {"DisableInventoryEffects", "隐藏库存药效栏", "Hide inventory effect panels."},
                {"DisableItemSwitchCooldown", "禁用换手动画", "Skip held-item switching animation."},
                {"DisableSpawnerMobRendering", "隐藏刷怪笼模型", "Hide the spinning mob in spawners."},
                {"DisableNetherFog", "禁用下界雾", "Disable Nether fog."},
                {"DisablePortalSound", "禁用传送门声音", "Mute portal sounds."},
                {"DisableOffhandRendering", "隐藏副手", "Hide the rendered offhand."},
                {"DisableParticles", "禁用粒子", "Skip client particle creation."},
                {"DisablePortalGuiClosing", "传送门保留界面", "Keep screens open when entering a portal."},
                {"DisableScaffoldingRendering", "隐藏脚手架", "Hide scaffolding models."},
                {"DisableDistanceFog", "禁用距离雾", "Disable distance fog."},
                {"DisableScoreboard", "隐藏计分板", "Hide the sidebar scoreboard."},
                {"DisableShulkerTooltip", "隐藏原版潜影盒提示", "Hide vanilla shulker contents text."},
                {"DisableSignGui", "跳过告示牌界面", "Close sign editing after applying any copied text."},
                {"DisableSkyDarkness", "禁用天空变暗", "Disable sky darkening."},
                {"DisableStatusEffectHud", "隐藏药效 HUD", "Hide status effect icons."},
                {"DisableBlockEntityRendering", "隐藏方块实体", "Skip block entity rendering."}
        };
        for (String[] entry : toggles) add.accept(new TweakModule(entry[0], entry[1], entry[1] + "，关闭后恢复原版。", entry[2], Category.Render));
        EventBus.subscribe(INSTANCE);
    }

    public static void reset() {
        draft = ""; deathReported = false; tick = 0;
        preview = serverPreview = List.of(); previewWorld = null;
        WARNED.clear(); ITEMS.clear(); XP.clear();
        if (mapTexture != null) MC.getTextureManager().release(mapTexture);
        mapTexture = null; mapKey = "";
    }

    public static void tick() {
        if (MC.player == null || MC.level == null) return;
        tick++;
        if (TweakModule.enabled("DeathCoordinates") && !MC.player.isAlive() && !deathReported) {
            local(Lang.get("死亡坐标：", "Death: ") + MC.player.blockPosition().toShortString() + " [" + MC.level.dimension().location() + "]");
            deathReported = true;
        }
        if (MC.player.isAlive()) deathReported = false;
        if (TweakModule.enabled("PotionWarning") && tick % 20 == 0) warnings();
        if (TweakModule.enabled("MapExport") && TweakInput.pressed("MapExport", "Action key")) exportMap(MC.player.getMainHandItem());
        if (TweakModule.enabled("InventoryPreview") && tick % 20 == 0) requestPreview();
        scaleInventory();
        if (TweakModule.enabled("SignCopy") && TweakInput.pressed("SignCopy", "Copy key") && MC.hitResult instanceof BlockHitResult hit
                && MC.level.getBlockEntity(hit.getBlockPos()) instanceof net.minecraft.world.level.block.entity.SignBlockEntity sign) {
            String[] lines = new String[4];
            for (int i = 0; i < 4; i++) lines[i] = sign.getText(sign.isFacingFrontText(MC.player)).getMessage(i, false).getString();
            TweakSign.remember(lines);
        }
        if (MC.screen instanceof net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen && TweakModule.enabled("DisableSignGui")) MC.screen.onClose();
        rebuildFilter();
    }

    private static int oldScale = -1;
    private static void scaleInventory() {
        boolean scale = TweakModule.enabled("InventoryGuiScale") && MC.screen instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>;
        if (scale && oldScale < 0) oldScale = MC.options.guiScale().get();
        int target = scale ? TweakModule.integer("InventoryGuiScale", "Scale") : oldScale;
        if (target >= 0 && MC.options.guiScale().get() != target) {
            MC.options.guiScale().set(target);
            MC.resizeDisplay();
        }
        if (!scale) oldScale = -1;
    }

    private static String lastFilter = "";
    private static void rebuildFilter() {
        String current = TweakModule.enabled("SelectiveRendering") + TweakModule.string("SelectiveRendering", "Blocks")
                + TweakModule.string("SelectiveRendering", "Filter") + TweakModule.bool("SelectiveRendering", "Area only")
                + TweakModule.string("AreaSelector", "Corners") + TweakModule.enabled("DisableScaffoldingRendering");
        if (!current.equals(lastFilter)) { MC.levelRenderer.allChanged(); lastFilter = current; }
    }

    private static void warnings() {
        Set<String> present = new HashSet<>();
        for (var effect : MC.player.getActiveEffects()) {
            String name = effect.getEffect().value().getDescriptionId();
            present.add(name);
            if (effect.getDuration() > TweakModule.number("PotionWarning", "Seconds") * 20) { WARNED.remove(name); continue; }
            if (effect.isInfiniteDuration() || TweakModule.bool("PotionWarning", "Beneficial only") && !effect.getEffect().value().isBeneficial()) continue;
            if (WARNED.add(name)) local(Component.translatable(name).getString() + Lang.get(" 即将结束", " is about to expire"));
        }
        WARNED.retainAll(present);
    }

    private static void local(String message) { MC.gui.getChat().addMessage(Component.literal("[Basalt] " + message)); }

    public static Component timestamp(Component message) {
        if (!TweakModule.enabled("ChatTimestamp")) return message;
        String prefix;
        try { prefix = LocalTime.now().format(DateTimeFormatter.ofPattern(TweakModule.string("ChatTimestamp", "Format"))); }
        catch (IllegalArgumentException invalid) { prefix = LocalTime.now().format(DateTimeFormatter.ofPattern("[HH:mm:ss] ")); }
        return Component.literal(prefix).withStyle(net.minecraft.ChatFormatting.GRAY).append(message);
    }

    public static String draft() { return TweakModule.enabled("ChatPersistentText") ? draft : ""; }
    public static void draft(String value) { draft = TweakModule.enabled("ChatPersistentText") ? value : ""; }

    public static void beginFrame() { ITEMS.clear(); XP.clear(); }

    public static boolean hide(Entity entity) {
        if (TweakModule.enabled("DisableEntityRendering")) return true;
        if (entity instanceof ArmorStand && TweakModule.enabled("DisableArmorStandRendering")) return true;
        if (entity instanceof FallingBlockEntity && TweakModule.enabled("DisableFallingBlockRendering")) return true;
        if (entity instanceof LivingEntity living && !living.isAlive() && TweakModule.enabled("DisableDeadMobRendering")) return true;
        if (!TweakModule.enabled("EntityRenderLimit")) return false;
        Set<Integer> seen = entity instanceof ItemEntity ? ITEMS : entity instanceof ExperienceOrb ? XP : null;
        if (seen == null) return false;
        int limit = TweakModule.integer("EntityRenderLimit", entity instanceof ItemEntity ? "Items" : "XP");
        if (seen.contains(entity.getId())) return false;
        if (seen.size() >= limit) return true;
        seen.add(entity.getId());
        return false;
    }

    public static boolean renderBlock(BlockPos pos, net.minecraft.world.level.block.state.BlockState state) {
        if (TweakModule.enabled("DisableScaffoldingRendering") && state.is(net.minecraft.world.level.block.Blocks.SCAFFOLDING)) return false;
        if (!TweakModule.enabled("SelectiveRendering")) return true;
        if (TweakModule.bool("SelectiveRendering", "Area only") && !PlacementPolicy.inside(pos,
                PlacementPolicy.selection(TweakModule.string("AreaSelector", "Corners")))) return false;
        return TweakFilters.allows(TweakModule.string("SelectiveRendering", "Filter"), TweakModule.string("SelectiveRendering", "Blocks"),
                net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
    }

    public static void tooltip(GuiGraphics graphics, ItemStack stack, int x, int y) {
        if (MC.level == null || stack.isEmpty()) return;
        boolean shift = net.minecraft.client.gui.screens.Screen.hasShiftDown();
        boolean shulker = stack.getItem() instanceof BlockItem block && block.getBlock() instanceof ShulkerBoxBlock;
        String module = shulker ? "ShulkerPreview" : stack.getItem() instanceof BundleItem ? "BundlePreview" : "";
        if (!module.isEmpty() && TweakModule.enabled(module) && (!TweakModule.bool(module, "Require shift") || shift)) {
            drawItems(graphics, TweakItemData.contents(stack), x, y - 68);
        }
        if (stack.getItem() instanceof MapItem && TweakModule.enabled("MapPreview") && (!TweakModule.bool("MapPreview", "Require shift") || shift)) {
            drawMap(graphics, stack, x, y);
        }
    }

    private static NativeImage mapImage(ItemStack stack) {
        var data = TweakItemData.map(stack, MC.level);
        if (data == null) return null;
        NativeImage image = new NativeImage(128, 128, false);
        for (int y = 0; y < 128; y++) for (int x = 0; x < 128; x++) image.setPixelRGBA(x, y, MapColor.getColorFromPackedId(data.colors[x + y * 128] & 255));
        return image;
    }

    private static void drawMap(GuiGraphics graphics, ItemStack stack, int x, int y) {
        String key = stack.toString() + ":" + tick / 10;
        if (!key.equals(mapKey)) {
            NativeImage image = mapImage(stack);
            if (image == null) return;
            if (mapTexture != null) MC.getTextureManager().release(mapTexture);
            mapTexture = MC.getTextureManager().register("basalt_map_preview", new DynamicTexture(image));
            mapKey = key;
        }
        int size = TweakModule.integer("MapPreview", "Size");
        int left = Math.max(0, Math.min(x + 12, graphics.guiWidth() - size - 4));
        int top = Math.max(0, Math.min(y - size, graphics.guiHeight() - size - 4));
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, 500);
        graphics.fill(left - 2, top - 2, left + size + 2, top + size + 2, 0xEE141019);
        graphics.blit(mapTexture, left, top, size, size, 0, 0, 128, 128, 128, 128);
        graphics.pose().popPose();
    }

    private static void exportMap(ItemStack stack) {
        try (NativeImage image = mapImage(stack)) {
            if (image == null) { local(Lang.get("该地图尚无已接收的数据", "No received map data")); return; }
            var folder = MC.gameDirectory.toPath().resolve("basalt/maps");
            Files.createDirectories(folder);
            var path = folder.resolve("map-" + java.time.LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS")) + ".png");
            image.writeToFile(path);
            local(Lang.get("地图已保存：", "Map saved: ") + path);
        } catch (java.io.IOException failure) { local(Lang.get("地图保存失败", "Map export failed")); }
    }

    public static void overlay(GuiGraphics graphics) {
        if (MC.player == null || MC.level == null || MC.screen != null) return;
        if (TweakModule.enabled("InventoryPeek") && TweakInput.heldKey(TweakModule.integer("InventoryPeek", "Preview key"))) {
            List<ItemStack> items = new ArrayList<>();
            for (int slot = 9; slot < 36; slot++) items.add(MC.player.getInventory().getItem(slot));
            drawItems(graphics, items, graphics.guiWidth() / 2 - 81, graphics.guiHeight() / 2 + 15);
        }
        if (TweakModule.enabled("InventoryPreview") && TweakInput.heldKey(TweakModule.integer("InventoryPreview", "Preview key"))) {
            List<ItemStack> items = previewWorld == MC.level ? serverPreview : preview;
            if (items.isEmpty()) UiKit.drawCenteredText(graphics, Lang.get("目标库存数据不可用", "Target inventory data unavailable"), graphics.guiWidth() / 2, graphics.guiHeight() / 2 + 14, UiKit.TEXT_DIM);
            else drawItems(graphics, items, graphics.guiWidth() / 2 - 81, graphics.guiHeight() / 2 + 15);
        }
    }

    private static void drawItems(GuiGraphics graphics, List<ItemStack> items, int x, int y) {
        if (items.isEmpty()) return;
        int rows = Math.min(6, (items.size() + 8) / 9);
        x = Math.max(3, Math.min(x, graphics.guiWidth() - 165));
        y = Math.max(3, Math.min(y, graphics.guiHeight() - rows * 18 - 3));
        graphics.pose().pushPose(); graphics.pose().translate(0, 0, 450);
        graphics.fill(x - 3, y - 3, x + 165, y + rows * 18 + 3, 0xEE100D16);
        for (int i = 0; i < Math.min(54, items.size()); i++) {
            int px = x + i % 9 * 18, py = y + i / 9 * 18;
            graphics.fill(px, py, px + 17, py + 17, 0x803D3346);
            graphics.renderItem(items.get(i), px, py);
            graphics.renderItemDecorations(MC.font, items.get(i), px, py);
        }
        graphics.pose().popPose();
    }

    private static void requestPreview() {
        preview = List.of(); serverPreview = List.of(); previewWorld = null;
        if (!TweakInput.heldKey(TweakModule.integer("InventoryPreview", "Preview key"))) return;
        BlockPos pos = MC.hitResult instanceof BlockHitResult hit ? hit.getBlockPos().immutable() : null;
        int entityId = MC.hitResult instanceof EntityHitResult hit ? hit.getEntity().getId() : -1;
        var clientWorld = MC.level;
        if (pos != null && MC.level.getBlockEntity(pos) instanceof Container container) preview = copy(container);
        var server = MC.getSingleplayerServer();
        if (server == null) return;
        var dimension = MC.level.dimension();
        server.execute(() -> {
            var world = server.getLevel(dimension);
            if (world == null) return;
            Object target = pos != null && world.hasChunkAt(pos) ? world.getBlockEntity(pos) : world.getEntity(entityId);
            List<ItemStack> stacks = target instanceof Container container ? copy(container) : List.of();
            serverPreview = stacks;
            previewWorld = clientWorld;
        });
    }

    private static List<ItemStack> copy(Container container) {
        List<ItemStack> items = new ArrayList<>();
        for (int i = 0; i < Math.min(54, container.getContainerSize()); i++) items.add(container.getItem(i).copy());
        return List.copyOf(items);
    }

    @EventHandler
    public void outline(Render3DEvent event) {
        if (MC.level == null || !TweakModule.enabled("AreaSelector")
                && !(TweakModule.enabled("SelectiveRendering") && TweakModule.bool("SelectiveRendering", "Outline"))) return;
        var box = PlacementPolicy.selection(TweakModule.string("AreaSelector", "Corners"));
        if (box == null) return;
        AABB bounds = new AABB(Math.min(box[0].getX(), box[1].getX()), Math.min(box[0].getY(), box[1].getY()), Math.min(box[0].getZ(), box[1].getZ()),
                (double) Math.max(box[0].getX(), box[1].getX()) + 1, (double) Math.max(box[0].getY(), box[1].getY()) + 1, (double) Math.max(box[0].getZ(), box[1].getZ()) + 1);
        RenderUtils.begin3D();
        try { RenderUtils.drawBoxOutline(event.getMatrices(), event.getCamera(), bounds, 0xFFBA8BEA); }
        finally { RenderUtils.end3D(); }
    }
}
