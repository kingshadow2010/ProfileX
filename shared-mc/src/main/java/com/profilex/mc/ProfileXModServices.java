package com.profilex.mc;

import com.profilex.core.apply.ApplyEngine;
import com.profilex.core.apply.PlatformSettingsBridge;
import com.profilex.core.backup.BackupManager;
import com.profilex.core.storage.ImportExportService;
import com.profilex.core.storage.ModSettings;
import com.profilex.core.storage.ModSettingsStore;
import com.profilex.core.storage.ProfileRepository;
import com.profilex.core.util.SafePathResolver;
import com.profilex.mc.platform.VersionedBridgeFactory;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Central service container for ProfileX client runtime.
 */
public final class ProfileXModServices {
    public static final String MOD_ID = "profilex";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static volatile ProfileXModServices instance;

    private final SafePathResolver paths;
    private final ProfileRepository repository;
    private final ModSettingsStore settingsStore;
    private final BackupManager backupManager;
    private final ImportExportService importExportService;
    private final PlatformSettingsBridge bridge;
    private final ApplyEngine applyEngine;
    private final ExecutorService ioExecutor;

    private ModSettings modSettings;
    private final List<String> startupWarnings = new ArrayList<>();
    private Optional<BackupManager.PendingTransaction> pendingInterruptedTransaction = Optional.empty();

    private ProfileXModServices(MinecraftClient client) {
        this.paths = new SafePathResolver(FabricLoader.getInstance().getConfigDir().resolve(MOD_ID));
        this.repository = new ProfileRepository(paths);
        this.settingsStore = new ModSettingsStore(paths);
        this.backupManager = new BackupManager(paths);
        this.importExportService = new ImportExportService(paths);
        this.bridge = VersionedBridgeFactory.create(client);
        this.applyEngine = new ApplyEngine(bridge, backupManager, repository, settingsStore);
        this.ioExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "profilex-io");
            t.setDaemon(true);
            return t;
        });

        initializeStorage();
    }

    public static synchronized void initialize(MinecraftClient client) {
        if (instance == null) {
            instance = new ProfileXModServices(client);
        }
    }

    public static ProfileXModServices get() {
        if (instance == null) {
            initialize(MinecraftClient.getInstance());
        }
        return instance;
    }

    private void initializeStorage() {
        try {
            Files.createDirectories(paths.profilesDir());
            Files.createDirectories(paths.backupsDir());
            Files.createDirectories(paths.importsTempDir());
            Files.createDirectories(paths.exportsDir());

            this.modSettings = settingsStore.load();
            ProfileRepository.LoadReport report = repository.loadAll();
            startupWarnings.addAll(report.warnings());
            this.pendingInterruptedTransaction = backupManager.readPendingTransaction();
            if (pendingInterruptedTransaction.isPresent()) {
                startupWarnings.add("Detected an interrupted profile apply from a previous session. You can restore the pre-apply backup.");
            }
        } catch (Exception e) {
            LOGGER.error("Failed to initialize ProfileX storage", e);
            this.modSettings = new ModSettings();
            startupWarnings.add("Storage initialization warning: " + e.getMessage());
        }
    }

    public SafePathResolver paths() {
        return paths;
    }

    public ProfileRepository repository() {
        return repository;
    }

    public ModSettingsStore settingsStore() {
        return settingsStore;
    }

    public ModSettings modSettings() {
        if (modSettings == null) {
            modSettings = new ModSettings();
        }
        return modSettings;
    }

    public void reloadModSettings() {
        try {
            this.modSettings = settingsStore.load();
        } catch (Exception e) {
            LOGGER.warn("Failed to reload ModSettings", e);
        }
    }

    public BackupManager backupManager() {
        return backupManager;
    }

    public ImportExportService importExportService() {
        return importExportService;
    }

    public PlatformSettingsBridge bridge() {
        return bridge;
    }

    public ApplyEngine applyEngine() {
        return applyEngine;
    }

    public ExecutorService ioExecutor() {
        return ioExecutor;
    }

    public List<String> startupWarnings() {
        return List.copyOf(startupWarnings);
    }

    public Optional<BackupManager.PendingTransaction> pendingInterruptedTransaction() {
        return pendingInterruptedTransaction;
    }

    public void clearPendingTransactionNotice() {
        try {
            backupManager.clearPendingTransaction();
        } catch (Exception e) {
            LOGGER.warn("Could not clear pending transaction journal", e);
        }
        pendingInterruptedTransaction = Optional.empty();
    }

    public void shutdown() {
        ioExecutor.shutdown();
    }
}
