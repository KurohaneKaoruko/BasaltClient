/* SPDX-License-Identifier: GPL-3.0-only
 * Per-account context inspired by Tandem by releaseofliability (GPL-3.0),
 * expanded for Minecraft 1.20.1 authentication, social, and signed-chat state.
 */
package mc.basalt.client.session;

import com.mojang.authlib.minecraft.UserApiService;
import com.mojang.authlib.exceptions.AuthenticationException;
import com.mojang.authlib.properties.PropertyMap;
import mc.basalt.client.mixin.session.MinecraftSessionAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.gui.screens.social.PlayerSocialManager;
import net.minecraft.client.multiplayer.ProfileKeyPairManager;
import net.minecraft.client.multiplayer.chat.ChatListener;
import net.minecraft.client.multiplayer.chat.report.ReportEnvironment;
import net.minecraft.client.multiplayer.chat.report.ReportingContext;
import net.minecraft.client.telemetry.ClientTelemetryManager;

final class SessionIdentity implements AutoCloseable {
    final User user;
    final UserApiService api;
    final ProfileKeyPairManager keys;
    final PropertyMap properties;
    final PlayerSocialManager social;
    final ChatListener chat;
    final ClientTelemetryManager telemetry;
    ReportingContext reporting;
    private final boolean owned;

    private SessionIdentity(User user, UserApiService api, ProfileKeyPairManager keys,
                            PropertyMap properties,
                            PlayerSocialManager social, ChatListener chat,
                            ClientTelemetryManager telemetry, ReportingContext reporting, boolean owned) {
        this.user = user;
        this.api = api;
        this.keys = keys;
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
                access.basalt$sessionsProperties(), mc.getPlayerSocialManager(),
                mc.getChatListener(), mc.getTelemetryManager(), mc.getReportingContext(), false);
    }

    static SessionIdentity create(Minecraft mc, User user, String serverAddress) {
        MinecraftSessionAccess access = (MinecraftSessionAccess) mc;
        UserApiService api;
        try {
            api = user.getType() == User.Type.MSA
                    ? access.basalt$sessionsAuthentication().createUserApiService(user.getAccessToken())
                    : UserApiService.OFFLINE;
        } catch (AuthenticationException unavailable) {
            // Online identities must never silently become offline identities.
            throw new IllegalStateException("Could not authenticate this account's Minecraft service session.");
        }
        // 1.20.1 keeps profile properties in a mutable map, rather than a profile future.
        // Each identity gets its own cache so another account's skin/properties cannot bleed in.
        PropertyMap properties = new PropertyMap();
        return new SessionIdentity(user, api, ProfileKeyPairManager.create(api, user, mc.gameDirectory.toPath()),
                properties, new PlayerSocialManager(mc, api), new ChatListener(mc),
                new ClientTelemetryManager(mc, api, user),
                ReportingContext.create(ReportEnvironment.thirdParty(serverAddress), api), true);
    }

    void bind(Minecraft mc) {
        MinecraftSessionAccess access = (MinecraftSessionAccess) mc;
        access.basalt$sessionsUser(user);
        access.basalt$sessionsUserApi(api);
        access.basalt$sessionsKeys(keys);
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
