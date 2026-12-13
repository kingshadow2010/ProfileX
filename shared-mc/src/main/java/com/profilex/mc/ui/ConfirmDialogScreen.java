package com.profilex.mc.ui;

import com.profilex.mc.compat.CompatScreen;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

import java.util.List;

/**
 * Reusable modal confirmation dialog for destructive or sensitive operations.
 */
public final class ConfirmDialogScreen extends CompatScreen {
    private final Screen parent;
    private final String heading;
    private final List<String> messageLines;
    private final String confirmLabel;
    private final String cancelLabel;
    private final Runnable onConfirm;
    private final Runnable onCancel;

    public ConfirmDialogScreen(
            Screen parent,
            String heading,
            List<String> messageLines,
            String confirmLabel,
            String cancelLabel,
            Runnable onConfirm,
            Runnable onCancel) {
        super(Text.literal(heading));
        this.parent = parent;
        this.heading = heading;
        this.messageLines = messageLines == null ? List.of() : List.copyOf(messageLines);
        this.confirmLabel = confirmLabel == null ? "Confirm" : confirmLabel;
        this.cancelLabel = cancelLabel == null ? "Cancel" : cancelLabel;
        this.onConfirm = onConfirm;
        this.onCancel = onCancel;
    }

    @Override
    protected void init() {
        int boxW = Math.min(360, width - 24);
        int boxH = Math.min(200, Math.max(120, 76 + messageLines.size() * 12));
        int boxX = (width - boxW) / 2;
        int boxY = (height - boxH) / 2;

        int btnW = Math.min(130, (boxW - 30) / 2);
        int btnY = boxY + boxH - 28;

        addDrawableChild(ButtonWidget.builder(Text.literal(cancelLabel), b -> close())
                .dimensions(boxX + 12, btnY, btnW, 20)
                .build());

        addDrawableChild(ButtonWidget.builder(Text.literal(confirmLabel), b -> {
                    if (onConfirm != null) {
                        onConfirm.run();
                    }
                    if (client != null && client.currentScreen == this) {
                        client.setScreen(parent);
                    }
                })
                .dimensions(boxX + boxW - btnW - 12, btnY, btnW, 20)
                .build());
    }

    @Override
    protected void renderBackdrop(DrawContext ctx, int mouseX, int mouseY, float delta) {
        int boxW = Math.min(360, width - 24);
        int boxH = Math.min(200, Math.max(120, 76 + messageLines.size() * 12));
        int boxX = (width - boxW) / 2;
        int boxY = (height - boxH) / 2;
        UiHelpers.drawPanel(ctx, boxX, boxY, boxW, boxH, 0xEE141922, UiHelpers.BORDER_ACTIVE);
    }

    @Override
    protected void renderForeground(DrawContext ctx, int mouseX, int mouseY, float delta) {
        int boxW = Math.min(360, width - 24);
        int boxH = Math.min(200, Math.max(120, 76 + messageLines.size() * 12));
        int boxX = (width - boxW) / 2;
        int boxY = (height - boxH) / 2;

        ctx.drawTextWithShadow(textRenderer, heading, boxX + 14, boxY + 12, UiHelpers.ACCENT);
        int y = boxY + 32;
        for (String line : messageLines) {
            for (String wrapped : UiHelpers.wrapText(textRenderer, line, boxW - 28)) {
                if (y > boxY + boxH - 36) break;
                ctx.drawTextWithShadow(textRenderer, wrapped, boxX + 14, y, UiHelpers.TEXT_PRIMARY);
                y += 12;
            }
        }
    }

    @Override
    public void close() {
        if (onCancel != null) {
            onCancel.run();
        }
        if (client != null) {
            client.setScreen(parent);
        }
    }
}
