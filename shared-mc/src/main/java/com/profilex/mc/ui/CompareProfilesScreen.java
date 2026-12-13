package com.profilex.mc.ui;

import com.profilex.core.apply.ProfileComparator;
import com.profilex.core.profile.Profile;
import com.profilex.core.profile.SettingCategory;
import com.profilex.mc.ProfileXModServices;
import com.profilex.mc.compat.CompatScreen;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

import java.util.List;
import java.util.Set;

/**
 * Side-by-side profile comparison screen with category filter and differences-only toggle.
 */
public final class CompareProfilesScreen extends CompatScreen {
    private final Screen parent;
    private final List<Profile> profiles;
    private int leftIdx = 0;
    private int rightIdx = 0;
    private SettingCategory categoryFilter = null; // null = All
    private boolean diffsOnly = true;
    private double scrollOffset = 0;
    private ProfileComparator.ProfileComparison comparison;

    private int boxX, boxY, boxW, boxH;

    public CompareProfilesScreen(Screen parent, Profile initialLeft) {
        super(Text.translatable("profilex.button.compare"));
        this.parent = parent;
        this.profiles = ProfileXModServices.get().repository().listAll();
        if (initialLeft != null) {
            for (int i = 0; i < profiles.size(); i++) {
                if (profiles.get(i).id().equals(initialLeft.id())) {
                    leftIdx = i;
                    break;
                }
            }
        }
        if (profiles.size() > 1) {
            rightIdx = (leftIdx + 1) % profiles.size();
        }
        recompute();
    }

    private void recompute() {
        if (profiles.isEmpty()) {
            comparison = null;
            return;
        }
        Profile left = profiles.get(leftIdx);
        Profile right = profiles.get(rightIdx);
        Set<SettingCategory> filter = categoryFilter == null ? Set.of() : Set.of(categoryFilter);
        comparison = ProfileComparator.compareProfiles(
                left, right, ProfileXModServices.get().bridge().settingRegistry(), filter);
    }

    @Override
    protected void init() {
        int margin = 10;
        boxX = margin;
        boxY = 58;
        boxW = width - margin * 2;
        boxH = Math.max(80, height - 92);

        int halfW = (boxW - 10) / 2;
        if (!profiles.isEmpty()) {
            addDrawableChild(ButtonWidget.builder(
                            Text.literal("A: " + UiHelpers.truncate(textRenderer, profiles.get(leftIdx).name(), halfW - 24)),
                            b -> {
                                leftIdx = (leftIdx + 1) % profiles.size();
                                b.setMessage(Text.literal("A: " + UiHelpers.truncate(textRenderer, profiles.get(leftIdx).name(), halfW - 24)));
                                scrollOffset = 0;
                                recompute();
                            })
                    .dimensions(margin, 24, halfW, 18)
                    .build());

            addDrawableChild(ButtonWidget.builder(
                            Text.literal("B: " + UiHelpers.truncate(textRenderer, profiles.get(rightIdx).name(), halfW - 24)),
                            b -> {
                                rightIdx = (rightIdx + 1) % profiles.size();
                                b.setMessage(Text.literal("B: " + UiHelpers.truncate(textRenderer, profiles.get(rightIdx).name(), halfW - 24)));
                                scrollOffset = 0;
                                recompute();
                            })
                    .dimensions(margin + halfW + 10, 24, halfW, 18)
                    .build());
        }

        addDrawableChild(ButtonWidget.builder(
                        Text.literal("Cat: " + (categoryFilter == null ? "All" : categoryFilter.defaultDisplayName())),
                        b -> {
                            SettingCategory[] all = SettingCategory.values();
                            if (categoryFilter == null) {
                                categoryFilter = all[0];
                            } else if (categoryFilter.ordinal() == all.length - 1) {
                                categoryFilter = null;
                            } else {
                                categoryFilter = all[categoryFilter.ordinal() + 1];
                            }
                            b.setMessage(Text.literal("Cat: " + (categoryFilter == null ? "All" : categoryFilter.defaultDisplayName())));
                            scrollOffset = 0;
                            recompute();
                        })
                .dimensions(margin, height - 28, Math.min(150, (boxW - 100) / 2), 20)
                .build());

        addDrawableChild(ButtonWidget.builder(
                        Text.literal(diffsOnly ? "Differences Only" : "Show All"),
                        b -> {
                            diffsOnly = !diffsOnly;
                            scrollOffset = 0;
                            b.setMessage(Text.literal(diffsOnly ? "Differences Only" : "Show All"));
                        })
                .dimensions(margin + Math.min(156, (boxW - 94) / 2), height - 28, 110, 20)
                .build());

        addDrawableChild(ButtonWidget.builder(Text.translatable("profilex.button.done"), b -> close())
                .dimensions(width - margin - 80, height - 28, 80, 20)
                .build());
    }

