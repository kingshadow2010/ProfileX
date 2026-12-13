package com.profilex.mc.compat;

import com.profilex.mc.ui.ProfileManagerScreen;
import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/**
 * Optional Mod Menu integration opening the exact same ProfileManagerScreen.
 */
public final class ProfileXModMenuIntegration implements ModMenuApi {

    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return ProfileManagerScreen::new;
    }
}
