package org.a8043.cwaFX.examples;

import org.a8043.cwaFX.commands.CommandDefinition;
import org.a8043.cwaFX.commands.CommandParameter;
import org.a8043.cwaFX.commands.CommandRegistry;
import org.a8043.cwaFX.window.WindowCreator;

import java.util.function.Supplier;

/** Compiled examples matching docs/commands.md. Not automatically installed in applications. */
public final class CommandExamples {
    private CommandExamples() { }

    public static void register(CommandRegistry commands, WindowCreator windows, Supplier<String> operation) {
        commands.register(CommandDefinition.builder("app.open-page", "打开页面")
            .description("在当前窗口打开已注册页面")
            .keywords("导航", "page")
            .parameters(CommandParameter.getRequired("page", "页面名称", CommandParameter.Type.STRING))
            .availableWhen(context -> context.getWindow() != null)
            .handler((context, args) -> {
                context.getWindow().navigate((String) args.get("page"), null);
                return null;
            }));

        commands.register(CommandDefinition.builder("app.reset-window", "重置窗口位置")
            .availableWhen(context -> context.getWindow() != null)
            .handler((context, _) -> {
                windows.resetWindowPlacement(context.getWindow().getName());
                return null;
            }));

        commands.register(CommandDefinition.builder("app.run-operation", "执行后台操作")
            .background()
            .requiresConfirmation()
            .handler((_, _) -> operation.get()));
    }
}
