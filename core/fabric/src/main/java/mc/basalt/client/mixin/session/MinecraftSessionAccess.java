/* SPDX-License-Identifier: GPL-3.0-only
 * Session-context access adapted from Tandem by releaseofliability (GPL-3.0).
 */
package mc.basalt.client.mixin.session;

import com.mojang.authlib.minecraft.UserApiService;
import com.mojang.authlib.yggdrasil.ProfileResult;
import com.mojang.authlib.yggdrasil.YggdrasilAuthenticationService;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.social.PlayerSocialManager;
import net.minecraft.client.multiplayer.ProfileKeyPairManager;
import net.minecraft.client.multiplayer.chat.ChatListener;
import net.minecraft.client.multiplayer.chat.report.ReportingContext;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.telemetry.ClientTelemetryManager;
import net.minecraft.network.Connection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.concurrent.CompletableFuture;

@Mixin(Minecraft.class)
public interface MinecraftSessionAccess {
    @Mutable @Accessor("user") void basalt$sessionsUser(User user);
    @Accessor("userApiService") UserApiService basalt$sessionsUserApi();
    @Mutable @Accessor("userApiService") void basalt$sessionsUserApi(UserApiService service);
    @Accessor("authenticationService") YggdrasilAuthenticationService basalt$sessionsAuthentication();
    @Mutable @Accessor("profileKeyPairManager") void basalt$sessionsKeys(ProfileKeyPairManager keys);
    @Accessor("profileFuture") CompletableFuture<ProfileResult> basalt$sessionsProfile();
    @Mutable @Accessor("profileFuture") void basalt$sessionsProfile(CompletableFuture<ProfileResult> profile);
    @Accessor("userPropertiesFuture") CompletableFuture<UserApiService.UserProperties> basalt$sessionsProperties();
    @Mutable @Accessor("userPropertiesFuture") void basalt$sessionsProperties(CompletableFuture<UserApiService.UserProperties> properties);
    @Mutable @Accessor("playerSocialManager") void basalt$sessionsSocial(PlayerSocialManager social);
    @Mutable @Accessor("chatListener") void basalt$sessionsChat(ChatListener listener);
    @Mutable @Accessor("telemetryManager") void basalt$sessionsTelemetry(ClientTelemetryManager telemetry);
    @Accessor("reportingContext") void basalt$sessionsReporting(ReportingContext reporting);
    @Mutable @Accessor("gui") void basalt$sessionsGui(Gui gui);
    @Mutable @Accessor("levelRenderer") void basalt$sessionsRenderer(LevelRenderer renderer);
    @Accessor("pendingConnection") Connection basalt$sessionsPending();
    @Accessor("pendingConnection") void basalt$sessionsPending(Connection connection);
    @Accessor("rightClickDelay") void basalt$sessionsUseDelay(int ticks);
    @Accessor("missTime") void basalt$sessionsMissTime(int ticks);
}
