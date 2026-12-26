package mc.basalt.client.ui.renderer;

/** Real editing, geometry and font metrics; runs without a window or an OpenGL context. */
public final class IndependentUiTests {
    private static int checks;

    public static void main(String[] args) {
        editing();
        geometry();
        pagination();
        try (UiFont font = new UiFont()) {
            check(font.contains('烟') && font.contains('清') && font.contains('潜'), "Bundled CJK coverage");
            check(font.contains('▼') && font.contains('▲'), "Account dropdown arrows exist in the bundled font");
            check(font.width("ABC中文123", 13) > font.width("ABC", 13), "Mixed-language advances");
            check(Math.abs(font.width("测试ABC", 26) - font.width("测试ABC", 13) * 2) < 0.01, "Resolution-independent metrics");
            check(font.width(font.fit("模块设置 ABC123", 13, 60), 13) <= 60, "Fitting uses the actual renderer's metrics");
            check(font.fit("模块", 13, 1).isEmpty(), "A narrow column does not overflow with an ellipsis");
            var lines = font.wrap("中英文 mixed text\n第二行需要折行", 13, 70);
            check(lines.size() >= 3 && lines.stream().allMatch(line -> font.width(line, 13) <= 70.01), "Wrapped descriptions respect column width");
            check(font.atlasCount() == 0, "Measuring and wrapping never allocate GPU textures");
        }
        System.out.println("Independent UI checks passed: " + checks);
    }

    private static void editing() {
        UiTextInput input = new UiTextInput(100);
        input.set("中文😀ABC");
        input.position(4, false);
        input.backspace(false);
        check(input.text().equals("中文ABC") && input.cursor() == 2, "Backspace removes one supplementary codepoint");
        input.insert("烟花");
        check(input.text().equals("中文烟花ABC") && input.cursor() == 4, "Chinese insertion preserves the suffix");
        input.move(-1, true, false);
        check(input.selection().equals("花"), "Shift movement selects a complete character");
        input.insert("清");
        check(input.text().equals("中文烟清ABC"), "Typing replaces the selection");
        input.position(0, false);
        input.delete(false);
        check(input.text().equals("文烟清ABC"), "Delete removes the next codepoint");
        input.all(); input.insert("clipboard\n中文\tcontent");
        check(input.text().equals("clipboard中文 content"), "Pasted input cannot inject control characters");
        input.set("one two three"); input.move(-1, false, true);
        check(input.cursor() == 8, "Control-left traverses a word");
        input.position(8, false); input.backspace(true);
        check(input.text().equals("one three"), "Control-backspace removes a word including its separator");
        input.set("a😀b"); input.position(2, false);
        check(input.cursor() == 1, "Pointer positions cannot split a surrogate pair");
        UiTextInput limited = new UiTextInput(2);
        limited.set("a😀");
        check(limited.text().equals("a"), "Length limits never split supplementary characters");
        limited.all(); limited.insert("😀");
        check(limited.text().equals("😀"), "Selection replacement accounts for available capacity");
        limited.delete(false);
        check(limited.text().equals("😀"), "Delete at the end is harmless");
    }

