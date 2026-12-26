package mc.basalt.client.system.commands.impl;

import mc.basalt.client.system.commands.Command;
import mc.basalt.client.system.commands.CommandManager;
import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.system.modules.ai.AIPlayer;

public final class AIPlayerCommand extends Command {
    public AIPlayerCommand() {
        super("aiplayer", "AI 玩家：添加、移除、暂停、继续、急停及状态", ".aiplayer [spawn|remove|pause|resume|stop|respawn|status]");
    }

    @Override public void execute(String[] args) {
        if (args.length > 1) { CommandManager.addChatMessage(getSyntax()); return; }
        AIPlayer module = (AIPlayer) Modules.get().getByName("AIPlayer");
        switch (args.length == 0 ? "status" : args[0].toLowerCase(java.util.Locale.ROOT)) {
            case "spawn", "start" -> module.setSessionEnabled(true);
            case "remove" -> module.setSessionEnabled(false);
            case "pause" -> module.pause(true);
            case "resume" -> module.pause(false);
            case "stop" -> module.stopTask();
            case "respawn" -> { module.setSessionEnabled(false); module.setSessionEnabled(true); }
            case "status" -> { }
            default -> { CommandManager.addChatMessage(getSyntax()); return; }
        }
        CommandManager.addChatMessage(module.isEnabled() ? module.status() : "AI 玩家未启用");
    }
}
