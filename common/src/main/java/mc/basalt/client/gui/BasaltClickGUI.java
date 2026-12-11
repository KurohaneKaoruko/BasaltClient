package mc.basalt.client.gui;

/** Stable entry point for Right Shift; rendering and widgets belong to the independent canvas. */
public class BasaltClickGUI extends IndependentUiScreen {
    public static final BasaltClickGUI INSTANCE = new BasaltClickGUI();

    public BasaltClickGUI() {
        super(Page.MODULES, null);
    }
}
