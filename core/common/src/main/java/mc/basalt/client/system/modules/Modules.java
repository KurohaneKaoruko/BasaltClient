package mc.basalt.client.system.modules;

import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;

import mc.basalt.client.event.EventBus;
import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.KeyEvent;
import mc.basalt.client.event.events.MouseEvent;
import mc.basalt.client.system.modules.combat.AutoArmor;
import mc.basalt.client.system.modules.combat.AutoClicker;
import mc.basalt.client.system.modules.combat.AutoCrystal;
import mc.basalt.client.system.modules.combat.AutoTotem;
import mc.basalt.client.system.modules.combat.Criticals;
import mc.basalt.client.system.modules.combat.Killaura;
import mc.basalt.client.system.modules.combat.TriggerBot;
import mc.basalt.client.system.modules.combat.Velocity;
import mc.basalt.client.system.modules.ai.AIControl;
import mc.basalt.client.system.modules.ai.AIPlayer;
import mc.basalt.client.system.config.MacroManager;
import mc.basalt.client.system.modules.misc.AntiAFK;
import mc.basalt.client.system.modules.misc.Invincibility;
import mc.basalt.client.system.modules.misc.Timer;
import mc.basalt.client.system.modules.movement.AutoWalk;
import mc.basalt.client.system.modules.movement.AutoRocket;
import mc.basalt.client.system.modules.movement.EntityControl;
import mc.basalt.client.system.modules.movement.ElytraFly;
import mc.basalt.client.system.modules.movement.Flight;
import mc.basalt.client.system.modules.movement.Jesus;
import mc.basalt.client.system.modules.movement.NoFall;
import mc.basalt.client.system.modules.movement.ReverseStep;
import mc.basalt.client.system.modules.movement.SafeWalk;
import mc.basalt.client.system.modules.movement.Scaffold;
import mc.basalt.client.system.modules.movement.Speed;
import mc.basalt.client.system.modules.movement.Sprint;
import mc.basalt.client.system.modules.movement.Step;
import mc.basalt.client.system.modules.player.AutoEat;
import mc.basalt.client.system.modules.player.AutoMend;
import mc.basalt.client.system.modules.player.AutoReplenish;
import mc.basalt.client.system.modules.player.AutoRespawn;
import mc.basalt.client.system.modules.player.AutoTool;
import mc.basalt.client.system.modules.player.Blink;
import mc.basalt.client.system.modules.player.ChestStealer;
import mc.basalt.client.system.modules.player.FastPlace;
import mc.basalt.client.system.modules.player.PearlThrow;
import mc.basalt.client.system.modules.render.ESP;
import mc.basalt.client.system.modules.render.FluidVision;
import mc.basalt.client.system.modules.render.Freecam;
import mc.basalt.client.system.modules.render.Fullbright;
import mc.basalt.client.system.modules.render.HoleESP;
import mc.basalt.client.system.modules.render.Nametags;
import mc.basalt.client.system.modules.render.NoWeather;
import mc.basalt.client.system.modules.render.StorageESP;
import mc.basalt.client.system.modules.render.Tracers;
import mc.basalt.client.system.modules.render.WaypointESP;
import mc.basalt.client.system.modules.render.Zoom;
import mc.basalt.client.system.modules.render.XRay;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;

public class Modules {
    private static final Modules INSTANCE = new Modules();
    private final List<Module> modules = new ArrayList<>();
    private final Map<String, ModuleSection> addonSections = new LinkedHashMap<>();
    private boolean initialized;

    public static Modules get() {
        return INSTANCE;
    }

    /** 模块列表是否已完成初始化（mixin 回调可能早于 init 调用）。 */
    public static boolean initialized() {
        return INSTANCE.initialized;
    }

    public void init() {
        if (initialized) {
            return;
        }
        // Register modules here
        add(new Flight());
        add(new Sprint());
        add(new Fullbright());

        // Combat
        add(new Killaura());
        add(new Velocity());
        add(new AutoTotem());
        add(new Criticals());
        add(new AutoArmor());
        add(new AutoCrystal());
        add(new AutoClicker());
        add(new TriggerBot());
        add(new mc.basalt.client.system.modules.combat.AimAssist());
        add(new mc.basalt.client.system.modules.combat.HitBoxes());
        add(new mc.basalt.client.system.modules.combat.Reach());

        // Movement
        add(new Speed());
        add(new NoFall());
        add(new Step());
        add(new Jesus());
        add(new Scaffold());
        add(new SafeWalk());
        add(new EntityControl());
        add(new AutoWalk());
        add(new AutoRocket());
        add(new ElytraFly());
        add(new ReverseStep());
        add(new mc.basalt.client.system.modules.movement.LongJump());
        add(new mc.basalt.client.system.modules.movement.NoSlow());

        // Misc
        add(new Timer());
        add(new AntiAFK());
        add(new Invincibility());
        add(new AIControl());
        add(new mc.basalt.client.system.modules.ai.AIPlayer());
        add(new mc.basalt.client.system.modules.misc.WorldDownload());

        // Render
        add(new ESP());
        add(new FluidVision());
        add(new StorageESP());
        add(new Tracers());
        add(new Nametags());
        add(new Freecam());
        add(new XRay());
        add(new Zoom());
        add(new NoWeather());
        add(new HoleESP());
        add(new mc.basalt.client.system.modules.render.NoRender());
        add(new WaypointESP());

        // Player
        add(new FastPlace());
        add(new PearlThrow());
        add(new AutoReplenish());
        add(new ChestStealer());
        add(new Blink());
        add(new AutoEat());
        add(new AutoMend());
        add(new AutoRespawn());
        add(new AutoTool());
        add(new mc.basalt.client.system.modules.player.AutoMine());
        add(new mc.basalt.client.system.modules.player.AntiHunger());

        // World
        add(new mc.basalt.client.system.modules.world.AutoBreed());
        add(new mc.basalt.client.system.modules.world.AutoShear());
        add(new mc.basalt.client.system.modules.world.AutoDoor());
        add(new mc.basalt.client.system.modules.world.AutoMount());
        add(new mc.basalt.client.system.modules.world.AutoNametag());
        add(new mc.basalt.client.system.modules.world.Nuker());
        add(new mc.basalt.client.system.modules.world.LiquidFiller());
        add(new mc.basalt.client.system.modules.world.BonemealAura());
        add(new mc.basalt.client.system.modules.world.AutoFish());
        add(new mc.basalt.client.system.modules.world.StashFinder());
        add(new mc.basalt.client.system.modules.world.AutoReplant());
        add(new mc.basalt.client.system.modules.world.AutoTree());
        add(new mc.basalt.client.system.modules.world.AirPlace());

        mc.basalt.client.system.modules.tweaks.TweakRuntime.register(this::add);

        initialized = true;
        EventBus.subscribe(this);
    }

