package com.profilex.mc.platform;

import com.profilex.core.apply.PlatformSettingsBridge;
import com.profilex.core.capture.SettingDefinition;
import com.profilex.core.capture.SettingRegistry;
import com.profilex.core.capture.SettingsSnapshot;
import com.profilex.core.integration.AdapterRegistry;
import com.profilex.core.integration.ThirdPartyAdapter;
import com.profilex.core.profile.AdapterPayload;
import com.profilex.core.profile.ApplyRequirement;
import com.profilex.core.profile.ResourcePackEntry;
import com.profilex.core.profile.SettingCategory;
import com.profilex.core.profile.SettingValue;
import com.profilex.core.profile.ShaderProfileData;
import com.profilex.mc.compat.IrisShaderAdapter;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.AttackIndicator;
import net.minecraft.client.option.CloudRenderMode;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.option.NarratorMode;
import net.minecraft.client.option.SimpleOption;
import net.minecraft.client.render.ChunkBuilderMode;
import net.minecraft.client.util.InputUtil;
import net.minecraft.network.message.ChatVisibility;
import net.minecraft.resource.ResourcePackManager;
import net.minecraft.resource.ResourcePackProfile;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.Arm;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;

/**
 * Shared Minecraft client settings bridge covering common vanilla Video, Gameplay,
 * Audio, Accessibility, KeyBindings, and Resource Packs across 1.21 and 1.21.11.
 * Version-specific options and API differences are supplied by subclasses.
 */
public abstract class AbstractMcSettingsBridge implements PlatformSettingsBridge {

    protected interface OptionAccessor {
        SettingValue read(GameOptions options);

        SingleSettingApplyResult write(MinecraftClient client, GameOptions options, SettingValue value);
    }

    protected final MinecraftClient client;
    protected final SettingRegistry registry = new SettingRegistry();
    protected final AdapterRegistry adapters = new AdapterRegistry();
    protected final Map<String, OptionAccessor> optionAccessors = new LinkedHashMap<>();

    protected AbstractMcSettingsBridge(MinecraftClient client) {
        this.client = Objects.requireNonNull(client, "client");
        registerCommonVanillaOptions();
        registerVersionSpecificOptions(registry, optionAccessors);
        registerDynamicKeyBindings();
        adapters.register(new IrisShaderAdapter());
    }

    protected abstract String keyBindingId(KeyBinding kb);

    protected abstract String keyBindingDisplayName(KeyBinding kb);

    protected abstract void registerVersionSpecificOptions(SettingRegistry registry, Map<String, OptionAccessor> accessors);

    @Override
    public String modLoaderDescription() {
        return FabricLoader.getInstance().getModContainer("fabricloader")
                .map(c -> "fabric-loader:" + c.getMetadata().getVersion().getFriendlyString())
                .orElse("fabric-loader");
    }

    @Override
    public SettingRegistry settingRegistry() {
        return registry;
    }

    @Override
    public AdapterRegistry adapterRegistry() {
        return adapters;
    }

    @Override
    public SettingsSnapshot captureCurrentSnapshot() {
        return captureCategories(Set.of(SettingCategory.values()));
    }

