package com.profilex.core.apply;

import com.profilex.core.capture.SettingDefinition;
import com.profilex.core.capture.SettingRegistry;
import com.profilex.core.capture.SettingsSnapshot;
import com.profilex.core.profile.Profile;
import com.profilex.core.profile.ResourcePackEntry;
import com.profilex.core.profile.SettingCategory;
import com.profilex.core.profile.SettingValue;
import com.profilex.core.storage.ProfileMigrator;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Compares two profiles side-by-side and detects whether live game settings
 * still match the last applied profile.
 */
public final class ProfileComparator {

    public enum DiffType {
        MATCH,
        DIFFERENT,
        ONLY_LEFT,
        ONLY_RIGHT
    }

    public record DiffEntry(
            SettingCategory category,
            String settingId,
            String displayName,
            String leftDisplay,
            String rightDisplay,
            DiffType diffType
    ) {}

    public record ProfileComparison(
            Profile left,
            Profile right,
            List<DiffEntry> settingDiffs,
            boolean resourcePacksMatch,
            String resourcePackSummary,
            boolean shadersMatch,
            String shaderSummary
    ) {
        public long differenceCount() {
            return settingDiffs.stream().filter(d -> d.diffType() != DiffType.MATCH).count()
                    + (resourcePacksMatch ? 0 : 1)
                    + (shadersMatch ? 0 : 1);
        }
    }

    public enum ActiveMatchState {
        NONE,
        EXACT_MATCH,
        MODIFIED_SINCE_APPLY
    }

    public record LiveMatchReport(
            ActiveMatchState state,
            List<String> driftedSettingNames,
            boolean resourcePacksDrifted
    ) {}

    private ProfileComparator() {}

    public static ProfileComparison compareProfiles(
            Profile left,
            Profile right,
            SettingRegistry registry,
            Set<SettingCategory> categoryFilter) {
        Objects.requireNonNull(left, "left");
        Objects.requireNonNull(right, "right");
        Objects.requireNonNull(registry, "registry");

        Set<String> allKeys = new LinkedHashSet<>();
        left.settings().keySet().forEach(k -> allKeys.add(ProfileMigrator.resolveCanonicalSettingId(k)));
        right.settings().keySet().forEach(k -> allKeys.add(ProfileMigrator.resolveCanonicalSettingId(k)));

        List<DiffEntry> diffs = new ArrayList<>();
        for (String id : allKeys) {
            SettingCategory cat = registry.find(id)
                    .map(SettingDefinition::category)
                    .orElseGet(() -> SettingRegistry.inferCategoryFromId(id));
            if (categoryFilter != null && !categoryFilter.isEmpty() && !categoryFilter.contains(cat)) {
                continue;
            }
            String display = registry.find(id).map(SettingDefinition::displayName).orElse(id);
            SettingValue lv = findSetting(left, id);
            SettingValue rv = findSetting(right, id);

            DiffType type;
            if (lv != null && rv != null) {
                type = Objects.equals(lv, rv) ? DiffType.MATCH : DiffType.DIFFERENT;
            } else if (lv != null) {
                type = DiffType.ONLY_LEFT;
            } else {
                type = DiffType.ONLY_RIGHT;
            }
            diffs.add(new DiffEntry(
                    cat,
                    id,
                    display,
                    lv == null ? "<absent>" : lv.toDisplayString(),
                    rv == null ? "<absent>" : rv.toDisplayString(),
                    type
            ));
        }

        List<String> leftPacks = left.resourcePacks().stream()
                .filter(ResourcePackEntry::enabled).map(ResourcePackEntry::id).toList();
        List<String> rightPacks = right.resourcePacks().stream()
                .filter(ResourcePackEntry::enabled).map(ResourcePackEntry::id).toList();
        boolean rpMatch = Objects.equals(leftPacks, rightPacks);
        String rpSummary = rpMatch
                ? "Identical (" + leftPacks.size() + " packs)"
                : leftPacks.size() + " pack(s) vs " + rightPacks.size() + " pack(s)";

        boolean shMatch = Objects.equals(
                left.shaderData() == null ? null : left.shaderData().packName() + ":" + left.shaderData().enabled(),
                right.shaderData() == null ? null : right.shaderData().packName() + ":" + right.shaderData().enabled());
        String shSummary = shMatch ? "Identical" : "Differs";

        return new ProfileComparison(left, right, List.copyOf(diffs), rpMatch, rpSummary, shMatch, shSummary);
    }

    public static LiveMatchReport checkActiveProfileMatch(
            Profile lastAppliedProfile,
            SettingsSnapshot live,
            SettingRegistry registry) {
        if (lastAppliedProfile == null || live == null) {
            return new LiveMatchReport(ActiveMatchState.NONE, List.of(), false);
        }
        List<String> drifted = new ArrayList<>();
        for (var entry : lastAppliedProfile.settings().entrySet()) {
            String id = ProfileMigrator.resolveCanonicalSettingId(entry.getKey());
            SettingCategory cat = registry.find(id)
                    .map(SettingDefinition::category)
                    .orElseGet(() -> SettingRegistry.inferCategoryFromId(id));
            if (!lastAppliedProfile.includedCategories().contains(cat)) {
                continue;
            }
            if (registry.find(id).isEmpty()) {
                continue; // Unsupported on this version; do not count as user drift
            }
            SettingValue liveVal = live.settings().get(id);
            if (!Objects.equals(entry.getValue(), liveVal)) {
                drifted.add(registry.find(id).map(SettingDefinition::displayName).orElse(id));
            }
        }

        boolean rpDrifted = false;
        if (lastAppliedProfile.includedCategories().contains(SettingCategory.RESOURCE_PACKS)) {
            List<String> profileOrder = lastAppliedProfile.resourcePacks().stream()
                    .filter(ResourcePackEntry::enabled)
                    .map(ResourcePackEntry::id)
                    .toList();
            List<String> liveOrder = live.resourcePacks().stream()
                    .filter(ResourcePackEntry::enabled)
                    .map(ResourcePackEntry::id)
                    .toList();
            // Only consider drift among currently available packs
            Set<String> avail = live.availableResourcePacks().stream()
                    .map(ResourcePackEntry::id)
                    .collect(java.util.stream.Collectors.toSet());
            List<String> filteredProfileOrder = avail.isEmpty()
                    ? profileOrder
                    : profileOrder.stream().filter(avail::contains).toList();
            rpDrifted = !Objects.equals(filteredProfileOrder, liveOrder);
        }

        ActiveMatchState state = (drifted.isEmpty() && !rpDrifted)
                ? ActiveMatchState.EXACT_MATCH
                : ActiveMatchState.MODIFIED_SINCE_APPLY;
        return new LiveMatchReport(state, List.copyOf(drifted), rpDrifted);
    }

    private static SettingValue findSetting(Profile profile, String canonicalId) {
        SettingValue direct = profile.settings().get(canonicalId);
        if (direct != null) return direct;
        for (var e : profile.settings().entrySet()) {
            if (ProfileMigrator.resolveCanonicalSettingId(e.getKey()).equals(canonicalId)) {
                return e.getValue();
            }
        }
        return null;
    }
}
