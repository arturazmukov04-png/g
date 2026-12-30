package com.example.automace;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Настройки в config/automace.json. Читаются при запуске игры. */
public class AutoMaceConfig {
    public boolean enabled = false;
    public boolean stunSlam = true;
    public double minFallDistance = 1.5;
    public boolean restoreSlot = true;
    public int restoreDelayTicks = 2;
    public boolean onlyPlayers = false;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path PATH = FabricLoader.getInstance().getConfigDir().resolve("automace.json");

    public static AutoMaceConfig load() {
        if (Files.exists(PATH)) {
            try {
                AutoMaceConfig config = GSON.fromJson(Files.readString(PATH), AutoMaceConfig.class);
                if (config != null) return config;
            } catch (IOException | RuntimeException e) {
                System.err.println("[AutoMace] Не удалось прочитать конфиг: " + e.getMessage());
                return new AutoMaceConfig(); // битый файл не перезаписываем
            }
        }
        AutoMaceConfig config = new AutoMaceConfig();
        config.save();
        return config;
    }

    public void save() {
        try {
            Files.writeString(PATH, GSON.toJson(this));
        } catch (IOException e) {
            System.err.println("[AutoMace] Не удалось сохранить конфиг: " + e.getMessage());
        }
    }
}
