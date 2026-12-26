/* SPDX-License-Identifier: GPL-3.0-only */
package mc.basalt.client.mixin.session;

import net.minecraft.client.resources.server.DownloadedPackSource;
import net.minecraft.client.resources.server.ServerPackManager;
import net.minecraft.client.resources.server.PackReloadConfig;
import net.minecraft.server.packs.repository.RepositorySource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(DownloadedPackSource.class)
public interface DownloadedPacksSessionAccess {
    @Accessor("manager") ServerPackManager basalt$sessionsManager();
    @Accessor("pendingReload") PackReloadConfig.Callbacks basalt$sessionsPendingReload();
    @Accessor("packSource") RepositorySource basalt$sessionsSource();

    @Accessor("EMPTY_SOURCE")
    static RepositorySource basalt$sessionsEmptySource() { throw new AssertionError(); }
}
