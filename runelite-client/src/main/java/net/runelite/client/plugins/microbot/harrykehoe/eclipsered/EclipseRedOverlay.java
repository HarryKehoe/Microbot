package net.runelite.client.plugins.microbot.harrykehoe.eclipsered;

import net.runelite.client.ui.overlay.OverlayPanel;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.client.ui.overlay.components.LineComponent;
import net.runelite.client.ui.overlay.components.TitleComponent;

import javax.inject.Inject;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;

public class EclipseRedOverlay extends OverlayPanel {

    @Inject
    public EclipseRedOverlay() {
        setPosition(OverlayPosition.TOP_LEFT);
        setNaughty();
    }

    @Override
    public Dimension render(Graphics2D graphics) {
        panelComponent.getChildren().clear();

        panelComponent.getChildren().add(TitleComponent.builder()
                .text("Eclipse Red")
                .color(Color.GREEN)
                .build());

        panelComponent.getChildren().add(LineComponent.builder()
                .left("State:")
                .right(EclipseRedScript.currentState)
                .build());

        panelComponent.getChildren().add(LineComponent.builder()
                .left("Collected:")
                .right(String.valueOf(EclipseRedScript.collectedCount))
                .build());

        return super.render(graphics);
    }
}