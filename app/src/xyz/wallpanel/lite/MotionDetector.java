package xyz.wallpanel.lite;

import java.nio.ByteBuffer;

/**
 * Lightweight motion detector.
 *
 * The camera frame is reduced to a tiny grid of average luminance (16x12 cells, each cell
 * sampled with just 4x4 points), so the cost is independent of the camera resolution and
 * stays around a few thousand byte reads per analysed frame.
 *
 * A global brightness shift (auto-exposure) is removed before comparing cells. The result
 * is the fraction of cells that changed noticeably; the service compares it with the
 * threshold for the user-selected sensitivity.
 */
final class MotionDetector {

    private static final int GW = 16;
    private static final int GH = 12;
    private static final int CELLS = GW * GH;
    private static final float PIXEL_DELTA = 12f;

    private final int[] previous = new int[CELLS];
    private final int[] current = new int[CELLS];
    private boolean hasPrevious;

    void reset() {
        hasPrevious = false;
    }

    static float thresholdFor(int sensitivity) {
        int s = Prefs.clamp(sensitivity, 1, 10);
        // s=1 -> 0.18 (low), s=5 -> ~0.074, s=10 -> ~0.024 (high)
        return (float) (0.18 * Math.pow(0.80, s - 1));
    }

    /**
     * @param y          Y plane buffer (YUV_420_888 plane 0)
     * @param width      frame width
     * @param height     frame height
     * @param rowStride  Y plane row stride
     * @return fraction of grid cells changed since the previous frame (0 on the first frame)
     */
    float analyze(ByteBuffer y, int width, int height, int rowStride, int sensitivity) {
        if (y == null || width <= 0 || height <= 0 || rowStride <= 0) return 0f;

        // Downsample by averaging 4x4 samples inside each grid cell.
        for (int gy = 0; gy < GH; gy++) {
            int y0 = gy * height / GH;
            int y1 = (gy + 1) * height / GH;
            if (y1 <= y0) y1 = y0 + 1;
            for (int gx = 0; gx < GW; gx++) {
                int x0 = gx * width / GW;
                int x1 = (gx + 1) * width / GW;
                if (x1 <= x0) x1 = x0 + 1;
                int sum = 0;
                for (int sy = 0; sy < 4; sy++) {
                    int yy = y0 + (y1 - y0 - 1) * sy / 3;
                    if (yy >= height) yy = height - 1;
                    int row = yy * rowStride;
                    for (int sx = 0; sx < 4; sx++) {
                        int xx = x0 + (x1 - x0 - 1) * sx / 3;
                        if (xx >= width) xx = width - 1;
                        int index = row + xx;
                        if (index < y.limit()) {
                            sum += y.get(index) & 0xFF;
                        }
                    }
                }
                current[gy * GW + gx] = sum / 16;
            }
        }

        if (!hasPrevious) {
            System.arraycopy(current, 0, previous, 0, CELLS);
            hasPrevious = true;
            return 0f;
        }

        // Global brightness shift (auto exposure / auto gain).
        int totalDelta = 0;
        for (int i = 0; i < CELLS; i++) {
            totalDelta += current[i] - previous[i];
        }
        float globalShift = totalDelta / (float) CELLS;

        int changed = 0;
        for (int i = 0; i < CELLS; i++) {
            float delta = Math.abs((current[i] - previous[i]) - globalShift);
            if (delta > PIXEL_DELTA) changed++;
        }
        System.arraycopy(current, 0, previous, 0, CELLS);

        return changed / (float) CELLS;
    }
}
