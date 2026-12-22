package net.runelite.client.plugins.microbot.harrykehoe.eclipsered;

import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.security.Login;

import java.util.concurrent.TimeUnit;

public class EclipseRedScript extends Script {

    public static String version = "1.2.0";
    public static int collectedCount = 0;
    public static String currentState = "COLLECTING";

    private final String TARGET_ITEM = "Eclipse red";

    // Ladder IDs from developer options
    private final int LADDER_DOWN_ID = 52620;
    private final int LADDER_UP_ID = 52614;

    // Floor planes (0 = surface/bank, 1 = middle floor, 2 = wine floor)
    private final int BANK_PLANE = 0;
    private final int WINE_PLANE = 2;

    private enum State {
        COLLECTING,
        GOING_TO_BANK,
        BANKING,
        RETURNING
    }

    private State state = State.COLLECTING;

    public boolean run(EclipseRedConfig config) {
        if (mainScheduledFuture != null && !mainScheduledFuture.isDone()) {
            return true;
        }

        Microbot.enableAutoRunOn = false;
        state = Rs2Inventory.isFull() ? State.GOING_TO_BANK : State.COLLECTING;

        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {
                if (!Microbot.isLoggedIn() || !super.run()) return;
                if (Rs2Player.isMoving() || Rs2Player.isAnimating()) return;

                currentState = state.name();

                switch (state) {
                    case COLLECTING:
                        handleCollecting();
                        break;
                    case GOING_TO_BANK:
                        handleGoingToBank();
                        break;
                    case BANKING:
                        handleBanking();
                        break;
                    case RETURNING:
                        handleReturning();
                        break;
                }

            } catch (Exception ex) {
                System.out.println(ex.getMessage());
            }
        }, 0, 1000, TimeUnit.MILLISECONDS);
        return true;
    }

    private void handleCollecting() {
        // Switch to banking when inventory fills up
        if (Rs2Inventory.isFull()) {
            Microbot.log("Inventory full — heading to bank.");
            state = State.GOING_TO_BANK;
            return;
        }

        // Make sure we are on the wine floor
        if (Rs2Player.getWorldLocation().getPlane() != WINE_PLANE) {
            state = State.RETURNING;
            return;
        }

        var eclipseRed = Microbot.getRs2TileItemCache().query()
                .withName(TARGET_ITEM)
                .within(15)
                .nearest();

        if (eclipseRed != null) {
            int currentCount = Rs2Inventory.count(TARGET_ITEM);
            if (eclipseRed.click("Take")) {
                boolean pickedUp = sleepUntil(() -> Rs2Inventory.count(TARGET_ITEM) > currentCount, 5000);
                if (pickedUp) {
                    collectedCount += (Rs2Inventory.count(TARGET_ITEM) - currentCount);
                }
            }
        } else {
            Microbot.log("No Eclipse red on ground. Hopping worlds...");
            int nextWorld = Login.getRandomWorld(true);
            Microbot.hopToWorld(nextWorld);
            sleepUntil(() -> Microbot.isLoggedIn() && Microbot.getClient().getWorld() == nextWorld, 15000);
        }
    }

    private void handleGoingToBank() {
        int currentPlane = Rs2Player.getWorldLocation().getPlane();

        // Once on the surface, move to banking
        if (currentPlane == BANK_PLANE) {
            state = State.BANKING;
            return;
        }

        // Query ladder 52620 using the 2.1.0+ cache API
        var ladder = Microbot.getRs2TileObjectCache().query()
                .withId(LADDER_DOWN_ID)
                .within(15)
                .nearest();

        if (ladder != null && ladder.click("Climb-down")) {
            sleepUntil(() -> Rs2Player.getWorldLocation().getPlane() < currentPlane, 6000);
        } else {
            Microbot.log("Could not find ladder 52620 to climb down!");
        }
    }

    private void handleBanking() {
        if (!Rs2Inventory.contains(TARGET_ITEM)) {
            Microbot.log("All Eclipse red banked — returning to ladders.");
            state = State.RETURNING;
            return;
        }

        if (!Rs2Bank.isOpen()) {
            Rs2Bank.openBank();
            sleepUntil(Rs2Bank::isOpen, 6000);
            return;
        }

        Rs2Bank.depositAll(TARGET_ITEM);
        sleepUntil(() -> !Rs2Inventory.contains(TARGET_ITEM), 4000);
        Rs2Bank.closeBank();
        state = State.RETURNING;
    }

    private void handleReturning() {
        int currentPlane = Rs2Player.getWorldLocation().getPlane();

        // Once back on the wine floor, resume collecting
        if (currentPlane == WINE_PLANE) {
            state = State.COLLECTING;
            return;
        }

        // Query ladder 52614 using the 2.1.0+ cache API
        var ladder = Microbot.getRs2TileObjectCache().query()
                .withId(LADDER_UP_ID)
                .within(15)
                .nearest();

        if (ladder != null && ladder.click("Climb-up")) {
            sleepUntil(() -> Rs2Player.getWorldLocation().getPlane() > currentPlane, 6000);
        } else {
            Microbot.log("Could not find ladder 52614 to climb up!");
        }
    }

    @Override
    public void shutdown() {
        super.shutdown();
    }
}