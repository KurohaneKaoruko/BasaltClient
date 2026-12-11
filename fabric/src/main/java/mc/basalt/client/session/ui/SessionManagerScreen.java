package mc.basalt.client.session.ui;

import mc.basalt.client.session.SessionManager;
import mc.basalt.client.session.SessionManager.SessionView;
import mc.basalt.client.ui.theme.Lang;
import mc.basalt.client.ui.theme.ThemeManager;
import mc.basalt.client.ui.widget.UiKit;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;

import java.util.List;
import java.util.Locale;

final class SessionManagerScreen extends SessionScreen {
    private List<SessionView> sessions = List.of();
    private String notice = "";
    private boolean error;

    SessionManagerScreen(Screen parent) {
        super(parent, Lang.get("Basalt 账户与会话", "Basalt accounts & sessions"));
    }

    @Override
    protected void init() {
        layout(276);
        sessions = List.copyOf(SessionManager.get().sessions());
        int rowWidth = contentWidth();
        int actionWidth = Math.min(76, (rowWidth - 108) / 2);
        for (int i = 0; i < Math.min(3, sessions.size()); i++) {
            SessionView session = sessions.get(i);
            int y = top + 70 + i * 30;
            Control activate = button(Lang.get("切换", "Activate"),
                    left + panelWidth - 12 - actionWidth * 2, y, actionWidth,
                    () -> perform(() -> SessionManager.get().activate(session.id())));
            activate.active = session.ready() && !session.active();
            tooltip(activate, Lang.get("切换后将关闭已启用的 Basalt 模块。",
                    "Switching turns off active Basalt modules for safety."));
            button(Lang.get("断开", "Close"), left + panelWidth - 8 - actionWidth, y,
                    actionWidth, () -> perform(() -> SessionManager.get().close(session.id())));
        }
        int gap = 4;
        int columnWidth = (rowWidth - gap * 2) / 3;
        int footerY = top + panelHeight - 28;
        button(Lang.get("账户", "Accounts"), left + 8, footerY, columnWidth,
                () -> minecraft.setScreen(new AccountPickerScreen(this)));
        Control next = button(Lang.get("下一会话", "Next ready"), left + 12 + columnWidth,
                footerY, columnWidth, () -> cycleResult(SessionManager.get().cycle()));
        next.active = sessions.stream().anyMatch(session -> session.ready() && !session.active());
        button(doneLabel(), left + 16 + columnWidth * 2, footerY,
                rowWidth - columnWidth * 2 - gap * 2, this::onClose);
    }

    private void perform(Runnable action) {
        try {
            action.run();
            notice = "";
            error = false;
        } catch (RuntimeException ignored) {
            notice = Lang.get("会话操作未完成，请检查状态后重试。", "Session action failed. Check its status and retry.");
            error = true;
        }
        if (minecraft.screen == this) rebuildWidgets();
    }

    void cycleResult(boolean switched) {
        notice = switched ? Lang.get("已切换；为安全起见，已关闭启用的模块。",
                "Switched; active modules were turned off for safety.")
                : Lang.get("没有其他就绪会话。", "No other session is ready.");
        error = false;
    }

    @Override
    public void tick() {
        if (!sessions.equals(SessionManager.get().sessions())) rebuildWidgets();
    }

    @Override
    protected void renderContents(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        SessionManager manager = SessionManager.get();
        String active = sessions.stream().filter(SessionView::active).map(SessionView::name).findFirst()
                .orElse(null);
        text(graphics, (active == null ? Lang.get("启动器账户：", "Launcher: ")
                        + label(minecraft.getUser().getName(), 32) : Lang.get("当前控制：", "Active: ")
                        + label(active, 32)), left + 8, top + 34, contentWidth(), ThemeManager.get().accent());
        ServerData server = manager.currentServer();
        String serverText = server == null ? Lang.get("需要先正常加入多人服务器", "Primary multiplayer connection required")
                : Lang.get("服务器：", "Server: ") + label(server.name, 80);
        text(graphics, serverText + "  (" + sessions.size() + "/3)", left + 8, top + 48,
                contentWidth(), UiKit.TEXT_DIM);
        int actionWidth = Math.min(76, (contentWidth() - 108) / 2);
        for (int i = 0; i < Math.min(3, sessions.size()); i++) {
            SessionView session = sessions.get(i);
            int y = top + 66 + i * 30;
            panel(left + 8, y, contentWidth(), 28, session.active());
            int nameWidth = contentWidth() - actionWidth * 2 - 20;
            text(graphics, label(session.name(), 32), left + 13, y + 2, nameWidth, UiKit.TEXT);
            text(graphics, state(session), left + 13, y + 14, nameWidth, UiKit.TEXT_DIM);
        }
        if (sessions.isEmpty()) {
            wrapped(graphics, Lang.get("先正常加入多人服务器，再从“账户”添加同一服务器的其他会话。单人游戏不受支持。",
                            "Join a multiplayer server normally, then use Accounts to add sessions on that server. Singleplayer is not supported."),
                    left + 12, top + 74, contentWidth() - 8, 72, UiKit.TEXT_DIM);
        }
        String status = notice;
        if (status.isEmpty()) {
            status = server == null ? Lang.get("可随时在“账户”中添加账户。", "You can add accounts from Accounts at any time.")
                    : label(manager.status(), 280);
        }
        wrapped(graphics, status, left + 8, top + 160, contentWidth(), panelHeight - 194,
                error ? ERROR : UiKit.TEXT_DIM);
    }

    private static String state(SessionView session) {
        if (session.active() && session.ready()) return Lang.get("当前控制 · 就绪", "Active · Ready");
        if (session.ready()) return Lang.get("就绪", "Ready");
        String state = label(session.state(), 60);
        return switch (state.toUpperCase(Locale.ROOT)) {
            case "CONNECTING", "LOGIN", "AUTHENTICATING" -> Lang.get("正在连接", "Connecting");
            case "CONFIGURING", "CONFIGURATION", "LOADING" -> Lang.get("正在加载", "Loading");
            case "CLOSED", "DISCONNECTED" -> Lang.get("已断开", "Disconnected");
            case "FAILED", "ERROR" -> Lang.get("连接失败", "Connection failed");
            default -> state;
        };
    }
}
