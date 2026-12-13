package com.profilex.mc.ui;

import com.profilex.core.capture.SettingDefinition;
import com.profilex.core.capture.SettingRegistry;
import com.profilex.core.capture.SettingsSnapshot;
import com.profilex.core.profile.Profile;
import com.profilex.core.profile.ResourcePackEntry;
import com.profilex.core.profile.SettingCategory;
import com.profilex.core.profile.SettingValue;
import com.profilex.core.storage.ProfileMigrator;
import com.profilex.mc.ProfileXModServices;
import com.profilex.mc.compat.CompatScreen;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Full profile editor supporting metadata, tags, favorite flag, category inclusion,
 * live capture from current game settings, per-category inspection, and unsaved-change protection.
 */
public final class ProfileEditorScreen extends CompatScreen {
    private final Screen parent;
    private final Profile originalProfile;
    private final boolean isNewProfile;

    private TextFieldWidget nameField;
    private TextFieldWidget descField;
    private TextFieldWidget categoryField;
    private TextFieldWidget tagsField;
    private TextFieldWidget notesField;

    private String draftName;
    private String draftDesc;
    private String draftCategory;
    private String draftTags;
    private String draftNotes;
    private boolean draftFavorite;
    private boolean retainUnsupportedFields = true;
    private final EnumSet<SettingCategory> draftCategories = EnumSet.noneOf(SettingCategory.class);
    private final Map<String, SettingValue> draftSettings = new LinkedHashMap<>();
    private final List<ResourcePackEntry> draftResourcePacks = new ArrayList<>();

    private SettingCategory previewCategory = SettingCategory.VIDEO;
    private boolean dirty = false;
    private double scrollOffset = 0;
    private String feedbackMessage = "";

    private int leftX, leftY, leftW, leftH;
    private int rightX, rightY, rightW, rightH;

    public ProfileEditorScreen(Screen parent, Profile profile, boolean isNewProfile) {
        super(Text.literal(isNewProfile ? "New Profile" : "Edit Profile: " + profile.name()));
        this.parent = parent;
        this.originalProfile = profile;
        this.isNewProfile = isNewProfile;

        this.draftName = profile.name();
        this.draftDesc = profile.description();
        this.draftCategory = profile.category();
        this.draftTags = String.join(", ", profile.tags());
        this.draftNotes = profile.notes();
        this.draftFavorite = profile.favorite();
        this.draftCategories.addAll(profile.includedCategories());
        this.draftSettings.putAll(profile.settings());
        this.draftResourcePacks.addAll(profile.resourcePacks());
    }

