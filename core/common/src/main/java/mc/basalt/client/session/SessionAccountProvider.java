/* SPDX-License-Identifier: GPL-3.0-only */
package mc.basalt.client.session;

import mc.basalt.client.gui.IndependentUiScreen;
import mc.basalt.client.session.account.SessionAccounts;
import mc.basalt.client.session.account.SessionAccounts.AccountEntry;
import mc.basalt.client.session.ui.SessionUi;
import mc.basalt.client.system.modules.ai.AIAccounts;
import mc.basalt.client.system.modules.ai.AIActor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Shared catalogue and login policy for all loaders. Only an explicit manual request may change the foreground. */
final class SessionAccountProvider implements AIAccounts.Provider {
    private final SessionManager manager;

    SessionAccountProvider(SessionManager manager) { this.manager = manager; }

    @Override public List<AIAccounts.Entry> accounts() { return manager.aiAccounts(); }
    @Override public List<AIAccounts.ManagedEntry> managedAccounts() { return manager.managedAiAccounts(); }
    @Override public AIActor attach(UUID account, double radius) { return manager.attachAI(account, radius); }
    @Override public boolean canSwitchLauncherAccount() { return manager.canSwitchLauncherAccount(); }
    @Override public void openManager(Screen parent) {
        Minecraft.getInstance().setScreen(new IndependentUiScreen(IndependentUiScreen.Page.ACCOUNTS, parent));
    }
    @Override public void openAddAccount(Screen parent, AIAccounts.AddMode mode) { SessionUi.openAddAccount(parent, mode); }

    @Override public CompletableFuture<UUID> switchAccount(UUID account) {
        if (manager.activateConnectedAccount(account)) return CompletableFuture.completedFuture(account);
        return login(entry(account), true);
    }

    @Override public CompletableFuture<UUID> connectBackground(UUID account) {
        try { return login(entry(account), false); }
        catch (RuntimeException failure) { return CompletableFuture.failedFuture(failure); }
    }

    @Override public CompletableFuture<String> connectForAI(UUID account) {
        CompletableFuture<UUID> attempt = connectBackground(account);
        CompletableFuture<String> result = attempt.thenApply(id -> entry(id).name() + " 已在后台就绪。");
        result.whenComplete((message, failure) -> { if (result.isCancelled()) attempt.cancel(false); });
        return result;
    }

    @Override public CompletableFuture<UUID> connectOfflineForAI(String name) {
        try { return login(SessionAccounts.get().ensureOffline(name), false); }
        catch (RuntimeException failure) { return CompletableFuture.failedFuture(failure); }
    }

    private CompletableFuture<UUID> login(AccountEntry entry, boolean manual) {
        Minecraft client = Minecraft.getInstance();
        if (accounts().stream().anyMatch(account -> account.id().equals(entry.id())))
            throw new IllegalStateException("该账号已经连接到服务器。");
        if (!entry.canLogin()) throw new IllegalStateException("该账号暂不可登录，请检查账号库状态。");
        ServerData server = manager.currentServer();
        if (server == null && !(manual && canSwitchLauncherAccount())) throw new IllegalStateException("请先加入多人服务器。");
        if (server != null && !manager.canConnect()) throw new IllegalStateException("当前无法再连接账号，请检查会话数量和服务器状态。");
        CompletableFuture<UUID> result = new CompletableFuture<>();
        SessionAccounts.get().authenticate(entry).whenComplete((user, failure) -> client.execute(() -> {
            if (result.isDone()) return;
            if (failure != null || user == null) {
                result.completeExceptionally(new IllegalStateException(failure == null ? "账号验证未能完成。" : SessionAccounts.errorMessage(failure)));
                return;
            }
            try {
                if (manager.currentServer() != server || !entry.id().equals(user.getProfileId()))
                    throw new IllegalStateException("服务器或账号已更改，请重新选择。");
                if (server == null) {
                    manager.switchLauncherAccount(user);
                    result.complete(entry.id());
                } else {
                    manager.join(user, server, manual, result);
                }
            } catch (RuntimeException rejected) { result.completeExceptionally(rejected); }
        }));
        return result;
    }

    @Override public void remove(UUID account) {
        if (accounts().stream().anyMatch(current -> current.id().equals(account))
                || manager.launcherUser().getProfileId().equals(account)) throw new IllegalStateException("使用中的账号不可移除。");
        if (!SessionAccounts.get().isRemovable(entry(account))) throw new IllegalStateException("该账号不可移除。");
        SessionAccounts.get().remove(account);
    }

    private AccountEntry entry(UUID account) {
        return SessionAccounts.get().entries().stream().filter(candidate -> candidate.id().equals(account)).findFirst()
                .orElseThrow(() -> new IllegalStateException("该账号已不在账户列表中，请重新添加。"));
    }
}
