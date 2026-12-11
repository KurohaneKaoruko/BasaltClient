package mc.basalt.client.ui.renderer;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL30;
import org.lwjgl.stb.STBTTFontinfo;
import org.lwjgl.stb.STBTruetype;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Native-size antialiased glyph masks from the bundled TTF, cached in our own GL atlases. */
public final class UiFont implements AutoCloseable {
    private static final int ATLAS_SIZE = 1024;
    private final ByteBuffer data;
    private final STBTTFontinfo info;
    private final int ascent;
    private final Map<Integer, Integer> advances = new HashMap<>();
    private final Map<Integer, Raster> rasters = new LinkedHashMap<>(16, 0.75f, true);

    private record Glyph(int texture, int x, int y, int width, int height, int bearingX, int bearingY) { }

    public UiFont() {
        try (InputStream stream = UiFont.class.getResourceAsStream("/assets/basalt-client/font/ui.ttf")) {
            if (stream == null) throw new IOException("Bundled UI font is missing");
            byte[] bytes = stream.readAllBytes();
            data = MemoryUtil.memAlloc(bytes.length);
            data.put(bytes).flip();
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot read Basalt's UI font", failure);
        }
        info = STBTTFontinfo.malloc();
        if (!STBTruetype.stbtt_InitFont(info, data)) {
            info.free(); MemoryUtil.memFree(data);
            throw new IllegalStateException("Invalid bundled UI font");
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer asc = stack.mallocInt(1), desc = stack.mallocInt(1), gap = stack.mallocInt(1);
            STBTruetype.stbtt_GetFontVMetrics(info, asc, desc, gap);
            ascent = asc.get(0);
        }
    }

    public float width(String text, float size) {
        float scale = STBTruetype.stbtt_ScaleForMappingEmToPixels(info, size);
        float line = 0, max = 0;
        int previous = 0;
        for (int offset = 0; offset < text.length();) {
            int cp = text.codePointAt(offset);
            offset += Character.charCount(cp);
            if (cp == '§' && offset < text.length()) { offset += Character.charCount(text.codePointAt(offset)); continue; }
            if (cp == '\n') { max = Math.max(max, line); line = 0; previous = 0; continue; }
            line += advance(cp) * scale;
            if (previous != 0) line += STBTruetype.stbtt_GetCodepointKernAdvance(info, previous, cp) * scale;
            previous = cp;
        }
        return Math.max(max, line);
    }

