package com.securepad.ui;

import javafx.scene.Node;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.SVGPath;

public final class Brand {
    private Brand() {}

    public static Node mark(boolean large) {
        SVGPath shape = new SVGPath();
        shape.setContent("M 3 1 H 16 L 22 7 V 23 H 3 Z M 16 1 V 7 H 22 M 7 11 H 18 M 7 15 H 16 M 7 19 H 13");
        shape.getStyleClass().add("mark-shape");
        StackPane tile = new StackPane(shape);
        tile.getStyleClass().add(large ? "brand-tile-large" : "brand-tile");
        if (large) {
            shape.setScaleX(1.6);
            shape.setScaleY(1.6);
        }
        return tile;
    }

    public static Node icon(String name) {
        SVGPath path = new SVGPath();
        path.setContent(switch (name) {
            case "new" -> "M3 1 H11 L15 5 V17 H3 Z M11 1 V5 H15 M6 10 H12 M9 7 V13";
            case "open" -> "M1 14 V4 H7 L9 6 H16 M1 14 L4 8 H18 L15 14 Z";
            case "save" -> "M2 2 H14 L17 5 V16 H2 Z M6 2 V7 H13 V2 M5 16 V11 H14 V16";
            case "lock" -> "M4 8 H15 V16 H4 Z M6 8 V5 A3.5 3.5 0 0 1 13 5 V8 M9.5 11 V13";
            case "import" -> "M3 11 V16 H16 V11 M9.5 2 V12 M6 8.5 L9.5 12 L13 8.5";
            case "search" -> "M14 7 A6 6 0 1 1 2 7 A6 6 0 1 1 14 7 M12.5 11.5 L17 16";
            default -> "M2 3 H16 M2 8 H16 M2 13 H16 M6 1 V5 M12 6 V10 M8 11 V15";
        });
        path.getStyleClass().add("line-icon");
        return new StackPane(path);
    }
}
