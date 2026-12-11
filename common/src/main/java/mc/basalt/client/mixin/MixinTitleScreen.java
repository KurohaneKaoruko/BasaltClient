package mc.basalt.client.mixin;

import mc.basalt.client.gui.BasaltMenuButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TitleScreen.class)
public abstract class MixinTitleScreen extends Screen {
    protected MixinTitleScreen(Component title) { super(title); }

    @Inject(method = "init", at = @At("TAIL"))
    private void basalt$panelEntry(CallbackInfo ci) {
        if (children().stream().anyMatch(widget -> widget.getClass() == BasaltMenuButton.class)) return;
        int buttonWidth = BasaltMenuButton.menuWidth(), buttonHeight = BasaltMenuButton.menuHeight();
        int margin = Math.max(1, buttonHeight / 3), stride = buttonHeight + margin;
        for (int row = 0; row < Math.max(1, (height - margin * 2) / stride); row++) {
            int y = margin + row * stride;
            for (int x : new int[]{margin, width - buttonWidth - margin}) {
                if (x < 0 || x + buttonWidth > width || y + buttonHeight > height - margin) continue;
                boolean occupied = children().stream().filter(AbstractWidget.class::isInstance)
                        .map(AbstractWidget.class::cast).anyMatch(widget -> widget.visible
                                && x < widget.getX() + widget.getWidth() + margin && x + buttonWidth + margin > widget.getX()
                                && y < widget.getY() + widget.getHeight() + margin && y + buttonHeight + margin > widget.getY());
                if (occupied) continue;
                addRenderableWidget(new BasaltMenuButton(x, y, this));
                return;
            }
        }
    }
}
