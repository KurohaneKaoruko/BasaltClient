package mc.basalt.addons.tfc.platform;

import mc.basalt.addons.tfc.KnappingHelper;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

final class NeoForgeKnappingEvents {
    private NeoForgeKnappingEvents() { }

    static void install(KnappingHelper helper) {
        NeoForge.EVENT_BUS.addListener((ScreenEvent.Render.Post event) -> helper.render(event.getScreen(),
                event.getGuiGraphics(), event.getMouseX(), event.getMouseY(), event.getPartialTick()));
        NeoForge.EVENT_BUS.addListener((ScreenEvent.MouseButtonPressed.Pre event) -> {
            if (helper.mouseClicked(event.getScreen(), event.getMouseX(), event.getMouseY(), event.getButton())) event.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener((ScreenEvent.MouseButtonReleased.Pre event) -> {
            if (helper.releaseInput(event.getScreen())) event.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener((ScreenEvent.MouseDragged.Pre event) -> {
            if (helper.otherInput(event.getScreen())) event.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener((ScreenEvent.MouseScrolled.Pre event) -> {
            if (helper.otherInput(event.getScreen())) event.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener((ScreenEvent.KeyPressed.Pre event) -> {
            if (helper.keyPressed(event.getScreen(), event.getKeyCode(), event.getScanCode(), event.getModifiers())) event.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener((ScreenEvent.CharacterTyped.Pre event) -> {
            if (helper.charTyped(event.getScreen(), event.getCodePoint(), event.getModifiers())) event.setCanceled(true);
        });
    }
}
