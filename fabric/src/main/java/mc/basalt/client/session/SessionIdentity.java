/* SPDX-License-Identifier: GPL-3.0-only
 * Per-account context inspired by Tandem by releaseofliability (GPL-3.0),
 * expanded for Minecraft 1.21.1 authentication, social, and signed-chat state.
 */
package mc.basalt.client.session;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.minecraft.UserApiService;
import com.mojang.authlib.yggdrasil.ProfileResult;
import mc.basalt.client.mixin.session.MinecraftSessionAccess;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.gui.screens.social.PlayerSocialManager;
import net.minecraft.client.multiplayer.ProfileKeyPairManager;
import net.minecraft.client.multiplayer.chat.ChatListener;
import net.minecraft.client.multiplayer.chat.report.ReportEnvironment;
import net.minecraft.client.multiplayer.chat.report.ReportingContext;
import net.minecraft.client.telemetry.ClientTelemetryManager;

import java.util.concurrent.CompletableFuture;

final class SessionIdentity implements AutoCloseable {
    final User user;
    final UserApiService api;
    final ProfileKeyPairManager keys;
    final CompletableFuture<ProfileResult> profile;
    final CompletableFuture<UserApiService.UserProperties> properties;
    final PlayerSocialManager social;
    final ChatListener chat;
    final ClientTelemetryManager telemetry;
    ReportingContext reporting;
    private final boolean owned;

    private SessionIdentity(User user, UserApiService api, ProfileKeyPairManager keys,
                            CompletableFuture<ProfileResult> profile,
                            CompletableFuture<UserApiService.UserProperties> properties,
                            PlayerSocialManager social, ChatListener chat,
                            ClientTelemetryManager telemetry, ReportingContext reporting, boolean owned) {
        this.user = user;
        this.api = api;
        this.keys = keys;
        this.profile = profile;
        this.properties = properties;
        this.social = social;
        this.chat = chat;
        this.telemetry = telemetry;
        this.reporting = reporting;
        this.owned = owned;
    }

    static SessionIdentity capture(Minecraft mc) {
        MinecraftSessionAccess access = (MinecraftSessionAccess) mc;
        return new SessionIdentity(mc.getUser(), access.basalt$sessionsUserApi(), mc.getProfileKeyPairManager(),
                access.basalt$sessionsProfile(), access.basalt$sessionsProperties(), mc.getPlayerSocialManager(),
                mc.getChatListener(), mc.getTelemetryManager(), mc.getReportingContext(), false);
    }

    static SessionIdentity create(Minecraft mc, User user, String serverAddress) {
        MinecraftSessionAccess access = (MinecraftSessionAccess) mc;
        UserApiService api = user.getType() == User.Type.MSA
                ? access.basalt$sessionsAuthentication().createUserApiService(user.getAccessToken())
                : UserApiService.OFFLINE;
        // These closures capture this account's service and UUID, never Minecraft's mutable user.
        CompletableFuture<UserApiService.UserProperties> properties = CompletableFuture.supplyAsync(() -> {
            try {
                return api.fetchProperties();
            } catch (Exception ignored) {
                return UserApiService.OFFLINE_PROPERTIES;
            }
        }, Util.ioPool());
        CompletableFuture<ProfileResult> profile = CompletableFuture.supplyAsync(() -> {
            if (user.getType() == User.Type.MSA) {
                try {
                    ProfileResult fetched = mc.getMinecraftSessionService().fetchProfile(user.getProfileId(), true);
                    if (fetched != null) return fetched;
                } catch (Exception ignored) {
                    // An unavailable skin/profile endpoint must not change the login identity.
                }
            }
            return new ProfileResult(new GameProfile(user.getProfileId(), user.getName()));
        }, Util.ioPool());
        return new SessionIdentity(user, api, ProfileKeyPairManager.create(api, user, mc.gameDirectory.toPath()),
                profile, properties, new PlayerSocialManager(mc, api), new ChatListener(mc),
                new ClientTelemetryManager(mc, api, user),
                ReportingContext.create(ReportEnvironment.thirdParty(serverAddress), api), true);
    }

    void bind(Minecraft mc) {
        MinecraftSessionAccess access = (MinecraftSessionAccess) mc;
        access.basalt$sessionsUser(user);
        access.basalt$sessionsUserApi(api);
        access.basalt$sessionsKeys(keys);
        access.basalt$sessionsProfile(profile);
        access.basalt$sessionsProperties(properties);
        access.basalt$sessionsSocial(social);
        access.basalt$sessionsChat(chat);
        access.basalt$sessionsTelemetry(telemetry);
        access.basalt$sessionsReporting(reporting);
    }

    @Override
    public void close() {
        if (owned) {
            social.stopOnlineMode();
            telemetry.close();
        }
    }
}
