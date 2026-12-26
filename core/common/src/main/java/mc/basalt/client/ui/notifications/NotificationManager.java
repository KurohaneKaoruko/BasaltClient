package mc.basalt.client.ui.notifications;

import mc.basalt.client.BasaltClient;
import mc.basalt.client.ui.renderer.UiResources;
import mc.basalt.client.ui.renderer.UiViewport;
import mc.basalt.client.ui.theme.ThemeManager;
import net.minecraft.client.gui.GuiGraphics;

import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 右下角弹出式通知：模块开关、命令反馈等消息以淡入淡出的卡片展示。
 */
public final class NotificationManager {
    /** 通知类型（决定左侧色条颜色）。 */
    public enum Type {
        INFO(0xFF4A9EEF),
        SUCCESS(0xFF3FBF6F),
        WARN(0xFFE0A030),
        ERROR(0xFFE05555);

        private final int color;

        Type(int color) {
            this.color = color;
        }

        public int getColor() {
            return color;
        }
    }

    private static class Notification {
        final String title;
        final String message;
        final Type type;
        final long createdMs;
        final long durationMs;

        Notification(String title, String message, Type type, long durationMs) {
            this.title = title;
            this.message = message;
            this.type = type;
            this.createdMs = System.currentTimeMillis();
            this.durationMs = Math.max(1, durationMs);
        }

        float progress(long now) {
            return Math.min(1.0f, (now - createdMs) / (float) Math.max(1, durationMs));
        }
    }

    private static final List<Notification> ACTIVE = new CopyOnWriteArrayList<>();
    private static final int MAX_NOTIFICATIONS = 5;
    private static final long SLIDE_IN_MS = 150;
    private static final long FADE_OUT_MS = 400;

    private NotificationManager() {
    }

    public static void show(String title, String message, Type type, long durationMs) {
        // 游戏未进入世界时（如启动时加载配置）不弹通知
        if (BasaltClient.MC == null || BasaltClient.MC.player == null) {
            return;
        }

        synchronized (ACTIVE) {
            // A repeated toggle should update its card, not stack contradictory copies.
            ACTIVE.removeIf(notification -> notification.title.equals(title));
            ACTIVE.add(new Notification(title, message, type, durationMs));
            while (ACTIVE.size() > MAX_NOTIFICATIONS) {
                ACTIVE.remove(0);
            }
        }
    }

    public static void info(String title, String message) {
        show(title, message, Type.INFO, 2000);
    }

    public static void success(String title, String message) {
        show(title, message, Type.SUCCESS, 2000);
    }

    public static void warn(String title, String message) {
        show(title, message, Type.WARN, 3000);
    }

    public static void error(String title, String message) {
        show(title, message, Type.ERROR, 3000);
    }

    /** 由 HudManager 每帧调用，绘制在屏幕右下角。 */
    public static void render(GuiGraphics context) {
        if (ACTIVE.isEmpty()) {
            return;
        }

        long now = System.currentTimeMillis();
        Iterator<Notification> iterator = ACTIVE.iterator();
        while (iterator.hasNext()) {
            Notification n = iterator.next();
            if (now - n.createdMs > n.durationMs) {
                ACTIVE.remove(n);
            }
        }

        if (ACTIVE.isEmpty()) {
            return;
        }

        UiViewport viewport = UiViewport.of(BasaltClient.MC.getWindow().getWidth(),
                BasaltClient.MC.getWindow().getHeight(), BasaltClient.MC.getWindow().getScreenWidth(), 1);
        float scale = ThemeManager.get().getModuleListScale();
        float titleSize = 16 * scale, messageSize = 14 * scale;
        float paddingX = 12 * scale, paddingY = 8 * scale;
        float lineGap = 3 * scale, progressHeight = 2 * scale;
        float titleLine = titleSize * 1.45f, messageLine = messageSize * 1.45f;
        float boxHeight = paddingY * 2 + titleLine + lineGap + messageLine + lineGap + progressHeight;
        float gap = 6 * scale;
        float maxWidth = Math.min(320, viewport.width() * 0.38f);
        float contentLimit = Math.max(1, maxWidth - paddingX * 2 - 3 * scale);
        var font = UiResources.font();
        List<Card> cards = ACTIVE.stream().map(notification -> {
            String title = font.fit(notification.title, titleSize, contentLimit);
            String message = font.fit(notification.message, messageSize, contentLimit);
            float textWidth = Math.max(font.width(title, titleSize), font.width(message, messageSize));
            return new Card(notification, title, message,
                    Math.min(maxWidth, Math.max(144 * scale, textWidth + paddingX * 2 + 3 * scale)));
        }).toList();

        float bottom = viewport.height() - 52 * scale;
        context.flush();
        var canvas = UiResources.canvas();
        canvas.begin(viewport);
        try {
            for (int i = cards.size() - 1; i >= 0; i--) {
                Card card = cards.get(i);
                Notification n = card.notification;
                long age = Math.max(0, now - n.createdMs);
                long remaining = n.durationMs - age;
                float alpha = remaining < FADE_OUT_MS ? Math.max(0, remaining / (float) FADE_OUT_MS) : 1;
                float slide = 1 - (float) Math.pow(1 - Math.min(1, age / (float) SLIDE_IN_MS), 3);
                float x = viewport.width() - card.width - 14 * scale + (1 - slide) * 14 * scale;
                float y = bottom - boxHeight;
                float radius = 6 * scale;

                canvas.rect(x, y, card.width, boxHeight, radius, withAlpha(0xEE191B25, alpha));
                canvas.border(x, y, card.width, boxHeight, radius, 1 * scale, withAlpha(0x557D8397, alpha));
                canvas.rect(x, y + 5 * scale, 3 * scale, boxHeight - 10 * scale,
                        1.5f * scale, withAlpha(n.type.getColor(), alpha));

                float textX = x + paddingX + 3 * scale;
                float titleY = y + paddingY + (titleLine - titleSize * 1.45f) / 2;
                float messageY = y + paddingY + titleLine + lineGap + (messageLine - messageSize * 1.45f) / 2;
                font.draw(canvas, card.title, textX, titleY, titleSize, withAlpha(0xFFF1F0F5, alpha));
                font.draw(canvas, card.message, textX, messageY, messageSize, withAlpha(0xFFB7B8C4, alpha));

                float progressWidth = Math.max(0, card.width - paddingX * 2);
                float progressY = y + boxHeight - paddingY / 2 - progressHeight;
                canvas.rect(x + paddingX, progressY, progressWidth, progressHeight, progressHeight / 2,
                        withAlpha(0x334E5260, alpha));
                float progress = Math.max(0, Math.min(1, remaining / (float) n.durationMs));
                canvas.rect(x + paddingX, progressY, progressWidth * progress, progressHeight, progressHeight / 2,
                        withAlpha(n.type.getColor(), alpha));

                bottom = y - gap;
            }
        } finally {
            canvas.end();
        }
    }

    private static int withAlpha(int color, float alpha) {
        int combined = Math.max(0, Math.min(255, Math.round((color >>> 24) * alpha)));
        return (combined << 24) | (color & 0xFFFFFF);
    }

    private record Card(Notification notification, String title, String message, float width) { }
}
