package mc.basalt.client.system.settings;

import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.Arrays;

public class ModeSetting extends Setting<String> {
    private final String[] modes;
    private int index;

    public ModeSetting(String name, String defaultMode, String[] modes, Supplier<Boolean> visible, Consumer<String> onChanged) {
        super(name, defaultMode, visible, onChanged);
        if (modes.length == 0 || Arrays.stream(modes).anyMatch(mode -> mode == null || mode.isBlank())
                || Arrays.stream(modes).noneMatch(defaultMode::equals)) {
            throw new IllegalArgumentException("Modes must include the default value");
        }
        this.modes = modes.clone();
        
        for (int i = 0; i < modes.length; i++) {
            if (modes[i].equals(defaultMode)) {
                this.index = i;
                break;
            }
        }
    }
    
    public ModeSetting(String name, String defaultMode, String... modes) {
        this(name, defaultMode, modes, null, null);
    }

    public void cycle() {
        set(modes[(index + 1) % modes.length]);
    }

    public boolean isValid(String value) {
        return Arrays.asList(modes).contains(value);
    }
    
    @Override
    public void set(String newValue) {
        if (!isValid(newValue)) {
            throw new IllegalArgumentException("Unknown mode: " + newValue);
        }
        for (int i = 0; i < modes.length; i++) {
            if (modes[i].equals(newValue)) {
                this.index = i;
                break;
            }
        }
        super.set(newValue);
    }
}