    public void add(Module module) {
        modules.add(module);
    }

    /** Loader-native addons register on the client setup thread, after core initialization. */
    public void addAddon(String id, String name, String englishName, List<Module> additions) {
        if (!initialized) throw new IllegalStateException("Initialize Basalt before registering an addon");
        if (id == null || !id.matches("[a-z][a-z0-9_]{1,63}") || addonSections.containsKey(id))
            throw new IllegalArgumentException("Invalid or duplicate addon section: " + id);
        if (name == null || name.isBlank() || englishName == null || englishName.isBlank() || additions.isEmpty())
            throw new IllegalArgumentException("An addon needs a name and modules");
        Set<String> names = new HashSet<>();
        for (Module module : additions) {
            if (module == null || getByName(module.getName()) != null
                    || !names.add(module.getName().toLowerCase(java.util.Locale.ROOT)))
                throw new IllegalArgumentException("Duplicate or null addon module");
        }
        ModuleSection section = new ModuleSection("addon:" + id, name, englishName, additions);
        addonSections.put(id, section);
        modules.addAll(section.modules());
        mc.basalt.client.system.config.ConfigManager.loadModules(section.modules());
    }

    public List<ModuleSection> getSections() {
        Set<Module> addonModules = addonSections.values().stream().flatMap(section -> section.modules().stream())
                .collect(Collectors.toSet());
        List<ModuleSection> sections = new ArrayList<>();
        for (Category category : Category.values()) {
            sections.add(new ModuleSection("category:" + category, category.name, category.name(),
                    getByCategory(category).stream().filter(module -> !addonModules.contains(module)).toList()));
        }
        sections.addAll(addonSections.values());
        return List.copyOf(sections);
    }

    public List<Module> getAll() {
        return modules;
    }

    /** Includes grouped feature states for persistence and existing per-feature bindings. */
    public List<Module> getStored() {
        List<Module> stored = new ArrayList<>(modules);
        stored.addAll(mc.basalt.client.system.modules.tweaks.TweakGroups.children());
        return stored;
    }

    public List<Module> getByCategory(Category category) {
        return modules.stream()
                .filter(m -> m.getCategory() == category)
                // AI controllers are managed by the workspace, not generic module toggles.
                .filter(m -> !(m instanceof AIControl) && !(m instanceof AIPlayer))
                .collect(Collectors.toList());
    }

    public Module getByName(String name) {
        return modules.stream()
                .filter(m -> m.getName().equalsIgnoreCase(name))
                .findFirst()
                .orElseGet(() -> mc.basalt.client.system.modules.tweaks.TweakGroups.child(name));
    }

    @EventHandler
    public void onKey(KeyEvent event) {
        // Fn 等按键可能上报 GLFW_KEY_UNKNOWN (-1)，不能匹配模块的“未绑定”值。
        if (event.getKey() < 0 || event.getAction() != GLFW.GLFW_PRESS) {
            return;
        }
        // 有界面打开时（聊天、GUI）不触发模块按键，避免打字误触发
        if (Minecraft.getInstance().screen != null) {
            return;
        }
        if (MacroManager.get().onKey(event.getKey())) {
            return;
        }
        for (Module module : getStored()) {
            if (module.getKey() == event.getKey()) {
                module.toggle();
            }
        }
    }
    @EventHandler
    public void onMouse(MouseEvent event) {
        if (event.getButton() < 0 || event.getButton() > GLFW.GLFW_MOUSE_BUTTON_LAST
                || event.getAction() != GLFW.GLFW_PRESS) {
            return;
        }
        // 有界面打开时不触发鼠标绑定
        if (Minecraft.getInstance().screen != null) {
            return;
        }
        int encoded = MouseEvent.encode(event.getButton());
        for (Module module : getStored()) {
            if (module.getKey() == encoded) {
                module.toggle();
            }
        }
    }
}
