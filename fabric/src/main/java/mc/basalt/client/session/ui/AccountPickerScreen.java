package mc.basalt.client.session.ui;

import mc.basalt.client.session.SessionManager;
import mc.basalt.client.session.account.SessionAccounts;
import mc.basalt.client.session.account.SessionAccounts.AccountEntry;
import mc.basalt.client.ui.theme.Lang;
import mc.basalt.client.ui.theme.ThemeManager;
import mc.basalt.client.ui.widget.UiKit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

final class AccountPickerScreen extends SessionScreen {
    private static final int ROW_HEIGHT = 34;
    private List<AccountEntry> entries = List.of();
    private String activeName = "";
    private final List<Control> accountButtons = new ArrayList<>();
    private UUID selected;
    private int page;
    private int rowsPerPage;
    private int refreshTicks;
    private Control previous;
    private Control next;
    private Control addOffline;
    private Control addToken;
    private Control connect;
    private Control done;
    private String notice = "";
    private boolean error;
    private boolean busy;
    private boolean exited;
    private long requestId;
    private CompletableFuture<User> pending;

    AccountPickerScreen(Screen parent) {
        super(parent, Lang.get("选择账户", "Choose account"));
    }

    @Override
    protected void init() {
        exited = false;
        layout(400);
        entries = List.copyOf(SessionAccounts.get().entries());
        activeName = activeName();
        int listHeight = panelHeight - 188;
        rowsPerPage = Math.max(1, listHeight / ROW_HEIGHT);
        page = Math.max(0, Math.min(page, pageCount() - 1));
        accountButtons.clear();
        if (selected != null && entries.stream().noneMatch(entry -> entry.id().equals(selected))) selected = null;
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).id().equals(selected)) page = i / rowsPerPage;
        }
        if (selected == null && !entries.isEmpty()) selected = entries.get(page * rowsPerPage).id();
        int from = page * rowsPerPage;
        for (int i = from; i < Math.min(entries.size(), from + rowsPerPage); i++) {
            AccountEntry entry = entries.get(i);
            int y = top + 62 + (i - from) * ROW_HEIGHT;
            boolean removable = SessionAccounts.get().isRemovable(entry);
            int selectWidth = contentWidth() - (removable ? 60 : 0);
            String name = (entry.id().equals(selected) ? "> " : "") + label(entry.name(), 32)
                    + (isActive(entry) ? Lang.get(" · 当前", " · Active") : "");
            Control select = button(name, left + 8, y, selectWidth,
                    () -> select(entry.id()));
            tooltip(select, label(entry.name(), 32) + " · " + source(entry));
            accountButtons.add(select);
            if (removable) {
                Control remove = button(Lang.get("移除", "Remove"), left + panelWidth - 64, y, 56,
                        () -> remove(entry));
                tooltip(remove, Lang.get("从账户列表移除；不会断开已连接的会话。",
                        "Remove from this list; existing sessions stay connected."));
                accountButtons.add(remove);
            }
        }
        int pagerY = top + panelHeight - 98;
        previous = button(Lang.get("上一页", "Prev"), left + 8, pagerY, 64, () -> changePage(-1));
        next = button(Lang.get("下一页", "Next"), left + panelWidth - 72, pagerY, 64, () -> changePage(1));
        int half = (contentWidth() - 4) / 2;
        addOffline = button(Lang.get("添加离线账户", "Add offline"), left + 8, pagerY + 24, half,
                () -> minecraft.setScreen(new AddAccountScreen(this, false)));
        addToken = button(Lang.get("令牌（高级）", "Token (advanced)"), left + 12 + half,
                pagerY + 24, contentWidth() - half - 4,
                () -> minecraft.setScreen(new AddAccountScreen(this, true)));
        tooltip(addToken, Lang.get("仅导入临时 Minecraft 服务令牌；不存储密码或令牌。",
                "Import a temporary Minecraft services token. No passwords or tokens are saved to disk."));
        connect = button("", left + 8, pagerY + 48, contentWidth(), this::connectSelected);
        done = button(doneLabel(), left + 8, pagerY + 72, contentWidth(), this::onClose);
        updateControls();
    }

    private int pageCount() {
        return Math.max(1, (entries.size() + Math.max(1, rowsPerPage) - 1) / Math.max(1, rowsPerPage));
    }

    private AccountEntry selection() {
        return entries.stream().filter(entry -> entry.id().equals(selected)).findFirst().orElse(null);
    }

    private String activeName() {
        return SessionManager.get().sessions().stream().filter(SessionManager.SessionView::active)
                .map(SessionManager.SessionView::name).findFirst().orElse("");
    }

    private boolean isActive(AccountEntry entry) {
        return !activeName.isEmpty() && activeName.equalsIgnoreCase(entry.name());
    }

    private boolean isConnected(AccountEntry entry) {
        return entry != null && SessionManager.get().sessions().stream()
                .anyMatch(session -> entry.name().equalsIgnoreCase(session.name()));
    }

    private void select(UUID id) {
        if (busy) return;
        selected = id;
        notice = "";
        error = false;
        rebuildWidgets();
    }

    private void changePage(int delta) {
        if (busy) return;
        page = Math.max(0, Math.min(page + delta, pageCount() - 1));
        if (!entries.isEmpty()) selected = entries.get(page * rowsPerPage).id();
        notice = "";
        error = false;
        rebuildWidgets();
    }

    private void remove(AccountEntry entry) {
        if (busy || !SessionAccounts.get().isRemovable(entry)) return;
        try {
            SessionAccounts.get().remove(entry.id());
            notice = Lang.get("已从列表移除；已连接的会话不受影响。", "Removed from the list; connected sessions are unchanged.");
            error = false;
        } catch (RuntimeException ignored) {
            notice = Lang.get("无法移除此账户，请刷新后重试。", "Could not remove this account. Try again.");
            error = true;
        }
        rebuildWidgets();
    }

    void accountAdded(AccountEntry entry) {
        selected = entry.id();
        List<AccountEntry> updated = SessionAccounts.get().entries();
        for (int i = 0; i < updated.size(); i++) {
            if (updated.get(i).id().equals(selected)) page = i / Math.max(1, rowsPerPage);
        }
        notice = Lang.get("已添加账户。选择“连接”以创建会话。", "Account added. Choose Connect to start a session.");
        error = false;
    }

    private boolean connectionAvailable() {
        SessionManager manager = SessionManager.get();
        return manager.currentServer() != null && !minecraft.hasSingleplayerServer()
                && manager.canConnect() && manager.sessions().size() < 3;
    }

    private void updateControls() {
        AccountEntry entry = selection();
        boolean connected = isConnected(entry);
        previous.active = !busy && page > 0;
        next.active = !busy && page + 1 < pageCount();
        addOffline.active = !busy;
        addToken.active = !busy;
        accountButtons.forEach(button -> button.active = !busy);
        connect.active = !busy && entry != null && !connected && entry.canLogin() && connectionAvailable();
        String message;
        if (busy) message = Lang.get("正在验证账户…", "Authenticating…");
        else if (connected) message = Lang.get("此账户已连接，请返回切换", "Already connected; return to switch");
        else if (minecraft.hasSingleplayerServer()) message = Lang.get("不支持单人游戏", "Singleplayer is not supported");
        else if (SessionManager.get().currentServer() == null) message = Lang.get("请先正常加入多人服务器", "Join multiplayer normally first");
        else if (SessionManager.get().sessions().size() >= 3) message = Lang.get("会话已满（3/3）", "Session limit reached (3/3)");
        else if (entry == null) message = Lang.get("请选择账户", "Select an account");
        else if (!entry.canLogin()) message = Lang.get("此账户暂不可登录", "This account cannot sign in");
        else message = Lang.get("连接当前服务器", "Connect to current server");
        connect.setMessage(UiKit.styled(message));
        done.setMessage(UiKit.styled(busy ? Lang.get("取消", "Cancel") : doneLabel()));
    }

    private void connectSelected() {
        AccountEntry entry = selection();
        if (busy || entry == null || isConnected(entry) || !entry.canLogin() || !connectionAvailable()) return;
        ServerData server = SessionManager.get().currentServer();
        String address = server.ip;
        Minecraft client = minecraft;
        long request = ++requestId;
        busy = true;
        notice = Lang.get("正在验证；可取消。不会断开其他会话。", "Authenticating; you can cancel. Other sessions stay connected.");
        error = false;
        updateControls();
        try {
            pending = SessionAccounts.get().authenticate(entry);
            pending.whenComplete((user, failure) -> client.execute(() -> {
                if (exited || client.screen != this || request != requestId) return;
                pending = null;
                busy = false;
                if (failure != null || user == null) {
                    notice = Lang.get("账户验证失败。请检查账户或令牌后重试。",
                            "Authentication failed. Check the account or token and retry.");
                    error = true;
                } else {
                    ServerData current = SessionManager.get().currentServer();
                    if (current == null || !Objects.equals(address, current.ip) || !connectionAvailable()) {
                        notice = Lang.get("服务器或会话状态已更改，请重新选择连接。",
                                "The server or session state changed. Choose Connect again.");
                        error = true;
                    } else {
                        try {
                            SessionManager manager = SessionManager.get();
                            int previousCount = manager.sessions().size();
                            manager.connect(user, current);
                            boolean added = manager.sessions().size() > previousCount;
                            notice = added ? Lang.get("已请求连接；返回可查看会话状态。",
                                    "Connection requested. Return to view the session status.")
                                    : label(manager.status(), 280);
                            if (notice.isBlank()) {
                                notice = Lang.get("未创建会话，请检查状态后重试。",
                                        "No session was created. Check the session status and retry.");
                            }
                            error = !added;
                        } catch (RuntimeException ignored) {
                            notice = Lang.get("无法创建会话，请检查服务器和会话状态。",
                                    "Could not start a session. Check the server and session status.");
                            error = true;
                        }
                    }
                }
                if (client.screen == this) updateControls();
            }));
        } catch (RuntimeException ignored) {
            pending = null;
            busy = false;
            notice = Lang.get("无法启动账户验证，请稍后重试。", "Could not start authentication. Try again.");
            error = true;
            updateControls();
        }
    }

    @Override
    public void tick() {
        if (!busy && ++refreshTicks >= 20) {
            refreshTicks = 0;
            if (!entries.equals(SessionAccounts.get().entries()) || !activeName.equals(activeName())) rebuildWidgets();
        }
        updateControls();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (uiX(mouseX) >= left + 8 && uiX(mouseX) < left + panelWidth - 8
                && uiY(mouseY) >= top + 62 && uiY(mouseY) < top + panelHeight - 126 && verticalAmount != 0) {
            changePage(verticalAmount > 0 ? -1 : 1);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    protected void renderContents(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        wrapped(graphics, Lang.get("在线账户：启动器账户或临时 Minecraft 会话令牌。仅限同一服务器。",
                        "Online: launcher account or temporary Minecraft session tokens. Same server only."),
                left + 8, top + 34, contentWidth(), 24, UiKit.TEXT_DIM);
        int from = page * rowsPerPage;
        for (int i = from; i < Math.min(entries.size(), from + rowsPerPage); i++) {
            AccountEntry entry = entries.get(i);
            int y = top + 62 + (i - from) * ROW_HEIGHT;
            if (isActive(entry)) {
                canvas.rect(left + 7, y - 1, 2, ROW_HEIGHT - 1, 1, ThemeManager.get().accent());
            }
            text(graphics, source(entry) + (entry.canLogin() ? "" : Lang.get(" · 不可登录", " · Unavailable")),
                    left + 12, y + 21, contentWidth() - 8, isActive(entry) ? ThemeManager.get().accent() : UiKit.TEXT_DIM);
        }
        if (entries.isEmpty()) {
            wrapped(graphics, Lang.get("无可用账户，请在下方添加。", "No accounts. Add one below."), left + 8,
                    top + 64, contentWidth(), Math.max(24, panelHeight - 190), UiKit.TEXT_DIM);
        }
        String status = notice;
        if (status.isEmpty()) {
            status = SessionManager.get().currentServer() == null
                    ? Lang.get("需要先正常加入多人服务器；仍可添加账户。",
                    "A normal multiplayer login is required first. You can still add accounts.")
                    : Lang.get("最多 3 个会话。切换时关闭启用的模块。", "Up to 3 sessions. Switching turns off active modules.");
        }
        wrapped(graphics, status, left + 8, top + panelHeight - 124, contentWidth(), 24,
                error ? ERROR : UiKit.TEXT_DIM);
        String pages = (page + 1) + " / " + pageCount();
        text(pages, left + (panelWidth - typeface.width(pages, 11)) / 2, top + panelHeight - 93, 11, 0xFF9699AB);
    }

    private static String source(AccountEntry entry) {
        String source = label(entry.source(), 80);
        return switch (source.toLowerCase(Locale.ROOT)) {
            case "launcher" -> Lang.get("启动器", "Launcher");
            case "offline" -> Lang.get("离线", "Offline");
            case "token", "session", "session token", "memory", "temporary token" -> Lang.get("临时在线令牌 · 仅内存", "Temporary online token · memory only");
            case "" -> Lang.get("账户提供方", "Account provider");
            default -> source;
        };
    }

    @Override
    public void removed() {
        exited = true;
        requestId++;
        busy = false;
        CompletableFuture<User> operation = pending;
        pending = null;
        if (operation != null) operation.cancel(false);
        super.removed();
    }
}
