package mc.basalt.client.system.modules.tweaks;

import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/** Presentation groups keep the original feature IDs for old configurations and presets. */
public final class TweakGroups {
    private static final Map<String, TweakModule> CHILDREN = new LinkedHashMap<>();
    private static final Map<String, TweakGroup> PARENTS = new LinkedHashMap<>();
    private static final List<TweakGroup> GROUPS = new ArrayList<>();

    private TweakGroups() { }

    static void register(List<Module> features, Consumer<Module> add) {
        CHILDREN.clear(); PARENTS.clear(); GROUPS.clear();
        List<Module> remaining = new ArrayList<>(features);
        group(remaining, add, "InventoryTools", "库存辅助", Category.Player,
                "HandRestock", "ToolProtection", "WeaponSwitch", "UnstackingProtection", "RepairMode");
        group(remaining, add, "HotbarTools", "快捷栏管理", Category.Player, "HotbarCycle", "HotbarSwap", "HotbarScroll");
        group(remaining, add, "ElytraEquipment", "鞘翅换装", Category.Player, "ElytraSwap", "AutoSwitchElytra");
        group(remaining, add, "RepeatedActions", "持续与周期操作", Category.Player,
                "HoldAttack", "HoldUse", "PeriodicAttack", "PeriodicUse", "PeriodicHoldAttack", "PeriodicHoldUse", "FastLeftClick", "FastRightClick");
        group(remaining, add, "MovementTools", "移动辅助", Category.Movement,
                "PermanentSneak", "MovementKeysLast", "DisableDoubleTapSprint", "DisableWallUnsprint", "DisableSlimeSlowdown", "Sneak1152");
        group(remaining, add, "CameraTools", "视角控制", Category.Render, "AimLock", "SnapAim", "ElytraCamera");
        group(remaining, add, "InteractionRange", "交互距离", Category.Player, "BlockReachOverride", "EntityReachOverride");
        group(remaining, add, "InteractionProtection", "交互保护", Category.Player,
                "EntityAttackFilter", "DisableAxeStripping", "DisableShovelPathing");
        group(remaining, add, "PlacementRules", "放置限制", Category.World,
                "PlacementRestriction", "PlacementGrid", "PlacementLimit", "PlacementFirst", "PlacementHand");
        group(remaining, add, "BreakingRules", "挖掘限制", Category.World,
                "BreakingRestriction", "BreakingGrid", "BlockBreakFilter", "BlockTypeBreakRestriction", "DisableBlockBreakCooldown");
        group(remaining, add, "PlacementTools", "放置辅助", Category.World,
                "PickBeforePlace", "BreakReplace", "AfterClicker", "FastBlockPlacement", "FlexiblePlacement", "AccuratePlacement",
                "PlacementYMirror", "FakeSneakPlacement", "HangableBypass");
        group(remaining, add, "ItemPreviews", "物品与库存预览", Category.Render,
                "ShulkerPreview", "BundlePreview", "MapPreview", "InventoryPeek", "InventoryPreview", "InventoryGuiScale");
        group(remaining, add, "ChatTools", "聊天辅助", Category.Misc, "ChatTimestamp", "ChatPersistentText", "ChatBackground", "TabCompleteCoordinate");
        group(remaining, add, "StatusReminders", "状态提醒", Category.Player, "PotionWarning", "DeathCoordinates");
        group(remaining, add, "SignTools", "告示牌辅助", Category.World, "SignCopy", "DisableSignGui");
        group(remaining, add, "RenderVisibility", "渲染内容", Category.Render,
                "InvisibleEntities", "PlayerListAlways", "F3Cursor", "EntityRenderLimit", "SelectiveRendering", "RenderEdgeChunks",
                "DisableArmorStandRendering", "DisableBeaconBeams", "DisableDeadMobRendering", "DisableEntityRendering",
                "DisableFallingBlockRendering", "DisableSpawnerMobRendering", "DisableScaffoldingRendering", "DisableBlockEntityRendering");
        group(remaining, add, "ParticleControl", "粒子控制", Category.Render,
                "ReducedExplosionParticles", "DisableBlockBreakParticles", "DisableFirstPersonEffectParticles", "DisableParticles");
        group(remaining, add, "ScreenEffects", "画面与声音", Category.Render,
                "DisableBossFog", "DisableNetherFog", "DisableDistanceFog", "DisableSkyDarkness",
                "DisablePortalSound", "DisableItemSwitchCooldown", "DisableOffhandRendering");
        group(remaining, add, "HudVisibility", "信息显示", Category.Render,
                "DisableBossBar", "DisableInventoryEffects", "DisableScoreboard", "DisableShulkerTooltip", "DisableStatusEffectHud");
        group(remaining, add, "LocalWorldRules", "单人世界规则", Category.World,
                "FillCloneLimit", "StructureBlockLimit", "ShulkerStacking", "SculkPulseLength", "DisableBatSpawning", "DisableEntityTicking",
                "DisableBlockEntityTicking", "DisableObserver", "DisableVillagerTradeLocking");
        group(remaining, add, "WorldUtilities", "世界工具", Category.World,
                "DisableCreativeInfestedBlocks", "SpectatorTeleport", "CommandBlockExtraFields", "DisablePortalGuiClosing");
        remaining.forEach(add);
    }

    private static void group(List<Module> remaining, Consumer<Module> add, String name, String displayName, Category category, String... ids) {
        List<TweakModule> options = new ArrayList<>();
        for (String id : ids) {
            TweakModule feature = remaining.stream().filter(module -> module.getName().equals(id)).map(TweakModule.class::cast)
                    .findFirst().orElseThrow(() -> new IllegalStateException("Missing grouped feature: " + id));
            remaining.remove(feature);
            options.add(feature);
        }
        TweakGroup group = new TweakGroup(name, displayName, category, options);
        GROUPS.add(group);
        for (TweakModule option : options) {
            String id = option.getName().toLowerCase(Locale.ROOT);
            CHILDREN.put(id, option);
            PARENTS.put(id, group);
        }
        add.accept(group);
    }

    public static TweakModule child(String name) { return CHILDREN.get(name.toLowerCase(Locale.ROOT)); }
    public static TweakGroup parent(String name) { return PARENTS.get(name.toLowerCase(Locale.ROOT)); }
    public static List<TweakModule> children() { return List.copyOf(CHILDREN.values()); }
    public static List<TweakGroup> groups() { return List.copyOf(GROUPS); }
}
