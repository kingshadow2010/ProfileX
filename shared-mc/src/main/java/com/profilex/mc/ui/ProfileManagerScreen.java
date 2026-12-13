package com.profilex.mc.ui;

import com.profilex.core.apply.ProfileComparator;
import com.profilex.core.backup.BackupManager;
import com.profilex.core.capture.SettingRegistry;
import com.profilex.core.capture.SettingsSnapshot;
import com.profilex.core.integration.ThirdPartyAdapter;
import com.profilex.core.profile.Profile;
import com.profilex.core.profile.SettingCategory;
import com.profilex.core.storage.ModSettings;
import com.profilex.core.storage.ProfileMigrator;
import com.profilex.core.storage.ProfileRepository;
import com.profilex.mc.ProfileXModServices;
import com.profilex.mc.compat.CompatScreen;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Main ProfileX management screen opened from Minecraft Options or Mod Menu.
 */
public final class ProfileManagerScreen extends CompatScreen {
    private static final int KEY_UP = 265;
    private static final int KEY_DOWN = 264;
    private static final int KEY_ENTER = 257;

    private final Screen parent;

    private TextFieldWidget searchField;
    private String searchQuery = "";
    private boolean favoritesOnly = false;
    private boolean recentOnly = false;
    private String categoryFilter = "All";
    private ProfileRepository.SortOrder sortOrder = ProfileRepository.SortOrder.FAVORITES_FIRST;

    private List<Profile> visibleProfiles = List.of();
    private UUID selectedProfileId = null;
    private double scrollOffset = 0;
    private long lastClickMs = 0;
    private UUID lastClickId = null;

    private ProfileComparator.LiveMatchReport activeMatchReport =
            new ProfileComparator.LiveMatchReport(ProfileComparator.ActiveMatchState.NONE, List.of(), false);
    private Profile activeProfile = null;
    private SettingsSnapshot liveSnapshot = null;

    private String statusBanner = "";
    private int statusBannerColor = UiHelpers.STATUS_INFO;

    private ButtonWidget applyBtn, editBtn, updateBtn, dupBtn, cmpBtn, exportBtn, delBtn, favBtn;
    private ButtonWidget restorePrevBtn;

    private int listX, listY, listW, listH;
    private int rightX, rightY, rightW, rightH;
    private int topOffset = 58;

    public ProfileManagerScreen(Screen parent) {
        super(Text.translatable("profilex.title"));
        this.parent = parent;
    }

    private void refreshState() {
        ProfileXModServices svc = ProfileXModServices.get();
        svc.reloadModSettings();
        this.liveSnapshot = svc.bridge().captureCurrentSnapshot();

        visibleProfiles = svc.repository().query(searchQuery, favoritesOnly, categoryFilter, recentOnly, sortOrder);
        if (selectedProfileId == null || visibleProfiles.stream().noneMatch(p -> p.id().equals(selectedProfileId))) {
            selectedProfileId = visibleProfiles.isEmpty() ? null : visibleProfiles.get(0).id();
        }

        UUID activeId = svc.modSettings().lastAppliedProfileId();
        activeProfile = activeId == null ? null : svc.repository().findById(activeId).orElse(null);
        activeMatchReport = ProfileComparator.checkActiveProfileMatch(
                activeProfile, liveSnapshot, svc.bridge().settingRegistry());

        if (statusBanner.isBlank() && !svc.startupWarnings().isEmpty()) {
            statusBanner = svc.startupWarnings().get(0);
            statusBannerColor = UiHelpers.STATUS_WARN;
        }
    }

