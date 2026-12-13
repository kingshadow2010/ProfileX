package com.profilex.mc.ui;

import com.profilex.core.storage.ImportExportService;
import com.profilex.mc.ProfileXModServices;
import com.profilex.mc.compat.CompatScreen;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Validated profile import workflow scanning config/profilex/imports-temp and exports,
 * inspecting archives/JSON safely, showing compatibility reports, and resolving UUID/name collisions.
 */
public final class ImportScreen extends CompatScreen {
    private final Screen parent;
    private final List<Path> candidateFiles = new ArrayList<>();
    private int selectedIdx = -1;
    private ImportExportService.ImportPreview activePreview;
    private String errorMessage = "";
    private double scrollOffset = 0;

    private ButtonWidget importNewBtn;
    private ButtonWidget replaceBtn;

    private int leftX, leftY, leftW, leftH;
    private int rightX, rightY, rightW, rightH;

    public ImportScreen(Screen parent) {
        super(Text.translatable("profilex.button.import"));
        this.parent = parent;
        scanFiles();
    }

    private void scanFiles() {
        candidateFiles.clear();
        ProfileXModServices svc = ProfileXModServices.get();
        scanDir(svc.paths().importsTempDir());
        scanDir(svc.paths().exportsDir());
        if (!candidateFiles.isEmpty()) {
            selectedIdx = 0;
            inspectSelected();
        } else {
            selectedIdx = -1;
            activePreview = null;
        }
    }

    private void scanDir(Path dir) {
        if (!Files.isDirectory(dir)) return;
        try (Stream<Path> list = Files.list(dir)) {
            list.filter(Files::isRegularFile)
                    .filter(p -> {
                        String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
                        return n.endsWith(".json") || n.endsWith(".zip");
                    })
                    .sorted()
                    .forEach(candidateFiles::add);
        } catch (Exception ignored) {}
    }

    private void inspectSelected() {
        activePreview = null;
        errorMessage = "";
        if (selectedIdx < 0 || selectedIdx >= candidateFiles.size()) {
            updateActionButtons();
            return;
        }
        ProfileXModServices svc = ProfileXModServices.get();
        try {
            activePreview = svc.importExportService().inspectImport(
                    candidateFiles.get(selectedIdx),
                    svc.repository(),
                    svc.bridge().settingRegistry(),
                    svc.bridge().adapterRegistry()
            );
        } catch (Exception e) {
            errorMessage = e.getMessage();
        }
        updateActionButtons();
    }

    @Override
    protected void init() {
        int margin = 10;
        leftX = margin;
        leftY = 38;
        leftW = Math.max(150, (int) ((width - margin * 3) * 0.44));
        leftH = Math.max(90, height - 76);

        rightX = leftX + leftW + margin;
        rightY = 38;
        rightW = Math.max(150, width - rightX - margin);
        rightH = leftH;

        addDrawableChild(ButtonWidget.builder(Text.literal("Open Imports Folder"), b -> {
                    boolean ok = UiHelpers.openFolderSafely(ProfileXModServices.get().paths().importsTempDir());
                    if (!ok) {
                        errorMessage = "Desktop folder opening unavailable; place files in config/profilex/imports-temp/";
                    }
                })
                .dimensions(margin, height - 28, 130, 20)
                .build());

        addDrawableChild(ButtonWidget.builder(Text.literal("Refresh"), b -> {
                    scanFiles();
                    updateActionButtons();
                })
                .dimensions(margin + 135, height - 28, 64, 20)
                .build());

        importNewBtn = addDrawableChild(ButtonWidget.builder(Text.literal("Import as New"), b -> commit(ImportExportService.CollisionResolution.IMPORT_AS_NEW))
                .dimensions(rightX, height - 28, 100, 20)
                .build());

        replaceBtn = addDrawableChild(ButtonWidget.builder(Text.literal("Replace Existing"), b -> commit(ImportExportService.CollisionResolution.REPLACE_EXISTING))
                .dimensions(rightX + 105, height - 28, 110, 20)
                .build());

        addDrawableChild(ButtonWidget.builder(Text.translatable("profilex.button.cancel"), b -> close())
                .dimensions(width - margin - 70, height - 28, 70, 20)
                .build());

        updateActionButtons();
    }

    private void updateActionButtons() {
        if (importNewBtn != null) {
            importNewBtn.active = activePreview != null;
        }
        if (replaceBtn != null) {
            replaceBtn.active = activePreview != null && activePreview.duplicateUuid();
        }
    }

    private void commit(ImportExportService.CollisionResolution resolution) {
        if (activePreview == null) return;
        ProfileXModServices svc = ProfileXModServices.get();
        try {
            svc.importExportService().commitImport(activePreview, resolution, svc.repository());
            if (client != null) {
                client.setScreen(parent);
            }
        } catch (Exception e) {
            errorMessage = "Import failed: " + e.getMessage();
        }
    }

    @Override
    protected void renderBackdrop(DrawContext ctx, int mouseX, int mouseY, float delta) {
        UiHelpers.drawPanel(ctx, leftX, leftY, leftW, leftH, UiHelpers.BG_PANEL, UiHelpers.BORDER_SUBTLE);
        UiHelpers.drawPanel(ctx, rightX, rightY, rightW, rightH, UiHelpers.BG_PANEL, UiHelpers.BORDER_SUBTLE);
    }

