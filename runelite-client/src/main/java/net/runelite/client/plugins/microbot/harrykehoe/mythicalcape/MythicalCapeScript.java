package net.runelite.client.plugins.microbot.harrykehoe.mythicalcape;

import net.runelite.api.coords.LocalPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.globval.enums.InterfaceTab;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.keyboard.Rs2Keyboard;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.tabs.Rs2Tab;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;

import java.awt.event.KeyEvent;
import java.util.concurrent.TimeUnit;

public class MythicalCapeScript extends Script {
    private static final int TEAK_PLANK_ID = 8780;       // Unnoted Teak plank
    private static final int NOTED_TEAK_PLANK_ID = 8781; // Noted Teak plank
    private static final String TROPHY_SPACE = "Guild trophy space";
    private static final String MYTHICAL_CAPE_OBJECT = "Mythical cape";
    private static final String BUTLER_NAME = "Butler";
    private static final int PLANKS_PER_CAPE = 3;
    private static final int PREFETCH_MIN_PLANKS = 9;    // 3 capes worth of planks
    private static final int PREFETCH_MAX_PLANKS = 11;   // Upper bound of the 9-11 pre-fetch window
    private static final int PLANK_FETCH_AMOUNT = 20;
    private static final int FURNITURE_CREATION_GROUP_ID = 458;
    private static final int HOUSE_OPTIONS_GROUP_ID = 370;
    private static final int BUTLER_ARRIVE_DISTANCE = 1; // Must be on an adjacent tile (including diagonal)
    private static final int BUTLER_WAIT_TIMEOUT_MS = 25000;

    // Tracks an active butler unnote trip so we build while he's away instead of re-dispatching
    private boolean unnoteDeliveryInFlight = false;
    private boolean prefetchedForCurrentBatch = false;
    private boolean hasUsedNotesOnce = false;
    private long unnoteCooldownUntilMs = 0L;
    private int lastNotedQtyAtSubmit = -1;
    private int emptySlotsAtDispatch = -1;
    private int unnotedAtDispatch = -1;

    // Prevents double-firing VK_1 on the same "Select an option" frame before the client closes it
    private long lastSelectOptionPressMs = 0L;

    // Tracks whether we've logged/initialized state for the current session
    private boolean initializedForSession = false;

