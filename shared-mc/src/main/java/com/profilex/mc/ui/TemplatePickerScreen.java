package com.profilex.mc.ui;

import com.profilex.core.profile.Profile;
import com.profilex.core.profile.ProfileTemplate;
import com.profilex.core.profile.SettingCategory;
import com.profilex.mc.ProfileXModServices;
import com.profilex.mc.compat.CompatScreen;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Lists optional built-in starter templates, clearly labeled as suggested defaults.
 */
public final class TemplatePickerScreen extends CompatScreen {
    private final Screen parent;
    private final List<ProfileTemplate> templates = ProfileTemplate.builtInTemplates();
    private int selectedIndex = 0;
    private String statusMessage = "";

    private int listX, listY, listW, listH;

    public TemplatePickerScreen(Screen parent) {
        super(Text.translatable("profilex.button.templates"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int margin = 12;
        listX = margin;
        listY = 44;
        listW = Math.max(160, (int) ((width - margin * 3) * 0.45));
        listH = Math.max(80, height - 86);

        int rightX = listX + listW + margin;
        int rightW = Math.max(140, width - rightX - margin);

        addDrawableChild(ButtonWidget.builder(Text.literal("Create Profile from Template"), b -> createFromSelected())
                .dimensions(rightX, height - 30, Math.min(200, rightW), 20)
                .build());

        addDrawableChild(ButtonWidget.builder(Text.translatable("profilex.button.cancel"), b -> close())
                .dimensions(margin, height - 30, 80, 20)
                .build());
    }

    private void createFromSelected() {
        if (selectedIndex < 0 || selectedIndex >= templates.size()) return;
        ProfileXModServices svc = ProfileXModServices.get();
        ProfileTemplate tpl = templates.get(selectedIndex);
        Profile created = tpl.toProfile(svc.bridge().minecraftVersion(), svc.bridge().modLoaderDescription());
        try {
            svc.repository().save(created);
            if (client != null) {
                client.setScreen(new ProfileEditorScreen(parent, created, false));
            }
        } catch (Exception e) {
            statusMessage = "Failed to save template: " + e.getMessage();
        }
    }

    @Override
    protected void renderBackdrop(DrawContext ctx, int mouseX, int mouseY, float delta) {
        UiHelpers.drawPanel(ctx, listX, listY, listW, listH, UiHelpers.BG_PANEL, UiHelpers.BORDER_SUBTLE);
        int rightX = listX + listW + 12;
        int rightW = Math.max(140, width - rightX - 12);
        UiHelpers.drawPanel(ctx, rightX, listY, rightW, listH, UiHelpers.BG_PANEL, UiHelpers.BORDER_SUBTLE);
    }

    @Override
    protected void renderForeground(DrawContext ctx, int mouseX, int mouseY, float delta) {
        ctx.drawTextWithShadow(textRenderer, "Starter Templates (Suggested Defaults)", 12, 12, UiHelpers.TEXT_PRIMARY);
        ctx.drawTextWithShadow(textRenderer, "These are optional starting points, not guaranteed optimal settings.", 12, 26, UiHelpers.TEXT_MUTED);

        int y = listY + 6;
        for (int i = 0; i < templates.size(); i++) {
            ProfileTemplate t = templates.get(i);
            int rowH = 34;
            if (y + rowH > listY + listH - 4) break;
            boolean sel = i == selectedIndex;
            boolean hovered = mouseX >= listX + 4 && mouseX <= listX + listW - 4 && mouseY >= y && mouseY <= y + rowH;
            int bg = sel ? UiHelpers.BG_ROW_SELECTED : (hovered ? UiHelpers.BG_ROW_HOVER : UiHelpers.BG_ROW);
            UiHelpers.drawPanel(ctx, listX + 4, y, listW - 8, rowH, bg, sel ? UiHelpers.BORDER_ACTIVE : UiHelpers.BORDER_SUBTLE);
            ctx.drawTextWithShadow(textRenderer, UiHelpers.truncate(textRenderer, t.name(), listW - 18), listX + 10, y + 6, UiHelpers.TEXT_PRIMARY);
            ctx.drawTextWithShadow(textRenderer, t.category() + " | " + t.suggestedSettings().size() + " settings", listX + 10, y + 19, UiHelpers.TEXT_SECONDARY);
            y += rowH + 4;
        }

        if (selectedIndex >= 0 && selectedIndex < templates.size()) {
            ProfileTemplate t = templates.get(selectedIndex);
            int rightX = listX + listW + 12;
            int rightW = Math.max(140, width - rightX - 12);
            int ry = listY + 10;
            ctx.drawTextWithShadow(textRenderer, UiHelpers.truncate(textRenderer, t.name(), rightW - 16), rightX + 10, ry, UiHelpers.ACCENT);
            ry += 14;
            for (String line : UiHelpers.wrapText(textRenderer, t.description(), rightW - 20)) {
                ctx.drawTextWithShadow(textRenderer, line, rightX + 10, ry, UiHelpers.TEXT_PRIMARY);
                ry += 11;
            }
            ry += 4;
            String cats = t.includedCategories().stream().map(SettingCategory::defaultDisplayName).collect(Collectors.joining(", "));
            for (String line : UiHelpers.wrapText(textRenderer, "Categories: " + cats, rightW - 20)) {
                ctx.drawTextWithShadow(textRenderer, line, rightX + 10, ry, UiHelpers.TEXT_SECONDARY);
                ry += 11;
            }
            ry += 6;
            ctx.drawTextWithShadow(textRenderer, "Suggested Settings:", rightX + 10, ry, UiHelpers.TEXT_SECONDARY);
            ry += 12;
            for (var e : t.suggestedSettings().entrySet()) {
                if (ry > listY + listH - 16) break;
                String line = "  " + e.getKey() + " = " + e.getValue().toDisplayString();
                ctx.drawTextWithShadow(textRenderer, UiHelpers.truncate(textRenderer, line, rightW - 20), rightX + 10, ry, UiHelpers.TEXT_MUTED);
                ry += 11;
            }
        }

        if (!statusMessage.isBlank()) {
            ctx.drawTextWithShadow(textRenderer, statusMessage, 100, height - 24, UiHelpers.STATUS_ERR);
        }
    }

    @Override
    protected boolean onMouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            int y = listY + 6;
            for (int i = 0; i < templates.size(); i++) {
                int rowH = 34;
                if (mouseX >= listX + 4 && mouseX <= listX + listW - 4 && mouseY >= y && mouseY <= y + rowH) {
                    selectedIndex = i;
                    return true;
                }
                y += rowH + 4;
            }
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