    @Override
    public SettingsSnapshot captureCategories(Set<SettingCategory> categories) {
        GameOptions options = client.options;
        Map<String, SettingValue> settings = new LinkedHashMap<>();
        List<String> warnings = new ArrayList<>();

        // Refresh keybinding definitions in case another mod added keys after init
        registerDynamicKeyBindings();

        for (Map.Entry<String, OptionAccessor> entry : optionAccessors.entrySet()) {
            SettingDefinition def = registry.find(entry.getKey()).orElse(null);
            if (def == null || !categories.contains(def.category())) {
                continue;
            }
            try {
                SettingValue val = entry.getValue().read(options);
                if (val != null) {
                    settings.put(entry.getKey(), val);
                }
            } catch (Exception e) {
                warnings.add("Failed to capture '" + entry.getKey() + "': " + e.getMessage());
            }
        }

        if (categories.contains(SettingCategory.CONTROLS) && options.allKeys != null) {
            for (KeyBinding kb : options.allKeys) {
                if (kb == null) continue;
                String id = "keybind." + keyBindingId(kb);
                InputUtil.Key bound = InputUtil.fromTranslationKey(kb.getBoundKeyTranslationKey());
                String inputType = switch (bound.getCategory()) {
                    case MOUSE -> "key.mouse";
                    case SCANCODE -> "key.scancode";
                    case KEYSYM -> "key.keyboard";
                };
                settings.put(id, SettingValue.ofKeybind(new SettingValue.KeybindData(
                        inputType,
                        bound.getCode(),
                        bound.getTranslationKey(),
                        List.of()
                )));
            }
        }

        List<ResourcePackEntry> selectedPacks = new ArrayList<>();
        List<ResourcePackEntry> availablePacks = new ArrayList<>();
        if (categories.contains(SettingCategory.RESOURCE_PACKS)) {
            ResourcePackManager rpm = client.getResourcePackManager();
            rpm.scanPacks();

            int idx = 0;
            Set<String> enabledSet = new LinkedHashSet<>();
            for (ResourcePackProfile profile : rpm.getEnabledProfiles()) {
                enabledSet.add(profile.getId());
                selectedPacks.add(new ResourcePackEntry(
                        profile.getId(),
                        profile.getDisplayName().getString(),
                        true,
                        idx++,
                        profile.isRequired()
                ));
            }

            int availIdx = 0;
            for (ResourcePackProfile profile : rpm.getProfiles()) {
                availablePacks.add(new ResourcePackEntry(
                        profile.getId(),
                        profile.getDisplayName().getString(),
                        enabledSet.contains(profile.getId()),
                        availIdx++,
                        profile.isRequired()
                ));
            }
        }

        Map<String, AdapterPayload> adapterPayloads = new LinkedHashMap<>();
        if (categories.contains(SettingCategory.THIRD_PARTY)) {
            for (ThirdPartyAdapter adapter : adapters.available()) {
                try {
                    adapterPayloads.put(adapter.adapterId(), adapter.capture());
                } catch (Exception e) {
                    warnings.add("Adapter '" + adapter.adapterId() + "' capture failed: " + e.getMessage());
                }
            }
        }

        return new SettingsSnapshot(
                Instant.now(),
                minecraftVersion(),
                settings,
                selectedPacks,
                availablePacks,
                null, // Shader pack selection is honestly unsupported without a public pack-switching API
                adapterPayloads,
                warnings
        );
    }

    @Override
    public SingleSettingApplyResult applySetting(String settingId, SettingValue targetValue) {
        if (settingId.startsWith("keybind.")) {
            return applyKeybind(settingId.substring("keybind.".length()), targetValue);
        }
        OptionAccessor accessor = optionAccessors.get(settingId);
        if (accessor == null) {
            return SingleSettingApplyResult.fail("Unsupported setting: " + settingId);
        }
        try {
            return accessor.write(client, client.options, targetValue);
        } catch (Exception e) {
            return SingleSettingApplyResult.fail(e.getMessage());
        }
    }

