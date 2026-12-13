package com.profilex.core.storage;

import com.profilex.core.profile.Profile;
import com.profilex.core.util.AtomicFileWriter;
import com.profilex.core.util.SafePathResolver;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Manages persisted profiles on disk using UUID-keyed files and atomic writes.
 * Handles duplicate profile names cleanly because identity is strictly by UUID.
 */
public final class ProfileRepository {

    public enum SortOrder {
        FAVORITES_FIRST,
        NAME_ASC,
        RECENTLY_MODIFIED,
        RECENTLY_USED
    }

    public record LoadReport(List<Profile> profiles, List<String> warnings) {}

    private final SafePathResolver paths;
    private final Map<UUID, Profile> profiles = new LinkedHashMap<>();
    private final List<String> lastLoadWarnings = new ArrayList<>();

    public ProfileRepository(SafePathResolver paths) {
        this.paths = Objects.requireNonNull(paths, "paths");
    }

    public SafePathResolver paths() {
        return paths;
    }

    public synchronized LoadReport loadAll() throws IOException {
        Files.createDirectories(paths.profilesDir());
        profiles.clear();
        lastLoadWarnings.clear();

        // First recover any interrupted writes (.tmp / .bak)
        try (Stream<Path> files = Files.list(paths.profilesDir())) {
            for (Path p : files.toList()) {
                String name = p.getFileName().toString();
                if (name.endsWith(".json.bak")) {
                    Path target = p.resolveSibling(name.substring(0, name.length() - 4));
                    AtomicFileWriter.RecoveryOutcome outcome = AtomicFileWriter.recoverIfNeeded(target);
                    if (outcome.restoredFromBackupCopy()) {
                        lastLoadWarnings.add("Recovered profile file from backup copy: " + target.getFileName());
                    }
                } else if (name.endsWith(".json.tmp")) {
                    Files.deleteIfExists(p);
                    lastLoadWarnings.add("Cleaned up incomplete temporary profile file: " + name);
                }
            }
        }

        try (Stream<Path> files = Files.list(paths.profilesDir())) {
            for (Path p : files.filter(f -> f.getFileName().toString().endsWith(".json")).sorted().toList()) {
                try {
                    String raw = Files.readString(p, StandardCharsets.UTF_8);
                    ProfileSerializer.DeserializedProfile deserialized = ProfileSerializer.deserialize(raw);
                    Profile profile = deserialized.profile();
                    profiles.put(profile.id(), profile);
                    if (!deserialized.migrationNotes().isEmpty()) {
                        lastLoadWarnings.add(profile.name() + ": " + String.join("; ", deserialized.migrationNotes()));
                    }
                } catch (Exception e) {
                    lastLoadWarnings.add("Skipped unreadable profile '" + p.getFileName() + "': " + e.getMessage());
                }
            }
        }

        return new LoadReport(listAll(), List.copyOf(lastLoadWarnings));
    }

    public synchronized List<Profile> listAll() {
        return new ArrayList<>(profiles.values());
    }

    public synchronized Optional<Profile> findById(UUID id) {
        return Optional.ofNullable(profiles.get(id));
    }

    public synchronized List<Profile> findByName(String name) {
        if (name == null) return List.of();
        String target = name.trim();
        return profiles.values().stream()
                .filter(p -> p.name().equalsIgnoreCase(target))
                .toList();
    }

    public synchronized void save(Profile profile) throws IOException {
        Objects.requireNonNull(profile, "profile");
        Files.createDirectories(paths.profilesDir());
        Path target = paths.profileFile(profile.id());
        String json = ProfileSerializer.serialize(profile);
        AtomicFileWriter.writeUtf8(target, json);
        profiles.put(profile.id(), profile);
    }

    public synchronized boolean delete(UUID id) throws IOException {
        if (id == null) return false;
        Profile removed = profiles.remove(id);
        Path target = paths.profileFile(id);
        boolean deletedFile = Files.deleteIfExists(target);
        return removed != null || deletedFile;
    }

