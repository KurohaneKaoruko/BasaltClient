package mc.basalt.client.session.ui;

import mc.basalt.client.session.account.MicrosoftAccountLogin;
import mc.basalt.client.session.account.SessionAccounts;
import mc.basalt.client.session.account.SessionAccounts.AccountEntry;
import mc.basalt.client.system.config.AccountVault;
import mc.basalt.client.ui.theme.Lang;
import mc.basalt.client.ui.widget.UiKit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import org.lwjgl.glfw.GLFW;

import java.util.concurrent.CompletableFuture;

/** Browser OAuth and password-vault setup/unlock form. */
final class MicrosoftLoginScreen extends SessionScreen {
    private final Screen parent;
    private String clientId = "";
    private String password = "";
    private String confirmation = "";
    private String notice = "";
    private boolean busy;
    private boolean error;
    private boolean exited;
    private boolean unlockOnly;
    private boolean createVault;
    private Control submit;
    private Control cancel;
    private CompletableFuture<?> pending;
    private long requestId;

    MicrosoftLoginScreen(Screen parent) {
        super(parent, Lang.get("Microsoft 账号登录", "Microsoft account sign-in"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        exited = false;
        MicrosoftAccountLogin.Provider provider = MicrosoftAccountLogin.provider();
        unlockOnly = provider != null && provider.vaultExists() && !provider.vaultUnlocked();
        createVault = provider != null && !provider.vaultExists();
        if (provider != null) clientId = provider.clientId();
        int height = createVault ? 358 : unlockOnly ? 324 : 282;
        layout(height);
        int y = top + panelHeight - 28;
        int half = (contentWidth() - 4) / 2;
        submit = button(submitLabel(), left + 8, y, half, this::submit);
        cancel = button(Lang.get("取消", "Cancel"), left + 12 + half, y, contentWidth() - half - 4, this::onClose);
        updateControls();
    }

    private String submitLabel() {
        if (busy) return Lang.get("正在处理…", "Working…");
        if (unlockOnly) return Lang.get("解锁账号库", "Unlock account vault");
        return Lang.get("打开浏览器登录", "Sign in with browser");
    }

    private boolean validInput() {
        if (busy || MicrosoftAccountLogin.provider() == null) return false;
        if (unlockOnly || createVault) {
            if (password.length() < 12 || password.length() > 256) return false;
            if (createVault && !password.equals(confirmation)) return false;
        }
        if (unlockOnly) return true;
        try {
            AccountVault.validateClientId(clientId);
            return true;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private void updateControls() {
        if (submit != null) {
            submit.active = validInput();
            submit.setMessage(UiKit.styled(submitLabel()));
        }
        if (cancel != null) cancel.active = true;
    }

    private void submit() {
        if (!validInput()) return;
        MicrosoftAccountLogin.Provider provider = MicrosoftAccountLogin.provider();
        String selectedClientId = clientId.strip();
        char[] secret = password.toCharArray();
        password = "";
        confirmation = "";
        clearTextFocus();
        busy = true;
        error = false;
        notice = unlockOnly
                ? Lang.get("正在解锁本地账号库…", "Unlocking the local account vault…")
                : Lang.get("浏览器将打开 Microsoft 登录；完成后请返回游戏。", "Your browser will open for Microsoft sign-in. Return here when done.");
        updateControls();

        Minecraft client = minecraft;
        long request = ++requestId;
        CompletableFuture<?> operation;
        if (unlockOnly) {
            operation = provider.unlock(secret);
            pending = operation;
            operation.whenComplete((ignored, failure) -> client.execute(() -> {
                if (exited || client.screen != this || request != requestId) return;
                pending = null;
                busy = false;
                if (failure != null) {
                    notice = MicrosoftAccountLogin.errorMessage(failure);
                    error = true;
                    updateControls();
                } else {
                    if (parent instanceof AccountPickerScreen picker) picker.vaultUnlocked();
                    client.setScreen(parent);
                }
            }));
            return;
        }

        operation = provider.add(selectedClientId, secret);
        pending = operation;
        operation.whenComplete((account, failure) -> client.execute(() -> {
            if (exited || client.screen != this || request != requestId) return;
            pending = null;
            busy = false;
            if (failure != null || !(account instanceof MicrosoftAccountLogin.Account microsoftAccount)) {
                notice = failure == null ? Lang.get("无法添加 Microsoft 账号。", "Could not add the Microsoft account.")
                        : MicrosoftAccountLogin.errorMessage(failure);
                error = true;
                updateControls();
                return;
            }
            AccountEntry entry = SessionAccounts.get().entries().stream()
                    .filter(candidate -> candidate.id().equals(microsoftAccount.id())).findFirst().orElse(null);
            if (entry == null) {
                notice = Lang.get("登录完成，但账号未能加入列表。", "Sign-in completed, but the account could not be added to the list.");
                error = true;
                updateControls();
                return;
            }
            if (parent instanceof AccountPickerScreen picker) picker.accountAdded(entry);
            client.setScreen(parent);
        }));
    }

    @Override
    protected void renderContents(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        String help = createVault
                ? Lang.get("首次使用会创建本地加密账号库。密码至少 12 位，只用于派生加密密钥，不会写入磁盘。Client ID 是 Entra 应用注册中的公开 UUID。",
                "First use creates a local encrypted account vault. Choose a 12+ character password; it derives the encryption key and is never saved. The Client ID is the public UUID from your Entra app registration.")
                : unlockOnly
                ? Lang.get("输入创建账号库时设置的密码来解锁。解锁期间密钥仅保留在内存；添加账号时会使用系统浏览器。",
                "Enter the password used when creating the vault. Its key remains in memory while unlocked; adding an account uses your system browser.")
                : Lang.get("使用系统浏览器完成 Microsoft 授权，随后通过 Xbox Live 和 Minecraft Services 验证 Java 版档案。不会请求或保存 Microsoft 密码。",
                "Authorize in your system browser, then verify the Java profile through Xbox Live and Minecraft Services. Basalt never requests or stores your Microsoft password.");
        wrapped(graphics, help, left + 8, top + 35, contentWidth(), 48, UiKit.TEXT_DIM);
        int clientLabelY = top + 86;
        text(graphics, Lang.get("应用程序 Client ID", "Application Client ID"), left + 8, clientLabelY, contentWidth(), UiKit.TEXT);
        textField("microsoft-client-id", clientId, "00000000-0000-0000-0000-000000000000",
                left + 8, clientLabelY + 17, contentWidth(), 28, 36, false, value -> {
                    clientId = value.strip();
                    updateControls();
                });
        if (unlockOnly || createVault) {
            int passwordY = clientLabelY + 53;
            text(graphics, createVault ? Lang.get("账号库密码（至少 12 位）", "Vault password (12+ characters)")
                    : Lang.get("账号库密码", "Vault password"), left + 8, passwordY, contentWidth(), UiKit.TEXT);
            textField("microsoft-vault-password", password, Lang.get("仅保存在内存", "Memory only"),
                    left + 8, passwordY + 17, contentWidth(), 28, 256, true, value -> {
                        password = value;
                        updateControls();
                    });
            if (createVault) {
                int confirmationY = passwordY + 53;
                text(graphics, Lang.get("再次输入密码", "Confirm password"), left + 8, confirmationY, contentWidth(), UiKit.TEXT);
                textField("microsoft-vault-confirmation", confirmation, Lang.get("再次输入", "Repeat password"),
                        left + 8, confirmationY + 17, contentWidth(), 28, 256, true, value -> {
                            confirmation = value;
                            updateControls();
                        });
            }
        }
        wrapped(graphics, notice, left + 8, top + panelHeight - 58, contentWidth(), 26,
                error ? ERROR : UiKit.TEXT_DIM);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER)
                && (focusedField("microsoft-client-id") || focusedField("microsoft-vault-password")
                || focusedField("microsoft-vault-confirmation")) && submit.active) {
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
        password = "";
        confirmation = "";
        clearTextFocus();
        CompletableFuture<?> operation = pending;
        pending = null;
        if (operation != null) operation.cancel(false);
        super.removed();
    }
}