    private static void geometry() {
        for (int gameScale : new int[]{1, 2, 3, 4}) {
            UiViewport viewport = UiViewport.of(1920, 1080, 1920, 1);
            check(viewport.width() == 1920 && viewport.height() == 1080, "UI pixels ignore game scale " + gameScale);
            check(Math.abs(viewport.pointerX(500.0 / gameScale, 1920 / gameScale) - 500) < 0.01,
                    "Pointer remapping ignores game scale " + gameScale);
            UiPanelLayout panel = UiPanelLayout.centered(viewport.width(), viewport.height());
            check(panel.width() == 1060 && panel.height() == 656, "Compact panel dimensions at game scale " + gameScale);
            check(panel.detailX() + panel.detailWidth() < panel.x() + panel.width(), "Details remain in the window");
        }
        UiViewport retina = UiViewport.of(2560, 1600, 1280, 1);
        check(retina.density() == 2 && retina.width() == 1280, "OS density is independent from game GUI scaling");
        UiViewport resized = UiViewport.of(1280, 720, 1280, 1);
        UiViewport baseline = UiViewport.forInterface(1920, 1080, 1920, 1);
        check(Math.abs(baseline.density() - 1.4f) < 0.001 && Math.abs(baseline.width() - 1920 / 1.4f) < 0.01,
                "Interface scale 1.0 uses the former 1.4 visual size");
        UiViewport enlarged = UiViewport.forInterface(1920, 1080, 1920, 1.25f);
        check(Math.abs(enlarged.density() - 1.75f) < 0.001, "Relative interface scaling remains proportional above the new baseline");
        UiViewport smallerWindow = UiViewport.forInterface(1280, 720, 1280, 1);
        check(Math.abs(smallerWindow.width() - baseline.width()) < 0.01 && Math.abs(smallerWindow.height() - baseline.height()) < 0.01,
                "Resizing the window adjusts the entire interface proportionally");
        check(Math.abs(smallerWindow.pointerX(400, 1280) - baseline.pointerX(600, 1920)) < 0.01,
                "Pointer hit coordinates follow the resized interface");
        UiViewport largeWindow = UiViewport.forInterface(3840, 2160, 3840, 1);
        check(Math.abs(largeWindow.density() - baseline.density() * 2) < 0.001, "Larger windows scale the interface with the same baseline");
        UiViewport small = UiViewport.forInterface(1280, 720, 1280, 1.75f);
        check(small.width() >= 759.99 && small.height() >= 499.99, "Large relative interface scale still fits smaller windows");
        UiCategoryLayout overview = UiCategoryLayout.of(1920, 1080, 6, 0);
        check(overview.totalWidth() <= overview.width() + 0.01 && overview.panelWidth() >= 170, "All six categories share one overview at Full HD");
        check(overview.x() == 215 && overview.width() == 1490, "Module overview keeps its original centered full-width layout");
        check(overview.panelTop() == overview.y() + 68, "Module categories remain below the original horizontal header");
        check(overview.panelX(5) + overview.panelWidth() <= overview.x() + overview.width() + 0.01, "The last category remains visible without changing pages");
        UiCategoryLayout narrow = UiCategoryLayout.of(760, 500, 6, 10000);
        check(narrow.panelWidth() == 170 && narrow.scroll() == narrow.totalWidth() - narrow.width(), "Small windows scroll columns without shrinking the text");
        check(narrow.panelTop() == narrow.y() + 102, "Narrow windows reserve a second header row");
        check(narrow.panelHeight(100, false) <= narrow.height() && narrow.panelHeight(100, true) == 38, "Category panels scroll and collapse independently");
        UiPanelLayout panel = UiPanelLayout.centered(resized.width(), resized.height());
        check(panel.y() >= 0 && panel.bottom() < resized.height(), "Resizing preserves the viewport bounds");
        check(new UiPanelLayout.Box(10, 20, 30, 40).contains(10, 20), "Hit bounds include the top-left edge");
        check(!new UiPanelLayout.Box(10, 20, 30, 40).contains(40, 60), "Adjacent controls do not share their boundary");
        UiPanelLayout.Box visible = new UiPanelLayout.Box(10, 10, 100, 40).intersect(new UiPanelLayout.Box(20, 30, 80, 50));
        check(visible.equals(new UiPanelLayout.Box(20, 30, 80, 20)), "Partially clipped controls share the drawn bounds");
        check(!visible.contains(25, 20), "An invisible part of a control cannot receive input");
        check(new UiPanelLayout.Box(10, 10, 30, 10).intersect(new UiPanelLayout.Box(10, 30, 30, 10)).isEmpty(),
                "Fully clipped fields and buttons do not participate in focus or hit testing");
        check(UiViewport.approach(0, 1, 0.02f) > 0 && UiViewport.approach(0, 1, 0.02f) < 1,
                "Transitions interpolate without overshooting");
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    private static void pagination() {
        for (int sections : new int[]{0, 1, 6, 7, 12, 37}) {
            for (int width : new int[]{760, 1024, 1371, 1920}) {
                var first = UiCategoryLayout.paged(width, 750, sections, 0);
                for (int height : new int[]{500, 750, 1080}) {
                    var bounds = UiCategoryLayout.paged(width, height, sections, 0).layout();
                    check(bounds.panelTop() + bounds.height() + 8 <= height - 34,
                            "Page controls never overlap a category, including compact headers");
                }
                int reached = 0;
                for (int page = 0; page < first.pages(); page++) {
                    var current = UiCategoryLayout.paged(width, 750, sections, page);
                    check(current.first() == reached, "Pages have no skipped or duplicate sections");
                    reached = current.end();
                    for (int i = current.first(); i < current.end(); i++) {
                        float x = current.layout().panelX(i - current.first());
                        check(x >= current.layout().x() && x + current.layout().panelWidth()
                                <= current.layout().x() + current.layout().width() + 0.01f, "Whole columns fit on every page");
                    }
                }
                check(reached == sections, "Every core and addon section is reachable");
                check(UiCategoryLayout.paged(width, 750, sections, -1).page() == 0, "Previous stops on the first page");
                check(UiCategoryLayout.paged(width, 750, sections, 999).page() == first.pages() - 1, "Next clamps after filtering or resize");
            }
        }
    }
}
