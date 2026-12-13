package com.profilex.mc.platform;

import com.profilex.core.capture.SettingRegistry;
import com.profilex.core.profile.ApplyRequirement;
import com.profilex.core.profile.SettingCategory;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.GraphicsMode;
import net.minecraft.client.option.InactivityFpsLimit;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.option.MusicToastMode;
import net.minecraft.client.option.TextureFilteringMode;
import net.minecraft.client.sound.MusicTracker;
import net.minecraft.particle.ParticlesMode;

import java.util.Map;

/**
 * Minecraft 1.21.11 settings bridge implementation.
 * Handles 1.21.11 KeyBinding#getId, GraphicsMode preset (FAST/FANCY/FABULOUS/CUSTOM),
 * and new 1.21.11 video/gameplay/audio/accessibility options.
 */
public final class Mc12111SettingsBridge extends AbstractMcSettingsBridge {

    public Mc12111SettingsBridge(MinecraftClient client) {
        super(client);
    }

    @Override
    public String minecraftVersion() {
        return "1.21.11";
    }

    @Override
    protected String keyBindingId(KeyBinding kb) {
        return kb.getId();
    }

    @Override
    protected String keyBindingDisplayName(KeyBinding kb) {
        return KeyBinding.getLocalizedName(kb.getId()).get().getString();
    }

    @Override
    protected void registerVersionSpecificOptions(SettingRegistry registry, Map<String, OptionAccessor> accessors) {
        // Graphics preset (replaces getGraphicsMode in 1.21.11)
        registerEnum(
                "video.graphics_mode",
                SettingCategory.VIDEO,
                "Graphics Preset",
                ApplyRequirement.RESOURCE_RELOAD,
                GraphicsMode.class,
                GameOptions::getPreset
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
                GameOptions::getInvertMouseY
        );

        // New 1.21.11 Video options
        registerEnum("video.inactivity_fps_limit", SettingCategory.VIDEO, "FPS Limit When Inactive", ApplyRequirement.IMMEDIATE,
                InactivityFpsLimit.class, GameOptions::getInactivityFpsLimit);
        registerInt("video.cloud_render_distance", SettingCategory.VIDEO, "Cloud Render Distance", ApplyRequirement.IMMEDIATE,
                2, 128, GameOptions::getCloudRenderDistance);
        registerInt("video.weather_radius", SettingCategory.VIDEO, "Weather Render Radius", ApplyRequirement.IMMEDIATE,
                3, 10, GameOptions::getWeatherRadius);
        registerBool("video.cutout_leaves", SettingCategory.VIDEO, "Cutout Leaves", ApplyRequirement.RESOURCE_RELOAD,
                GameOptions::getCutoutLeaves);
        registerBool("video.vignette", SettingCategory.VIDEO, "Vignette", ApplyRequirement.IMMEDIATE,
                GameOptions::getVignette);
        registerBool("video.improved_transparency", SettingCategory.VIDEO, "Improved Transparency", ApplyRequirement.RESOURCE_RELOAD,
                GameOptions::getImprovedTransparency);
        registerDouble("video.chunk_fade", SettingCategory.VIDEO, "Chunk Fade", ApplyRequirement.IMMEDIATE,
                0.0, 2.0, GameOptions::getChunkFade);
        registerEnum("video.texture_filtering", SettingCategory.VIDEO, "Texture Filtering", ApplyRequirement.RESOURCE_RELOAD,
                TextureFilteringMode.class, GameOptions::getTextureFiltering);
        registerInt("video.max_anisotropy", SettingCategory.VIDEO, "Max Anisotropy", ApplyRequirement.RESOURCE_RELOAD,
                0, 16, GameOptions::getMaxAnisotropy);

        // New 1.21.11 Gameplay & Controls behavior options
        registerBool("gameplay.invert_x_mouse", SettingCategory.GAMEPLAY, "Invert X Mouse", ApplyRequirement.IMMEDIATE,
                GameOptions::getInvertMouseX);
        registerBool("gameplay.attack_toggled", SettingCategory.GAMEPLAY, "Toggle Attack", ApplyRequirement.IMMEDIATE,
                GameOptions::getAttackToggled);
        registerBool("gameplay.use_toggled", SettingCategory.GAMEPLAY, "Toggle Use", ApplyRequirement.IMMEDIATE,
                GameOptions::getUseToggled);
        registerInt("gameplay.sprint_window", SettingCategory.GAMEPLAY, "Sprint Double-Tap Window", ApplyRequirement.IMMEDIATE,
                0, 10, GameOptions::getSprintWindow);
        registerBool("gameplay.rotate_with_minecart", SettingCategory.GAMEPLAY, "Rotate With Minecart", ApplyRequirement.IMMEDIATE,
                GameOptions::getRotateWithMinecart);

        // New 1.21.11 Audio & Accessibility options
        registerEnum("audio.music_frequency", SettingCategory.AUDIO, "Music Frequency", ApplyRequirement.IMMEDIATE,
                MusicTracker.MusicFrequency.class, GameOptions::getMusicFrequency);
        registerEnum("audio.music_toast", SettingCategory.AUDIO, "Music Toast", ApplyRequirement.IMMEDIATE,
                MusicToastMode.class, GameOptions::getMusicToast);
        registerBool("accessibility.high_contrast_block_outline", SettingCategory.ACCESSIBILITY, "High Contrast Block Outline", ApplyRequirement.IMMEDIATE,
                GameOptions::getHighContrastBlockOutline);
    }
}
