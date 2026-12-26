package mc.basalt.client.system.modules.ai;

import mc.basalt.client.ui.theme.Lang;
import mc.basalt.client.utils.InstantItemUse;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Client-side camera and input lease on one integrated-server actor, never a change to the login identity. */
public final class AILocalControl {
    private static AILocalControl current;
    private final AIPlayerSession session;
    private final AIPlayerActor actor;
    private final LocalPlayer host;
    private final Player camera;
    private final Input savedInput, idle = new Input();
    private final AIManualInput input = new AIManualInput();
    private float yaw, pitch;
    private int slot = -1;

    private AILocalControl(AIPlayerSession session, LocalPlayer host, Player camera) {
        this.session = session;
        actor = (AIPlayerActor) session.actor;
        this.host = host;
        this.camera = camera;
        savedInput = host.input;
        yaw = camera.getYRot(); pitch = camera.getXRot();
    }

    public static boolean active() { return current != null; }
    static boolean controls(AIPlayerSession session) { return current != null && current.session == session; }

    /** These rows belong only to the manual account page, never to the login vault or the AI connection list. */
    public static List<AIAccounts.ManagedEntry> accounts() {
        Minecraft mc = Minecraft.getInstance();
        List<AIAccounts.ManagedEntry> accounts = AIAccounts.managedAccounts();
        if (mc.player == null || mc.level == null || !mc.hasSingleplayerServer()) return accounts;
        List<AIAccounts.ManagedEntry> rows = new ArrayList<>();
        UUID host = mc.player.getUUID();
        rows.add(new AIAccounts.ManagedEntry(host, mc.player.getGameProfile().getName(), "local_host", false,
                false, true, true, !active(), false, false, ""));
        for (AIPlayerSession session : AIPlayer.localSessions()) {
            UUID id = session.actor.frame().id();
            Player player = mc.level.getPlayerByUUID(id);
            boolean visible = player != null && player.isAlive() && !player.isRemoved();
            rows.add(new AIAccounts.ManagedEntry(id, session.name, "local_ai", false, false,
                    visible, visible, controls(session), false, false, ""));
        }
        for (var entry : accounts) if (!entry.id().equals(host)) rows.add(entry);
        return List.copyOf(rows);
    }