    public boolean run() {
        initializedForSession = false;
        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {
                if (!super.run() || !Microbot.isLoggedIn()) {
                    initializedForSession = false;
                    return;
                }

                if (!initializedForSession) {
                    initializedForSession = true;
                    resetDeliveryState();
                    hasUsedNotesOnce = false;
                    Rs2TileObjectModel initialCape = findBuiltCape();
                    Microbot.log("[Start] Initialized script; built cape present at start=" + (initialCape != null) + ".");
                }

                // Instant handler for "Select an option" (payment confirmation or stray option menu)
                if (tryPressOptionOneImmediately("run")) {
                    return;
                }

                // If the "Really remove it?" prompt is already open, press 1
                if (isRemovePromptOpen()) {
                    Microbot.log("[Remove] 'Really remove it?' prompt open; pressing 1.");
                    Rs2Keyboard.keyPress(KeyEvent.VK_1);
                    sleepUntil(() -> findBuiltCape() == null, 2500);
                    return;
                }

                // If the built cape is already present (e.g. starting mid-cycle), remove it before building
                Rs2TileObjectModel builtCape = findBuiltCape();
                if (builtCape != null) {
                    if (builtCape.hasAction("Remove")) {
                        Microbot.log("[Remove] Found built " + MYTHICAL_CAPE_OBJECT + "; starting removal.");
                        removeBuiltCape(builtCape);
                        return;
                    }
                    Microbot.log("[Remove] Found " + MYTHICAL_CAPE_OBJECT + " without 'Remove' action; waiting.");
                }

                // Refresh in-flight delivery status using empty-slot drop or unnoted plank increase
                syncDeliveryState();

                int unnotedPlanks = getUnnotedPlankCount();

                // Pre-fetch window (9-11 planks = 3 capes left): dispatch butler, then keep building
                if (!unnoteDeliveryInFlight
                        && !prefetchedForCurrentBatch
                        && unnotedPlanks >= PREFETCH_MIN_PLANKS
                        && unnotedPlanks <= PREFETCH_MAX_PLANKS) {
                    Microbot.log("[Prefetch] Planks in 9-11 window (" + unnotedPlanks + "); dispatching butler to unnote while building next 3 capes.");
                    dispatchButlerUnnote(unnotedPlanks);
                    return;
                }

                // Hard floor: cannot build another cape without at least 3 unnoted planks
                if (unnotedPlanks < PLANKS_PER_CAPE) {
                    if (isUnnoteDeliveryPending()) {
                        Microbot.log("[Planks] Unnoted count is " + unnotedPlanks + " (< 3); waiting for butler delivery to return...");
                        waitForDeliveryReturn();
                        return;
                    }
                    Microbot.log("[Planks] Unnoted count is " + unnotedPlanks + " (< 3) and no delivery in flight; dispatching butler.");
                    dispatchButlerUnnote(unnotedPlanks);
                    return;
                }

                // Reset in-flight tracking once we have enough unnoted planks to build
                lastNotedQtyAtSubmit = -1;

                // If the build menu is already open, press 4 to build Mythical cape
                if (Rs2Widget.isWidgetVisible(FURNITURE_CREATION_GROUP_ID, 0)) {
                    Microbot.log("[Build] Creation menu already open; pressing 4.");
                    Rs2Keyboard.keyPress(KeyEvent.VK_4);
                    waitForBuildAndRemove();
                    return;
                }

                // Query by name on the client thread without relying on TileObjectType
                Rs2TileObjectModel trophySpace = Microbot.getRs2TileObjectCache().query()
                        .withName(TROPHY_SPACE)
                        .nearestOnClientThread();

                if (trophySpace != null && trophySpace.hasAction("Build")) {
                    Microbot.log("[Build] Clicking 'Build' on " + TROPHY_SPACE + " (unnoted planks: " + unnotedPlanks + ", deliveryInFlight=" + unnoteDeliveryInFlight + ").");
                    trophySpace.click("Build");
                    if (sleepUntil(() -> Rs2Widget.isWidgetVisible(FURNITURE_CREATION_GROUP_ID, 0), 3000)) {
                        sleep(120, 220);
                        Microbot.log("[Build] Creation menu opened; pressing 4.");
                        Rs2Keyboard.keyPress(KeyEvent.VK_4);
                        waitForBuildAndRemove();
                    } else {
                        Microbot.log("[Build] Timed out waiting for creation menu after clicking 'Build'.");
                    }
                } else {
                    Microbot.log("[Build] Trophy space '" + TROPHY_SPACE + "' not found or missing 'Build' action.");
                }

            } catch (Exception ex) {
                Microbot.log("MythicalCapeScript error: " + ex.getMessage());
            }
        }, 0, 150, TimeUnit.MILLISECONDS);
        return true;
    }

    private void resetDeliveryState() {
        unnoteDeliveryInFlight = false;
        prefetchedForCurrentBatch = false;
        unnoteCooldownUntilMs = 0L;
        lastNotedQtyAtSubmit = -1;
        emptySlotsAtDispatch = -1;
        unnotedAtDispatch = -1;
    }

    private void syncDeliveryState() {
        if (!unnoteDeliveryInFlight) {
            return;
        }
        int currentEmpty = Rs2Inventory.emptySlotCount();
        int currentUnnoted = getUnnotedPlankCount();
        boolean slotsDecreased = emptySlotsAtDispatch >= 0 && currentEmpty < emptySlotsAtDispatch;
        boolean planksIncreased = unnotedAtDispatch >= 0 && currentUnnoted > unnotedAtDispatch;

        if (slotsDecreased || planksIncreased) {
            Microbot.log("[Delivery] Confirmed return! emptySlots: " + emptySlotsAtDispatch + " -> " + currentEmpty
                    + ", unnotedPlanks: " + unnotedAtDispatch + " -> " + currentUnnoted + ".");
            resetDeliveryState();
        }
    }

    private void waitForDeliveryReturn() {
        long start = System.currentTimeMillis();
        boolean returned = sleepUntil(() -> {
            if (tryPressOptionOneImmediately("waitDelivery")) {
                return false;
            }
            int currentEmpty = Rs2Inventory.emptySlotCount();
            int currentUnnoted = getUnnotedPlankCount();
            return (emptySlotsAtDispatch >= 0 && currentEmpty < emptySlotsAtDispatch)
                    || (unnotedAtDispatch >= 0 && currentUnnoted > unnotedAtDispatch);
        }, BUTLER_WAIT_TIMEOUT_MS);

        long elapsed = System.currentTimeMillis() - start;
        if (returned) {
            syncDeliveryState();
            sleep(150, 260);
        } else {
            Microbot.log("[Delivery] Timed out after " + elapsed + "ms waiting for butler return (emptySlotsAtDispatch="
                    + emptySlotsAtDispatch + ", now=" + Rs2Inventory.emptySlotCount() + ").");
            unnoteDeliveryInFlight = false;
            prefetchedForCurrentBatch = false;
            unnoteCooldownUntilMs = 0L;
        }
    }

    private boolean tryPressOptionOneImmediately(String source) {
        if (!Rs2Widget.hasWidget("Select an option")) {
            return false;
        }
        long now = System.currentTimeMillis();
        if (now - lastSelectOptionPressMs < 250L) {
            return true;
        }
        lastSelectOptionPressMs = now;
        Microbot.log("[Dialogue:" + source + "] 'Select an option' open; pressing 1 immediately.");
        Rs2Keyboard.keyPress(KeyEvent.VK_1);
        return true;
    }

    private boolean waitForSelectOptionAndPressOne(int timeoutMs, String source) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (Rs2Widget.hasWidget("Select an option")) {
                long now = System.currentTimeMillis();
                if (now - lastSelectOptionPressMs >= 250L) {
                    lastSelectOptionPressMs = now;
                    Microbot.log("[Dialogue:" + source + "] 'Select an option' open; pressing 1 immediately.");
                    Rs2Keyboard.keyPress(KeyEvent.VK_1);
                }
                return true;
            }
            sleep(30, 50);
        }
        return false;
    }

    private boolean isUnnoteDeliveryPending() {
        if (unnoteDeliveryInFlight) {
            return true;
        }
        long now = System.currentTimeMillis();
        if (now < unnoteCooldownUntilMs) {
            return true;
        }
        if (lastNotedQtyAtSubmit >= 0) {
            Rs2ItemModel noted = Rs2Inventory.get(NOTED_TEAK_PLANK_ID);
            if (noted != null && noted.getQuantity() < lastNotedQtyAtSubmit) {
                return true;
            }
        }
        return false;
    }

    private int getUnnotedPlankCount() {
        return Rs2Inventory.count(TEAK_PLANK_ID);
    }

    private void callServant() {
        Rs2NpcModel existingButler = Microbot.getRs2NpcCache().query()
                .withName(BUTLER_NAME)
                .nearestOnClientThread();

        if (isButlerNearby(existingButler)) {
            Microbot.log("[Servant] " + BUTLER_NAME + " already adjacent (" + formatButlerDistance(existingButler) + "). Switching to Inventory.");
            Rs2Tab.switchTo(InterfaceTab.INVENTORY);
            return;
        }

        Microbot.log("[Servant] " + BUTLER_NAME + " not adjacent (" + formatButlerDistance(existingButler) + "). Calling servant...");

        if (!Rs2Widget.isWidgetVisible(HOUSE_OPTIONS_GROUP_ID, 0)) {
            Microbot.log("[Servant] House options closed; switching to SETTINGS tab.");
            Rs2Tab.switchTo(InterfaceTab.SETTINGS);
            sleep(200, 320);

            if (Rs2Widget.clickWidget("View House Options")) {
                boolean opened = sleepUntil(() -> Rs2Widget.isWidgetVisible(HOUSE_OPTIONS_GROUP_ID, 0), 2500);
                Microbot.log("[Servant] Clicked 'View House Options' (opened=" + opened + ").");
            } else {
                Microbot.log("[Servant] Failed to click 'View House Options'.");
            }
        }

        if (Rs2Widget.isWidgetVisible(HOUSE_OPTIONS_GROUP_ID, 0)) {
            sleep(100, 180);
            if (Rs2Widget.clickWidget("Call Servant")) {
                Microbot.log("[Servant] Clicked 'Call Servant'; switching to INVENTORY tab before butler arrives.");
                Rs2Tab.switchTo(InterfaceTab.INVENTORY);
                sleep(80, 140);
                waitForButler();
            } else {
                Microbot.log("[Servant] Failed to click 'Call Servant'.");
            }
        }
    }

    private void waitForButler() {
        Microbot.log("[Servant] Waiting up to " + BUTLER_WAIT_TIMEOUT_MS + "ms for " + BUTLER_NAME + " within " + BUTLER_ARRIVE_DISTANCE + " tile...");

        boolean arrived = sleepUntil(() -> {
            Rs2NpcModel butler = Microbot.getRs2NpcCache().query()
                    .withName(BUTLER_NAME)
                    .nearestOnClientThread();

            return isButlerNearby(butler);
        }, BUTLER_WAIT_TIMEOUT_MS);

        Rs2NpcModel butler = Microbot.getRs2NpcCache().query()
                .withName(BUTLER_NAME)
                .nearestOnClientThread();

        if (arrived) {
            Microbot.log("[Servant] " + BUTLER_NAME + " arrived (" + formatButlerDistance(butler) + ").");
            sleep(180, 300);
        } else {
            Microbot.log("[Servant] Timed out waiting for " + BUTLER_NAME + " (" + formatButlerDistance(butler) + ").");
        }
    }

    private void dispatchButlerUnnote(int currentUnnoted) {
        if (isUnnoteDeliveryPending()) {
            Microbot.log("[Unnote] Delivery already pending; skipping duplicate dispatch.");
            return;
        }

        Rs2Tab.switchTo(InterfaceTab.INVENTORY);
        sleep(80, 140);

        Rs2NpcModel butler = Microbot.getRs2NpcCache().query()
                .withName(BUTLER_NAME)
                .nearestOnClientThread();

        // Hard failsafe: never interact with the butler unless he is on an adjacent tile
        if (!isButlerNearby(butler)) {
            Microbot.log("[Unnote] " + BUTLER_NAME + " not adjacent (" + formatButlerDistance(butler) + "); calling servant.");
            callServant();
            return;
        }

        int emptySlotsBefore = Rs2Inventory.emptySlotCount();
        if (emptySlotsBefore <= 0) {
            Microbot.log("[Unnote] Inventory full (emptySlots=0); cannot receive unnoted planks.");
            return;
        }

        Rs2ItemModel notedPlank = Rs2Inventory.get(NOTED_TEAK_PLANK_ID);
        int notedQtyBefore = notedPlank != null ? notedPlank.getQuantity() : -1;

        if (!hasUsedNotesOnce) {
            if (notedPlank == null) {
                Microbot.log("[Unnote] No noted Teak planks (ID " + NOTED_TEAK_PLANK_ID + ") found in inventory.");
                return;
            }

            Microbot.log("[Unnote] First unnote: found noted Teak plank stack (qty=" + notedQtyBefore + ", emptySlots=" + emptySlotsBefore + "); using item...");
            if (!Rs2Inventory.use(notedPlank)) {
                Microbot.log("[Unnote] Failed to select noted Teak plank.");
                return;
            }

            sleep(80, 140);

            butler = Microbot.getRs2NpcCache().query()
                    .withName(BUTLER_NAME)
                    .nearestOnClientThread();
            if (!isButlerNearby(butler)) {
                Microbot.log("[Unnote] " + BUTLER_NAME + " moved out of 1-tile range (" + formatButlerDistance(butler) + "); aborting click.");
                return;
            }
        } else {
            Microbot.log("[Unnote] Repeat order mode: talking directly to " + BUTLER_NAME + " (" + formatButlerDistance(butler) + ") without using notes.");
        }

        Microbot.log("[Unnote] Clicking " + BUTLER_NAME + " (" + formatButlerDistance(butler) + ")...");
        if (!butler.click()) {
            Microbot.log("[Unnote] Failed to click " + BUTLER_NAME + ".");
            return;
        }

        if (!waitForSelectOptionAndPressOne(3000, hasUsedNotesOnce ? "repeat" : "unnote")) {
            Microbot.log("[Unnote] Timed out waiting for 'Select an option' dialogue.");
            return;
        }

        if (!hasUsedNotesOnce) {
            if (!sleepUntil(() -> Rs2Widget.hasWidget("Enter amount"), 2500)) {
                Microbot.log("[Unnote] Timed out waiting for 'Enter amount' prompt.");
                return;
            }

            sleep(80, 140);
            Microbot.log("[Unnote] 'Enter amount' open; typing " + PLANK_FETCH_AMOUNT + " (emptySlots=" + emptySlotsBefore + ", unnotedPlanks=" + currentUnnoted + ", notedQty=" + notedQtyBefore + ").");
            Rs2Keyboard.typeString(String.valueOf(PLANK_FETCH_AMOUNT));
            sleep(60, 110);
            Rs2Keyboard.keyPress(KeyEvent.VK_ENTER);
            hasUsedNotesOnce = true;
        } else if (sleepUntil(() -> Rs2Widget.hasWidget("Enter amount"), 600)) {
            sleep(80, 140);
            Microbot.log("[Unnote] Repeat order fell back to 'Enter amount'; typing " + PLANK_FETCH_AMOUNT + ".");
            Rs2Keyboard.typeString(String.valueOf(PLANK_FETCH_AMOUNT));
            sleep(60, 110);
            Rs2Keyboard.keyPress(KeyEvent.VK_ENTER);
        }

        // Mark trip in-flight and return to the build loop so we build & remove 3 capes while he's away
        unnoteDeliveryInFlight = true;
        prefetchedForCurrentBatch = true;
        lastNotedQtyAtSubmit = notedQtyBefore;
        emptySlotsAtDispatch = emptySlotsBefore;
        unnotedAtDispatch = currentUnnoted;
        unnoteCooldownUntilMs = System.currentTimeMillis() + 6000L;
        Microbot.log("[Unnote] Dispatched butler (repeatMode=" + hasUsedNotesOnce + "); continuing build loop while delivery is in flight.");
    }

    private void waitForBuildAndRemove() {
        Microbot.log("[Build] Waiting for build animation or placed " + MYTHICAL_CAPE_OBJECT + "...");
        sleepUntil(() -> Rs2Player.getAnimation() != -1 || findBuiltCape() != null, 2500);
        sleepUntil(() -> Rs2Player.getAnimation() == -1 && findBuiltCape() != null, 5000);

        sleep(200, 320);
        if (Rs2Player.getAnimation() != -1) {
            sleepUntil(() -> Rs2Player.getAnimation() == -1, 2500);
        }

        Rs2TileObjectModel builtCape = findBuiltCape();
        Microbot.log("[Build] Finished build wait (anim=" + Rs2Player.getAnimation() + ", capePresent=" + (builtCape != null) + ").");
        if (builtCape != null && builtCape.hasAction("Remove")) {
            removeBuiltCape(builtCape);
        }
    }

    private void removeBuiltCape(Rs2TileObjectModel builtCape) {
        Microbot.log("[Remove] Clicking 'Remove' on " + MYTHICAL_CAPE_OBJECT + "...");
        builtCape.click("Remove");
        if (sleepUntil(this::isRemovePromptOpen, 2500)) {
            sleep(100, 180);
            Microbot.log("[Remove] Confirming removal with key 1.");
            Rs2Keyboard.keyPress(KeyEvent.VK_1);
        } else {
            Microbot.log("[Remove] Timed out waiting for 'Really remove it?' prompt.");
        }
        boolean removed = sleepUntil(() -> findBuiltCape() == null, 2500);
        Microbot.log("[Remove] Cape removed=" + removed + ".");
        sleep(100, 180);
    }

    private int getButlerTileDistance(Rs2NpcModel butler) {
        if (butler == null || butler.getLocalLocation() == null || Rs2Player.getLocalLocation() == null) {
            return Integer.MAX_VALUE;
        }
        LocalPoint butlerLoc = butler.getLocalLocation();
        LocalPoint playerLoc = Rs2Player.getLocalLocation();
        int dx = Math.abs(butlerLoc.getSceneX() - playerLoc.getSceneX());
        int dy = Math.abs(butlerLoc.getSceneY() - playerLoc.getSceneY());
        return Math.max(dx, dy);
    }

    private String formatButlerDistance(Rs2NpcModel butler) {
        int tiles = getButlerTileDistance(butler);
        if (tiles == Integer.MAX_VALUE) {
            return "not found / no local location";
        }
        return tiles + " tiles";
    }

    private boolean isButlerNearby(Rs2NpcModel butler) {
        return getButlerTileDistance(butler) <= BUTLER_ARRIVE_DISTANCE;
    }

    private boolean isRemovePromptOpen() {
        return Rs2Widget.hasWidget("Really remove it?");
    }

    private Rs2TileObjectModel findBuiltCape() {
        return Microbot.getRs2TileObjectCache().query()
                .withName(MYTHICAL_CAPE_OBJECT)
                .nearestOnClientThread();
    }
}