    private SingleSettingApplyResult applyKeybind(String rawKeyId, SettingValue value) {
        if (value == null || value.type() != com.profilex.core.profile.SettingType.KEYBIND) {
            return SingleSettingApplyResult.fail("Invalid keybind value type");
        }
        GameOptions options = client.options;
        if (options.allKeys == null) {
            return SingleSettingApplyResult.fail("KeyBindings array unavailable");
        }
        KeyBinding target = null;
        for (KeyBinding kb : options.allKeys) {
            if (kb != null && keyBindingId(kb).equals(rawKeyId)) {
                target = kb;
                break;
            }
        }
        if (target == null) {
            return SingleSettingApplyResult.fail("KeyBinding not found: " + rawKeyId);
        }

        SettingValue.KeybindData kbData = value.asKeybind();
        InputUtil.Key resolvedKey;
        if (kbData.code() == -1 || "key.keyboard.unknown".equals(kbData.boundKeyName())) {
            resolvedKey = InputUtil.UNKNOWN_KEY;
        } else if (kbData.boundKeyName() != null && !kbData.boundKeyName().isBlank()) {
            resolvedKey = InputUtil.fromTranslationKey(kbData.boundKeyName());
            if (resolvedKey == InputUtil.UNKNOWN_KEY && kbData.code() >= 0) {
                resolvedKey = typeForName(kbData.inputType()).createFromCode(kbData.code());
            }
        } else {
            resolvedKey = typeForName(kbData.inputType()).createFromCode(kbData.code());
        }

        target.setBoundKey(resolvedKey);
        return SingleSettingApplyResult.ok();
    }

    private static InputUtil.Type typeForName(String inputType) {
        return switch (inputType) {
            case "key.mouse" -> InputUtil.Type.MOUSE;
            case "key.scancode" -> InputUtil.Type.SCANCODE;
            default -> InputUtil.Type.KEYSYM;
        };
    }

    @Override
    public ResourcePackApplyResult applyResourcePacks(List<ResourcePackEntry> desiredPacks, boolean skipMissing) {
        ResourcePackManager rpm = client.getResourcePackManager();
        rpm.scanPacks();

        Collection<ResourcePackProfile> currentlyEnabled = rpm.getEnabledProfiles();
        List<String> currentOrder = currentlyEnabled.stream().map(ResourcePackProfile::getId).toList();

        List<String> applied = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        List<String> targetIds = new ArrayList<>();

        for (ResourcePackEntry entry : desiredPacks) {
            if (!entry.enabled()) {
                continue;
            }
            if (rpm.hasProfile(entry.id())) {
                if (!targetIds.contains(entry.id())) {
                    targetIds.add(entry.id());
                    applied.add(entry.id());
                }
            } else {
                skipped.add(entry.id());
                if (!skipMissing) {
                    return new ResourcePackApplyResult(false, List.of(), skipped, false,
                            "Missing resource pack: " + entry.id());
                }
            }
        }

        // Preserve any required/pinned packs (e.g. vanilla, fabric, server-enforced packs)
        for (ResourcePackProfile active : currentlyEnabled) {
            if (active.isRequired() && !targetIds.contains(active.getId())) {
                targetIds.add(0, active.getId());
            }
        }
        for (ResourcePackProfile available : rpm.getProfiles()) {
            if (available.isRequired() && !targetIds.contains(available.getId())) {
                targetIds.add(0, available.getId());
            }
        }

        boolean changed = !currentOrder.equals(targetIds);
        if (changed) {
            rpm.setEnabledProfiles(targetIds);
            client.options.refreshResourcePacks(rpm);
            client.options.write();
        }

        return new ResourcePackApplyResult(true, applied, skipped, changed,
                changed ? "Updated resource pack selection" : "Resource packs already match");
    }

    @Override
    public SingleSettingApplyResult applyShaderData(ShaderProfileData shaderData) {
        return SingleSettingApplyResult.fail("Direct shader pack switching is not supported on this target without a public shader-pack API");
    }

    @Override
    public boolean isShaderIntegrationSupported() {
        return false;
    }

    @Override
    public boolean isShaderPackAvailable(String packName) {
        return false;
    }

    @Override
    public void saveAndRefreshClientState() {
        KeyBinding.updateKeysByCode();
        client.options.write();
        client.options.sendClientSettings();
    }

    @Override
    public CompletableFuture<Boolean> reloadResourcesIfNeeded(boolean packsChanged) {
        return client.reloadResources()
                .thenApply(v -> true)
                .exceptionally(ex -> false);
    }

