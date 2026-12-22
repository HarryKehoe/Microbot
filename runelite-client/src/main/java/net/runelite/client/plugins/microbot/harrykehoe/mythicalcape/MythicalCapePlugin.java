package net.runelite.client.plugins.microbot.harrykehoe.mythicalcape;

import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;

import javax.inject.Inject;

@PluginDescriptor(
        name = "<html>[<font color=#00ff00>HK</font>] Mythical Cape</html>",
        description = "Builds and removes Mounted Mythical Capes using a butler",
        tags = {"construction", "mythical", "cape", "poh", "butler"},
        authors = {"HarryKehoe"},
        version = "1.0.0",
        enabledByDefault = false,
        isExternal = true
)


public class MythicalCapePlugin extends Plugin {
    @Inject
    private MythicalCapeScript script;

    @Override
    protected void startUp() {
        script.run();
    }

    @Override
    protected void shutDown() {
        script.shutdown();
    }
}