package mc.basalt.client.session.ui;

import mc.basalt.client.session.account.SessionAccounts;
import mc.basalt.client.session.account.SessionAccounts.AccountEntry;
import mc.basalt.client.ui.theme.Lang;
import mc.basalt.client.ui.widget.UiKit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import org.lwjgl.glfw.GLFW;

import java.util.concurrent.CompletableFuture;

final class AddAccountScreen extends SessionScreen {
    private final Screen parent;
    private final boolean tokenMode;
    private String input = "";
    private Control submit;
    private Control cancel;
    private String notice = "";
    private boolean error;
    private boolean busy;
    private boolean exited;
    private long requestId;
    private CompletableFuture<AccountEntry> pending;

    AddAccountScreen(Screen parent, boolean tokenMode) {
        super(parent, tokenMode ? Lang.get("导入临时在线令牌", "Import temporary online token")
                : Lang.get("添加离线账户", "Add offline account"));
        this.parent = parent;
        this.tokenMode = tokenMode;
    }

    @Override
    protected void init() {
        exited = false;
        layout(256);
        int x = left + 8;
        int half = (contentWidth() - 4) / 2;
        int footerY = top + panelHeight - 28;
        submit = button(tokenMode ? Lang.get("验证并添加", "Verify & add") : Lang.get("添加", "Add"),
                x, footerY, half, this::submit);
        cancel = button(Lang.get("取消", "Cancel"), x + half + 4, footerY,
                contentWidth() - half - 4, this::onClose);
        updateControls();
    }

    private boolean validInput() {
        String value = input.strip();
        return tokenMode ? !value.isBlank() : value.matches("[A-Za-z0-9_]{3,16}");
    }

    private void updateControls() {
        submit.active = !busy && validInput();
        submit.setMessage(UiKit.styled(busy ? Lang.get("正在验证…", "Verifying…")
                : tokenMode ? Lang.get("验证并添加", "Verify & add") : Lang.get("添加", "Add")));
        cancel.active = true;
    }

    private void submit() {
        if (busy || !validInput()) return;
        String value = input.strip();
        if (!tokenMode) {
            try {
                added(SessionAccounts.get().addOffline(value));
            } catch (RuntimeException ignored) {
                notice = Lang.get("无法添加。请使用 3–16 位字母、数字或下划线，避免重复账户。",
                        "Could not add account. Use 3–16 letters, digits or underscores and avoid duplicates.");
                error = true;
            }
            return;
        }
        // Clear the widget before starting work; no token enters a component, tooltip or error message.
        input = ""; clearTextFocus();
        busy = true;
        error = false;
        notice = Lang.get("正在验证 Minecraft 账户；可取消。", "Verifying the Minecraft account; you can cancel.");
        updateControls();
        Minecraft client = minecraft;
        long request = ++requestId;
        try {
            pending = SessionAccounts.get().addSessionToken(value);
            pending.whenComplete((entry, failure) -> client.execute(() -> {
                if (exited || client.screen != this || request != requestId) return;
                pending = null;
                busy = false;
                if (failure != null || entry == null) {
                    notice = Lang.get("无法验证令牌。它可能无效或已过期；请重新粘贴 Minecraft 访问令牌。",
                            "Could not verify token. It may be invalid or expired; paste a new Minecraft access token.");
                    error = true;
                    updateControls();
                } else {
                    added(entry);
                }
            }));
        } catch (RuntimeException ignored) {
            pending = null;
            busy = false;
            notice = Lang.get("无法开始验证，请重新粘贴令牌后重试。", "Could not start verification. Paste the token again to retry.");
            error = true;
            updateControls();
        }
    }

    private void added(AccountEntry entry) {
        if (exited || minecraft.screen != this) return;
        input = ""; clearTextFocus();
        if (parent instanceof AccountPickerScreen picker) picker.accountAdded(entry);
        minecraft.setScreen(parent);
    }

    @Override
    protected void renderContents(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        String help = tokenMode
                ? Lang.get("高级选项：仅粘贴 Minecraft 服务访问令牌，不是 Microsoft 密码或刷新令牌。将联网验证，仅保存在内存中。请勿分享令牌。",
                "Advanced: use a Minecraft services access token, not a Microsoft password or refresh token. Verified online; kept in memory only. Never share it.")
                : Lang.get("离线名称仅适用于允许离线模式的服务器，不会登录 Microsoft。在线账号请使用上一级的 Microsoft 浏览器登录，或导入临时 Minecraft 会话令牌。",
                "Offline names work only where the server permits offline mode. For online accounts, use Microsoft browser sign-in on the previous screen or import a temporary Minecraft session token.");
        wrapped(graphics, help, left + 8, top + 34, contentWidth(), 54, UiKit.TEXT_DIM);
        text(graphics, tokenMode ? Lang.get("Minecraft 访问令牌（已隐藏）", "Minecraft access token (hidden)")
                        : Lang.get("名称（3–16 位字母、数字或下划线）", "Name (3–16 letters, digits or _)"),
                left + 8, top + 92, contentWidth(), UiKit.TEXT);
        if (!busy) textField("account-input", input, tokenMode ? Lang.get("粘贴访问令牌", "Paste access token") : Lang.get("玩家名", "Player name"),
                left + 8, top + 111, contentWidth(), 28, tokenMode ? 8192 : 16, tokenMode, value -> {
                    input = tokenMode ? value.strip() : value;
                    updateControls();
                });
        wrapped(graphics, notice, left + 8, top + 138, contentWidth(), panelHeight - 172,
                error ? ERROR : UiKit.TEXT_DIM);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER)
                && focusedField("account-input") && submit.active) {
            submit();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void removed() {
        exited = true;
        requestId++;
        busy = false;
        input = ""; clearTextFocus();
        CompletableFuture<AccountEntry> operation = pending;
        pending = null;
        if (operation != null) operation.cancel(false);
        super.removed();
    }

}
