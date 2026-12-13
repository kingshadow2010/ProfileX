package com.profilex.core.integration;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Registry of optional third-party mod adapters.
 */
public final class AdapterRegistry {
    private final Map<String, ThirdPartyAdapter> adapters = new LinkedHashMap<>();

    public void register(ThirdPartyAdapter adapter) {
        adapters.put(adapter.adapterId(), adapter);
    }

    public Optional<ThirdPartyAdapter> find(String adapterId) {
        return Optional.ofNullable(adapters.get(adapterId));
    }

    public Collection<ThirdPartyAdapter> all() {
        return Collections.unmodifiableCollection(adapters.values());
    }

    public List<ThirdPartyAdapter> available() {
        return adapters.values().stream()
                .filter(ThirdPartyAdapter::isAvailable)
                .toList();
    }
}
