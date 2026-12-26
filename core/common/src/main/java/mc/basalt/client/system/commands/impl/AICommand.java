package mc.basalt.client.system.commands.impl;

import mc.basalt.client.gui.AIWorkspaceScreen;
import mc.basalt.client.system.commands.Command;
import mc.basalt.client.system.commands.CommandManager;
import net.minecraft.client.Minecraft;

public final class AICommand extends Command {
    public AICommand() { super("ai", "打开游戏内 AI 工作台", ".ai [control|player]"); }

    @Override public void execute(String[] args) {
        if (args.length > 1 || args.length == 1 && !args[0].equalsIgnoreCase("control") && !args[0].equalsIgnoreCase("player")) {
            CommandManager.addChatMessage(getSyntax()); return;
        }
        Minecraft client = Minecraft.getInstance();
        boolean player = args.length == 1 && args[0].equalsIgnoreCase("player");
        client.tell(() -> client.setScreen(new AIWorkspaceScreen(null, player)));
    }
}
