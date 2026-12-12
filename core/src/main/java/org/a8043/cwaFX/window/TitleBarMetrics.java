package org.a8043.cwaFX.window;

/**
 * Immutable physical client-coordinate snapshot of the Windows caption button cluster.
 */
record TitleBarMetrics(int clientWidth, int clientHeight, int left, int top, int right, int bottom, int contentTop) {
    TitleBarMetrics(int clientWidth, int clientHeight, int left, int top, int right, int bottom) {
        this(clientWidth, clientHeight, left, top, right, bottom, 0);
    }

    static final TitleBarMetrics EMPTY = new TitleBarMetrics(0, 0, 0, 0, 0, 0);

    double reservedWidth(double sceneWidth) {
        return clientWidth > 0 ? Math.max(0, clientWidth - left) * sceneWidth / clientWidth : 0;
    }

    double contentOffset(double sceneHeight) {
        return clientHeight > 0 ? contentTop * sceneHeight / clientHeight : 0;
    }

    double minimumHeight(double sceneHeight) {
        return clientHeight > 0 ? Math.max(0, bottom) * sceneHeight / clientHeight : 0;
    }
}
