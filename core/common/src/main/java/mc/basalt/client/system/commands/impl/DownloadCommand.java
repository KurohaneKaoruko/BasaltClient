package mc.basalt.client.system.commands.impl;

import mc.basalt.client.system.commands.Command;
import mc.basalt.client.system.commands.CommandManager;
import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.ui.theme.Lang;
import mc.basalt.client.worlddownload.WorldDownloadService;

public final class DownloadCommand extends Command {
    public DownloadCommand() {
        super("download", "世界下载：开始、停止、查看状态和存档路径", ".download [start|stop|status]");
    }

    @Override public void execute(String[] args) {
        if (args.length > 1) { CommandManager.addChatMessage(getSyntax()); return; }
        String action = args.length == 0 ? "status" : args[0].toLowerCase(java.util.Locale.ROOT);
        var module = Modules.get().getByName("WorldDownload");
        if (action.equals("start")) module.enable();
        else if (action.equals("stop")) module.disable();
        else if (!action.equals("status")) { CommandManager.addChatMessage(getSyntax()); return; }
        CommandManager.addChatMessage(WorldDownloadService.status());
        if (WorldDownloadService.path() != null) {
            CommandManager.addChatMessage(Lang.get("存档路径：", "World path: ") + WorldDownloadService.path());
        }
    }
}
