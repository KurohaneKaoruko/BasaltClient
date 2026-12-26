package mc.basalt.client.system.settings;

import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.Objects;

public abstract class Setting<T> {
    private final String name;
    private T value;
    private final T defaultValue;
    private final Supplier<Boolean> visible;
    private final Consumer<T> onChanged;
    private Runnable changeListener;

    public Setting(String name, T defaultValue, Supplier<Boolean> visible, Consumer<T> onChanged) {
        this.name = name;
        this.defaultValue = defaultValue;
        this.value = defaultValue;
        this.visible = visible;
        this.onChanged = onChanged;
    }

    public T get() {
        return value;
    }

    public void set(T newValue) {
        Objects.requireNonNull(newValue, "Setting value");
        if (Objects.equals(value, newValue)) {
            return;
        }
        this.value = newValue;
        if (changeListener != null) {
            changeListener.run();
        }
        if (onChanged != null) {
            onChanged.accept(newValue);
        }
    }

    /** 所属模块监听值的实际变化，包括恢复默认值和命令修改。 */
    public void onChange(Runnable listener) {
        changeListener = listener;
    }

    public String getName() {
        return name;
    }

    public boolean isVisible() {
        return visible == null || visible.get();
    }
    
    public T getDefaultValue() {
        return defaultValue;
    }

    public void reset() {
        set(defaultValue);
    }
}
