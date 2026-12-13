package com.profilex.mc.ui;

import com.profilex.core.apply.ApplyEngine;
import com.profilex.core.apply.ChangePlan;
import com.profilex.core.apply.ChangePlanner;
import com.profilex.core.capture.SettingsSnapshot;
import com.profilex.core.profile.ApplyRequirement;
import com.profilex.core.profile.Profile;
import com.profilex.core.profile.SettingCategory;
import com.profilex.mc.ProfileXModServices;
import com.profilex.mc.compat.CompatScreen;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

/**
 * Preview & confirmation screen before applying a profile.
 * Allows selective category application, displays current -> target values,
 * reload/display/restart requirements, missing resource packs, keybind conflicts,
 * and unavailable mod integrations.
 */
public final class ApplyPreviewScreen extends CompatScreen {
    private final Screen parent;
    private final Profile profile;
    private final EnumSet<SettingCategory> selectedCategories = EnumSet.noneOf(SettingCategory.class);
    private boolean skipMissingResourcePacks = true;
    private boolean onlyShowChanges = true;
    private ChangePlan plan;
    private double scrollOffset = 0;
    private boolean applying = false;

    private int leftX, leftY, leftW, leftH;
    private int rightX, rightY, rightW, rightH;

    public ApplyPreviewScreen(Screen parent, Profile profile) {
        super(Text.literal("Apply Preview: " + profile.name()));
        this.parent = parent;
        this.profile = profile;
        this.selectedCategories.addAll(profile.includedCategories());
        rebuildPlan();
    }

    private void rebuildPlan() {
        ProfileXModServices svc = ProfileXModServices.get();
        SettingsSnapshot current = svc.bridge().captureCurrentSnapshot();
        this.plan = ChangePlanner.buildPlan(
                profile,
                current,
                selectedCategories,
                svc.bridge().settingRegistry(),
                svc.bridge().adapterRegistry(),
                svc.bridge().isShaderIntegrationSupported(),
                svc.bridge()::isShaderPackAvailable
        );
    }

    @Override
    protected void init() {
        int margin = 10;
        leftX = margin;
        leftY = 34;
        leftW = Math.max(145, Math.min(185, (int) (width * 0.30)));
        leftH = Math.max(120, height - 70);

        rightX = leftX + leftW + margin;
        rightY = 34;
        rightW = Math.max(160, width - rightX - margin);
        rightH = leftH;

        int cy = leftY + 20;
        for (SettingCategory cat : SettingCategory.values()) {
            boolean inProfile = profile.includedCategories().contains(cat);
            boolean checked = selectedCategories.contains(cat);
            ButtonWidget catBtn = ButtonWidget.builder(
                            Text.literal((checked ? "[x] " : "[ ] ") + cat.defaultDisplayName()),
                            b -> {
                                if (selectedCategories.contains(cat)) {
                                    selectedCategories.remove(cat);
                                } else {
                                    selectedCategories.add(cat);
                                }
                                b.setMessage(Text.literal((selectedCategories.contains(cat) ? "[x] " : "[ ] ") + cat.defaultDisplayName()));
                                scrollOffset = 0;
                                rebuildPlan();
                            })
                    .dimensions(leftX + 6, cy, leftW - 12, 18)
                    .build();
            catBtn.active = inProfile;
            addDrawableChild(catBtn);
            cy += 20;
            if (cy + 46 > leftY + leftH) break;
        }

        addDrawableChild(ButtonWidget.builder(
                        Text.literal("Missing Packs: " + (skipMissingResourcePacks ? "Skip" : "Cancel")),
                        b -> {
                            skipMissingResourcePacks = !skipMissingResourcePacks;
                            b.setMessage(Text.literal("Missing Packs: " + (skipMissingResourcePacks ? "Skip" : "Cancel")));
                        })
                .dimensions(leftX + 6, leftY + leftH - 44, leftW - 12, 18)
                .build());

        addDrawableChild(ButtonWidget.builder(
                        Text.literal(onlyShowChanges ? "View: Changes Only" : "View: All Items"),
                        b -> {
                            onlyShowChanges = !onlyShowChanges;
                            scrollOffset = 0;
                            b.setMessage(Text.literal(onlyShowChanges ? "View: Changes Only" : "View: All Items"));
                        })
                .dimensions(leftX + 6, leftY + leftH - 22, leftW - 12, 18)
                .build());

        // Bottom action buttons
        addDrawableChild(ButtonWidget.builder(Text.translatable("profilex.button.cancel"), b -> close())
                .dimensions(margin, height - 28, 90, 20)
                .build());

        ButtonWidget applyBtn = ButtonWidget.builder(
                        Text.literal(applying ? "Applying..." : "Confirm & Apply (with Backup)"),
                        b -> startApply())
                .dimensions(width - margin - 185, height - 28, 185, 20)
                .build();
        applyBtn.active = !applying && !selectedCategories.isEmpty();
        addDrawableChild(applyBtn);
    }

