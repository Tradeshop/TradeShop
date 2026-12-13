/*
 *
 *                         Copyright (c) 2016-2023
 *                SparklingComet @ http://shanerx.org
 *               KillerOfPie @ http://killerofpie.github.io
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *                http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 *
 *  NOTICE: All modifications made by others to the source code belong
 *  to the respective contributor. No contributor should be held liable for
 *  any damages of any kind, whether be material or moral, which were
 *  caused by their contribution(s) to the project. See the full License for more information.
 *
 */

package org.shanerx.tradeshop.utils.versionmanagement;

import org.bukkit.ChatColor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.shanerx.tradeshop.player.Permissions;
import org.shanerx.tradeshop.utils.debug.Debug;
import org.shanerx.tradeshop.utils.debug.DebugLevels;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;

/**
 * Self-expiration for DEV builds.
 * <p>
 * A DEV jar built with {@code mvn -P expiration} carries {@code builddate.yml}, holding Maven's
 * build timestamp. Maven writes that timestamp in UTC, so every comparison here is made in UTC.
 * <ul>
 *   <li>From {@link #WARN_AFTER_DAYS} days old the console is told, a few times a day, when the build expires.</li>
 *   <li>From {@link #EXPIRE_AFTER_DAYS} days old the plugin warns admins and disables itself
 *       {@link #GRACE_TICKS} ticks (one day of uptime) after the server starts.</li>
 * </ul>
 * Every task is scheduled on the main thread: disabling a plugin and broadcasting to players are
 * not safe to do from an async task.
 */
public class Expirer {

    static final int EXPIRE_AFTER_DAYS = 60;
    static final int WARN_AFTER_DAYS = EXPIRE_AFTER_DAYS / 2;
    static final long TICKS_PER_DAY = 1728000L;
    static final long GRACE_TICKS = TICKS_PER_DAY;

    private static final int EXPIRED_MESSAGES_PER_DAY = 25, WARNING_MESSAGES_PER_DAY = 10;

    private final JavaPlugin plugin;

    public Expirer(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Where a build of the given age stands.
     *
     * @param buildTimeUtc the build timestamp, in UTC
     * @param nowUtc       the current time, in UTC
     * @return the stage the build is in
     */
    static Stage stageOf(LocalDateTime buildTimeUtc, LocalDateTime nowUtc) {
        if (buildTimeUtc.plusDays(EXPIRE_AFTER_DAYS).isBefore(nowUtc)) return Stage.EXPIRED;
        if (buildTimeUtc.plusDays(WARN_AFTER_DAYS).isBefore(nowUtc)) return Stage.WARNING;
        return Stage.FRESH;
    }

    /**
     * Parses the {@code buildtime} value Maven writes ({@code yyyy-MM-dd'T'HH.mm.ss}).
     *
     * @return the build time, or {@code null} if the value is missing or unfiltered
     */
    static LocalDateTime parseBuildTime(String raw) {
        if (raw == null || raw.trim().isEmpty() || raw.contains("${")) return null;
        try {
            return LocalDateTime.parse(raw.trim().replace(".", ":"));
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    public boolean initiateDevExpiration() {
        if (!plugin.getDescription().getVersion().toUpperCase().endsWith("DEV"))
            return false;

        InputStream buildDateResource = plugin.getResource("builddate.yml");
        if (buildDateResource == null)
            return false;

        YamlConfiguration buildDateFile = YamlConfiguration.loadConfiguration(new InputStreamReader(buildDateResource, StandardCharsets.UTF_8));
        LocalDateTime buildTime = parseBuildTime(buildDateFile.getString("buildtime"));
        Debug debugger = Debug.findDebugger();

        if (buildTime == null) {
            // A broken build date must never stop the plugin from loading.
            debugger.log("Could not read the build date of this DEV build, so it will not expire.", DebugLevels.DEV_EXPIRATION);
            return false;
        }

        LocalDateTime expiresAt = buildTime.plusDays(EXPIRE_AFTER_DAYS);
        BukkitScheduler scheduler = plugin.getServer().getScheduler();

        switch (stageOf(buildTime, LocalDateTime.now(ZoneOffset.UTC))) {
            case EXPIRED:
                // Repeating notice in the console.
                scheduler.runTaskTimer(plugin, () -> {
                    debugger.log("You are running a DEV build that expired on " + expiresAt.toLocalDate() + " (UTC). The plugin will disable itself soon!", DebugLevels.DEV_EXPIRATION);
                    debugger.log("Please update IMMEDIATELY to a newer DEV build for testing, or a BETA/RELEASE build on a live server.", DebugLevels.DEV_EXPIRATION);
                }, 5L, TICKS_PER_DAY / EXPIRED_MESSAGES_PER_DAY);

                // Countdown notices to admins at 90% and 95% of the grace time.
                scheduleCountdown(scheduler, 0.9);
                scheduleCountdown(scheduler, 0.95);

                // Disables the plugin when the grace time is up.
                scheduler.runTaskLater(plugin, () -> {
                    notifyAdmins("Post expiration use time has Expired! The plugin will now disable.");
                    plugin.getServer().getPluginManager().disablePlugin(plugin);
                }, GRACE_TICKS);

                return true;

            case WARNING:
                scheduler.runTaskTimer(plugin, () -> {
                    debugger.log("You are running a DEV build that will expire on " + expiresAt.toLocalDate() + " (UTC).", DebugLevels.DEV_EXPIRATION);
                    debugger.log("Please update to a newer DEV build for testing, or a BETA/RELEASE build on a live server.", DebugLevels.DEV_EXPIRATION);
                }, 5L, TICKS_PER_DAY / WARNING_MESSAGES_PER_DAY);

                return true;

            default:
                return false;
        }
    }

    private void scheduleCountdown(BukkitScheduler scheduler, double elapsedFraction) {
        long remainingSeconds = (long) (GRACE_TICKS * (1 - elapsedFraction) / 20);
        scheduler.runTaskLater(plugin,
                () -> notifyAdmins("Post expiration use time will expire and the plugin will be disabled in: " + formatSeconds(remainingSeconds)),
                (long) (GRACE_TICKS * elapsedFraction));
    }

    private void notifyAdmins(String message) {
        Debug.findDebugger().log(message, DebugLevels.DEV_EXPIRATION);
        plugin.getServer().broadcast(colorize(Debug.findDebugger().getFormattedPrefix(DebugLevels.DEV_EXPIRATION) + "&4" + message), Permissions.ADMIN.getPerm().toString());
    }

    public String colorize(String msg) {
        return ChatColor.translateAlternateColorCodes('&', msg);
    }

    public String formatSeconds(long seconds) {
        Duration duration = Duration.ofSeconds(seconds);

        return String.format("%02d:%02d:%02d", duration.toHours(), duration.toMinutes() % 60, seconds % 60);
    }

    enum Stage {
        FRESH,
        WARNING,
        EXPIRED
    }
}