    @Override
    public <T> CompletableFuture<T> runOnClientThread(Callable<T> action) {
        if (client.isOnThread()) {
            try {
                return CompletableFuture.completedFuture(action.call());
            } catch (Exception e) {
                return CompletableFuture.failedFuture(e);
            }
        }
        CompletableFuture<T> future = new CompletableFuture<>();
        client.execute(() -> {
            try {
                future.complete(action.call());
            } catch (Exception e) {
                future.completeExceptionally(e);
            }
        });
        return future;
    }

    protected void registerDynamicKeyBindings() {
        if (client.options == null || client.options.allKeys == null) return;
        for (KeyBinding kb : client.options.allKeys) {
            if (kb == null) continue;
            String id = "keybind." + keyBindingId(kb);
            if (registry.find(id).isEmpty()) {
                registry.register(SettingDefinition.keybind(id, keyBindingDisplayName(kb)));
            }
        }
    }

    protected void registerBool(String id, SettingCategory cat, String name, ApplyRequirement req,
                                java.util.function.Function<GameOptions, SimpleOption<Boolean>> getter) {
        registry.register(SettingDefinition.bool(id, cat, name, req));
        optionAccessors.put(id, new OptionAccessor() {
            @Override
            public SettingValue read(GameOptions options) {
                return SettingValue.ofBoolean(Boolean.TRUE.equals(getter.apply(options).getValue()));
            }

            @Override
            public SingleSettingApplyResult write(MinecraftClient c, GameOptions options, SettingValue value) {
                getter.apply(options).setValue(value.asBoolean());
                return SingleSettingApplyResult.ok();
            }
        });
    }

    protected void registerInt(String id, SettingCategory cat, String name, ApplyRequirement req, int min, int max,
                               java.util.function.Function<GameOptions, SimpleOption<Integer>> getter) {
        registry.register(SettingDefinition.integer(id, cat, name, req, min, max));
        optionAccessors.put(id, new OptionAccessor() {
            @Override
            public SettingValue read(GameOptions options) {
                return SettingValue.ofInt(getter.apply(options).getValue());
            }

            @Override
            public SingleSettingApplyResult write(MinecraftClient c, GameOptions options, SettingValue value) {
                int clamped = Math.max(min, Math.min(max, value.asInt()));
                getter.apply(options).setValue(clamped);
                return SingleSettingApplyResult.ok();
            }
        });
    }

    protected void registerDouble(String id, SettingCategory cat, String name, ApplyRequirement req, double min, double max,
                                  java.util.function.Function<GameOptions, SimpleOption<Double>> getter) {
        registry.register(SettingDefinition.dbl(id, cat, name, req, min, max));
        optionAccessors.put(id, new OptionAccessor() {
            @Override
            public SettingValue read(GameOptions options) {
                return SettingValue.ofDouble(getter.apply(options).getValue());
            }

            @Override
            public SingleSettingApplyResult write(MinecraftClient c, GameOptions options, SettingValue value) {
                double clamped = Math.max(min, Math.min(max, value.asDouble()));
                getter.apply(options).setValue(clamped);
                return SingleSettingApplyResult.ok();
            }
        });
    }

    protected <E extends Enum<E>> void registerEnum(String id, SettingCategory cat, String name, ApplyRequirement req,
                                                    Class<E> enumClass,
                                                    java.util.function.Function<GameOptions, SimpleOption<E>> getter) {
        E[] constants = enumClass.getEnumConstants();
        String[] names = new String[constants.length];
        for (int i = 0; i < constants.length; i++) {
            names[i] = constants[i].name();
        }
        registry.register(SettingDefinition.enumeration(id, cat, name, req, names));
        optionAccessors.put(id, new OptionAccessor() {
            @Override
            public SettingValue read(GameOptions options) {
                return SettingValue.ofEnum(getter.apply(options).getValue().name());
            }

            @Override
            public SingleSettingApplyResult write(MinecraftClient c, GameOptions options, SettingValue value) {
                E parsed = Enum.valueOf(enumClass, value.asString().trim().toUpperCase(Locale.ROOT));
                getter.apply(options).setValue(parsed);
                return SingleSettingApplyResult.ok();
            }
        });
    }

