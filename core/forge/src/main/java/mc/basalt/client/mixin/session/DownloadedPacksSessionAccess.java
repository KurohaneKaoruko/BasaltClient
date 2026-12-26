/* SPDX-License-Identifier: GPL-3.0-only */
package mc.basalt.client.mixin.session;

import net.minecraft.client.resources.DownloadedPackSource;
import net.minecraft.server.packs.repository.Pack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import java.util.concurrent.CompletableFuture;

@Mixin(DownloadedPackSource.class)
public interface DownloadedPacksSessionAccess {
    @Accessor("serverPack") Pack basalt$sessionsPack();
    @Accessor("currentDownload") CompletableFuture<?> basalt$sessionsDownload();
}