    @Override
    protected void init() {
        int margin = 10;
        leftX = margin;
        leftY = 30;
        leftW = Math.max(170, (int) ((width - margin * 3) * 0.46));
        leftH = Math.max(120, height - 66);

        rightX = leftX + leftW + margin;
        rightY = 30;
        rightW = Math.max(150, width - rightX - margin);
        rightH = leftH;

        int fw = leftW - 12;
        int fx = leftX + 6;
        int fy = leftY + 14;

        nameField = new TextFieldWidget(textRenderer, fx, fy, fw, 16, Text.literal("Name"));
        nameField.setMaxLength(80);
        nameField.setText(draftName);
        nameField.setChangedListener(s -> {
            draftName = s;
            dirty = true;
        });
        addDrawableChild(nameField);

        fy += 28;
        descField = new TextFieldWidget(textRenderer, fx, fy, fw, 16, Text.literal("Description"));
        descField.setMaxLength(160);
        descField.setText(draftDesc);
        descField.setChangedListener(s -> {
            draftDesc = s;
            dirty = true;
        });
        addDrawableChild(descField);

        fy += 28;
        int halfW = (fw - 6) / 2;
        categoryField = new TextFieldWidget(textRenderer, fx, fy, halfW, 16, Text.literal("Category"));
        categoryField.setMaxLength(32);
        categoryField.setText(draftCategory);
        categoryField.setChangedListener(s -> {
            draftCategory = s;
            dirty = true;
        });
        addDrawableChild(categoryField);

        tagsField = new TextFieldWidget(textRenderer, fx + halfW + 6, fy, halfW, 16, Text.literal("Tags"));
        tagsField.setMaxLength(120);
        tagsField.setText(draftTags);
        tagsField.setChangedListener(s -> {
            draftTags = s;
            dirty = true;
        });
        addDrawableChild(tagsField);

        fy += 28;
        notesField = new TextFieldWidget(textRenderer, fx, fy, fw, 16, Text.literal("Notes"));
        notesField.setMaxLength(240);
        notesField.setText(draftNotes);
        notesField.setChangedListener(s -> {
            draftNotes = s;
            dirty = true;
        });
        addDrawableChild(notesField);

        fy += 24;
        addDrawableChild(ButtonWidget.builder(
                        Text.literal(draftFavorite ? "Favorite: ★ YES" : "Favorite: ☆ NO"),
                        b -> {
                            draftFavorite = !draftFavorite;
                            dirty = true;
                            b.setMessage(Text.literal(draftFavorite ? "Favorite: ★ YES" : "Favorite: ☆ NO"));
                        })
                .dimensions(fx, fy, halfW, 18)
                .build());

        addDrawableChild(ButtonWidget.builder(
                        Text.literal(retainUnsupportedFields ? "Unsupported: Keep" : "Unsupported: Omit"),
                        b -> {
                            retainUnsupportedFields = !retainUnsupportedFields;
                            dirty = true;
                            b.setMessage(Text.literal(retainUnsupportedFields ? "Unsupported: Keep" : "Unsupported: Omit"));
                        })
                .dimensions(fx + halfW + 6, fy, halfW, 18)
                .build());

        // Category toggles (2 columns inside left panel)
        fy += 24;
        SettingCategory[] cats = SettingCategory.values();
        int colW = (fw - 4) / 2;
        for (int i = 0; i < cats.length; i++) {
            SettingCategory cat = cats[i];
            int col = i % 2;
            int row = i / 2;
            int bx = fx + col * (colW + 4);
            int by = fy + row * 20;
            if (by + 18 > leftY + leftH - 26) break;
            boolean included = draftCategories.contains(cat);
            String shortName = shortCatName(cat);
            addDrawableChild(ButtonWidget.builder(
                            Text.literal((included ? "[x] " : "[ ] ") + shortName),
                            b -> {
                                if (draftCategories.contains(cat)) {
                                    draftCategories.remove(cat);
                                } else {
                                    draftCategories.add(cat);
                                }
                                previewCategory = cat;
                                scrollOffset = 0;
                                dirty = true;
                                b.setMessage(Text.literal((draftCategories.contains(cat) ? "[x] " : "[ ] ") + shortName));
                            })
                    .dimensions(bx, by, colW, 18)
                    .build());
        }

        // Capture button inside left panel bottom
        addDrawableChild(ButtonWidget.builder(
                        Text.literal("Capture Selected from Current Game"),
                        b -> captureFromCurrentGame())
                .dimensions(fx, leftY + leftH - 22, fw, 18)
                .build());

        // Right panel: category preview cycle button
        addDrawableChild(ButtonWidget.builder(
                        Text.literal("Inspect: " + previewCategory.defaultDisplayName()),
                        b -> {
                            SettingCategory[] all = SettingCategory.values();
                            previewCategory = all[(previewCategory.ordinal() + 1) % all.length];
                            scrollOffset = 0;
                            b.setMessage(Text.literal("Inspect: " + previewCategory.defaultDisplayName()));
                        })
                .dimensions(rightX + 6, rightY + 6, rightW - 12, 18)
                .build());

        // Bottom bar
        addDrawableChild(ButtonWidget.builder(Text.translatable("profilex.button.cancel"), b -> close())
                .dimensions(margin, height - 28, 90, 20)
                .build());

        addDrawableChild(ButtonWidget.builder(Text.literal("Save Profile"), b -> saveProfile())
                .dimensions(width - margin - 110, height - 28, 110, 20)
                .build());
    }

