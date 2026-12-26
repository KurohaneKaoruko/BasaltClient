package mc.basalt.client.session.ui;

import com.mojang.blaze3d.platform.InputConstants;
import mc.basalt.client.gui.BasaltMenuButton;
import mc.basalt.client.system.modules.ai.AIAccounts;
import mc.basalt.client.mixin.session.PauseScreenSessionAccess;
import mc.basalt.client.mixin.AbstractWidgetHeightAccess;
import mc.basalt.client.session.SessionManager;
import mc.basalt.client.ui.theme.Lang;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/** Fabric menu hooks for same-process multiplayer sessions. */
public final class SessionUi {
    private static KeyMapping accountsKey;
    private static KeyMapping nextSessionKey;
    private static boolean initialized;
    private static boolean checkedConflicts;

    private SessionUi() { }

    public static void initialize() {
        if (initialized) return;
        initialized = true;
        accountsKey = register(Lang.get("Basalt: 账户管理", "Basalt: Accounts"), GLFW.GLFW_KEY_F6);
        nextSessionKey = register(Lang.get("Basalt: 下一会话", "Basalt: Next session"), GLFW.GLFW_KEY_F9);
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (!isMenu(screen)) return;
            addAccountsButton(screen, width, height);
            ScreenKeyboardEvents.allowKeyPress(screen).register((current, key, scanCode, modifiers) ->
                    !queueScreenShortcut(current, key, scanCode));
        });
    }

    private static KeyMapping register(String name, int defaultKey) {
        return KeyBindingHelper.registerKeyBinding(new KeyMapping(name, InputConstants.Type.KEYSYM,
                defaultKey, "category.basalt.client"));
    }

    public static void tick() {
        if (!initialized) return;
        Minecraft client = Minecraft.getInstance();
        checkDefaultConflicts(client);
        boolean toggle = false, cycle = false;
        while (accountsKey.consumeClick()) toggle = true;
        while (nextSessionKey.consumeClick()) cycle = true;
        if (toggle) {
            if (client.screen instanceof SessionScreen current) current.closeToOrigin();
            else if (client.screen == null || isMenu(client.screen)) open(client.screen);
        }
        if (cycle && (client.screen == null || client.screen instanceof SessionManagerScreen)) {
            boolean switched = SessionManager.get().cycle();
            if (switched && client.gui != null) SessionManager.get().sessions().stream()
                    .filter(SessionManager.SessionView::active).findFirst()
                    .ifPresent(session -> client.gui.setOverlayMessage(Component.literal(
                            Lang.get("当前控制：", "Active: ") + SessionScreen.label(session.name(), 32)), false));
            if (client.screen instanceof SessionManagerScreen current) current.cycleResult(switched);
        }
    }

    private static void checkDefaultConflicts(Minecraft client) {
        if (checkedConflicts || client.options == null) return;
        checkedConflicts = true;
        boolean changed = false;
        for (KeyMapping mapping : new KeyMapping[]{accountsKey, nextSessionKey}) {
            if (!mapping.isDefault()) continue;
            for (KeyMapping existing : client.options.keyMappings) {
                if (existing != mapping && !existing.isUnbound() && existing.same(mapping)) {
                    mapping.setKey(InputConstants.UNKNOWN);
                    changed = true;
                    break;
                }
            }
        }
        if (changed) KeyMapping.resetMapping();
    }

    public static void open(Screen parent) {
        Minecraft client = Minecraft.getInstance();
        if (!(client.screen instanceof SessionScreen)) client.setScreen(new SessionManagerScreen(parent));
    }

    public static void openAccounts(Screen parent) {
        Minecraft client = Minecraft.getInstance();
        if (!(client.screen instanceof SessionScreen)) client.setScreen(new AccountPickerScreen(parent));
    }

    public static void openAddAccount(Screen parent, AIAccounts.AddMode mode) {
        Minecraft.getInstance().setScreen(switch (mode) {
            case MICROSOFT -> new MicrosoftLoginScreen(parent);
            case OFFLINE -> new AddAccountScreen(parent, false);
            case TOKEN -> new AddAccountScreen(parent, true);
        });
    }

    static boolean queueScreenShortcut(Screen screen, int key, int scanCode) {
        if (!initialized || Minecraft.getInstance().screen != screen) return false;
        if ((screen.getFocused() instanceof EditBox
                || screen instanceof mc.basalt.client.gui.IndependentUiScreen independent && independent.isEditingText())
                && (key < GLFW.GLFW_KEY_F1 || key > GLFW.GLFW_KEY_F25)) return false;
        if (accountsKey.matches(key, scanCode)) {
            KeyMapping.click(KeyBindingHelper.getBoundKeyOf(accountsKey));
            return true;
        }
        if (screen instanceof SessionManagerScreen && nextSessionKey.matches(key, scanCode)) {
            KeyMapping.click(KeyBindingHelper.getBoundKeyOf(nextSessionKey));
            return true;
        }
        return false;
    }

    private static boolean isMenu(Screen screen) {
        return screen instanceof TitleScreen || screen instanceof PauseScreen pause
                && ((PauseScreenSessionAccess) pause).basalt$sessionsShowsPauseMenu()
                || screen instanceof JoinMultiplayerScreen;
    }

    private static void addAccountsButton(Screen screen, int width, int height) {
        List<AbstractWidget> widgets = Screens.getButtons(screen);
        if (widgets.stream().anyMatch(AccountsButton.class::isInstance)) return;
        int buttonWidth = BasaltMenuButton.menuWidth();
        int buttonHeight = screen instanceof JoinMultiplayerScreen ? Math.min(16, BasaltMenuButton.menuHeight()) : BasaltMenuButton.menuHeight();
        int margin = Math.max(1, buttonHeight / 3), stride = buttonHeight + margin;
        boolean fromTop = !(screen instanceof PauseScreen);
        for (int row = 0; row < Math.max(1, (height - margin * 2) / stride); row++) {
            int y = fromTop ? margin + row * stride : height - buttonHeight - margin - row * stride;
            if (y < margin || y + buttonHeight > height - margin) continue;
            for (int x : new int[]{width - buttonWidth - margin, margin}) {
                if (x < margin || x + buttonWidth > width - margin) continue;
                boolean occupied = widgets.stream().anyMatch(widget -> widget.visible
                        && x < widget.getX() + widget.getWidth() + margin && x + buttonWidth + margin > widget.getX()
                        && y < widget.getY() + widget.getHeight() + margin && y + buttonHeight + margin > widget.getY());
                if (!occupied) {
                    widgets.add(new AccountsButton(x, y, buttonWidth, buttonHeight, screen));
                    return;
                }
            }
        }
    }

    private static final class AccountsButton extends BasaltMenuButton {
        private AccountsButton(int x, int y, int width, int height, Screen parent) {
            super(x, y, () -> Lang.get("Basalt 账户", "Basalt accounts"), () -> openAccounts(parent));
            setWidth(width);
            ((AbstractWidgetHeightAccess) (Object) this).basalt$setHeight(height);
        }
    }
}