    private int advance(int codePoint) {
        return advances.computeIfAbsent(codePoint, cp -> {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                IntBuffer advance = stack.mallocInt(1), bearing = stack.mallocInt(1);
                STBTruetype.stbtt_GetCodepointHMetrics(info, cp, advance, bearing);
                return advance.get(0);
            }
        });
    }

    public String fit(String text, float size, float maxWidth) {
        if (maxWidth <= 0 || width("…", size) > maxWidth) return "";
        if (width(text, size) <= maxWidth) return text;
        StringBuilder fitted = new StringBuilder();
        for (int cp : text.codePoints().toArray()) {
            String next = fitted.toString() + new String(Character.toChars(cp));
            if (width(next + "…", size) > maxWidth) break;
            fitted.appendCodePoint(cp);
        }
        return fitted + "…";
    }

    public List<String> wrap(String text, float size, float maxWidth) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (int cp : text.codePoints().toArray()) {
            String next = line.toString() + new String(Character.toChars(cp));
            if (cp == '\n' || !line.isEmpty() && width(next, size) > maxWidth) {
                lines.add(line.toString().stripTrailing());
                line.setLength(0);
            }
            if (cp != '\n' && !(line.isEmpty() && Character.isWhitespace(cp))) line.appendCodePoint(cp);
        }
        if (!line.isEmpty() || lines.isEmpty()) lines.add(line.toString());
        return lines;
    }

    public void draw(UiCanvas canvas, String text, float x, float y, float size, int color) {
        int physicalSize = Math.max(8, Math.round(size * canvas.viewport().density()));
        Raster raster = raster(canvas, physicalSize);
        float d = canvas.viewport().density();
        float scale = STBTruetype.stbtt_ScaleForMappingEmToPixels(info, physicalSize);
        float logicalScale = scale / d;
        float start = x, pen = x;
        float baseline = y + ascent * logicalScale;
        int previous = 0;
        for (int offset = 0; offset < text.length();) {
            int cp = text.codePointAt(offset);
            offset += Character.charCount(cp);
            if (cp == '§' && offset < text.length()) { offset += Character.charCount(text.codePointAt(offset)); continue; }
            if (cp == '\n') { pen = start; baseline += size * 1.5f; previous = 0; continue; }
            if (previous != 0) pen += STBTruetype.stbtt_GetCodepointKernAdvance(info, previous, cp) * logicalScale;
            Glyph glyph = raster.glyphs.get(cp);
            if (glyph == null) {
                canvas.flush();
                glyph = raster.bake(cp, scale);
                raster.glyphs.put(cp, glyph);
            }
            if (glyph.width > 0 && glyph.height > 0) {
                float gx = (Math.round(pen * d) + glyph.bearingX) / d;
                float gy = (Math.round(baseline * d) + glyph.bearingY) / d;
                canvas.glyph(glyph.texture, gx, gy, glyph.width / d, glyph.height / d,
                        glyph.x / (float) ATLAS_SIZE, glyph.y / (float) ATLAS_SIZE,
                        (glyph.x + glyph.width) / (float) ATLAS_SIZE, (glyph.y + glyph.height) / (float) ATLAS_SIZE, color);
            }
            // Rasterization density never changes the logical layout or input caret positions.
            pen += advance(cp) * STBTruetype.stbtt_ScaleForMappingEmToPixels(info, size);
            previous = cp;
        }
    }

    private Raster raster(UiCanvas canvas, int size) {
        Raster existing = rasters.get(size);
        if (existing != null) return existing;
        if (rasters.size() >= 12) {
            canvas.flush();
            Integer oldest = rasters.keySet().iterator().next();
            rasters.remove(oldest).close();
        }
        Raster next = new Raster();
        rasters.put(size, next);
        return next;
    }

    public int atlasCount() { return rasters.values().stream().mapToInt(raster -> raster.pages.size()).sum(); }
    public boolean contains(int codePoint) { return STBTruetype.stbtt_FindGlyphIndex(info, codePoint) != 0; }

    private final class Raster implements AutoCloseable {
        private final Map<Integer, Glyph> glyphs = new HashMap<>();
        private final List<Page> pages = new ArrayList<>();

        Glyph bake(int cp, float scale) {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                IntBuffer w = stack.mallocInt(1), h = stack.mallocInt(1), x = stack.mallocInt(1), y = stack.mallocInt(1);
                ByteBuffer bitmap = STBTruetype.stbtt_GetCodepointBitmap(info, scale, scale, cp, w, h, x, y);
                int width = w.get(0), height = h.get(0);
                if (bitmap == null || width == 0 || height == 0) {
                    if (bitmap != null) STBTruetype.stbtt_FreeBitmap(bitmap);
                    return new Glyph(0, 0, 0, 0, 0, x.get(0), y.get(0));
                }
                try {
                    Page page = pages.isEmpty() ? null : pages.get(pages.size() - 1);
                    if (page == null || !page.reserve(width, height)) {
                        if (pages.size() >= 8) throw new IllegalStateException("UI font atlas capacity exceeded");
                        page = new Page(); pages.add(page);
                        if (!page.reserve(width, height)) throw new IllegalStateException("Glyph exceeds atlas size");
                    }
                    int gx = page.reservedX, gy = page.reservedY;
                    upload(page.texture, gx, gy, width, height, bitmap, false);
                    return new Glyph(page.texture, gx, gy, width, height, x.get(0), y.get(0));
                } finally { STBTruetype.stbtt_FreeBitmap(bitmap); }
            }
        }

        @Override
        public void close() { pages.forEach(page -> GL11.glDeleteTextures(page.texture)); pages.clear(); glyphs.clear(); }
    }

    private static final class Page {
        final int texture;
        int x = 2, y = 2, rowHeight, reservedX, reservedY;

        Page() {
            texture = GL11.glGenTextures();
            ByteBuffer empty = MemoryUtil.memCalloc(ATLAS_SIZE * ATLAS_SIZE);
            try { upload(texture, 0, 0, ATLAS_SIZE, ATLAS_SIZE, empty, true); }
            finally { MemoryUtil.memFree(empty); }
        }

        boolean reserve(int width, int height) {
            if (width + 4 > ATLAS_SIZE || height + 4 > ATLAS_SIZE) return false;
            if (x + width + 2 > ATLAS_SIZE) { x = 2; y += rowHeight + 2; rowHeight = 0; }
            if (y + height + 2 > ATLAS_SIZE) return false;
            reservedX = x; reservedY = y;
            x += width + 2; rowHeight = Math.max(rowHeight, height);
            return true;
        }
    }

    private static void upload(int texture, int x, int y, int width, int height, ByteBuffer data, boolean create) {
        int previous = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int alignment = GL11.glGetInteger(GL11.GL_UNPACK_ALIGNMENT);
        int rowLength = GL11.glGetInteger(GL12.GL_UNPACK_ROW_LENGTH);
        int skipRows = GL11.glGetInteger(GL12.GL_UNPACK_SKIP_ROWS);
        int skipPixels = GL11.glGetInteger(GL12.GL_UNPACK_SKIP_PIXELS);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 1);
        GL11.glPixelStorei(GL12.GL_UNPACK_ROW_LENGTH, 0);
        GL11.glPixelStorei(GL12.GL_UNPACK_SKIP_ROWS, 0);
        GL11.glPixelStorei(GL12.GL_UNPACK_SKIP_PIXELS, 0);
        if (create) {
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_R8, width, height, 0, GL11.GL_RED, GL11.GL_UNSIGNED_BYTE, data);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        } else {
            GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, x, y, width, height, GL11.GL_RED, GL11.GL_UNSIGNED_BYTE, data);
        }
        GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, alignment);
        GL11.glPixelStorei(GL12.GL_UNPACK_ROW_LENGTH, rowLength);
        GL11.glPixelStorei(GL12.GL_UNPACK_SKIP_ROWS, skipRows);
        GL11.glPixelStorei(GL12.GL_UNPACK_SKIP_PIXELS, skipPixels);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, previous);
    }

    @Override
    public void close() {
        rasters.values().forEach(Raster::close);
        rasters.clear(); info.free(); MemoryUtil.memFree(data);
    }
}