    private void startApply() {
        if (applying) return;
        applying = true;
        clearAndInit();

        ProfileXModServices svc = ProfileXModServices.get();
        ApplyEngine.ApplyOptions opts = new ApplyEngine.ApplyOptions(
                EnumSet.copyOf(selectedCategories),
                skipMissingResourcePacks,
                true,
                true
        );

        svc.applyEngine().applyProfile(profile, opts).whenComplete((report, err) -> {
            if (client == null) return;
            client.execute(() -> {
                applying = false;
                if (err != null) {
                    client.setScreen(new ConfirmDialogScreen(
                            parent,
                            "Apply Error",
                            List.of("Unexpected error applying profile: " + err.getMessage()),
                            "OK",
                            "Back",
                            null,
                            null
                    ));
                } else {
                    client.setScreen(new ApplyReportScreen(parent, report));
                }
            });
        });
    }

    @Override
    protected void renderBackdrop(DrawContext ctx, int mouseX, int mouseY, float delta) {
        UiHelpers.drawPanel(ctx, leftX, leftY, leftW, leftH, UiHelpers.BG_PANEL, UiHelpers.BORDER_SUBTLE);
        UiHelpers.drawPanel(ctx, rightX, rightY, rightW, rightH, UiHelpers.BG_PANEL, UiHelpers.BORDER_SUBTLE);
    }

    @Override
    protected void renderForeground(DrawContext ctx, int mouseX, int mouseY, float delta) {
        ctx.drawTextWithShadow(textRenderer, "Preview Apply: " + profile.name(), 10, 10, UiHelpers.TEXT_PRIMARY);
        String summary = String.format("%d change(s) | %d skipped/unsupported | Reload: %s | Restart: %s",
                plan.countWillApply(),
                plan.countUnsupportedOrSkipped(),
                plan.requiresResourceReload() ? "Yes" : "No",
                plan.requiresRestart() ? "Yes" : "No");
        ctx.drawTextWithShadow(textRenderer, UiHelpers.truncate(textRenderer, summary, width - 20), 10, 22, UiHelpers.TEXT_SECONDARY);
        ctx.drawTextWithShadow(textRenderer, "Categories to Apply", leftX + 8, leftY + 6, UiHelpers.ACCENT);

        List<DisplayRow> rows = buildDisplayRows();
        int viewTop = rightY + 6;
        int viewBottom = rightY + rightH - 6;
        int viewH = viewBottom - viewTop;
        int rowH = 24;
        int totalH = rows.size() * rowH;
        double maxScroll = Math.max(0, totalH - viewH);
        scrollOffset = Math.max(0, Math.min(scrollOffset, maxScroll));

        ctx.enableScissor(rightX + 4, viewTop, rightX + rightW - 8, viewBottom);
        int y = viewTop - (int) scrollOffset;
        for (DisplayRow row : rows) {
            if (y + rowH >= viewTop && y <= viewBottom) {
                UiHelpers.drawPanel(ctx, rightX + 6, y, rightW - 16, rowH - 2, row.bgColor, UiHelpers.BORDER_SUBTLE);
                ctx.drawTextWithShadow(textRenderer, UiHelpers.truncate(textRenderer, row.title, rightW - 92), rightX + 10, y + 3, row.titleColor);
                ctx.drawTextWithShadow(textRenderer, UiHelpers.truncate(textRenderer, row.detail, rightW - 24), rightX + 10, y + 13, UiHelpers.TEXT_SECONDARY);
                if (!row.badge.isBlank()) {
                    int bw = textRenderer.getWidth(row.badge) + 8;
                    UiHelpers.drawBadge(ctx, textRenderer, row.badge, rightX + rightW - bw - 14, y + 2, 0xCC111827, row.badgeColor);
                }
            }
            y += rowH;
        }
        ctx.disableScissor();
        UiHelpers.drawScrollbar(ctx, rightX + rightW - 6, viewTop, viewH, totalH, scrollOffset);
    }

