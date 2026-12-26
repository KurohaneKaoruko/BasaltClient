package mc.basalt.client.system.settings;

/** Editable text for registry filters, timestamp formats and coordinate selections. */
public final class StringSetting extends Setting<String> {
    public static final int MAX_LENGTH = 8192;

    public StringSetting(String name, String value) {
        super(name, value, null, null);
    }

    @Override
    public void set(String value) {
        if (value == null || value.length() > MAX_LENGTH || value.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Invalid setting text");
        }
        super.set(value);
    }
}
