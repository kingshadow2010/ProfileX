package com.profilex.mc.platform;

import com.profilex.core.apply.PlatformSettingsBridge;
import net.minecraft.client.MinecraftClient;

public final class VersionedBridgeFactory {
    private VersionedBridgeFactory() {}

    public static PlatformSettingsBridge create(MinecraftClient client) {
        return new Mc12111SettingsBridge(client);
    }
}