    private record DisplayRow(String title, String detail, String badge, int bgColor, int titleColor, int badgeColor) {}

    private List<DisplayRow> buildDisplayRows() {
        List<DisplayRow> rows = new ArrayList<>();
        for (String w : plan.warnings()) {
            rows.add(new DisplayRow("Warning", w, "WARN", 0x66452708, UiHelpers.STATUS_WARN, UiHelpers.STATUS_WARN));
        }
        for (ChangePlan.KeybindConflict conflict : plan.keybindConflicts()) {
            rows.add(new DisplayRow(
                    "Keybind Conflict: " + conflict.bindingDisplay(),
                    String.join(", ", conflict.settingDisplayNames()),
                    "CONFLICT",
                    0x664A1D1D,
                    UiHelpers.STATUS_ERR,
                    UiHelpers.STATUS_WARN
            ));
        }
        for (ChangePlan.ResourcePackChange rp : plan.resourcePackChanges()) {
            if (onlyShowChanges && rp.available() && rp.currentlyEnabled() == rp.targetEnabled() && !plan.resourcePackOrderWillChange()) {
                continue;
            }
            int badgeCol = rp.available() ? UiHelpers.STATUS_INFO : UiHelpers.STATUS_ERR;
            rows.add(new DisplayRow(
                    "Resource Pack: " + rp.displayName(),
                    rp.note() + " (" + rp.packId() + ")",
                    rp.available() ? "PACK" : "MISSING",
                    UiHelpers.BG_ROW,
                    UiHelpers.TEXT_PRIMARY,
                    badgeCol
            ));
        }
        for (ChangePlan.ChangeItem item : plan.items()) {
            if (onlyShowChanges && item.status() == ChangePlan.ChangeStatus.UNCHANGED) {
                continue;
            }
            String badge = switch (item.status()) {
                case WILL_APPLY -> item.requirement() == ApplyRequirement.IMMEDIATE ? "APPLY" : item.requirement().id().toUpperCase();
                case UNCHANGED -> "SAME";
                case UNSUPPORTED -> "UNSUPP";
                case MISSING -> "MISSING";
                case SKIPPED -> "SKIP";
                case INVALID -> "INVALID";
            };
            int badgeCol = switch (item.status()) {
                case WILL_APPLY -> item.requirement() == ApplyRequirement.IMMEDIATE ? UiHelpers.STATUS_OK : UiHelpers.STATUS_INFO;
                case UNCHANGED -> UiHelpers.TEXT_MUTED;
                case UNSUPPORTED, MISSING, SKIPPED -> UiHelpers.STATUS_WARN;
                case INVALID -> UiHelpers.STATUS_ERR;
            };
            String detail = item.status() == ChangePlan.ChangeStatus.WILL_APPLY
                    ? item.currentValueDisplay() + "  ->  " + item.targetValueDisplay()
                    : item.reason() + " (" + item.targetValueDisplay() + ")";
            rows.add(new DisplayRow(
                    "[" + item.category().defaultDisplayName() + "] " + item.displayName(),
                    detail,
                    badge,
                    UiHelpers.BG_ROW,
                    UiHelpers.TEXT_PRIMARY,
                    badgeCol
            ));
        }
        if (rows.isEmpty()) {
            rows.add(new DisplayRow("No changes needed", "Current settings already match selected categories.", "MATCH", UiHelpers.BG_ROW, UiHelpers.STATUS_OK, UiHelpers.STATUS_OK));
        }
        return rows;
    }

    @Override
    protected boolean onMouseScrolled(double mouseX, double mouseY, double h, double v) {
        if (mouseX >= rightX && mouseX <= rightX + rightW && mouseY >= rightY && mouseY <= rightY + rightH) {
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
