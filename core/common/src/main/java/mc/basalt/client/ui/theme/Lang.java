package mc.basalt.client.ui.theme;

import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.settings.Setting;

import java.util.Map;

/**
 * 多语言助手：当前仅支持中文(zh)与英文(en)。
 * 用法：Lang.get("中文", "English")
 */
public final class Lang {
    public static final String ZH = "zh";
    public static final String EN = "en";

    /** 模块英文描述表（key = 模块注册名）。 */
    private static final Map<String, String> MODULE_DESCRIPTIONS_EN = Map.ofEntries(
            Map.entry("Killaura", "Skips players and neutral mobs by default. Always skips characters controlled by this client's AI."),
            Map.entry("Velocity", "Cancels knockback and explosion motion."),
            Map.entry("AutoTotem", "Automatically swaps a totem to the offhand at low health."),
            Map.entry("AutoArmor", "Automatically equips the best armor."),
            Map.entry("AutoCrystal", "Automatically places and breaks end crystals."),
            Map.entry("Criticals", "Adds critical-hit movement only to fully charged attacks; Jump mode assists subsequent airborne attacks."),
            Map.entry("AutoClicker", "Clicks automatically while holding attack."),
            Map.entry("TriggerBot", "Attacks automatically when the crosshair is on a target."),
            Map.entry("Flight", "Creative-style flight with adjustable speed."),
            Map.entry("Speed", "Move faster (vanilla bhop / strafe)."),
            Map.entry("NoFall", "Prevents fall damage using multiple modes; preserves airborne state when deploying and gliding with an elytra."),
            Map.entry("Step", "Step up blocks without jumping."),
            Map.entry("Jesus", "Walk on water."),
            Map.entry("Scaffold", "Build at a fixed height or below your feet. Use only your main hand or replace the block underfoot in Creative."),
            Map.entry("SafeWalk", "Prevents falling off edges while walking."),
            Map.entry("EntityControl", "Fly and steer riding entities."),
            Map.entry("Timer", "Changes the client tick speed."),
            Map.entry("AntiAFK", "Periodic actions to avoid AFK kick."),
            Map.entry("Invincibility", "Private singleplayer only. Right-click to configure health, immunity, infinite totems and attack damage."),
            Map.entry("WorldDownload", "Continuously saves received server chunks, modded block data and player state as a singleplayer world. Use the same mods when opening it."),
            Map.entry("AIPlayer", "Run independent AI characters in singleplayer or assign AI to connected background accounts while you play."),
            Map.entry("AIControl", "Use the GUI's AI workspace to give your character goals, with pause and emergency stop support."),
            Map.entry("ESP", "Highlights entities through walls."),
            Map.entry("Tracers", "Draws tracer lines from screen center."),
            Map.entry("Nametags", "Through-wall nametags with health info."),
            Map.entry("Fullbright", "Brighten shadows, simulate night vision or use full light. Keeps your brightness and effects intact."),
            Map.entry("XRay", "Automatically uses ore markers with common performance renderers; choose vanilla culling, compatible outlines or filled markers."),
            Map.entry("Freecam", "Detached camera; your body stays put."),
            Map.entry("FluidVision", "Removes fluid fog and screen overlays to reveal the surroundings."),
            Map.entry("Zoom", "Lower FOV like binoculars while enabled."),
            Map.entry("NoWeather", "Removes rain and thunder client-side."),
            Map.entry("FastPlace", "Removes block place delay."),
            Map.entry("ChestStealer", "Automatically loots chests."),
            Map.entry("Blink", "Holds packets and sends them at once on disable."),
            Map.entry("AutoEat", "Automatically eats when hungry."),
            Map.entry("AutoRespawn", "Automatically respawns on death."),
            Map.entry("AutoTool", "Switches to the fastest tool when mining."),
            Map.entry("AutoShear", "Auto-shears nearby sheep with shears."),
            Map.entry("AutoDoor", "Opens doors and trap doors automatically."),
            Map.entry("AutoMount", "Auto-mounts rideable entities nearby."),
            Map.entry("AutoNametag", "Names namable entities with held name tag."),
            Map.entry("Nuker", "Breaks reachable blocks. In same-type mode aim at a block to select it. Switch modes or restart to choose again."),
            Map.entry("LiquidFiller", "Auto-fills liquids with blocks in range."),
            Map.entry("BonemealAura", "Uses bone meal on crops and saplings."),
            Map.entry("AutoFish", "Reels and recasts fishing rod automatically."),
            Map.entry("StashFinder", "Notifies when chunks contain many containers."),
            Map.entry("AutoReplant", "Re-harvests and replants crops automatically."),
            Map.entry("AutoTree", "Chops visible logs with a nearby canopy using a hotbar axe. Reserves tool durability."),
            Map.entry("AimAssist", "Smoothly aims at nearby targets (legit-style)."),
            Map.entry("HitBoxes", "Expands entity hitboxes for easier hits."),
            Map.entry("Reach", "Extends attack and interaction range."),
            Map.entry("NoSlow", "No slowdown while using items."),
            Map.entry("AntiHunger", "Hides sprint-start packets while retaining local sprint movement; restores sprint state when disabled."),
            Map.entry("LongJump", "Boosts horizontal jump distance."),
            Map.entry("NoRender", "Removes various screen overlays."),
            Map.entry("AutoReplenish", "Refills low hotbar stacks from matching main-inventory stacks."),
            Map.entry("AutoWalk", "Walks in a selected direction until manual movement or automation takes control."),
            Map.entry("AutoBreed", "Feeds eligible adult animals with matching hotbar food."),
            Map.entry("StorageESP", "Highlights loaded storage containers within a bounded scan and render range."),
            Map.entry("AutoMine", "Mines the targeted block; Smart waits for a harvesting tool, Continuous also allows hand mining."),
            Map.entry("ReverseStep", "Adds a controlled downward impulse toward a safe nearby landing."),
            Map.entry("HoleESP", "Marks safe one-block holes in already loaded chunks."),
            Map.entry("AutoMend", "Uses hotbar experience bottles to repair damaged equipped Mending gear."),
            Map.entry("WaypointESP", "Marks saved waypoints in the current dimension."),
            Map.entry("PearlThrow", "Press V (configurable) to throw one hotbar/offhand pearl and restore your selected slot."),
            Map.entry("AutoRocket", "Uses hotbar/offhand rockets during elytra gliding, with interval and speed limits."),
            Map.entry("ElytraFly", "Equip wings and jump. In level mode, move with WASD, jump to climb, sneak to descend and release to hover. Rocket-free glide follows your view. Hold S to brake."),
            Map.entry("AirPlace", "Hold use with a building block to request placement in empty air within reach; server acceptance is required."));

    private Lang() {
    }

    public static boolean isEn() {
        return ThemeManager.get().getLanguage().equals(EN);
    }

    public static String get(String zh, String en) {
        return isEn() ? en : zh;
    }

    /** 模块显示名：英文模式使用模块注册名。 */
    public static String moduleDisplayName(Module module) {
        return isEn() ? module.getName() : module.getDisplayName();
    }

    /** Legacy bilingual setting names remain stable config keys; only their labels are localized. */
    public static String settingName(Setting<?> setting) {
        String name = setting.getName();
        int separator = name.indexOf(" / ");
        if (separator < 0) return name;
        return isEn() ? name.substring(separator + 3) : name.substring(0, separator);
    }

    /** 模块描述：英文模式查表，缺省回退中文。 */
    public static String moduleDescription(Module module) {
        if (isEn()) {
            if (module instanceof mc.basalt.client.system.modules.tweaks.TweakGroup group) return group.englishDescription();
            if (module instanceof mc.basalt.client.system.modules.tweaks.TweakModule tweak) {
                return tweak.englishDescription();
            }
            String en = MODULE_DESCRIPTIONS_EN.get(module.getName());
            if (en != null) {
                return en;
            }
        }
        return module.getDescription();
    }
}
