package com.profilex.mc.ui;

import com.profilex.core.backup.BackupManager;
import com.profilex.mc.ProfileXModServices;
import com.profilex.mc.compat.CompatScreen;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

import java.util.List;
import java.util.Set;

/**
 * Backup management and recovery screen.
 * Verifies SHA-256 backup integrity and protects the last valid backup from deletion.
 */
public final class BackupsScreen extends CompatScreen {
    private final Screen parent;
    private List<BackupManager.BackupSummary> backups = List.of();
    private int selectedIdx = -1;
    private double scrollOffset = 0;
    private String feedbackMessage = "";

    private ButtonWidget restoreBtn;
    private ButtonWidget deleteBtn;
    private int listX, listY, listW, listH;

    public BackupsScreen(Screen parent) {
        super(Text.translatable("profilex.button.backups"));
        this.parent = parent;
        reloadBackups();
    }

    private void reloadBackups() {
        try {
            backups = ProfileXModServices.get().backupManager().listBackups();
            if (selectedIdx >= backups.size()) {
                selectedIdx = backups.isEmpty() ? -1 : 0;
            } else if (selectedIdx < 0 && !backups.isEmpty()) {
                selectedIdx = 0;
            }
        } catch (Exception e) {
            backups = List.of();
            feedbackMessage = "Failed to load backups: " + e.getMessage();
        }
    }

    @Override
    protected void init() {
        int margin = 12;
        listX = margin;
        listY = 36;
        listW = width - margin * 2;
        listH = Math.max(80, height - 78);

        addDrawableChild(ButtonWidget.builder(
                        Text.literal("Create Manual Backup Now"),
                        b -> createManualBackup())
                .dimensions(margin, height - 30, 155, 20)
                .build());

        restoreBtn = addDrawableChild(ButtonWidget.builder(
                        Text.literal("Restore"),
                        b -> restoreSelected())
                .dimensions(margin + 162, height - 30, 75, 20)
                .build());

        deleteBtn = addDrawableChild(ButtonWidget.builder(
                        Text.literal("Delete"),
                        b -> deleteSelected())
                .dimensions(margin + 242, height - 30, 68, 20)
                .build());

        addDrawableChild(ButtonWidget.builder(Text.translatable("profilex.button.done"), b -> close())
                .dimensions(width - margin - 76, height - 30, 76, 20)
                .build());

        updateButtons();
    }

    private void updateButtons() {
        BackupManager.BackupSummary sel = (selectedIdx >= 0 && selectedIdx < backups.size()) ? backups.get(selectedIdx) : null;
        if (restoreBtn != null) {
            restoreBtn.active = sel != null && sel.intact();
        }
        if (deleteBtn != null) {
            long intactCount = backups.stream().filter(BackupManager.BackupSummary::intact).count();
            boolean isOnlyValid = sel != null && sel.intact() && intactCount <= 1;
            deleteBtn.active = sel != null && !isOnlyValid;
            deleteBtn.setTooltip(isOnlyValid
                    ? Tooltip.of(Text.literal("Cannot delete the only verified backup"))
                    : null);
        }
    }

    private void createManualBackup() {
        ProfileXModServices svc = ProfileXModServices.get();
        try {
            var snap = svc.bridge().captureCurrentSnapshot();
            svc.backupManager().createBackup(
                    snap, "manual", Set.of(com.profilex.core.profile.SettingCategory.values()),
                    null, null, svc.modSettings().maxBackups());
            reloadBackups();
            selectedIdx = 0;
            updateButtons();
            feedbackMessage = "Manual backup created and verified.";
        } catch (Exception e) {
            feedbackMessage = "Backup creation failed: " + e.getMessage();
        }
    }

    private void restoreSelected() {
        if (selectedIdx < 0 || selectedIdx >= backups.size() || client == null) return;
        BackupManager.BackupSummary sel = backups.get(selectedIdx);
        client.setScreen(new ConfirmDialogScreen(
                this,
                "Restore Backup?",
                List.of("Restore settings from backup '" + sel.manifest().reason() + "' ("
                        + UiHelpers.formatTimestamp(sel.manifest().timestamp()) + ")?"),
                "Restore Backup",
                "Cancel",
                () -> ProfileXModServices.get().applyEngine().restoreBackup(sel.manifest().backupId())
                        .whenComplete((report, err) -> {
                            if (client != null) {
                                client.execute(() -> {
                                    if (err != null) {
                                        feedbackMessage = "Restore failed: " + err.getMessage();
                                    } else {
                                        client.setScreen(new ApplyReportScreen(parent, report));
                                    }
                                });
                            }
                        }),
                null
        ));
    }

