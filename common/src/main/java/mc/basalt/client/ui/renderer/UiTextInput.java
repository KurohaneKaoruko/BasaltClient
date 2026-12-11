package mc.basalt.client.ui.renderer;

/** Widget-independent Unicode editing; cursor and selection are UTF-16 offsets at codepoint boundaries. */
public final class UiTextInput {
    private String text = "";
    private int cursor, anchor;
    private final int maxLength;

    public UiTextInput(int maxLength) { this.maxLength = maxLength; }
    public String text() { return text; }
    public int cursor() { return cursor; }
    public int selectionStart() { return Math.min(cursor, anchor); }
    public int selectionEnd() { return Math.max(cursor, anchor); }
    public String selection() { return text.substring(selectionStart(), selectionEnd()); }

    public void set(String value) {
        text = truncate(value, maxLength);
        cursor = anchor = text.length();
    }

    public void insert(String value) {
        String clean = value.replaceAll("[\\p{Cntrl}&&[^\\t]]", "").replace('\t', ' ');
        int start = selectionStart(), end = selectionEnd();
        clean = truncate(clean, Math.max(0, maxLength - (text.length() - (end - start))));
        text = text.substring(0, start) + clean + text.substring(end);
        cursor = anchor = start + clean.length();
    }

    public void backspace(boolean word) {
        if (cursor != anchor) { insert(""); return; }
        int previous = cursor;
        move(-1, true, word);
        if (cursor != previous) insert("");
    }

    public void delete(boolean word) {
        if (cursor != anchor) { insert(""); return; }
        int previous = cursor;
        move(1, true, word);
        if (cursor != previous) insert("");
    }

    public void move(int direction, boolean select, boolean word) {
        if (!select && cursor != anchor && !word) {
            cursor = direction < 0 ? selectionStart() : selectionEnd(); anchor = cursor; return;
        }
        int next = cursor;
        if (direction < 0 && next > 0) {
            next = text.offsetByCodePoints(next, -1);
            while (word && next > 0 && !Character.isWhitespace(text.codePointBefore(next))) next = text.offsetByCodePoints(next, -1);
        } else if (direction > 0 && next < text.length()) {
            next = text.offsetByCodePoints(next, 1);
            while (word && next < text.length() && !Character.isWhitespace(text.codePointAt(next))) next = text.offsetByCodePoints(next, 1);
        }
        position(next, select);
    }

    public void position(int next, boolean select) {
        cursor = Math.max(0, Math.min(next, text.length()));
        if (cursor > 0 && cursor < text.length() && Character.isLowSurrogate(text.charAt(cursor))) cursor--;
        if (!select) anchor = cursor;
    }

    public void all() { anchor = 0; cursor = text.length(); }

    private static String truncate(String text, int max) {
        if (text.length() <= max) return text;
        int end = max;
        if (end > 0 && Character.isHighSurrogate(text.charAt(end - 1))) end--;
        return text.substring(0, end);
    }
}