    protected void registerString(String id, SettingCategory cat, String name, ApplyRequirement req,
                                  java.util.function.Function<GameOptions, SimpleOption<String>> getter) {
        registry.register(SettingDefinition.string(id, cat, name, req));
        optionAccessors.put(id, new OptionAccessor() {
            @Override
            public SettingValue read(GameOptions options) {
                String v = getter.apply(options).getValue();
                return SettingValue.ofString(v == null ? "" : v);
            }

            @Override
            public SingleSettingApplyResult write(MinecraftClient c, GameOptions options, SettingValue value) {
                getter.apply(options).setValue(value.asString());
                return SingleSettingApplyResult.ok();
            }
        });
    }

    private void registerCommonVanillaOptions() {
        // Video & Graphics
        registerInt("video.render_distance", SettingCategory.VIDEO, "Render Distance", ApplyRequirement.IMMEDIATE, 2, 32, GameOptions::getViewDistance);
        registerInt("video.simulation_distance", SettingCategory.VIDEO, "Simulation Distance", ApplyRequirement.IMMEDIATE, 5, 32, GameOptions::getSimulationDistance);
        registerInt("video.max_fps", SettingCategory.VIDEO, "Max Framerate", ApplyRequirement.IMMEDIATE, 10, 260, GameOptions::getMaxFps);
        registerBool("video.vsync", SettingCategory.VIDEO, "VSync", ApplyRequirement.IMMEDIATE, GameOptions::getEnableVsync);

        // Fullscreen requires safe window toggle when changed
        registry.register(SettingDefinition.bool("video.fullscreen", SettingCategory.VIDEO, "Fullscreen", ApplyRequirement.DISPLAY_REINIT));
        optionAccessors.put("video.fullscreen", new OptionAccessor() {
            @Override
            public SettingValue read(GameOptions options) {
                return SettingValue.ofBoolean(Boolean.TRUE.equals(options.getFullscreen().getValue()));
            }

            @Override
            public SingleSettingApplyResult write(MinecraftClient c, GameOptions options, SettingValue value) {
                boolean desired = value.asBoolean();
                options.getFullscreen().setValue(desired);
                if (c.getWindow() != null && c.getWindow().isFullscreen() != desired) {
                    c.getWindow().toggleFullscreen();
                }
                return SingleSettingApplyResult.ok();
            }
        });

        registerDouble("video.gamma", SettingCategory.VIDEO, "Brightness", ApplyRequirement.IMMEDIATE, 0.0, 1.0, GameOptions::getGamma);
        registerInt("video.gui_scale", SettingCategory.VIDEO, "GUI Scale", ApplyRequirement.SCREEN_TRANSITION, 0, 8, GameOptions::getGuiScale);
        registerEnum("video.clouds", SettingCategory.VIDEO, "Clouds", ApplyRequirement.IMMEDIATE, CloudRenderMode.class, GameOptions::getCloudRenderMode);
        registerDouble("video.entity_distance_scaling", SettingCategory.VIDEO, "Entity Distance", ApplyRequirement.IMMEDIATE, 0.5, 5.0, GameOptions::getEntityDistanceScaling);
        registerInt("video.biome_blend", SettingCategory.VIDEO, "Biome Blend", ApplyRequirement.RESOURCE_RELOAD, 0, 7, GameOptions::getBiomeBlendRadius);
        registerInt("video.mipmap_levels", SettingCategory.VIDEO, "Mipmap Levels", ApplyRequirement.RESOURCE_RELOAD, 0, 4, GameOptions::getMipmapLevels);
        registerBool("video.ao", SettingCategory.VIDEO, "Smooth Lighting", ApplyRequirement.IMMEDIATE, GameOptions::getAo);
        registerBool("video.entity_shadows", SettingCategory.VIDEO, "Entity Shadows", ApplyRequirement.IMMEDIATE, GameOptions::getEntityShadows);
        registerEnum("video.chunk_builder_mode", SettingCategory.VIDEO, "Chunk Builder", ApplyRequirement.IMMEDIATE, ChunkBuilderMode.class, GameOptions::getChunkBuilderMode);
        registerInt("video.fov", SettingCategory.VIDEO, "FOV", ApplyRequirement.IMMEDIATE, 30, 110, GameOptions::getFov);
        registerDouble("video.distortion_effect_scale", SettingCategory.VIDEO, "Distortion Effects", ApplyRequirement.IMMEDIATE, 0.0, 1.0, GameOptions::getDistortionEffectScale);
        registerDouble("video.fov_effects", SettingCategory.VIDEO, "FOV Effects", ApplyRequirement.IMMEDIATE, 0.0, 1.0, GameOptions::getFovEffectScale);
        registerDouble("video.darkness_effect_scale", SettingCategory.VIDEO, "Darkness Pulsing", ApplyRequirement.IMMEDIATE, 0.0, 1.0, GameOptions::getDarknessEffectScale);
        registerDouble("video.glint_speed", SettingCategory.VIDEO, "Glint Speed", ApplyRequirement.IMMEDIATE, 0.0, 1.0, GameOptions::getGlintSpeed);
        registerDouble("video.glint_strength", SettingCategory.VIDEO, "Glint Strength", ApplyRequirement.IMMEDIATE, 0.0, 1.0, GameOptions::getGlintStrength);
        registerDouble("video.damage_tilt_strength", SettingCategory.VIDEO, "Damage Tilt", ApplyRequirement.IMMEDIATE, 0.0, 1.0, GameOptions::getDamageTiltStrength);
        registerInt("video.menu_background_blurriness", SettingCategory.VIDEO, "Menu Background Blur", ApplyRequirement.IMMEDIATE, 0, 10, GameOptions::getMenuBackgroundBlurriness);
        registerBool("video.show_autosave_indicator", SettingCategory.VIDEO, "Autosave Indicator", ApplyRequirement.IMMEDIATE, GameOptions::getShowAutosaveIndicator);

        // Gameplay & Interface
        registerBool("gameplay.auto_jump", SettingCategory.GAMEPLAY, "Auto-Jump", ApplyRequirement.IMMEDIATE, GameOptions::getAutoJump);
        registerBool("gameplay.view_bobbing", SettingCategory.GAMEPLAY, "View Bobbing", ApplyRequirement.IMMEDIATE, GameOptions::getBobView);
        registerEnum("gameplay.attack_indicator", SettingCategory.GAMEPLAY, "Attack Indicator", ApplyRequirement.IMMEDIATE, AttackIndicator.class, GameOptions::getAttackIndicator);
        registerEnum("gameplay.main_arm", SettingCategory.GAMEPLAY, "Main Hand", ApplyRequirement.IMMEDIATE, Arm.class, GameOptions::getMainArm);
        registerDouble("gameplay.mouse_sensitivity", SettingCategory.GAMEPLAY, "Mouse Sensitivity", ApplyRequirement.IMMEDIATE, 0.0, 1.0, GameOptions::getMouseSensitivity);
        registerDouble("gameplay.mouse_wheel_sensitivity", SettingCategory.GAMEPLAY, "Scroll Sensitivity", ApplyRequirement.IMMEDIATE, 0.01, 10.0, GameOptions::getMouseWheelSensitivity);
        registerBool("gameplay.raw_mouse_input", SettingCategory.GAMEPLAY, "Raw Mouse Input", ApplyRequirement.IMMEDIATE, GameOptions::getRawMouseInput);
        registerBool("gameplay.discrete_mouse_scroll", SettingCategory.GAMEPLAY, "Discrete Scrolling", ApplyRequirement.IMMEDIATE, GameOptions::getDiscreteMouseScroll);
        registerBool("gameplay.sneak_toggled", SettingCategory.GAMEPLAY, "Toggle Sneak", ApplyRequirement.IMMEDIATE, GameOptions::getSneakToggled);
        registerBool("gameplay.sprint_toggled", SettingCategory.GAMEPLAY, "Toggle Sprint", ApplyRequirement.IMMEDIATE, GameOptions::getSprintToggled);
        registerBool("gameplay.touchscreen", SettingCategory.GAMEPLAY, "Touchscreen Mode", ApplyRequirement.IMMEDIATE, GameOptions::getTouchscreen);
        registerBool("gameplay.operator_items_tab", SettingCategory.GAMEPLAY, "Operator Items Tab", ApplyRequirement.IMMEDIATE, GameOptions::getOperatorItemsTab);
        registerEnum("gameplay.chat_visibility", SettingCategory.GAMEPLAY, "Chat Visibility", ApplyRequirement.IMMEDIATE, ChatVisibility.class, GameOptions::getChatVisibility);
        registerBool("gameplay.chat_colors", SettingCategory.GAMEPLAY, "Chat Colors", ApplyRequirement.IMMEDIATE, GameOptions::getChatColors);
        registerBool("gameplay.chat_links", SettingCategory.GAMEPLAY, "Web Links in Chat", ApplyRequirement.IMMEDIATE, GameOptions::getChatLinks);
        registerBool("gameplay.chat_links_prompt", SettingCategory.GAMEPLAY, "Prompt on Links", ApplyRequirement.IMMEDIATE, GameOptions::getChatLinksPrompt);
        registerDouble("gameplay.chat_opacity", SettingCategory.GAMEPLAY, "Chat Text Opacity", ApplyRequirement.IMMEDIATE, 0.0, 1.0, GameOptions::getChatOpacity);
        registerDouble("gameplay.chat_scale", SettingCategory.GAMEPLAY, "Chat Scale", ApplyRequirement.IMMEDIATE, 0.0, 1.0, GameOptions::getChatScale);
        registerDouble("gameplay.chat_width", SettingCategory.GAMEPLAY, "Chat Width", ApplyRequirement.IMMEDIATE, 0.0, 1.0, GameOptions::getChatWidth);
        registerDouble("gameplay.chat_height_focused", SettingCategory.GAMEPLAY, "Focused Chat Height", ApplyRequirement.IMMEDIATE, 0.0, 1.0, GameOptions::getChatHeightFocused);
        registerDouble("gameplay.chat_height_unfocused", SettingCategory.GAMEPLAY, "Unfocused Chat Height", ApplyRequirement.IMMEDIATE, 0.0, 1.0, GameOptions::getChatHeightUnfocused);
        registerDouble("gameplay.chat_line_spacing", SettingCategory.GAMEPLAY, "Chat Line Spacing", ApplyRequirement.IMMEDIATE, 0.0, 1.0, GameOptions::getChatLineSpacing);
        registerDouble("gameplay.chat_delay", SettingCategory.GAMEPLAY, "Chat Delay", ApplyRequirement.IMMEDIATE, 0.0, 6.0, GameOptions::getChatDelay);
        registerBool("gameplay.auto_suggestions", SettingCategory.GAMEPLAY, "Command Suggestions", ApplyRequirement.IMMEDIATE, GameOptions::getAutoSuggestions);
        registerBool("gameplay.only_show_secure_chat", SettingCategory.GAMEPLAY, "Only Show Secure Chat", ApplyRequirement.IMMEDIATE, GameOptions::getOnlyShowSecureChat);
        registerBool("gameplay.reduced_debug_info", SettingCategory.GAMEPLAY, "Reduced Debug Info", ApplyRequirement.IMMEDIATE, GameOptions::getReducedDebugInfo);
        registerBool("gameplay.allow_server_listing", SettingCategory.GAMEPLAY, "Allow Server Listings", ApplyRequirement.IMMEDIATE, GameOptions::getAllowServerListing);
        registerBool("gameplay.realms_notifications", SettingCategory.GAMEPLAY, "Realms Notifications", ApplyRequirement.IMMEDIATE, GameOptions::getRealmsNotifications);

        // Audio (every SoundCategory exposed by the target Minecraft version)
        for (SoundCategory sc : SoundCategory.values()) {
            String key = "audio." + sc.getName().toLowerCase(Locale.ROOT);
            String label = capitalize(sc.getName()) + " Volume";
            registerDouble(key, SettingCategory.AUDIO, label, ApplyRequirement.IMMEDIATE, 0.0, 1.0,
                    opts -> opts.getSoundVolumeOption(sc));
        }
        registerBool("audio.directional_audio", SettingCategory.AUDIO, "Directional Audio", ApplyRequirement.IMMEDIATE, GameOptions::getDirectionalAudio);
        registerString("audio.sound_device", SettingCategory.AUDIO, "Audio Output Device", ApplyRequirement.IMMEDIATE, GameOptions::getSoundDevice);

        // Accessibility
        registerEnum("accessibility.narrator", SettingCategory.ACCESSIBILITY, "Narrator", ApplyRequirement.IMMEDIATE, NarratorMode.class, GameOptions::getNarrator);
        registerBool("accessibility.narrator_hotkey", SettingCategory.ACCESSIBILITY, "Narrator Hotkey", ApplyRequirement.IMMEDIATE, GameOptions::getNarratorHotkey);
        registerBool("accessibility.show_subtitles", SettingCategory.ACCESSIBILITY, "Show Subtitles", ApplyRequirement.IMMEDIATE, GameOptions::getShowSubtitles);
        registerDouble("accessibility.text_background_opacity", SettingCategory.ACCESSIBILITY, "Text Background Opacity", ApplyRequirement.IMMEDIATE, 0.0, 1.0, GameOptions::getTextBackgroundOpacity);
        registerBool("accessibility.background_for_chat_only", SettingCategory.ACCESSIBILITY, "Background for Chat Only", ApplyRequirement.IMMEDIATE, GameOptions::getBackgroundForChatOnly);
        registerBool("accessibility.high_contrast", SettingCategory.ACCESSIBILITY, "High Contrast", ApplyRequirement.RESOURCE_RELOAD, GameOptions::getHighContrast);
        registerBool("accessibility.monochrome_logo", SettingCategory.ACCESSIBILITY, "Monochrome Logo", ApplyRequirement.IMMEDIATE, GameOptions::getMonochromeLogo);
        registerBool("accessibility.hide_lightning_flashes", SettingCategory.ACCESSIBILITY, "Hide Lightning Flashes", ApplyRequirement.IMMEDIATE, GameOptions::getHideLightningFlashes);
        registerBool("accessibility.hide_splash_texts", SettingCategory.ACCESSIBILITY, "Hide Splash Texts", ApplyRequirement.IMMEDIATE, GameOptions::getHideSplashTexts);
        registerDouble("accessibility.notification_display_time", SettingCategory.ACCESSIBILITY, "Notification Time", ApplyRequirement.IMMEDIATE, 0.5, 10.0, GameOptions::getNotificationDisplayTime);
        registerDouble("accessibility.panorama_speed", SettingCategory.ACCESSIBILITY, "Panorama Scroll Speed", ApplyRequirement.IMMEDIATE, 0.0, 1.0, GameOptions::getPanoramaSpeed);
        registerBool("accessibility.force_unicode_font", SettingCategory.ACCESSIBILITY, "Force Unicode Font", ApplyRequirement.RESOURCE_RELOAD, GameOptions::getForceUnicodeFont);
    }

    private static String capitalize(String s) {
        if (s == null || s.isEmpty()) return "";
        String clean = s.replace('_', ' ');
        return Character.toUpperCase(clean.charAt(0)) + clean.substring(1).toLowerCase(Locale.ROOT);
    }
}