    public static void switchTo(UUID id) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !mc.hasSingleplayerServer()) throw new IllegalStateException("请先进入单人世界。");
        if (mc.player.getUUID().equals(id)) { release(); return; }
        AIPlayerSession session = AIPlayer.localSessions().stream().filter(s -> s.actor.frame().id().equals(id))
                .findFirst().orElseThrow(() -> new IllegalStateException("AI 已离开当前世界。"));
        Player player = mc.level.getPlayerByUUID(id);
        if (player == null || !player.isAlive() || player.isRemoved() || player == mc.player || !mc.player.isAlive())
            throw new IllegalStateException("AI 暂不可见，请先靠近角色。");
        if (InstantItemUse.moduleEnabled("Freecam") || mc.player.isPassenger() || mc.player.isSpectator())
            throw new IllegalStateException("请先退出自由视角、旁观或骑乘状态。");
        release();
        AIControl.pauseHost();
        session.service.requestPause(true);
        mc.gameMode.stopDestroyBlock();
        if (mc.player.isUsingItem()) mc.gameMode.releaseUsingItem(mc.player);
        KeyMapping.releaseAll();
        current = new AILocalControl(session, mc.player, player);
        current.host.input = current.idle;
        current.actor.manual(current.input);
        mc.setCameraEntity(player);
    }

    public static void release() {
        AILocalControl old = current;
        if (old == null) return;
        current = null;
        old.input.keys = null;
        old.actor.manual(null);
        Minecraft mc = Minecraft.getInstance();
        if (old.host.input == old.idle) old.host.input = old.savedInput;
        if (mc.getCameraEntity() == old.camera && mc.player != null) mc.setCameraEntity(mc.player);
        KeyMapping.releaseAll();
        if (mc.screen instanceof Bag) mc.setScreen(null);
    }

    public static void tick(Minecraft mc) {
        AILocalControl c = current;
        if (c == null) return;
        if (mc.player != c.host || mc.level != c.camera.level() || !c.host.isAlive() || !c.camera.isAlive()
                || c.camera.isRemoved() || c.input.failed || mc.getCameraEntity() != c.camera
                || !c.actor.belongsTo(mc.getSingleplayerServer()) || c.session.actor != c.actor
                || c.session.service == null || !c.session.service.isPaused() || InstantItemUse.moduleEnabled("Freecam")) {
            release(); return;
        }
        if (mc.screen != null || !mc.isWindowActive()) c.input.keys = null;
        AIControl.pauseHost();
        c.host.input = c.idle;
        c.aim();
    }

    private void aim() {
        camera.setYRot(yaw); camera.setXRot(pitch);
        camera.yRotO = yaw; camera.xRotO = pitch;
    }

    public static boolean turn(double x, double y) {
        AILocalControl c = current;
        if (c == null) return false;
        c.yaw += (float)(x * 0.15);
        c.pitch = Mth.clamp(c.pitch + (float)(y * 0.15), -90, 90);
        c.aim();
        return true;
    }

    public static boolean scroll(double delta) {
        AILocalControl c = current;
        if (c == null || Minecraft.getInstance().screen != null) return false;
        if (c.slot < 0) c.slot = c.input.inventory == null ? 0 : c.input.inventory.selected();
        c.slot = Math.floorMod(c.slot - (int)Math.signum(delta), 9);
        return true;
    }

    private static boolean clicked(KeyMapping key) {
        boolean click = key.consumeClick();
        while (key.consumeClick()) { /* drain repeats so the host cannot replay them */ }
        return click;
    }

    public static boolean capture(Minecraft mc) {
        AILocalControl c = current;
        if (c == null) return false;
        var o = mc.options;
        boolean attack = clicked(o.keyAttack) || o.keyAttack.isDown();
        boolean use = clicked(o.keyUse) || o.keyUse.isDown();
        clicked(o.keyDrop); clicked(o.keyPickItem); clicked(o.keySwapOffhand);
        for (int i = 0; i < 9; i++) if (clicked(o.keyHotbarSlots[i])) c.slot = i;
        if (clicked(o.keyInventory) && mc.screen == null) mc.setScreen(new Bag(c));
        if (mc.screen != null || !mc.isWindowActive()) { c.input.keys = null; return true; }
        int forward = (o.keyUp.isDown() ? 1 : 0) - (o.keyDown.isDown() ? 1 : 0);
        int left = (o.keyLeft.isDown() ? 1 : 0) - (o.keyRight.isDown() ? 1 : 0);
        c.input.keys = new AIManualInput.Keys(c.yaw, c.pitch, forward, left, o.keyJump.isDown(), o.keyShift.isDown(),
                o.keySprint.isDown(), attack, use, c.slot, System.nanoTime());
        return true;
    }

    static void overlay(GuiGraphics g) {
        AILocalControl c = current;
        Minecraft mc = Minecraft.getInstance();
        if (c == null || mc.screen != null || c.input.inventory == null) return;
        var view = c.input.inventory;
        int x = (g.guiWidth() - 180) / 2, y = g.guiHeight() - 21;
        g.fill(x - 2, y - 13, x + 182, y + 21, 0xF014141B);
        String label = Lang.get("接管 ", "Playing ") + c.session.name + Lang.get("  生命 ", "  HP ")
                + Mth.ceil(view.health()) + Lang.get("  饱食 ", "  Food ") + view.food();
        g.drawCenteredString(mc.font, label, g.guiWidth()/2, y - 11, 0xFFE1D3FF);
        for (int i = 0; i < 9; i++) drawSlot(g, x + i*20, y, view.items()[i], i == view.selected());
    }

    private static void drawSlot(GuiGraphics g, int x, int y, ItemStack item, boolean selected) {
        g.fill(x, y, x + 19, y + 19, selected ? 0xFF8561BC : 0xFF35343F);
        g.renderItem(item, x+2, y+2);
        g.renderItemDecorations(Minecraft.getInstance().font, item, x+2, y+2);
    }

    private static final class Bag extends Screen {
        private final AILocalControl c;
        Bag(AILocalControl c) { super(Component.literal(c.session.name)); this.c = c; }
        @Override public boolean isPauseScreen() { return false; }
        @Override public void render(GuiGraphics g, int mx, int my, float partial) {
            int x = width/2 - 90, y = height/2 - 40;
            g.fill(x-8,y-24,x+188,y+108,0xF014141B);
            g.drawCenteredString(font, c.session.name, width/2, y-16, 0xFFFFFFFF);
            g.drawCenteredString(font, Lang.get("选择快捷栏后点击背包物品交换", "Select hotbar, then click to swap"), width/2, y+91, 0xFFE1D3FF);
            var bag = c.input.inventory;
            if (bag == null) return;
            for (int i=0; i<36; i++) {
                int slot = (i+9)%36;
                drawSlot(g,x+i%9*20,y+i/9*20,bag.items()[slot],slot == (c.slot < 0 ? bag.selected() : c.slot));
            }
        }
        @Override public boolean mouseClicked(double mx, double my, int button) {
            int x = Mth.floor(mx)-width/2+90, y = Mth.floor(my)-height/2+40;
            if (button != 0 || x < 0 || x >= 180 || y < 0 || y >= 80 || c.input.inventory == null) return false;
            if (y >= 60) c.slot = x/20;
            else {
                var bag = c.input.inventory;
                c.input.swap.compareAndSet(null, new AIManualInput.Swap((y/20 + 1)*9 + x/20,
                        c.slot < 0 ? bag.selected() : c.slot, bag));
            }
            return true;
        }
        @Override public boolean keyPressed(int key, int scan, int mods) {
            if (minecraft.options.keyInventory.matches(key, scan)) { onClose(); return true; }
            return super.keyPressed(key, scan, mods);
        }
    }
}
