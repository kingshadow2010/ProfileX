package com.profilex.mc;

import com.profilex.mc.ui.ProfileManagerScreen;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.option.OptionsScreen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.text.Text;

import java.util.List;

/**
 * ProfileX Fabric client entrypoint.
 * Adds ONLY the Options-screen button entry point (and optional Mod Menu config screen).
 * Deliberately registers ZERO keybindings and ZERO background key listeners.
 */
public final class ProfileXClientMod implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        ClientLifecycleEvents.CLIENT_STARTED.register(ProfileXModServices::initialize);

        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            ProfileXModServices.get().shutdown();
        });

        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            if (screen instanceof OptionsScreen) {
                attachOptionsButton(client, screen, scaledWidth, scaledHeight);
            }
        });
    }

    private static void attachOptionsButton(MinecraftClient client, Screen screen, int width, int height) {
        List<ClickableWidget> buttons = Screens.getButtons(screen);
        int btnWidth = 96;
        int btnHeight = 20;

        int[] pos = findNonOverlappingPosition(buttons, width, height, btnWidth, btnHeight);

        ButtonWidget profilesButton = ButtonWidget.builder(
                        Text.translatable("profilex.button.options_entry"),
                        btn -> client.setScreen(new ProfileManagerScreen(screen)))
                .dimensions(pos[0], pos[1], btnWidth, btnHeight)
                .tooltip(Tooltip.of(Text.translatable("profilex.button.options_entry.tooltip")))
                .build();

        buttons.add(profilesButton);
    }

    private static int[] findNonOverlappingPosition(
            List<ClickableWidget> existing,
            int screenWidth,
            int screenHeight,
            int w,
            int h) {
        int[][] candidates = {
                {8, 6},
                {screenWidth - w - 8, 6},
                {8, screenHeight - h - 6},
                {screenWidth - w - 8, screenHeight - h - 6}
        };
        for (int[] c : candidates) {
            if (c[0] >= 0 && c[1] >= 0 && c[0] + w <= screenWidth && c[1] + h <= screenHeight
                    && !overlapsAny(existing, c[0], c[1], w, h)) {
                return c;
            }
        }
        return new int[]{8, 6};
    }

    private static boolean overlapsAny(List<ClickableWidget> existing, int x, int y, int w, int h) {
        for (ClickableWidget widget : existing) {
            int wx = widget.getX();
            int wy = widget.getY();
            int ww = widget.getWidth();
            int wh = widget.getHeight();
            if (x < wx + ww + 2 && x + w + 2 > wx && y < wy + wh + 2 && y + h + 2 > wy) {
                return true;
            }
        }
        return false;
    }
}
