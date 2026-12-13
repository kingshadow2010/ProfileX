package com.profilex.mc.platform;

import com.profilex.core.capture.SettingRegistry;
import com.profilex.core.profile.ApplyRequirement;
import com.profilex.core.profile.SettingCategory;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.GraphicsMode;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.option.ParticlesMode;
import net.minecraft.text.Text;

import java.util.Map;

/**
 * Minecraft 1.21 settings bridge implementation.
 */
public final class Mc121SettingsBridge extends AbstractMcSettingsBridge {

    public Mc121SettingsBridge(MinecraftClient client) {
        super(client);
    }

    @Override
    public String minecraftVersion() {
        return "1.21";
    }

    @Override
    protected String keyBindingId(KeyBinding kb) {
        return kb.getTranslationKey();
    }

    @Override
    protected String keyBindingDisplayName(KeyBinding kb) {
        return Text.translatable(kb.getTranslationKey()).getString();
    }

    @Override
    protected void registerVersionSpecificOptions(SettingRegistry registry, Map<String, OptionAccessor> accessors) {
        registerEnum(
                "video.graphics_mode",
                SettingCategory.VIDEO,
                "Graphics Mode",
                ApplyRequirement.RESOURCE_RELOAD,
                GraphicsMode.class,
                GameOptions::getGraphicsMode
        );
        registerEnum(
                "video.particles",
                SettingCategory.VIDEO,
                "Particles",
                ApplyRequirement.IMMEDIATE,
                ParticlesMode.class,
                GameOptions::getParticles
        );
        registerBool(
                "gameplay.invert_y_mouse",
                SettingCategory.GAMEPLAY,
                "Invert Mouse",
                ApplyRequirement.IMMEDIATE,
                GameOptions::getInvertYMouse
        );
    }
}