    @Override
    protected void init() {
        refreshState();

        int margin = 8;
        boolean hasRecovery = ProfileXModServices.get().pendingInterruptedTransaction().isPresent();
        topOffset = hasRecovery ? 76 : 56;

        // Top filter & search row
        int searchW = Math.max(90, Math.min(180, (width - margin * 2) / 3));
        searchField = new TextFieldWidget(textRenderer, margin, 32, searchW, 18, Text.literal("Search"));
        searchField.setPlaceholder(Text.literal("Search name, tag..."));
        searchField.setText(searchQuery);
        searchField.setChangedListener(s -> {
            searchQuery = s;
            scrollOffset = 0;
            refreshListOnly();
        });
        addDrawableChild(searchField);

        int fx = margin + searchW + 4;
        int remainW = Math.max(120, width - fx - margin);
        int fBtnW = Math.max(54, (remainW - 8) / 3);

        addDrawableChild(ButtonWidget.builder(Text.literal(filterLabel()), b -> {
                    if (!favoritesOnly && !recentOnly) {
                        favoritesOnly = true;
                    } else if (favoritesOnly) {
                        favoritesOnly = false;
                        recentOnly = true;
                    } else {
                        recentOnly = false;
                    }
                    b.setMessage(Text.literal(filterLabel()));
                    scrollOffset = 0;
                    refreshListOnly();
                })
                .dimensions(fx, 32, fBtnW, 18)
                .build());

        addDrawableChild(ButtonWidget.builder(Text.literal("Cat: " + categoryFilter), b -> {
                    List<String> cats = new ArrayList<>();
                    cats.add("All");
                    cats.addAll(ProfileXModServices.get().repository().listDistinctCategories());
                    int idx = cats.indexOf(categoryFilter);
                    categoryFilter = cats.get((idx + 1) % cats.size());
                    b.setMessage(Text.literal("Cat: " + UiHelpers.truncate(textRenderer, categoryFilter, fBtnW - 22)));
                    scrollOffset = 0;
                    refreshListOnly();
                })
                .dimensions(fx + fBtnW + 4, 32, fBtnW, 18)
                .build());

        addDrawableChild(ButtonWidget.builder(Text.literal("Sort: " + sortLabel()), b -> {
                    ProfileRepository.SortOrder[] vals = ProfileRepository.SortOrder.values();
                    sortOrder = vals[(sortOrder.ordinal() + 1) % vals.length];
                    b.setMessage(Text.literal("Sort: " + sortLabel()));
                    refreshListOnly();
                })
                .dimensions(fx + (fBtnW + 4) * 2, 32, fBtnW, 18)
                .build());

        if (hasRecovery) {
            BackupManager.PendingTransaction tx = ProfileXModServices.get().pendingInterruptedTransaction().get();
            addDrawableChild(ButtonWidget.builder(Text.literal("Recover Backup"), b -> recoverInterrupted(tx))
                    .dimensions(width - margin - 166, 53, 98, 18)
                    .build());
            addDrawableChild(ButtonWidget.builder(Text.literal("Dismiss"), b -> {
                        ProfileXModServices.get().clearPendingTransactionNotice();
                        clearAndInit();
                    })
                    .dimensions(width - margin - 64, 53, 64, 18)
                    .build());
        }

        // Split panels
        int bottomReserve = 52;
        listX = margin;
        listY = topOffset;
        listW = Math.max(130, (int) ((width - margin * 3) * 0.43));
        listH = Math.max(70, height - listY - bottomReserve);

        rightX = listX + listW + margin;
        rightY = topOffset;
        rightW = Math.max(150, width - rightX - margin);
        rightH = listH;

        // Right-panel selected profile actions (2 neat rows at bottom of right panel)
        int actW3 = (rightW - 18) / 3;
        int actW4 = (rightW - 21) / 4;
        int row1Y = rightY + rightH - 44;
        int row2Y = rightY + rightH - 22;

        applyBtn = addDrawableChild(ButtonWidget.builder(Text.translatable("profilex.button.apply"), b -> openApplyPreview())
                .dimensions(rightX + 6, row1Y, actW3, 18)
                .tooltip(Tooltip.of(Text.literal("Preview changes and apply selected categories")))
                .build());

        editBtn = addDrawableChild(ButtonWidget.builder(Text.translatable("profilex.button.edit"), b -> openEditor())
                .dimensions(rightX + 9 + actW3, row1Y, actW3, 18)
                .build());

        favBtn = addDrawableChild(ButtonWidget.builder(Text.literal("★ Fav"), b -> toggleFavorite())
                .dimensions(rightX + 12 + actW3 * 2, row1Y, actW3, 18)
                .build());

        updateBtn = addDrawableChild(ButtonWidget.builder(Text.literal("Capture"), b -> updateFromCurrent())
                .dimensions(rightX + 6, row2Y, actW4, 18)
                .tooltip(Tooltip.of(Text.literal("Update this profile from current live game settings")))
                .build());

        dupBtn = addDrawableChild(ButtonWidget.builder(Text.literal("Copy"), b -> duplicateSelected())
                .dimensions(rightX + 9 + actW4, row2Y, actW4, 18)
                .build());

        exportBtn = addDrawableChild(ButtonWidget.builder(Text.literal("Export"), b -> exportSelected())
                .dimensions(rightX + 12 + actW4 * 2, row2Y, actW4, 18)
                .tooltip(Tooltip.of(Text.literal("Export .profilex.zip and .profilex.json to config/profilex/exports/")))
                .build());

        delBtn = addDrawableChild(ButtonWidget.builder(Text.literal("Delete"), b -> deleteSelected())
                .dimensions(rightX + 15 + actW4 * 3, row2Y, actW4, 18)
                .build());

        // Bottom toolbar (7 actions laid out cleanly across available width)
        int barY = height - 26;
        int totalBarW = width - margin * 2;
        int doneW = 54;
        int availBar = totalBarW - doneW - 6;
        int bW = Math.max(40, (availBar - 30) / 7);
        int bx = margin;

        addDrawableChild(ButtonWidget.builder(Text.literal("Save Current"), b -> saveCurrentAsNew())
                .dimensions(bx, barY, bW + 10, 20)
                .tooltip(Tooltip.of(Text.translatable("profilex.button.save_current")))
                .build());
        bx += bW + 13;

        addDrawableChild(ButtonWidget.builder(Text.literal("New"), b -> createBlankProfile())
                .dimensions(bx, barY, Math.max(36, bW - 10), 20)
                .tooltip(Tooltip.of(Text.translatable("profilex.button.new_blank")))
                .build());
        bx += Math.max(36, bW - 10) + 3;

        addDrawableChild(ButtonWidget.builder(Text.literal("Templates"), b -> {
                    if (client != null) client.setScreen(new TemplatePickerScreen(this));
                })
                .dimensions(bx, barY, bW + 2, 20)
                .build());
        bx += bW + 5;

        cmpBtn = addDrawableChild(ButtonWidget.builder(Text.literal("Compare"), b -> {
                    if (client != null) client.setScreen(new CompareProfilesScreen(this, selectedProfile()));
                })
                .dimensions(bx, barY, bW, 20)
                .build());
        bx += bW + 3;

        addDrawableChild(ButtonWidget.builder(Text.literal("Import"), b -> {
                    if (client != null) client.setScreen(new ImportScreen(this));
                })
                .dimensions(bx, barY, bW - 4, 20)
                .build());
        bx += bW - 1;

        addDrawableChild(ButtonWidget.builder(Text.literal("Backups"), b -> {
                    if (client != null) client.setScreen(new BackupsScreen(this));
                })
                .dimensions(bx, barY, bW, 20)
                .build());
        bx += bW + 3;

        restorePrevBtn = addDrawableChild(ButtonWidget.builder(Text.literal("Undo Apply"), b -> restorePreviousBackup())
                .dimensions(bx, barY, Math.max(44, width - margin - doneW - 3 - bx), 20)
                .tooltip(Tooltip.of(Text.literal("Restore settings from the backup created before the last profile apply")))
                .build());

        addDrawableChild(ButtonWidget.builder(Text.translatable("profilex.button.done"), b -> close())
                .dimensions(width - margin - doneW, barY, doneW, 20)
                .build());

        updateActionStates();
    }