    public synchronized Profile duplicate(UUID sourceId, String newName) throws IOException {
        Profile source = profiles.get(sourceId);
        if (source == null) {
            throw new IllegalArgumentException("Profile not found: " + sourceId);
        }
        String resolvedName = (newName == null || newName.isBlank()) ? source.name() + " (Copy)" : newName;
        Profile copy = source.duplicate(resolvedName);
        save(copy);
        return copy;
    }

    public synchronized Profile rename(UUID id, String newName) throws IOException {
        Profile profile = profiles.get(id);
        if (profile == null) {
            throw new IllegalArgumentException("Profile not found: " + id);
        }
        profile.setName(newName);
        save(profile);
        return profile;
    }

    public synchronized Profile toggleFavorite(UUID id) throws IOException {
        Profile profile = profiles.get(id);
        if (profile == null) {
            throw new IllegalArgumentException("Profile not found: " + id);
        }
        profile.setFavorite(!profile.favorite());
        save(profile);
        return profile;
    }

    public synchronized List<Profile> query(
            String searchQuery,
            boolean favoritesOnly,
            String categoryFilter,
            boolean recentOnly,
            SortOrder sortOrder) {
        String q = searchQuery == null ? "" : searchQuery.trim().toLowerCase(Locale.ROOT);
        String cat = categoryFilter == null ? "" : categoryFilter.trim();

        List<Profile> filtered = profiles.values().stream()
                .filter(p -> !favoritesOnly || p.favorite())
                .filter(p -> cat.isEmpty() || cat.equalsIgnoreCase("All") || p.category().equalsIgnoreCase(cat))
                .filter(p -> !recentOnly || p.lastAppliedAt() != null)
                .filter(p -> matchesSearch(p, q))
                .collect(java.util.stream.Collectors.toCollection(ArrayList::new));

        Comparator<Profile> comparator = switch (sortOrder == null ? SortOrder.FAVORITES_FIRST : sortOrder) {
            case FAVORITES_FIRST -> Comparator.comparing(Profile::favorite).reversed()
                    .thenComparing(Profile::updatedAt, Comparator.reverseOrder())
                    .thenComparing(p -> p.name().toLowerCase(Locale.ROOT));
            case NAME_ASC -> Comparator.comparing((Profile p) -> p.name().toLowerCase(Locale.ROOT))
                    .thenComparing(Profile::id);
            case RECENTLY_MODIFIED -> Comparator.comparing(Profile::updatedAt, Comparator.reverseOrder())
                    .thenComparing(p -> p.name().toLowerCase(Locale.ROOT));
            case RECENTLY_USED -> Comparator.comparing(
                    (Profile p) -> p.lastAppliedAt() != null ? p.lastAppliedAt() : java.time.Instant.EPOCH,
                    Comparator.reverseOrder())
                    .thenComparing(Profile::updatedAt, Comparator.reverseOrder());
        };
        filtered.sort(comparator);
        return Collections.unmodifiableList(filtered);
    }

    public synchronized List<String> listDistinctCategories() {
        return profiles.values().stream()
                .map(Profile::category)
                .filter(c -> c != null && !c.isBlank())
                .distinct()
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .toList();
    }

    public synchronized List<String> lastLoadWarnings() {
        return List.copyOf(lastLoadWarnings);
    }

    private static boolean matchesSearch(Profile p, String q) {
        if (q.isEmpty()) return true;
        if (p.name().toLowerCase(Locale.ROOT).contains(q)) return true;
        if (p.description().toLowerCase(Locale.ROOT).contains(q)) return true;
        if (p.category().toLowerCase(Locale.ROOT).contains(q)) return true;
        for (String tag : p.tags()) {
            if (tag.toLowerCase(Locale.ROOT).contains(q)) return true;
        }
        return false;
    }
}
