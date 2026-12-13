package com.profilex.mc.ui;

import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Util;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Shared visual constants and drawing helpers for ProfileX screens.
 */
public final class UiHelpers {
    public static final int BG_PANEL = 0xCC161B24;
    public static final int BG_PANEL_ALT = 0xCC1C222E;
    public static final int BG_ROW = 0x88202836;
    public static final int BG_ROW_HOVER = 0xAA293548;
    public static final int BG_ROW_SELECTED = 0xCC244263;
    public static final int BORDER_SUBTLE = 0xFF334155;
    public static final int BORDER_ACTIVE = 0xFF4BA3E3;

    public static final int TEXT_PRIMARY = 0xFFF1F5F9;
    public static final int TEXT_SECONDARY = 0xFFB8C4D4;
    public static final int TEXT_MUTED = 0xFF7D8B9E;

    public static final int ACCENT = 0xFF54B2F5;
    public static final int STATUS_OK = 0xFF4ADE80;
    public static final int STATUS_WARN = 0xFFFBBF24;
    public static final int STATUS_ERR = 0xFFF87171;
    public static final int STATUS_INFO = 0xFF60A5FA;

    private static final DateTimeFormatter TS_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    private UiHelpers() {}

    public static void drawPanel(DrawContext ctx, int x, int y, int w, int h, int bgColor, int borderColor) {
        if (w <= 0 || h <= 0) return;
        ctx.fill(x, y, x + w, y + h, bgColor);
        ctx.fill(x, y, x + w, y + 1, borderColor);
        ctx.fill(x, y + h - 1, x + w, y + h, borderColor);
        ctx.fill(x, y, x + 1, y + h, borderColor);
        ctx.fill(x + w - 1, y, x + w, y + h, borderColor);
    }

    public static void drawScrollbar(DrawContext ctx, int x, int y, int h, int totalHeight, double scrollOffset) {
        if (totalHeight <= h || h <= 4) return;
        ctx.fill(x, y, x + 4, y + h, 0x66000000);
        int thumbH = Math.max(16, (int) ((double) h * h / totalHeight));
        double maxScroll = totalHeight - h;
        double ratio = Math.max(0.0, Math.min(1.0, scrollOffset / maxScroll));
        int thumbY = y + (int) ((h - thumbH) * ratio);
        ctx.fill(x, thumbY, x + 4, thumbY + thumbH, ACCENT);
    }

    public static int drawBadge(DrawContext ctx, TextRenderer tr, String text, int x, int y, int bg, int fg) {
        int w = tr.getWidth(text) + 8;
        ctx.fill(x, y, x + w, y + 13, bg);
        ctx.drawTextWithShadow(tr, text, x + 4, y + 3, fg);
        return w;
    }

    public static String truncate(TextRenderer tr, String text, int maxWidth) {
        if (text == null) return "";
        if (maxWidth <= 8) return "";
        if (tr.getWidth(text) <= maxWidth) return text;
        String ellipsis = "...";
        int target = maxWidth - tr.getWidth(ellipsis);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (tr.getWidth(sb.toString() + c) > target) {
                break;
            }
            sb.append(c);
        }
        return sb + ellipsis;
    }

    public static List<String> wrapText(TextRenderer tr, String text, int maxWidth) {
        List<String> lines = new ArrayList<>();
        if (text == null || text.isBlank()) return lines;
        for (String paragraph : text.split("\n")) {
            String[] words = paragraph.split(" ");
            StringBuilder current = new StringBuilder();
            for (String w : words) {
                String candidate = current.isEmpty() ? w : current + " " + w;
                if (tr.getWidth(candidate) <= maxWidth) {
                    current = new StringBuilder(candidate);
                } else {
                    if (!current.isEmpty()) {
                        lines.add(current.toString());
                    }
                    current = new StringBuilder(w);
                }
            }
            if (!current.isEmpty()) {
                lines.add(current.toString());
            }
        }
        return lines;
    }

    public static String formatTimestamp(Instant instant) {
        return instant == null ? "Never" : TS_FORMAT.format(instant);
    }

    public static boolean openFolderSafely(Path folder) {
        try {
            Files.createDirectories(folder);
            Util.getOperatingSystem().open(folder);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }
}