    private void refreshListOnly() {
        ProfileXModServices svc = ProfileXModServices.get();
        visibleProfiles = svc.repository().query(searchQuery, favoritesOnly, categoryFilter, recentOnly, sortOrder);
        if (selectedProfileId == null || visibleProfiles.stream().noneMatch(p -> p.id().equals(selectedProfileId))) {
            selectedProfileId = visibleProfiles.isEmpty() ? null : visibleProfiles.get(0).id();
        }
        updateActionStates();
    }

    private void updateActionStates() {
        Profile sel = selectedProfile();
        boolean hasSel = sel != null;
        if (applyBtn != null) applyBtn.active = hasSel;
        if (editBtn != null) editBtn.active = hasSel;
        if (favBtn != null) {
            favBtn.active = hasSel;
            favBtn.setMessage(Text.literal(hasSel && sel.favorite() ? "★ Unfav" : "☆ Fav"));
        }
        if (updateBtn != null) updateBtn.active = hasSel;
        if (dupBtn != null) dupBtn.active = hasSel;
        if (exportBtn != null) exportBtn.active = hasSel;
        if (delBtn != null) delBtn.active = hasSel;
        if (cmpBtn != null) cmpBtn.active = ProfileXModServices.get().repository().listAll().size() >= 1;
        if (restorePrevBtn != null) {
            String lastBk = ProfileXModServices.get().modSettings().lastBackupId();
            restorePrevBtn.active = lastBk != null && !lastBk.isBlank();
        }
    }

