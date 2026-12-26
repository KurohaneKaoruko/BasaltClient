package mc.basalt.client.session.ui;

import mc.basalt.client.session.SessionManager;
import mc.basalt.client.session.account.SessionAccounts;
import mc.basalt.client.session.account.SessionAccounts.AccountEntry;
import mc.basalt.client.ui.theme.Lang;
import mc.basalt.client.ui.widget.UiKit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.multiplayer.ServerData;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

final class AccountPickerScreen extends SessionScreen {
    private static final int PANEL_WIDTH = 460;
    private static final int LIST_TOP = 46;
    private static final int LIST_FOOTER_GAP = 16;
    private static final int PANEL_BOTTOM = 14;
    private static final int ROW_HEIGHT = 46;
    private static final int MAX_VISIBLE_ROWS = 5;
    private static final int MIN_PANEL_HEIGHT = 203;
    private List<AccountEntry> entries = List.of();
    private final List<Control> accountButtons = new ArrayList<>();
    private UUID selected;
    private int page;
    private int rowsPerPage;
    private int rowsOnPage;
    private int accountListTop;
    private int refreshTicks;
    private int pagerY;
    private String observedState = "";
    private Control previous;
    private Control next;
    private Control addOffline;
    private Control addMicrosoft;
    private Control addToken;
    private Control useForLaunch;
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
        entries = List.copyOf(SessionAccounts.get().entries());
        if (selected != null && entries.stream().noneMatch(entry -> entry.id().equals(selected))) selected = null;
        if (selected == null && !entries.isEmpty()) selected = entries.get(0).id();
        accountListTop = listTopForNotice();
        int availableHeight = Math.max(MIN_PANEL_HEIGHT, Math.round(logicalHeight()) - 40);
        boolean hasActions = hasContextActions(selection());
        rowsPerPage = 1;
        for (int candidate = 1; candidate <= Math.min(MAX_VISIBLE_ROWS, Math.max(1, entries.size())); candidate++) {
            int footerRows = 3 + (entries.size() > candidate ? 1 : 0) + (hasActions ? 1 : 0);
            int required = accountListTop + candidate * ROW_HEIGHT + LIST_FOOTER_GAP
                    + footerRows * 23 + (footerRows - 1) * 6 + PANEL_BOTTOM;
            if (required > availableHeight) break;
            rowsPerPage = candidate;
        }
        page = Math.max(0, Math.min(page, pageCount() - 1));
        if (selected != null) {
            for (int i = 0; i < entries.size(); i++) {
                if (entries.get(i).id().equals(selected)) { page = i / rowsPerPage; break; }
            }
        }
        rowsOnPage = entries.isEmpty() ? 1 : Math.min(rowsPerPage, entries.size() - page * rowsPerPage);
        boolean hasPager = pageCount() > 1;
        hasActions = hasContextActions(selection());
        int footerRows = 3 + (hasPager ? 1 : 0) + (hasActions ? 1 : 0);
        int footerHeight = footerRows * 23 + (footerRows - 1) * 6;
        int preferredHeight = accountListTop + rowsOnPage * ROW_HEIGHT + LIST_FOOTER_GAP + footerHeight + PANEL_BOTTOM;
        layout(PANEL_WIDTH, Math.max(MIN_PANEL_HEIGHT, preferredHeight));
        accountButtons.clear();
        int from = page * rowsPerPage;
        for (int i = from; i < Math.min(entries.size(), from + rowsPerPage); i++) {
            AccountEntry entry = entries.get(i);
            int y = top + accountListTop + (i - from) * ROW_HEIGHT;
            boolean removable = SessionAccounts.get().isRemovable(entry);
            String name = label(entry.name(), 32);
            int selectWidth = contentWidth() - (removable ? 62 : 0);
            Control select = row(name, source(entry), entryState(entry), ROW_HEIGHT, left + 16, y, selectWidth,
                    () -> select(entry.id()));
            select.setSelected(entry.id().equals(selected));
            tooltip(select, label(entry.name(), 32) + " · " + source(entry));
            accountButtons.add(select);
            if (removable) {
                Control remove = button(Lang.get("移除", "Remove"), left + 16 + selectWidth + 6,
                        y + (ROW_HEIGHT - 23) / 2, 56,
                        () -> remove(entry));
                tooltip(remove, Lang.get("从账户列表移除；不会断开已连接的会话。",
                        "Remove from this list; existing sessions stay connected."));
                accountButtons.add(remove);
            }
        }
        int cursor = top + panelHeight - PANEL_BOTTOM - footerHeight;
        previous = next = null;
        pagerY = -1;
        if (hasPager) {
            pagerY = cursor;
            previous = button(Lang.get("上一页", "Prev"), left + 16, pagerY, 64, () -> changePage(-1));
            next = button(Lang.get("下一页", "Next"), left + panelWidth - 80, pagerY, 64, () -> changePage(1));
            cursor += 29;
        }
        int half = (contentWidth() - 4) / 2;
        addOffline = button(Lang.get("添加离线账户", "Add offline"), left + 16, cursor, half,
                () -> minecraft.setScreen(new AddAccountScreen(this, false)));
        addMicrosoft = button(Lang.get("Microsoft 登录", "Microsoft sign-in"), left + 20 + half,
                cursor, contentWidth() - half - 4,
                () -> minecraft.setScreen(new MicrosoftLoginScreen(this)));
        tooltip(addMicrosoft, Lang.get("使用系统浏览器登录；续期凭据存入本地加密账号库。",
                "Sign in with your system browser; refresh credentials go into the encrypted local vault."));
        cursor += 29;
        addToken = button(Lang.get("令牌（高级）", "Token (advanced)"), left + 16,
                cursor, contentWidth(),
                () -> minecraft.setScreen(new AddAccountScreen(this, true)));
        tooltip(addToken, Lang.get("仅导入临时 Minecraft 服务令牌；不存储密码或令牌。",
                "Import a temporary Minecraft services token. No passwords or tokens are saved to disk."));
        cursor += 29;
        useForLaunch = connect = null;
        AccountEntry entry = selection();
        boolean launchAction = launchActionAvailable(entry);
        boolean connectAction = connectActionAvailable(entry);
        if (launchAction || connectAction) {
            if (launchAction) {
                useForLaunch = button("", left + 16, cursor, contentWidth(), this::switchLauncherSelected);
            } else {
                connect = button("", left + 16, cursor, contentWidth(), this::connectSelected);
            }
            cursor += 29;
        }
        done = primaryButton(doneLabel(), left + 16, cursor, contentWidth(), this::onClose);
        observedState = stateSignature();
        updateControls();
    }

    private int pageCount() {
        return Math.max(1, (entries.size() + Math.max(1, rowsPerPage) - 1) / Math.max(1, rowsPerPage));
    }

    private int listTopForNotice() {
        return LIST_TOP + (notice.isEmpty() ? 0 : 18);
    }

    private AccountEntry selection() {
        return entries.stream().filter(entry -> entry.id().equals(selected)).findFirst().orElse(null);
    }

    private SessionManager.SessionView connectedSession(AccountEntry entry) {
        if (entry == null) return null;
        return SessionManager.get().sessions().stream()
                .filter(session -> entry.name().equalsIgnoreCase(session.name())).findFirst().orElse(null);
    }

    private boolean launchActionAvailable(AccountEntry entry) {
        return entry != null && entry.canLogin() && canSetLaunchAccount() && !isCurrentLaunchAccount(entry);
    }

    private boolean connectActionAvailable(AccountEntry entry) {
        if (entry == null) return false;
        SessionManager.SessionView connected = connectedSession(entry);
        return connected == null ? entry.canLogin() && connectionAvailable()
                : connected.ready() && !connected.active();
    }

    private boolean hasContextActions(AccountEntry entry) {
        return launchActionAvailable(entry) || connectActionAvailable(entry);
    }

    private String entryState(AccountEntry entry) {
        SessionManager.SessionView connected = connectedSession(entry);
        String state = connected == null
                ? isCurrentLaunchAccount(entry) ? Lang.get("当前启动身份", "Current launch identity") : Lang.get("未连接", "Not connected")
                : connected.active() ? Lang.get("前台 · 手动游玩", "Foreground · manual") : Lang.get("后台已连接", "Connected in background");
        if (!entry.canLogin()) state += Lang.get(" · 暂不可登录", " · Unavailable");
        return state;
    }

    private String stateSignature() {
        String sessions = SessionManager.get().sessions().stream()
                .map(session -> session.name() + ":" + session.state() + ":" + session.active())
                .collect(java.util.stream.Collectors.joining("|"));
        return sessions + ";" + (SessionManager.get().currentServer() != null);
    }

    private boolean isConnected(AccountEntry entry) {
        return entry != null && SessionManager.get().sessions().stream()
                .anyMatch(session -> entry.name().equalsIgnoreCase(session.name()));
    }

    private boolean isCurrentLaunchAccount(AccountEntry entry) {
        if (entry == null) return false;
        User current = SessionManager.get().launcherUser();
        return current.getProfileId().equals(entry.id()) || current.getName().equalsIgnoreCase(entry.name());
    }

    private boolean canSetLaunchAccount() {
        Screen origin = originScreen();
        return (origin instanceof TitleScreen || origin instanceof JoinMultiplayerScreen)
                && SessionManager.get().canSwitchLauncherAccount();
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
        entries = List.copyOf(updated);
        for (int i = 0; i < updated.size(); i++) {
            if (updated.get(i).id().equals(selected)) page = i / Math.max(1, rowsPerPage);
        }
        notice = Lang.get("已添加账户；可在列表中选择下一步操作。", "Account added. Choose what to do from the list.");
        error = false;
        rebuildWidgets();
    }

    void vaultUnlocked() {
        notice = Lang.get("Microsoft 账号库已解锁。", "Microsoft account vault unlocked.");
        error = false;
        rebuildWidgets();
    }

    private boolean connectionAvailable() {
        SessionManager manager = SessionManager.get();
        return manager.currentServer() != null && !minecraft.hasSingleplayerServer()
                && manager.canConnect() && manager.sessions().size() < 3;
    }

    private void updateControls() {
        AccountEntry entry = selection();
        SessionManager.SessionView connected = connectedSession(entry);
        if (previous != null) previous.active = !busy && page > 0;
        if (next != null) next.active = !busy && page + 1 < pageCount();
        addOffline.active = !busy;
        addMicrosoft.active = !busy;
        addToken.active = !busy;
        accountButtons.forEach(button -> button.active = !busy);
        boolean canUseForLaunch = canSetLaunchAccount();
        boolean sameLaunch = isCurrentLaunchAccount(entry);
        if (useForLaunch != null) {
            useForLaunch.active = !busy && entry != null && entry.canLogin() && canUseForLaunch && !sameLaunch;
            useForLaunch.setMessage(UiKit.styled(Lang.get("用此账户启动游戏", "Start the game with this account")));
        }
        if (connect != null) {
            connect.active = !busy && entry != null && (connected == null ? entry.canLogin() && connectionAvailable()
                    : connected.ready() && !connected.active());
            connect.setMessage(UiKit.styled(connected == null ? connectionMessage(entry)
                    : Lang.get("切换到前台", "Switch to foreground")));
        }
        done.setMessage(UiKit.styled(busy ? Lang.get("取消", "Cancel") : doneLabel()));
    }

    private String connectionMessage(AccountEntry entry) {
        if (busy) return Lang.get("正在验证账户…", "Authenticating…");
        if (minecraft.hasSingleplayerServer()) return Lang.get("不支持单人游戏", "Singleplayer is not supported");
        if (SessionManager.get().currentServer() == null) return Lang.get("请先正常加入多人服务器", "Join multiplayer normally first");
        if (SessionManager.get().sessions().size() >= 3) return Lang.get("会话已满（3/3）", "Session limit reached (3/3)");
        if (entry == null) return Lang.get("请选择账户", "Select an account");
        if (!entry.canLogin()) return Lang.get("此账户暂不可登录", "This account cannot sign in");
        return Lang.get("连接当前服务器", "Connect to current server");
    }

    private void switchLauncherSelected() {
        AccountEntry entry = selection();
        if (busy || entry == null || isCurrentLaunchAccount(entry) || !canSetLaunchAccount()) return;
        authenticate(entry, true);
    }

    private void connectSelected() {
        AccountEntry entry = selection();
        if (busy || entry == null) return;
        SessionManager manager = SessionManager.get();
        if (isConnected(entry)) {
            manager.sessions().stream().filter(session -> session.name().equalsIgnoreCase(entry.name()))
                    .filter(session -> !session.active()).findFirst().ifPresent(session -> {
                        try { manager.activate(session.id()); notice = Lang.get("已切换当前游戏账户。", "Switched the active game account."); error = false; }
                        catch (RuntimeException failure) { notice = Lang.get("切换失败，请确认此会话已就绪。", "Could not switch. Make sure this session is ready."); error = true; }
                    });
            updateControls();
            return;
        }
        if (!entry.canLogin() || !connectionAvailable()) return;
        authenticate(entry, false);
    }

    private void authenticate(AccountEntry entry, boolean launchAccount) {
        if (busy || entry == null) return;
        ServerData server = SessionManager.get().currentServer();
        String address = server == null ? "" : server.ip;
        Minecraft client = minecraft;
        long request = ++requestId;
        busy = true;
        notice = launchAccount ? Lang.get("正在验证启动账户…", "Authenticating launch account…")
                : Lang.get("正在验证；可取消。不会断开其他会话。", "Authenticating; you can cancel. Other sessions stay connected.");
        error = false;
        updateControls();
        try {
            pending = SessionAccounts.get().authenticate(entry);
            pending.whenComplete((user, failure) -> client.execute(() -> {
                if (exited || client.screen != this || request != requestId) return;
                pending = null;
                busy = false;
                if (failure != null || user == null) {
                    notice = failure == null ? Lang.get("账户验证失败。请重试。", "Authentication failed. Retry.")
                            : SessionAccounts.errorMessage(failure);
                    error = true;
                } else if (launchAccount) {
                    try {
                        if (!canSetLaunchAccount()) throw new IllegalStateException("Launch account switching is no longer available.");
                        SessionManager.get().switchLauncherAccount(user);
                        notice = Lang.get("启动账户已切换。返回标题界面后，使用此账户正常登录游戏。", "Launch account changed. Return to the title screen and join normally with this account.");
                        error = false;
                        if (client.screen == this) client.setScreen(parent);
                        return;
                    } catch (RuntimeException ignored) {
                        notice = Lang.get("无法切换启动账户。请返回标题或多人服务器列表并关闭其他会话。",
                                "Could not switch the launch account. Return to the title or server list and close other sessions.");
                        error = true;
                    }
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
        if (accountListTop != listTopForNotice()) {
            rebuildWidgets();
            return;
        }
        if (!busy && ++refreshTicks >= 20) {
            refreshTicks = 0;
            String state = stateSignature();
            if (!entries.equals(SessionAccounts.get().entries()) || !observedState.equals(state)) rebuildWidgets();
        }
        updateControls();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (pageCount() > 1 && uiX(mouseX) >= left + 8 && uiX(mouseX) < left + panelWidth - 8
                && uiY(mouseY) >= top + accountListTop
                && uiY(mouseY) < top + accountListTop + rowsOnPage * ROW_HEIGHT && verticalAmount != 0) {
            changePage(verticalAmount > 0 ? -1 : 1);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    protected void renderContents(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        if (entries.isEmpty()) {
            wrapped(graphics, Lang.get("暂未添加账号；可登录 Microsoft、添加离线账号或导入临时令牌。",
                            "No accounts yet. Sign in to Microsoft, add an offline account, or import a temporary token."), left + 16,
                    top + accountListTop, contentWidth(), ROW_HEIGHT, UiKit.TEXT_DIM);
        }
        if (!notice.isEmpty()) fit(notice, left + 16, top + 34, contentWidth(), 11, error ? ERROR : UiKit.TEXT_DIM);
        if (pagerY >= 0) {
            String pages = (page + 1) + " / " + pageCount();
            text(pages, left + (panelWidth - typeface.width(pages, 11)) / 2, pagerY + 6, 11, 0xFF9699AB);
        }
    }

    private static String source(AccountEntry entry) {
        String source = label(entry.source(), 80);
        return switch (source.toLowerCase(Locale.ROOT)) {
            case "launcher" -> Lang.get("启动器", "Launcher");
            case "offline" -> Lang.get("离线", "Offline");
            case "microsoft" -> Lang.get("Microsoft · 加密库", "Microsoft · encrypted vault");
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