    private void captureFromCurrentGame() {
        ProfileXModServices svc = ProfileXModServices.get();
        if (draftCategories.isEmpty()) {
            feedbackMessage = "Select at least one category to capture.";
            return;
        }
        SettingsSnapshot snap = svc.bridge().captureCategories(draftCategories);
        SettingRegistry reg = svc.bridge().settingRegistry();

        // Remove old settings belonging to captured categories, then insert newly captured ones
        draftSettings.entrySet().removeIf(e -> {
            SettingCategory cat = reg.find(ProfileMigrator.resolveCanonicalSettingId(e.getKey()))
                    .map(SettingDefinition::category)
                    .orElseGet(() -> SettingRegistry.inferCategoryFromId(e.getKey()));
            return draftCategories.contains(cat);
        });
        draftSettings.putAll(snap.settings());

        if (draftCategories.contains(SettingCategory.RESOURCE_PACKS)) {
            draftResourcePacks.clear();
            draftResourcePacks.addAll(snap.resourcePacks());
        }

        dirty = true;
        feedbackMessage = "Captured " + snap.settings().size() + " setting(s) and "
                + snap.resourcePacks().size() + " resource pack(s) from current game.";
    }

    private void saveProfile() {
        ProfileXModServices svc = ProfileXModServices.get();
        SettingRegistry reg = svc.bridge().settingRegistry();

        Map<String, SettingValue> finalSettings = new LinkedHashMap<>(draftSettings);
        if (!retainUnsupportedFields) {
            finalSettings.entrySet().removeIf(e ->
                    reg.find(ProfileMigrator.resolveCanonicalSettingId(e.getKey())).isEmpty());
        }

        List<String> parsedTags = Arrays.stream(draftTags.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();

        Profile saved = originalProfile.toBuilder()
                .name(draftName)
                .description(draftDesc)
                .category(draftCategory)
                .tags(parsedTags)
                .notes(draftNotes)
                .favorite(draftFavorite)
                .minecraftVersion(svc.bridge().minecraftVersion())
                .modLoader(svc.bridge().modLoaderDescription())
                .includedCategories(draftCategories)
                .settings(finalSettings)
                .resourcePacks(draftResourcePacks)
                .updatedAt(java.time.Instant.now())
                .build();

        try {
            svc.repository().save(saved);
            dirty = false;
            if (client != null) {
                client.setScreen(parent);
            }
        } catch (Exception e) {
            feedbackMessage = "Save failed: " + e.getMessage();
        }
    }

    @Override
    protected void renderBackdrop(DrawContext ctx, int mouseX, int mouseY, float delta) {
        UiHelpers.drawPanel(ctx, leftX, leftY, leftW, leftH, UiHelpers.BG_PANEL, UiHelpers.BORDER_SUBTLE);
        UiHelpers.drawPanel(ctx, rightX, rightY, rightW, rightH, UiHelpers.BG_PANEL, UiHelpers.BORDER_SUBTLE);
    }

    @Override
    protected void renderForeground(DrawContext ctx, int mouseX, int mouseY, float delta) {
        ctx.drawTextWithShadow(textRenderer, isNewProfile ? "Create Profile" : "Edit Profile: " + draftName, 10, 10, UiHelpers.TEXT_PRIMARY);
        if (dirty) {
            ctx.drawTextWithShadow(textRenderer, "* Unsaved changes", width - 115, 10, UiHelpers.STATUS_WARN);
        }

        int fx = leftX + 6;
        ctx.drawTextWithShadow(textRenderer, "Profile Name", fx, leftY + 4, UiHelpers.TEXT_SECONDARY);
        ctx.drawTextWithShadow(textRenderer, "Description", fx, leftY + 32, UiHelpers.TEXT_SECONDARY);
        ctx.drawTextWithShadow(textRenderer, "Category / Tags (comma-separated)", fx, leftY + 60, UiHelpers.TEXT_SECONDARY);
        ctx.drawTextWithShadow(textRenderer, "Notes", fx, leftY + 88, UiHelpers.TEXT_SECONDARY);

        // Right panel preview list
        int viewTop = rightY + 28;
        int viewBottom = rightY + rightH - 6;
        int viewH = viewBottom - viewTop;

        List<PreviewRow> rows = buildPreviewRows();
        int totalH = rows.size() * 16;
        double maxScroll = Math.max(0, totalH - viewH);
        scrollOffset = Math.max(0, Math.min(scrollOffset, maxScroll));

        ctx.enableScissor(rightX + 4, viewTop, rightX + rightW - 8, viewBottom);
        int y = viewTop - (int) scrollOffset;
        for (PreviewRow row : rows) {
            if (y + 16 >= viewTop && y <= viewBottom) {
                ctx.drawTextWithShadow(textRenderer, UiHelpers.truncate(textRenderer, row.label, rightW - 95), rightX + 8, y + 3, UiHelpers.TEXT_PRIMARY);
                int statusColor = row.supported ? UiHelpers.STATUS_OK : UiHelpers.STATUS_WARN;
                String rightText = UiHelpers.truncate(textRenderer, row.value, 84);
                ctx.drawTextWithShadow(textRenderer, rightText, rightX + rightW - textRenderer.getWidth(rightText) - 12, y + 3, statusColor);
            }
            y += 16;
        }
        ctx.disableScissor();
        UiHelpers.drawScrollbar(ctx, rightX + rightW - 6, viewTop, viewH, totalH, scrollOffset);

        if (!feedbackMessage.isBlank()) {
            ctx.drawTextWithShadow(textRenderer, UiHelpers.truncate(textRenderer, feedbackMessage, width - 230), 110, height - 22, UiHelpers.STATUS_INFO);
        }
    }

    private record PreviewRow(String label, String value, boolean supported) {}

    private List<PreviewRow> buildPreviewRows() {
        List<PreviewRow> rows = new ArrayList<>();
        SettingRegistry reg = ProfileXModServices.get().bridge().settingRegistry();
        if (previewCategory == SettingCategory.RESOURCE_PACKS) {
            if (draftResourcePacks.isEmpty()) {
                rows.add(new PreviewRow("No resource packs captured", "Use Capture button", false));
            } else {
                for (ResourcePackEntry p : draftResourcePacks) {
                    rows.add(new PreviewRow((p.enabled() ? "[ON] " : "[OFF] ") + p.displayName(), "#" + p.orderIndex(), true));
                }
            }
            return rows;
        }
        if (previewCategory == SettingCategory.SHADERS) {
            rows.add(new PreviewRow("Direct shader-pack switching", "Unsupported on target", false));
            return rows;
        }
        for (var e : draftSettings.entrySet()) {
            String canonical = ProfileMigrator.resolveCanonicalSettingId(e.getKey());
            Optional<SettingDefinition> def = reg.find(canonical);
            SettingCategory cat = def.map(SettingDefinition::category)
                    .orElseGet(() -> SettingRegistry.inferCategoryFromId(canonical));
            if (cat != previewCategory) continue;
            String label = def.map(SettingDefinition::displayName).orElse(canonical + " (Unsupported)");
            rows.add(new PreviewRow(label, e.getValue().toDisplayString(), def.isPresent()));
        }
        if (rows.isEmpty()) {
            rows.add(new PreviewRow("No settings in " + previewCategory.defaultDisplayName(), "Empty", true));
        }
        return rows;
    }

    @Override
    protected boolean onMouseScrolled(double mouseX, double mouseY, double h, double v) {
        if (mouseX >= rightX && mouseX <= rightX + rightW && mouseY >= rightY && mouseY <= rightY + rightH) {
            scrollOffset -= v * 20;
            return true;
        }
        return false;
    }

    @Override
    public void close() {
        if (dirty && client != null) {
            client.setScreen(new ConfirmDialogScreen(
                    parent,
                    "Discard Unsaved Changes?",
                    List.of("You have unsaved changes in '" + draftName + "'.", "Leave without saving?"),
                    "Discard Changes",
                    "Keep Editing",
                    null,
                    () -> client.setScreen(this)
            ));
            return;
        }
        if (client != null) {
            client.setScreen(parent);
        }
    }

    private static String shortCatName(SettingCategory c) {
        return switch (c) {
            case CONTROLS -> "Controls";
            case VIDEO -> "Video";
            case GAMEPLAY -> "Gameplay";
            case AUDIO -> "Audio";
            case ACCESSIBILITY -> "Access.";
            case RESOURCE_PACKS -> "Res. Packs";
            case SHADERS -> "Shaders";
            case THIRD_PARTY -> "Mod Int.";
        };
    }
}
