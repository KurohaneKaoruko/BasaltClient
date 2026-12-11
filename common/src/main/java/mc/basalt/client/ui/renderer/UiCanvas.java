package mc.basalt.client.ui.renderer;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL33;
import org.lwjgl.system.MemoryStack;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.ArrayDeque;
import java.util.Deque;

/** Own shader, vertices, clipping and blending. No game fonts, sprites, widgets or GUI render types. */
public final class UiCanvas implements AutoCloseable {
    private static final int STRIDE = 16;
    private static final int MAX_VERTICES = 24576;
    private final FloatBuffer vertices = BufferUtils.createFloatBuffer(MAX_VERTICES * STRIDE);
    private final Deque<Clip> clips = new ArrayDeque<>();
    private int program, vao, vbo, viewportUniform;
    private int texture;
    private UiViewport viewport;
    private State state;

    private record Clip(float left, float top, float right, float bottom) { }

    private static final String VERTEX = """
            #version 150
            in vec2 aPosition;
            in vec2 aUv;
            in vec4 aColor;
            in vec4 aBounds;
            in vec4 aParams;
            uniform vec2 uViewport;
            out vec2 vUv;
            out vec4 vColor;
            out vec2 vSize;
            out vec4 vParams;
            void main() {
                gl_Position = vec4(aPosition.x / uViewport.x * 2.0 - 1.0,
                    1.0 - aPosition.y / uViewport.y * 2.0, 0.0, 1.0);
                vUv = aUv; vColor = aColor; vSize = aBounds.zw; vParams = aParams;
            }
            """;
    private static final String FRAGMENT = """
            #version 150
            uniform sampler2D uTexture;
            in vec2 vUv;
            in vec4 vColor;
            in vec2 vSize;
            in vec4 vParams;
            out vec4 fragColor;
            void main() {
                float coverage;
                if (vParams.y > 0.5) {
                    coverage = texture(uTexture, vUv).r;
                } else {
                    float r = min(vParams.x, min(vSize.x, vSize.y) * 0.5);
                    vec2 q = abs(vUv * vSize - vSize * 0.5) - vSize * 0.5 + r;
                    float d = min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
                    float aa = max(fwidth(d), 0.35);
                    if (vParams.w > 0.0) {
                        coverage = 1.0 - smoothstep(0.0, vParams.w, max(0.0, d + vParams.w));
                    } else {
                        coverage = 1.0 - smoothstep(-aa, aa, d);
                    }
                    if (vParams.z > 0.0) coverage *= smoothstep(-vParams.z - aa, -vParams.z + aa, d);
                }
                fragColor = vec4(vColor.rgb, vColor.a * coverage);
            }
            """;