    @Override
    protected void renderForeground(DrawContext ctx, int mouseX, int mouseY, float delta) {
        ctx.drawTextWithShadow(textRenderer, "Import Profile (.profilex.json / .profilex.zip)", 10, 10, UiHelpers.TEXT_PRIMARY);
        ctx.drawTextWithShadow(textRenderer, "Place files in config/profilex/imports-temp/ or exports/", 10, 23, UiHelpers.TEXT_MUTED);

        int viewTop = leftY + 6;
        int viewBottom = leftY + leftH - 6;
        int viewH = viewBottom - viewTop;
        int rowH = 22;
        int totalH = Math.max(1, candidateFiles.size()) * rowH;
        scrollOffset = Math.max(0, Math.min(scrollOffset, Math.max(0, totalH - viewH)));

        ctx.enableScissor(leftX + 4, viewTop, leftX + leftW - 10, viewBottom);
        if (candidateFiles.isEmpty()) {
            ctx.drawTextWithShadow(textRenderer, "No .json/.zip files found.", leftX + 8, viewTop + 8, UiHelpers.TEXT_SECONDARY);
        } else {
            int y = viewTop - (int) scrollOffset;
            for (int i = 0; i < candidateFiles.size(); i++) {
                Path p = candidateFiles.get(i);
                if (y + rowH >= viewTop && y <= viewBottom) {
                    boolean sel = i == selectedIdx;
                    UiHelpers.drawPanel(ctx, leftX + 6, y, leftW - 14, rowH - 2,
                            sel ? UiHelpers.BG_ROW_SELECTED : UiHelpers.BG_ROW,
                            sel ? UiHelpers.BORDER_ACTIVE : UiHelpers.BORDER_SUBTLE);
                    String label = p.getParent().getFileName() + "/" + p.getFileName();
                    ctx.drawTextWithShadow(textRenderer, UiHelpers.truncate(textRenderer, label, leftW - 22), leftX + 10, y + 6, UiHelpers.TEXT_PRIMARY);
                }
                y += rowH;
            }
        }
        ctx.disableScissor();
        UiHelpers.drawScrollbar(ctx, leftX + leftW - 6, viewTop, viewH, totalH, scrollOffset);

        int ry = rightY + 10;
        if (!errorMessage.isBlank()) {
            for (String w : UiHelpers.wrapText(textRenderer, "Validation Error: " + errorMessage, rightW - 20)) {
                ctx.drawTextWithShadow(textRenderer, w, rightX + 10, ry, UiHelpers.STATUS_ERR);
                ry += 12;
            }
        } else if (activePreview != null) {
            var p = activePreview.parsedProfile();
            var r = activePreview.report();
            ctx.drawTextWithShadow(textRenderer, UiHelpers.truncate(textRenderer, "Name: " + p.name(), rightW - 20), rightX + 10, ry, UiHelpers.ACCENT);
            ry += 13;
            ctx.drawTextWithShadow(textRenderer, "MC Version: " + p.minecraftVersion() + " | Schema v" + p.schemaVersion(), rightX + 10, ry, UiHelpers.TEXT_SECONDARY);
            ry += 13;
            ctx.drawTextWithShadow(textRenderer, "Compatible settings: " + r.compatibleSettingsCount(), rightX + 10, ry, UiHelpers.STATUS_OK);
            ry += 13;
            ctx.drawTextWithShadow(textRenderer, "Unsupported settings: " + r.unsupportedSettings().size(), rightX + 10, ry, r.unsupportedSettings().isEmpty() ? UiHelpers.TEXT_SECONDARY : UiHelpers.STATUS_WARN);
            ry += 13;
            ctx.drawTextWithShadow(textRenderer, "Unavailable adapters: " + r.unavailableAdapters().size(), rightX + 10, ry, r.unavailableAdapters().isEmpty() ? UiHelpers.TEXT_SECONDARY : UiHelpers.STATUS_WARN);
            ry += 13;
            ctx.drawTextWithShadow(textRenderer, "Preserved unknown fields: " + r.preservedUnknownFieldsCount(), rightX + 10, ry, UiHelpers.TEXT_SECONDARY);
            ry += 15;
            if (activePreview.duplicateUuid()) {
                ctx.drawTextWithShadow(textRenderer, "! UUID already exists locally (choose Import as New or Replace)", rightX + 10, ry, UiHelpers.STATUS_WARN);
                ry += 13;
            } else if (activePreview.duplicateName()) {
                ctx.drawTextWithShadow(textRenderer, "~ A profile with this name exists; importing creates a new UUID.", rightX + 10, ry, UiHelpers.STATUS_INFO);
                ry += 13;
            }
            for (String note : r.migrationNotes()) {
                if (ry > rightY + rightH - 14) break;
                ctx.drawTextWithShadow(textRenderer, UiHelpers.truncate(textRenderer, "* " + note, rightW - 20), rightX + 10, ry, UiHelpers.TEXT_MUTED);
                ry += 12;
            }
        }
    }

    @Override
    protected boolean onMouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && mouseX >= leftX && mouseX <= leftX + leftW && mouseY >= leftY && mouseY <= leftY + leftH) {
            int idx = (int) ((mouseY - (leftY + 6) + scrollOffset) / 22);
            if (idx >= 0 && idx < candidateFiles.size()) {
                selectedIdx = idx;
                inspectSelected();
                return true;
            }
        }
        return false;
    }

    @Override
    protected boolean onMouseScrolled(double mouseX, double mouseY, double h, double v) {
        if (mouseX >= leftX && mouseX <= leftX + leftW && mouseY >= leftY && mouseY <= leftY + leftH) {
            scrollOffset -= v * 20;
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