    @Override
    protected void renderBackdrop(DrawContext ctx, int mouseX, int mouseY, float delta) {
        UiHelpers.drawPanel(ctx, boxX, boxY, boxW, boxH, UiHelpers.BG_PANEL, UiHelpers.BORDER_SUBTLE);
    }

    @Override
    protected void renderForeground(DrawContext ctx, int mouseX, int mouseY, float delta) {
        ctx.drawTextWithShadow(textRenderer, "Compare Profiles", 10, 8, UiHelpers.TEXT_PRIMARY);
        if (comparison == null) {
            ctx.drawTextWithShadow(textRenderer, "Need at least one saved profile to compare.", boxX + 12, boxY + 14, UiHelpers.TEXT_SECONDARY);
            return;
        }
        String summary = comparison.differenceCount() + " difference(s) | Resource Packs: " + comparison.resourcePackSummary();
        ctx.drawTextWithShadow(textRenderer, UiHelpers.truncate(textRenderer, summary, boxW), 10, 45, UiHelpers.TEXT_SECONDARY);

        List<ProfileComparator.DiffEntry> rows = comparison.settingDiffs().stream()
                .filter(d -> !diffsOnly || d.diffType() != ProfileComparator.DiffType.MATCH)
                .toList();

        int viewTop = boxY + 6;
        int viewBottom = boxY + boxH - 6;
        int viewH = viewBottom - viewTop;
        int rowH = 18;
        int totalH = Math.max(1, rows.size()) * rowH;
        double maxScroll = Math.max(0, totalH - viewH);
        scrollOffset = Math.max(0, Math.min(scrollOffset, maxScroll));

        int col1W = (int) (boxW * 0.40);
        int colValW = (int) ((boxW - col1W - 24) / 2.0);

        ctx.enableScissor(boxX + 4, viewTop, boxX + boxW - 10, viewBottom);
        int y = viewTop - (int) scrollOffset;
        if (rows.isEmpty()) {
            ctx.drawTextWithShadow(textRenderer, "No differences in the selected category.", boxX + 10, viewTop + 6, UiHelpers.STATUS_OK);
        } else {
            for (ProfileComparator.DiffEntry d : rows) {
                if (y + rowH >= viewTop && y <= viewBottom) {
                    int color = switch (d.diffType()) {
                        case MATCH -> UiHelpers.TEXT_MUTED;
                        case DIFFERENT -> UiHelpers.STATUS_WARN;
                        case ONLY_LEFT -> UiHelpers.STATUS_INFO;
                        case ONLY_RIGHT -> UiHelpers.STATUS_OK;
                    };
                    ctx.drawTextWithShadow(textRenderer, UiHelpers.truncate(textRenderer, d.displayName(), col1W - 6), boxX + 8, y + 4, UiHelpers.TEXT_PRIMARY);
                    ctx.drawTextWithShadow(textRenderer, UiHelpers.truncate(textRenderer, d.leftDisplay(), colValW - 6), boxX + 8 + col1W, y + 4, color);
                    ctx.drawTextWithShadow(textRenderer, UiHelpers.truncate(textRenderer, d.rightDisplay(), colValW - 6), boxX + 8 + col1W + colValW, y + 4, color);
                }
                y += rowH;
            }
        }
        ctx.disableScissor();
        UiHelpers.drawScrollbar(ctx, boxX + boxW - 6, viewTop, viewH, totalH, scrollOffset);
    }

    @Override
    protected boolean onMouseScrolled(double mouseX, double mouseY, double h, double v) {
        if (mouseX >= boxX && mouseX <= boxX + boxW && mouseY >= boxY && mouseY <= boxY + boxH) {
            scrollOffset -= v * 22;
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