    public void begin(UiViewport next) {
        if (state != null) throw new IllegalStateException("Canvas frame already open");
        state = State.capture();
        viewport = next;
        try {
            if (program == 0) initialize();
            vertices.clear();
            clips.clear();
            texture = 0;
            GL20.glUseProgram(program);
            GL20.glUniform2f(viewportUniform, next.width(), next.height());
            GL30.glBindVertexArray(vao);
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL33.glBindSampler(0, 0);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0);
            GL11.glViewport(0, 0, next.pixelWidth(), next.pixelHeight());
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDepthMask(false);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            GL11.glEnable(GL11.GL_BLEND);
            GL20.glBlendEquationSeparate(GL14.GL_FUNC_ADD, GL14.GL_FUNC_ADD);
            GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
        } catch (RuntimeException failure) {
            state.restore();
            state = null;
            throw failure;
        }
    }

    private void initialize() {
        int vertex = shader(GL20.GL_VERTEX_SHADER, VERTEX);
        int fragment = shader(GL20.GL_FRAGMENT_SHADER, FRAGMENT);
        int linked = GL20.glCreateProgram();
        GL20.glAttachShader(linked, vertex);
        GL20.glAttachShader(linked, fragment);
        String[] attributes = {"aPosition", "aUv", "aColor", "aBounds", "aParams"};
        for (int i = 0; i < attributes.length; i++) GL20.glBindAttribLocation(linked, i, attributes[i]);
        GL30.glBindFragDataLocation(linked, 0, "fragColor");
        GL20.glLinkProgram(linked);
        GL20.glDeleteShader(vertex);
        GL20.glDeleteShader(fragment);
        if (GL20.glGetProgrami(linked, GL20.GL_LINK_STATUS) == 0) {
            String log = GL20.glGetProgramInfoLog(linked);
            GL20.glDeleteProgram(linked);
            throw new IllegalStateException("Basalt UI shader: " + log);
        }
        program = linked;
        GL20.glUseProgram(program);
        viewportUniform = GL20.glGetUniformLocation(program, "uViewport");
        GL20.glUniform1i(GL20.glGetUniformLocation(program, "uTexture"), 0);
        vao = GL30.glGenVertexArrays();
        vbo = GL15.glGenBuffers();
        GL30.glBindVertexArray(vao);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo);
        GL15.glBufferData(GL15.GL_ARRAY_BUFFER, (long) vertices.capacity() * Float.BYTES, GL15.GL_STREAM_DRAW);
        int[] sizes = {2, 2, 4, 4, 4};
        long offset = 0;
        for (int i = 0; i < sizes.length; i++) {
            GL20.glEnableVertexAttribArray(i);
            GL20.glVertexAttribPointer(i, sizes[i], GL11.GL_FLOAT, false, STRIDE * Float.BYTES, offset);
            offset += (long) sizes[i] * Float.BYTES;
        }
    }

    private static int shader(int type, String code) {
        int id = GL20.glCreateShader(type);
        GL20.glShaderSource(id, code);
        GL20.glCompileShader(id);
        if (GL20.glGetShaderi(id, GL20.GL_COMPILE_STATUS) == 0) {
            String log = GL20.glGetShaderInfoLog(id);
            GL20.glDeleteShader(id);
            throw new IllegalStateException("Basalt UI shader compile: " + log);
        }
        return id;
    }

    public void rect(float x, float y, float width, float height, float radius, int color) {
        shape(x, y, width, height, radius, 0, 0, color);
    }

    public void border(float x, float y, float width, float height, float radius, float stroke, int color) {
        shape(x, y, width, height, radius, stroke, 0, color);
    }

    public void shadow(float x, float y, float width, float height, float radius, float spread, int color) {
        shape(x - spread, y - spread, width + spread * 2, height + spread * 2, radius + spread, 0, spread, color);
    }

    private void shape(float x, float y, float width, float height, float radius, float stroke, float softness, int color) {
        if (width <= 0 || height <= 0 || color >>> 24 == 0) return;
        reserve();
        quad(x, y, width, height, 0, 0, 1, 1, radius, 0, stroke, softness, color);
    }

    public void glyph(int atlas, float x, float y, float width, float height,
                      float u1, float v1, float u2, float v2, int color) {
        if (atlas != texture) {
            flush();
            texture = atlas;
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, atlas);
        }
        reserve();
        quad(x, y, width, height, u1, v1, u2, v2, 0, 1, 0, 0, color);
    }

    private void reserve() { if (vertices.remaining() < STRIDE * 6) flush(); }

    private void quad(float x, float y, float w, float h, float u1, float v1, float u2, float v2,
                      float radius, float type, float stroke, float softness, int color) {
        vertex(x, y, u1, v1, w, h, radius, type, stroke, softness, color);
        vertex(x, y + h, u1, v2, w, h, radius, type, stroke, softness, color);
        vertex(x + w, y + h, u2, v2, w, h, radius, type, stroke, softness, color);
        vertex(x, y, u1, v1, w, h, radius, type, stroke, softness, color);
        vertex(x + w, y + h, u2, v2, w, h, radius, type, stroke, softness, color);
        vertex(x + w, y, u2, v1, w, h, radius, type, stroke, softness, color);
    }

    private void vertex(float x, float y, float u, float v, float w, float h,
                        float radius, float type, float stroke, float softness, int color) {
        vertices.put(x).put(y).put(u).put(v)
                .put((color >>> 16 & 255) / 255f).put((color >>> 8 & 255) / 255f)
                .put((color & 255) / 255f).put((color >>> 24) / 255f)
                .put(0).put(0).put(w).put(h).put(radius).put(type).put(stroke).put(softness);
    }

    public void clip(float x, float y, float width, float height) {
        flush();
        Clip parent = clips.peek();
        Clip clip = new Clip(Math.max(0, x), Math.max(0, y), Math.min(viewport.width(), x + width), Math.min(viewport.height(), y + height));
        if (parent != null) clip = new Clip(Math.max(parent.left, clip.left), Math.max(parent.top, clip.top),
                Math.min(parent.right, clip.right), Math.min(parent.bottom, clip.bottom));
        clips.push(clip);
        applyClip();
    }

    public void unclip() {
        flush();
        if (clips.isEmpty()) throw new IllegalStateException("Unbalanced UI clipping");
        clips.pop();
        applyClip();
    }

    private void applyClip() {
        Clip clip = clips.peek();
        if (clip == null) { GL11.glDisable(GL11.GL_SCISSOR_TEST); return; }
        float d = viewport.density();
        int left = (int) Math.floor(clip.left * d), right = (int) Math.ceil(clip.right * d);
        int top = (int) Math.floor(clip.top * d), bottom = (int) Math.ceil(clip.bottom * d);
        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        GL11.glScissor(left, viewport.pixelHeight() - bottom, Math.max(0, right - left), Math.max(0, bottom - top));
    }

    public void flush() {
        if (vertices.position() == 0) return;
        int count = vertices.position() / STRIDE;
        vertices.flip();
        GL15.glBufferSubData(GL15.GL_ARRAY_BUFFER, 0, vertices);
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, count);
        vertices.clear();
    }

    public UiViewport viewport() { return viewport; }
    public UiPanelLayout.Box visibleBox(UiPanelLayout.Box box) {
        Clip clip = clips.peek();
        UiPanelLayout.Box bounds = clip == null ? new UiPanelLayout.Box(0, 0, viewport.width(), viewport.height())
                : new UiPanelLayout.Box(clip.left, clip.top, Math.max(0, clip.right - clip.left), Math.max(0, clip.bottom - clip.top));
        return box.intersect(bounds);
    }

    public int shaderProgram() { return program; }

    public void end() {
        if (state == null) return;
        try { flush(); }
        finally { state.restore(); state = null; clips.clear(); }
    }

    @Override
    public void close() {
        end();
        if (vbo != 0) GL15.glDeleteBuffers(vbo);
        if (vao != 0) GL30.glDeleteVertexArrays(vao);
        if (program != 0) GL20.glDeleteProgram(program);
        vbo = vao = program = 0;
    }

    /** Restore actual GL bindings so Minecraft's state cache stays correct after the independent pass. */
    private record State(int program, int vao, int buffer, int activeTexture, int texture0, int sampler0,
                         boolean blend, boolean depth, boolean cull, boolean scissor, boolean depthWrite,
                         int srcRgb, int dstRgb, int srcAlpha, int dstAlpha, int eqRgb, int eqAlpha,
                         int vx, int vy, int vw, int vh, int sx, int sy, int sw, int sh) {
        static State capture() {
            int active = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            int texture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            int sampler = GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);
            GL13.glActiveTexture(active);
            try (MemoryStack stack = MemoryStack.stackPush()) {
                IntBuffer viewport = stack.mallocInt(4), clip = stack.mallocInt(4);
                GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
                GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, clip);
                return new State(GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM), GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING),
                        GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING), active, texture, sampler,
                        GL11.glIsEnabled(GL11.GL_BLEND), GL11.glIsEnabled(GL11.GL_DEPTH_TEST), GL11.glIsEnabled(GL11.GL_CULL_FACE),
                        GL11.glIsEnabled(GL11.GL_SCISSOR_TEST), GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK),
                        GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB), GL11.glGetInteger(GL14.GL_BLEND_DST_RGB),
                        GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA), GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA),
                        GL11.glGetInteger(GL20.GL_BLEND_EQUATION_RGB), GL11.glGetInteger(GL20.GL_BLEND_EQUATION_ALPHA),
                        viewport.get(0), viewport.get(1), viewport.get(2), viewport.get(3), clip.get(0), clip.get(1), clip.get(2), clip.get(3));
            }
        }

        void restore() {
            GL20.glUseProgram(program);
            GL30.glBindVertexArray(vao);
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, buffer);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture0);
            GL33.glBindSampler(0, sampler0);
            GL13.glActiveTexture(activeTexture);
            enable(GL11.GL_BLEND, blend); enable(GL11.GL_DEPTH_TEST, depth);
            enable(GL11.GL_CULL_FACE, cull); enable(GL11.GL_SCISSOR_TEST, scissor);
            GL11.glDepthMask(depthWrite);
            GL14.glBlendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha);
            GL20.glBlendEquationSeparate(eqRgb, eqAlpha);
            GL11.glViewport(vx, vy, vw, vh);
            GL11.glScissor(sx, sy, sw, sh);
        }

        private static void enable(int flag, boolean value) { if (value) GL11.glEnable(flag); else GL11.glDisable(flag); }
    }
}