    private Profile selectedProfile() {
        if (selectedProfileId == null) return null;
        return visibleProfiles.stream().filter(p -> p.id().equals(selectedProfileId)).findFirst().orElse(null);
    }

    private void saveCurrentAsNew() {
        ProfileXModServices svc = ProfileXModServices.get();
        EnumSet<SettingCategory> cats = EnumSet.of(
                SettingCategory.CONTROLS,
                SettingCategory.VIDEO,
                SettingCategory.GAMEPLAY,
                SettingCategory.AUDIO,
                SettingCategory.ACCESSIBILITY,
                SettingCategory.RESOURCE_PACKS
        );
        if (!svc.bridge().adapterRegistry().available().isEmpty()) {
            cats.add(SettingCategory.THIRD_PARTY);
        }
        SettingsSnapshot snap = svc.bridge().captureCategories(cats);
        Profile draft = Profile.builder()
                .name("My Profile " + (svc.repository().listAll().size() + 1))
                .description("Captured from Minecraft " + svc.bridge().minecraftVersion())
                .minecraftVersion(svc.bridge().minecraftVersion())
                .modLoader(svc.bridge().modLoaderDescription())
                .includedCategories(cats)
                .settings(snap.settings())
                .resourcePacks(snap.resourcePacks())
                .adapterPayloads(snap.adapterPayloads())
                .build();
        if (client != null) {
            client.setScreen(new ProfileEditorScreen(this, draft, true));
        }
    }

    private void createBlankProfile() {
        ProfileXModServices svc = ProfileXModServices.get();
        Profile blank = Profile.builder()
                .name("New Profile " + (svc.repository().listAll().size() + 1))
                .minecraftVersion(svc.bridge().minecraftVersion())
                .modLoader(svc.bridge().modLoaderDescription())
                .includeCategory(SettingCategory.VIDEO)
                .build();
        if (client != null) {
            client.setScreen(new ProfileEditorScreen(this, blank, true));
        }
    }

    private void openApplyPreview() {
        Profile sel = selectedProfile();
        if (sel != null && client != null) {
            client.setScreen(new ApplyPreviewScreen(this, sel));
        }
    }

    private void openEditor() {
        Profile sel = selectedProfile();
        if (sel != null && client != null) {
            client.setScreen(new ProfileEditorScreen(this, sel, false));
        }
    }

    private void toggleFavorite() {
        Profile sel = selectedProfile();
        if (sel == null) return;
        try {
            ProfileXModServices.get().repository().toggleFavorite(sel.id());
            refreshListOnly();
        } catch (Exception e) {
            setStatus("Failed to update favorite: " + e.getMessage(), UiHelpers.STATUS_ERR);
        }
    }

    private void updateFromCurrent() {
        Profile sel = selectedProfile();
        if (sel == null || client == null) return;
        client.setScreen(new ConfirmDialogScreen(
                this,
                "Update Profile from Current Settings?",
                List.of("Overwrite captured settings in '" + sel.name() + "' with your current live game settings?"),
                "Update Profile",
                "Cancel",
                () -> {
                    ProfileXModServices svc = ProfileXModServices.get();
                    SettingsSnapshot snap = svc.bridge().captureCategories(sel.includedCategories());
                    sel.replaceSettings(snap.settings());
                    if (sel.includedCategories().contains(SettingCategory.RESOURCE_PACKS)) {
                        sel.setResourcePacks(snap.resourcePacks());
                    }
                    sel.setMinecraftVersion(svc.bridge().minecraftVersion());
                    try {
                        svc.repository().save(sel);
                        setStatus("Updated '" + sel.name() + "' from current settings.", UiHelpers.STATUS_OK);
                    } catch (Exception e) {
                        setStatus("Save failed: " + e.getMessage(), UiHelpers.STATUS_ERR);
                    }
                },
                null
        ));
    }

