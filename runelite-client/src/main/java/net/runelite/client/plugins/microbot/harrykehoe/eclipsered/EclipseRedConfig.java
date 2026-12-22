package net.runelite.client.plugins.microbot.harrykehoe.eclipsered;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;

@ConfigGroup("eclipsered")
public interface EclipseRedConfig extends Config {

    @ConfigItem(
            keyName = "enabled",
            name = "Start / Stop",
            description = "Toggle on to start collecting, off to stop early",
            position = 0
    )
    default boolean enabled() {
        return false;
    }
}