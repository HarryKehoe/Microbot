package net.runelite.client.plugins.microbot.harrykehoe.eclipsered;

import com.google.inject.Provides;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.overlay.OverlayManager;

import javax.inject.Inject;

@PluginDescriptor(
        name = "<html>[<font color=#00ff00>HK</font>] Eclipse Red Collector</html>",
        description = "Collects Eclipse red, banks via ladders, and hops members worlds",
        tags = {"eclipse", "red", "collector", "harrykehoe"},
        enabledByDefault = false
)
public class EclipseRedPlugin extends Plugin {
    @Inject
    private EclipseRedConfig config;

    @Inject
    private EclipseRedScript eclipseRedScript;

    @Inject
    private OverlayManager overlayManager;

    @Inject
    private EclipseRedOverlay eclipseRedOverlay;

    @Provides
    EclipseRedConfig provideConfig(ConfigManager configManager) {
        return configManager.getConfig(EclipseRedConfig.class);
    }

    @Override
    protected void startUp() {
        EclipseRedScript.collectedCount = 0; // Reset session count on plugin enable
        overlayManager.add(eclipseRedOverlay);

        // Only start immediately if the toggle is already enabled
        if (config.enabled()) {
            eclipseRedScript.run(config);
        }
    }

    @Override
    protected void shutDown() {
        overlayManager.remove(eclipseRedOverlay);
        eclipseRedScript.shutdown();
    }

    @Subscribe
    public void onConfigChanged(ConfigChanged event) {
        if (!event.getGroup().equals("eclipsered")) return;

        if (event.getKey().equals("enabled")) {
            if (config.enabled()) {
                eclipseRedScript.run(config);
            } else {
                eclipseRedScript.shutdown();
            }
        }
    }
}