    private void duplicateSelected() {
        Profile sel = selectedProfile();
        if (sel == null) return;
        try {
            Profile copy = ProfileXModServices.get().repository().duplicate(sel.id(), sel.name() + " (Copy)");
            selectedProfileId = copy.id();
            refreshListOnly();
            setStatus("Duplicated as '" + copy.name() + "'.", UiHelpers.STATUS_OK);
        } catch (Exception e) {
            setStatus("Duplicate failed: " + e.getMessage(), UiHelpers.STATUS_ERR);
        }
    }

    private void exportSelected() {
        Profile sel = selectedProfile();
        if (sel == null) return;
        ProfileXModServices svc = ProfileXModServices.get();
        svc.ioExecutor().execute(() -> {
            try {
                Path zipDest = svc.importExportService().defaultExportPath(sel, true);
                svc.importExportService().exportArchive(sel, zipDest);
                Path jsonDest = svc.importExportService().defaultExportPath(sel, false);
                svc.importExportService().exportJson(sel, jsonDest);
                if (client != null) {
                    client.execute(() -> setStatus("Exported to config/profilex/exports/" + zipDest.getFileName(), UiHelpers.STATUS_OK));
                }
            } catch (Exception e) {
                if (client != null) {
                    client.execute(() -> setStatus("Export failed: " + e.getMessage(), UiHelpers.STATUS_ERR));
                }
            }
        });
    }

    private void deleteSelected() {
        Profile sel = selectedProfile();
        if (sel == null || client == null) return;
        client.setScreen(new ConfirmDialogScreen(
                this,
                "Delete Profile?",
                List.of("Permanently delete profile '" + sel.name() + "'?", "Backups will not be deleted."),
                "Delete",
                "Cancel",
                () -> {
                    try {
                        ProfileXModServices svc = ProfileXModServices.get();
                        svc.repository().delete(sel.id());
                        ModSettings ms = svc.modSettings();
                        ms.removeProfileReference(sel.id());
                        svc.settingsStore().save(ms);
                        selectedProfileId = null;
                        refreshState();
                        updateActionStates();
                        setStatus("Deleted profile '" + sel.name() + "'.", UiHelpers.STATUS_INFO);
                    } catch (Exception e) {
                        setStatus("Delete failed: " + e.getMessage(), UiHelpers.STATUS_ERR);
                    }
                },
                null
        ));
    }

    private void restorePreviousBackup() {
        String backupId = ProfileXModServices.get().modSettings().lastBackupId();
        if (backupId == null || backupId.isBlank() || client == null) return;
        client.setScreen(new ConfirmDialogScreen(
                this,
                "Restore Previous Configuration?",
                List.of("Revert settings to the snapshot saved before the last profile apply?"),
                "Restore",
                "Cancel",
                () -> ProfileXModServices.get().applyEngine().restoreBackup(backupId)
                        .whenComplete((report, err) -> {
                            if (client != null) {
                                client.execute(() -> {
                                    if (err != null) {
                                        setStatus("Restore failed: " + err.getMessage(), UiHelpers.STATUS_ERR);
                                    } else {
                                        client.setScreen(new ApplyReportScreen(this, report));
                                    }
                                });
                            }
                        }),
                null
        ));
    }

    private void recoverInterrupted(BackupManager.PendingTransaction tx) {
        if (client == null) return;
        if ("none".equals(tx.backupId())) {
            ProfileXModServices.get().clearPendingTransactionNotice();
            clearAndInit();
            return;
        }
        ProfileXModServices.get().applyEngine().restoreBackup(tx.backupId())
                .whenComplete((report, err) -> {
                    if (client != null) {
                        client.execute(() -> {
                            ProfileXModServices.get().clearPendingTransactionNotice();
                            if (err != null) {
                                setStatus("Recovery failed: " + err.getMessage(), UiHelpers.STATUS_ERR);
                                clearAndInit();
                            } else {
                                client.setScreen(new ApplyReportScreen(this, report));
                            }
                        });
                    }
                });
    }