    private void deleteSelected() {
        if (selectedIdx < 0 || selectedIdx >= backups.size()) return;
        BackupManager.BackupSummary sel = backups.get(selectedIdx);
        try {
            boolean removed = ProfileXModServices.get().backupManager().deleteBackup(sel.manifest().backupId());
            if (!removed) {
                feedbackMessage = "Cannot delete the only valid backup.";
            } else {
                feedbackMessage = "Backup deleted.";
            }
            reloadBackups();
            updateButtons();
        } catch (Exception e) {
            feedbackMessage = "Delete failed: " + e.getMessage();
        }
    }

    @Override
    protected void renderBackdrop(DrawContext ctx, int mouseX, int mouseY, float delta) {
        UiHelpers.drawPanel(ctx, listX, listY, listW, listH, UiHelpers.BG_PANEL, UiHelpers.BORDER_SUBTLE);
    }

    @Override
    protected void renderForeground(DrawContext ctx, int mouseX, int mouseY, float delta) {
        ctx.drawTextWithShadow(textRenderer, "Backups & Recovery (" + backups.size() + ")", 12, 10, UiHelpers.TEXT_PRIMARY);
        ctx.drawTextWithShadow(textRenderer, UiHelpers.truncate(textRenderer, feedbackMessage, width - 24), 12, 23, UiHelpers.STATUS_INFO);

        int viewTop = listY + 6;
        int viewBottom = listY + listH - 6;
        int viewH = viewBottom - viewTop;
        int rowH = 30;
        int totalH = Math.max(1, backups.size()) * rowH;
        double maxScroll = Math.max(0, totalH - viewH);
        scrollOffset = Math.max(0, Math.min(scrollOffset, maxScroll));

        ctx.enableScissor(listX + 4, viewTop, listX + listW - 10, viewBottom);
        if (backups.isEmpty()) {
            ctx.drawTextWithShadow(textRenderer, "No backups stored yet. Backups are created automatically before applying a profile.", listX + 10, viewTop + 8, UiHelpers.TEXT_SECONDARY);
        } else {
            int y = viewTop - (int) scrollOffset;
            for (int i = 0; i < backups.size(); i++) {
                BackupManager.BackupSummary b = backups.get(i);
                if (y + rowH >= viewTop && y <= viewBottom) {
                    boolean sel = i == selectedIdx;
                    int bg = sel ? UiHelpers.BG_ROW_SELECTED : UiHelpers.BG_ROW;
                    UiHelpers.drawPanel(ctx, listX + 6, y, listW - 16, rowH - 2, bg, sel ? UiHelpers.BORDER_ACTIVE : UiHelpers.BORDER_SUBTLE);
                    String title = UiHelpers.formatTimestamp(b.manifest().timestamp()) + "  |  " + b.manifest().reason()
                            + " (MC " + b.manifest().minecraftVersion() + ")";
                    ctx.drawTextWithShadow(textRenderer, UiHelpers.truncate(textRenderer, title, listW - 95), listX + 10, y + 4, UiHelpers.TEXT_PRIMARY);
                    ctx.drawTextWithShadow(textRenderer, UiHelpers.truncate(textRenderer, b.integrityMessage(), listW - 95), listX + 10, y + 16, b.intact() ? UiHelpers.TEXT_SECONDARY : UiHelpers.STATUS_ERR);
                    String badge = b.intact() ? "VERIFIED" : "CORRUPT";
                    int bw = textRenderer.getWidth(badge) + 8;
                    UiHelpers.drawBadge(ctx, textRenderer, badge, listX + listW - bw - 14, y + 6, 0xCC111827, b.intact() ? UiHelpers.STATUS_OK : UiHelpers.STATUS_ERR);
                }
                y += rowH;
            }
        }
        ctx.disableScissor();
        UiHelpers.drawScrollbar(ctx, listX + listW - 6, viewTop, viewH, totalH, scrollOffset);
    }

    @Override
    protected boolean onMouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && mouseX >= listX && mouseX <= listX + listW && mouseY >= listY && mouseY <= listY + listH) {
            int viewTop = listY + 6;
            int idx = (int) ((mouseY - viewTop + scrollOffset) / 30);
            if (idx >= 0 && idx < backups.size()) {
                selectedIdx = idx;
                updateButtons();
                return true;
            }
        }
        return false;
    }

    @Override
    protected boolean onMouseScrolled(double mouseX, double mouseY, double h, double v) {
        if (mouseX >= listX && mouseX <= listX + listW && mouseY >= listY && mouseY <= listY + listH) {
            scrollOffset -= v * 24;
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
