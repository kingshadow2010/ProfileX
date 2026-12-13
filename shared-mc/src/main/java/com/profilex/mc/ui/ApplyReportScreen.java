package com.profilex.mc.ui;

import com.profilex.core.apply.ApplyReport;
import com.profilex.mc.ProfileXModServices;
import com.profilex.mc.compat.CompatScreen;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;

/**
 * Displays the detailed outcome after applying a profile or restoring a backup,
 * including a 1-click Restore Pre-Apply Backup button.
 */
public final class ApplyReportScreen extends CompatScreen {
    private final Screen parent;
    private final ApplyReport report;
    private double scrollOffset = 0;

    private int boxX, boxY, boxW, boxH;

    public ApplyReportScreen(Screen parent, ApplyReport report) {
        super(Text.literal("Application Report"));
        this.parent = parent;
        this.report = report;
    }

    @Override
    protected void init() {
        boxX = 14;
        boxY = 38;
        boxW = width - 28;
        boxH = Math.max(80, height - 76);

        if (report.backupId() != null) {
            addDrawableChild(ButtonWidget.builder(
                            Text.literal("Restore Pre-Apply Backup"),
                            b -> {
                                if (client == null) return;
                                client.setScreen(new ConfirmDialogScreen(
                                        this,
                                        "Restore Pre-Apply Backup?",
                                        List.of("This will revert settings back to the snapshot captured before applying '" + report.profileName() + "'."),
                                        "Restore",
                                        "Cancel",
                                        () -> ProfileXModServices.get().applyEngine().restoreBackup(report.backupId())
                                                .whenComplete((restored, err) -> {
                                                    if (client != null) {
                                                        client.execute(() -> {
                                                            if (restored != null) {
                                                                client.setScreen(new ApplyReportScreen(parent, restored));
                                                            }
                                                        });
                                                    }
                                                }),
                                        null
                                ));
                            })
                    .dimensions(14, height - 28, 170, 20)
                    .build());
        }

        addDrawableChild(ButtonWidget.builder(Text.translatable("profilex.button.done"), b -> close())
                .dimensions(width - 104, height - 28, 90, 20)
                .build());
    }

    @Override
    protected void renderBackdrop(DrawContext ctx, int mouseX, int mouseY, float delta) {
        UiHelpers.drawPanel(ctx, boxX, boxY, boxW, boxH, UiHelpers.BG_PANEL, UiHelpers.BORDER_SUBTLE);
    }

    @Override
    protected void renderForeground(DrawContext ctx, int mouseX, int mouseY, float delta) {
        int statusCol = switch (report.status()) {
            case SUCCESS -> UiHelpers.STATUS_OK;
            case PARTIAL_SUCCESS, CANCELLED -> UiHelpers.STATUS_WARN;
            case FAILED_ROLLED_BACK, FAILED_PARTIAL_ROLLBACK -> UiHelpers.STATUS_ERR;
        };
        ctx.drawTextWithShadow(textRenderer, "Apply Report: " + report.status().name(), 14, 10, statusCol);
        ctx.drawTextWithShadow(textRenderer, UiHelpers.truncate(textRenderer, report.summaryMessage(), width - 28), 14, 23, UiHelpers.TEXT_PRIMARY);

        List<String> lines = buildReportLines();
        int viewTop = boxY + 6;
        int viewBottom = boxY + boxH - 6;
        int viewH = viewBottom - viewTop;
        int totalH = lines.size() * 12;
        double maxScroll = Math.max(0, totalH - viewH);
        scrollOffset = Math.max(0, Math.min(scrollOffset, maxScroll));

        ctx.enableScissor(boxX + 4, viewTop, boxX + boxW - 10, viewBottom);
        int y = viewTop - (int) scrollOffset;
        for (String line : lines) {
            if (y + 12 >= viewTop && y <= viewBottom) {
                int col = line.startsWith("!") ? UiHelpers.STATUS_ERR
                        : (line.startsWith("~") ? UiHelpers.STATUS_WARN : UiHelpers.TEXT_PRIMARY);
                ctx.drawTextWithShadow(textRenderer, line, boxX + 8, y, col);
            }
            y += 12;
        }
        ctx.disableScissor();
        UiHelpers.drawScrollbar(ctx, boxX + boxW - 6, viewTop, viewH, totalH, scrollOffset);
    }

    private List<String> buildReportLines() {
        List<String> lines = new ArrayList<>();
        lines.add("Profile: " + report.profileName());
        lines.add("Applied: " + report.appliedCount() + " | Unchanged: " + report.unchangedCount() + " | Skipped: " + report.skippedCount());
        if (report.backupId() != null) {
            lines.add("Pre-apply Backup ID: " + report.backupId());
        }
        if (report.resourceReloadTriggered()) {
            lines.add("Resource Reload: " + (report.resourceReloadSucceeded() ? "Completed" : "Failed"));
        }
        if (report.displayReinitTriggered()) {
            lines.add("~ Display/Fullscreen state changed. Use 'Restore Pre-Apply Backup' below if needed.");
        }
        if (report.restartRequired()) {
            lines.add("~ Some settings require a Minecraft client restart to fully take effect.");
        }
        if (!report.appliedResourcePacks().isEmpty()) {
            lines.add("Applied Resource Packs (" + report.appliedResourcePacks().size() + "): "
                    + String.join(", ", report.appliedResourcePacks()));
        }
        if (!report.skippedResourcePacks().isEmpty()) {
            lines.add("~ Skipped Missing Packs: " + String.join(", ", report.skippedResourcePacks()));
        }
        if (report.rollbackAttempted()) {
            lines.add("Rollback Notes:");
            for (String n : report.rollbackNotes()) {
                lines.add("  - " + n);
            }
        }
        if (!report.failedItems().isEmpty()) {
            lines.add("! Failed Items:");
            for (String f : report.failedItems()) {
                for (String w : UiHelpers.wrapText(textRenderer, "  ! " + f, boxW - 24)) {
                    lines.add(w);
                }
            }
        }
        if (!report.skippedReasons().isEmpty()) {
            lines.add("~ Skipped / Unsupported Items:");
            for (String s : report.skippedReasons()) {
                for (String w : UiHelpers.wrapText(textRenderer, "  ~ " + s, boxW - 24)) {
                    lines.add(w);
                }
            }
        }
        return lines;
    }

    @Override
    protected boolean onMouseScrolled(double mouseX, double mouseY, double h, double v) {
        if (mouseX >= boxX && mouseX <= boxX + boxW && mouseY >= boxY && mouseY <= boxY + boxH) {
            scrollOffset -= v * 16;
            return true;
        }
        return false;
    }

    @Override
    public void close() {
        if (client != null) {
            client.setScreen(parent);
        }
    }
}
