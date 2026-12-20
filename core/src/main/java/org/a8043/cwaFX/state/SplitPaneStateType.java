package org.a8043.cwaFX.state;

import javafx.scene.control.SplitPane;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

final class SplitPaneStateType implements NodeStateType<SplitPane> {
    private static final String DIVIDER_POSITIONS = "dividerPositions";

    @Override
    public Class<SplitPane> getType() {
        return SplitPane.class;
    }

    @Override
    public void apply(Map<String, Object> state, SplitPane node) {
        if (!(state.get(DIVIDER_POSITIONS) instanceof List<?> saved) || saved.size() != node.getDividers().size()) {
            return;
        }
        double[] positions = new double[saved.size()];
        for (int index = 0; index < positions.length; index++) {
            if (!(saved.get(index) instanceof Number number)) return;
            double position = number.doubleValue();
            if (!Double.isFinite(position) || position < 0 || position > 1) return;
            positions[index] = position;
        }
        node.setDividerPositions(positions);
    }

    @Override
    public Map<String, Object> capture(SplitPane node) {
        return Map.of(DIVIDER_POSITIONS, Arrays.stream(node.getDividerPositions()).boxed().toList());
    }
}
