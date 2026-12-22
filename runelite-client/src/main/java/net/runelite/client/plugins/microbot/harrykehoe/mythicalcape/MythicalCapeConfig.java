package net.runelite.client.plugins.microbot.harrykehoe.mythicalcape;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;

@ConfigGroup("mythicalcape")
public interface MythicalCapeConfig extends Config {

    @ConfigItem(
            keyName = "useServant",
            name = "Use Demon Butler",
            description = "Use your butler to unnote teak planks when running low"
    )
    default boolean useServant() {
        return true;
    }

    @ConfigItem(
            keyName = "plankThreshold",
            name = "Restock Threshold",
            description = "Send the butler for more planks when inventory count drops to or below this"
    )
    default int plankThreshold() {
        return 6;
    }

    @ConfigItem(
            keyName = "minDelay",
            name = "Min Delay (ms)",
            description = "Minimum human-like delay between actions"
    )
    default int minDelay() {
        return 120;
    }

    @ConfigItem(
            keyName = "maxDelay",
            name = "Max Delay (ms)",
            description = "Maximum human-like delay between actions"
    )
    default int maxDelay() {
        return 260;
    }
}