    private void setStatus(String msg, int color) {
        this.statusBanner = msg;
        this.statusBannerColor = color;
    }

    @Override
    protected void renderBackdrop(DrawContext ctx, int mouseX, int mouseY, float delta) {
        UiHelpers.drawPanel(ctx, listX, listY, listW, listH, UiHelpers.BG_PANEL, UiHelpers.BORDER_SUBTLE);
        UiHelpers.drawPanel(ctx, rightX, rightY, rightW, rightH, UiHelpers.BG_PANEL, UiHelpers.BORDER_SUBTLE);
    }

    @Override
    protected void renderForeground(DrawContext ctx, int mouseX, int mouseY, float delta) {
        ctx.drawTextWithShadow(textRenderer, "ProfileX — Configuration Profiles", 8, 8, UiHelpers.TEXT_PRIMARY);

        // Active profile indicator
        String activeText;
        int activeColor;
        if (activeProfile == null) {
            activeText = "Active: None";
            activeColor = UiHelpers.TEXT_MUTED;
        } else if (activeMatchReport.state() == ProfileComparator.ActiveMatchState.EXACT_MATCH) {
            activeText = "Active: " + activeProfile.name() + " (Exact Match)";
            activeColor = UiHelpers.STATUS_OK;
        } else {
            activeText = "Last Applied: " + activeProfile.name() + " (Modified: "
                    + (activeMatchReport.driftedSettingNames().size()
                    + (activeMatchReport.resourcePacksDrifted() ? 1 : 0)) + " change(s))";
            activeColor = UiHelpers.STATUS_WARN;
        }
        int activeW = textRenderer.getWidth(activeText);
        if (activeW < width - 210) {
            ctx.drawTextWithShadow(textRenderer, activeText, width - activeW - 10, 8, activeColor);
        } else {
            ctx.drawTextWithShadow(textRenderer, UiHelpers.truncate(textRenderer, activeText, width - 16), 8, 20, activeColor);
        }

        // Optional interrupted transaction banner
        ProfileXModServices svc = ProfileXModServices.get();
        if (svc.pendingInterruptedTransaction().isPresent()) {
            var tx = svc.pendingInterruptedTransaction().get();
            String warn = "! Interrupted apply for '" + tx.profileName() + "' detected.";
            ctx.drawTextWithShadow(textRenderer, UiHelpers.truncate(textRenderer, warn, width - 180), 8, 57, UiHelpers.STATUS_WARN);
        }

        // Left list
        int viewTop = listY + 6;
        int viewBottom = listY + listH - 6;
        int viewH = viewBottom - viewTop;
        int rowH = 34;
        int totalH = Math.max(1, visibleProfiles.size()) * rowH;
        scrollOffset = Math.max(0, Math.min(scrollOffset, Math.max(0, totalH - viewH)));

        ctx.enableScissor(listX + 4, viewTop, listX + listW - 10, viewBottom);
        if (visibleProfiles.isEmpty()) {
            int ey = viewTop + 10;
            ctx.drawTextWithShadow(textRenderer, "No matching profiles.", listX + 10, ey, UiHelpers.TEXT_SECONDARY);
            for (String line : UiHelpers.wrapText(textRenderer,
                    "Click 'Save Current' below to snapshot your current Options, Keybinds, Audio, and Resource Packs.",
                    listW - 22)) {
                ey += 12;
                ctx.drawTextWithShadow(textRenderer, line, listX + 10, ey, UiHelpers.TEXT_MUTED);
            }
        } else {
            int y = viewTop - (int) scrollOffset;
            for (Profile p : visibleProfiles) {
                if (y + rowH >= viewTop && y <= viewBottom) {
                    boolean sel = p.id().equals(selectedProfileId);
                    boolean hov = mouseX >= listX + 6 && mouseX <= listX + listW - 10 && mouseY >= y && mouseY <= y + rowH - 2;
                    boolean isActive = activeProfile != null && p.id().equals(activeProfile.id());
                    int bg = sel ? UiHelpers.BG_ROW_SELECTED : (hov ? UiHelpers.BG_ROW_HOVER : UiHelpers.BG_ROW);
                    int border = sel ? UiHelpers.BORDER_ACTIVE : (isActive ? UiHelpers.STATUS_OK : UiHelpers.BORDER_SUBTLE);
                    UiHelpers.drawPanel(ctx, listX + 6, y, listW - 16, rowH - 2, bg, border);

                    String prefix = (p.favorite() ? "★ " : "") + p.name();
                    ctx.drawTextWithShadow(textRenderer, UiHelpers.truncate(textRenderer, prefix, listW - 30), listX + 10, y + 5, UiHelpers.TEXT_PRIMARY);
                    String sub = p.category() + " | MC " + p.minecraftVersion() + " | Applied: " + UiHelpers.formatTimestamp(p.lastAppliedAt());
                    ctx.drawTextWithShadow(textRenderer, UiHelpers.truncate(textRenderer, sub, listW - 26), listX + 10, y + 18, UiHelpers.TEXT_MUTED);
                }
                y += rowH;
            }
        }
        ctx.disableScissor();
        UiHelpers.drawScrollbar(ctx, listX + listW - 6, viewTop, viewH, totalH, scrollOffset);

        // Right inspector
        renderInspector(ctx);

        // Status banner above bottom bar
        if (!statusBanner.isBlank()) {
            ctx.drawTextWithShadow(textRenderer, UiHelpers.truncate(textRenderer, statusBanner, width - 16), 8, height - 42, statusBannerColor);
        }
    }

