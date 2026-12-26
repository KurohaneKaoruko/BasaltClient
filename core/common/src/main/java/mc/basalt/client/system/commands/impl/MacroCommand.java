package mc.basalt.client.system.commands.impl;

import mc.basalt.client.system.commands.Command;
import mc.basalt.client.system.commands.CommandManager;
import mc.basalt.client.system.config.MacroManager;

public final class MacroCommand extends Command {
    public MacroCommand() {
        super("macro", "管理按键聊天宏", ".macro <add|remove|list> [名称] [按键] [消息]");
    }

    @Override
    public void execute(String[] args) {
        if (args.length == 1 && args[0].equalsIgnoreCase("list")) {
            var macros = MacroManager.get().list();
            if (macros.isEmpty()) {
                CommandManager.addChatMessage("没有已设置的聊天宏。");
            } else {
                CommandManager.addChatMessage("聊天宏（" + macros.size() + "）:");
                macros.forEach(macro -> CommandManager.addChatMessage(
                        macro.name() + " [" + macro.key() + "]: " + macro.message()));
            }
            return;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("remove")) {
            CommandManager.addChatMessage(MacroManager.get().remove(args[1])
                    ? "已移除聊天宏: " + args[1] : "未找到聊天宏: " + args[1]);
            return;
        }
        if (args.length < 4 || !args[0].equalsIgnoreCase("add")) {
            CommandManager.addChatMessage("用法错误: " + getSyntax());
            return;
        }
        int key = BindCommand.parseKeyCode(args[2]);
        String message = String.join(" ", java.util.Arrays.copyOfRange(args, 3, args.length));
        if (key < 0) {
            CommandManager.addChatMessage("未知或不可用的按键: " + args[2]);
        } else if (MacroManager.get().add(args[1], key, message)) {
            CommandManager.addChatMessage("已添加聊天宏 " + args[1] + "，按键 " + args[2]);
        } else {
            CommandManager.addChatMessage("聊天宏无效、名称重复或按键已被占用。");
        }
    }
}