    private void renderInspector(DrawContext ctx) {
        Profile sel = selectedProfile();
        int rx = rightX + 10;
        int rw = rightW - 20;
        int ry = rightY + 8;
        int maxY = rightY + rightH - 50;

        if (sel == null) {
            ctx.drawTextWithShadow(textRenderer, "Welcome to ProfileX", rx, ry, UiHelpers.ACCENT);
            ry += 16;
            for (String line : UiHelpers.wrapText(textRenderer,
                    "Save your current Minecraft settings (Controls, Video, Gameplay, Audio, Accessibility, Resource Packs) as a named profile and restore them anytime from Options or Mod Menu.",
                    rw)) {
                ctx.drawTextWithShadow(textRenderer, line, rx, ry, UiHelpers.TEXT_SECONDARY);
                ry += 12;
            }
            ry += 8;
            List<ThirdPartyAdapter> avail = ProfileXModServices.get().bridge().adapterRegistry().available();
            String intLine = "Active Mod Integrations: " + (avail.isEmpty() ? "Vanilla Only"
                    : avail.stream().map(ThirdPartyAdapter::displayName).reduce((a, b) -> a + ", " + b).orElse(""));
            for (String line : UiHelpers.wrapText(textRenderer, intLine, rw)) {
                ctx.drawTextWithShadow(textRenderer, line, rx, ry, UiHelpers.TEXT_MUTED);
                ry += 12;
            }
            return;
        }

        ctx.drawTextWithShadow(textRenderer, UiHelpers.truncate(textRenderer, (sel.favorite() ? "★ " : "") + sel.name(), rw), rx, ry, UiHelpers.ACCENT);
        ry += 13;

        String meta = sel.category() + " | MC " + sel.minecraftVersion() + " | Schema v" + sel.schemaVersion();
        ctx.drawTextWithShadow(textRenderer, UiHelpers.truncate(textRenderer, meta, rw), rx, ry, UiHelpers.TEXT_SECONDARY);
        ry += 12;

        if (!sel.tags().isEmpty()) {
            ctx.drawTextWithShadow(textRenderer, UiHelpers.truncate(textRenderer, "Tags: " + String.join(", ", sel.tags()), rw), rx, ry, UiHelpers.TEXT_MUTED);
            ry += 12;
        }

        String times = "Modified: " + UiHelpers.formatTimestamp(sel.updatedAt())
                + " | Applied: " + UiHelpers.formatTimestamp(sel.lastAppliedAt());
        ctx.drawTextWithShadow(textRenderer, UiHelpers.truncate(textRenderer, times, rw), rx, ry, UiHelpers.TEXT_MUTED);
        ry += 14;

        if (!sel.description().isBlank()) {
            for (String line : UiHelpers.wrapText(textRenderer, sel.description(), rw)) {
                if (ry > maxY) break;
                ctx.drawTextWithShadow(textRenderer, line, rx, ry, UiHelpers.TEXT_PRIMARY);
                ry += 11;
            }
            ry += 4;
        }

        // Compatibility summary
        SettingRegistry reg = ProfileXModServices.get().bridge().settingRegistry();
        int supported = 0;
        int unsupported = 0;
        for (String key : sel.settings().keySet()) {
            if (reg.find(ProfileMigrator.resolveCanonicalSettingId(key)).isPresent()) {
                supported++;
            } else {
                unsupported++;
            }
        }
        if (ry <= maxY) {
            String compat = "Settings: " + supported + " compatible"
                    + (unsupported > 0 ? ", " + unsupported + " unsupported on MC " + ProfileXModServices.get().bridge().minecraftVersion() : "")
                    + " | Packs: " + sel.resourcePacks().size();
            ctx.drawTextWithShadow(textRenderer, UiHelpers.truncate(textRenderer, compat, rw), rx, ry,
                    unsupported > 0 ? UiHelpers.STATUS_WARN : UiHelpers.STATUS_OK);
            ry += 13;
        }

        if (ry <= maxY) {
            String cats = "Categories: " + sel.includedCategories().stream()
                    .map(SettingCategory::defaultDisplayName)
                    .reduce((a, b) -> a + ", " + b).orElse("None");
            for (String line : UiHelpers.wrapText(textRenderer, cats, rw)) {
                if (ry > maxY) break;
                ctx.drawTextWithShadow(textRenderer, line, rx, ry, UiHelpers.TEXT_SECONDARY);
                ry += 11;
            }
        }
    }

    @Override
    protected boolean onMouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && mouseX >= listX && mouseX <= listX + listW && mouseY >= listY && mouseY <= listY + listH) {
            int idx = (int) ((mouseY - (listY + 6) + scrollOffset) / 34);
            if (idx >= 0 && idx < visibleProfiles.size()) {
                Profile clicked = visibleProfiles.get(idx);
                long now = System.currentTimeMillis();
                if (clicked.id().equals(lastClickId) && (now - lastClickMs) < 350) {
                    selectedProfileId = clicked.id();
                    openApplyPreview();
                    return true;
                }
                lastClickId = clicked.id();
                lastClickMs = now;
                selectedProfileId = clicked.id();
                updateActionStates();
                return true;
            }
        }
        return false;
    }

    @Override
    protected boolean onMouseScrolled(double mouseX, double mouseY, double h, double v) {
        if (mouseX >= listX && mouseX <= listX + listW && mouseY >= listY && mouseY <= listY + listH) {
            scrollOffset -= v * 26;
            return true;
        }
        return false;
    }

    @Override
    protected boolean onKeyPressed(int keyCode, int scanCode, int modifiers) {
        if (!searchField.isFocused() && !visibleProfiles.isEmpty()) {
            int idx = -1;
            for (int i = 0; i < visibleProfiles.size(); i++) {
                if (visibleProfiles.get(i).id().equals(selectedProfileId)) {
                    idx = i;
                    break;
                }
            }
            if (keyCode == KEY_DOWN) {
                selectedProfileId = visibleProfiles.get(Math.min(visibleProfiles.size() - 1, Math.max(0, idx + 1))).id();
                updateActionStates();
                return true;
            } else if (keyCode == KEY_UP) {
                selectedProfileId = visibleProfiles.get(Math.max(0, idx - 1)).id();
                updateActionStates();
                return true;
            } else if (keyCode == KEY_ENTER && selectedProfile() != null) {
                openApplyPreview();
                return true;
            }
        }
        return false;
    }

    private String filterLabel() {
        if (favoritesOnly) return "Filter: Favs";
        if (recentOnly) return "Filter: Recent";
        return "Filter: All";
    }

    private String sortLabel() {
        return switch (sortOrder) {
            case FAVORITES_FIRST -> "Favs";
            case NAME_ASC -> "Name";
            case RECENTLY_MODIFIED -> "Modified";
            case RECENTLY_USED -> "Used";
        };
    }

    @Override
    public void close() {
        if (client != null) {
            client.setScreen(parent);
        }
    }
}
