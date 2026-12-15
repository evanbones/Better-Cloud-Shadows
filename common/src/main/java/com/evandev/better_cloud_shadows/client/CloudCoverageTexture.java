package com.evandev.better_cloud_shadows.client;

import com.evandev.better_cloud_shadows.clouds.CloudField;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.Mth;

import java.util.Arrays;

public final class CloudCoverageTexture implements AutoCloseable {

    public static final int SIZE = 256;
    public static final int MAX_DILATE_RADIUS = 4;
    public static final int MAX_BLUR_RADIUS = 6;
    private static final int RECENTER_MARGIN = 4;
    public static final int SAFE_RADIUS = SIZE / 2 - RECENTER_MARGIN;
    private static final int PAD = 16;
    private static final float MAX_BLUR_SIGMA = 5f;
    private static final float SIGMA_STEP = 16f;

    private static final int PADDED = SIZE + PAD * 2;
    private static final int LINE_PAD = MAX_BLUR_RADIUS + 1;
    private static final long CHURN_WINDOW_NS = 1_000_000_000L;
    private static final long CHURN_INTERVAL_NS = 200_000_000L;
    private static final long LAYER_STAGGER_NS = CHURN_INTERVAL_NS / CloudField.MAX_LAYERS;

    private final DynamicTexture texture;
    private final Slice[] slices = new Slice[CloudField.MAX_LAYERS];
    private final float[] work = new float[PADDED * PADDED];
    private final float[] scratch = new float[PADDED * PADDED];
    private final float[] line = new float[PADDED + LINE_PAD * 2];
    private final float[] columnSums = new float[PADDED];
    private final int[] packed = new int[SIZE * SIZE];

    private int uploadedLayers;
    private int packedLayers;
    private long nextChurnBuild;

    public CloudCoverageTexture() {
        this.texture = new DynamicTexture(SIZE, SIZE, false);
        for (int i = 0; i < slices.length; i++) {
            slices[i] = new Slice();
        }
    }

    private static int toByte(float value) {
        return Mth.clamp(Math.round(value * 255f), 0, 255);
    }

    public static float blurRadius(float sigma) {
        float target = Mth.clamp(Math.round(sigma * SIGMA_STEP) / SIGMA_STEP, 0f, MAX_BLUR_SIGMA);
        if (target <= 0) return 0;

        float variance = target * target * 0.5f;
        for (int whole = 0; whole < MAX_BLUR_RADIUS; whole++) {
            float inner = whole * (whole + 1) * (2 * whole + 1) / 3f;
            float outer = (whole + 1) * (whole + 1);
            float weight = 1 + 2 * whole;
            if (variance > (inner + 2 * outer) / (weight + 2)) continue;

            float edge = (variance * weight - inner) / (2 * (outer - variance));
            return whole + Mth.clamp(edge, 0f, 1f);
        }
        return MAX_BLUR_RADIUS;
    }

    public int textureId() {
        return texture.getId();
    }

    public int originX(int layer) {
        return slices[layer].originX;
    }

    public int originZ(int layer) {
        return slices[layer].originZ;
    }

    public int uploadedLayers() {
        return uploadedLayers;
    }

    public boolean update(int layer, CloudField.Layer source, int centerX, int centerZ, int dilate, float blur) {
        Slice slice = slices[layer];

        int wantedX = centerX - SIZE / 2;
        int wantedZ = centerZ - SIZE / 2;
        int dx = wantedX - slice.originX;
        int dz = wantedZ - slice.originZ;

        boolean recenter = Math.abs(dx) > RECENTER_MARGIN || Math.abs(dz) > RECENTER_MARGIN;
        boolean resample = !slice.populated || source.signature() != slice.signature;
        boolean refilter = dilate != slice.builtDilate || blur != slice.builtBlur;
        if (!resample && !recenter && !refilter) return false;

        long now = System.nanoTime();
        if (slice.populated && !recenter && now - slice.lastBuild < CHURN_WINDOW_NS
                && (now < slice.lastBuild + CHURN_INTERVAL_NS || now < nextChurnBuild)) {
            return false;
        }
        slice.lastBuild = now;
        nextChurnBuild = now + LAYER_STAGGER_NS;

        slice.signature = source.signature();
        slice.builtDilate = dilate;
        slice.builtBlur = blur;

        if (resample || Math.abs(dx) >= PADDED || Math.abs(dz) >= PADDED) {
            slice.originX = wantedX;
            slice.originZ = wantedZ;
            sample(slice, source, 0, 0, PADDED, PADDED);
        } else if (recenter) {
            slice.originX = wantedX;
            slice.originZ = wantedZ;
            scroll(slice, source, dx, dz);
        }
        slice.populated = true;

        System.arraycopy(slice.raw, 0, work, 0, slice.raw.length);
        if (dilate > 0) dilate(dilate);
        if (blur > 0) {
            blur(blur);
            blur(blur);
        }
        pack(layer, work);
        return true;
    }

    private void pack(int layer, float[] filtered) {
        int shift = layer * 8;
        int keep = ~(0xFF << shift);
        for (int y = 0; y < SIZE; y++) {
            int row = (y + PAD) * PADDED + PAD;
            int out = y * SIZE;
            for (int x = 0; x < SIZE; x++) {
                packed[out + x] = packed[out + x] & keep | toByte(filtered[row + x]) << shift;
            }
        }
        packedLayers = Math.max(packedLayers, layer + 1);
    }

    public void upload(int layerCount) {
        NativeImage pixels = texture.getPixels();
        if (pixels == null) return;

        if (packedLayers > layerCount) {
            int keep = layerCount >= 4 ? -1 : (int) ((1L << (layerCount * 8)) - 1);
            for (int i = 0; i < packed.length; i++) packed[i] &= keep;
            for (int i = layerCount; i < slices.length; i++) slices[i].populated = false;
            packedLayers = layerCount;
        }
        for (int y = 0; y < SIZE; y++) {
            int out = y * SIZE;
            for (int x = 0; x < SIZE; x++) {
                pixels.setPixelRGBA(x, y, packed[out + x]);
            }
        }

        RenderSystem.assertOnRenderThread();
        texture.bind();
        pixels.upload(0, 0, 0, 0, 0, SIZE, SIZE, true, true, false, false);
        uploadedLayers = layerCount;
    }

    private void scroll(Slice slice, CloudField.Layer source, int dx, int dz) {
        float[] raw = slice.raw;
        int keptWidth = PADDED - Math.abs(dx);
        int srcColumn = Math.max(dx, 0);
        int dstColumn = Math.max(-dx, 0);

        int from = dz > 0 ? 0 : PADDED - 1;
        int to = dz > 0 ? PADDED : -1;
        int direction = dz > 0 ? 1 : -1;
        for (int y = from; y != to; y += direction) {
            int src = y + dz;
            if (src < 0 || src >= PADDED) continue;
            System.arraycopy(raw, src * PADDED + srcColumn, raw, y * PADDED + dstColumn, keptWidth);
        }

        if (dz > 0) {
            sample(slice, source, 0, PADDED - dz, PADDED, PADDED);
        } else if (dz < 0) {
            sample(slice, source, 0, 0, PADDED, -dz);
        }

        int rowStart = Math.max(-dz, 0);
        int rowEnd = PADDED - Math.max(dz, 0);
        if (dx > 0) {
            sample(slice, source, PADDED - dx, rowStart, PADDED, rowEnd);
        } else if (dx < 0) {
            sample(slice, source, 0, rowStart, -dx, rowEnd);
        }
    }

    private void sample(Slice slice, CloudField.Layer source, int minX, int minZ, int maxX, int maxZ) {
        CloudField.Coverage coverage = source.coverage();
        float[] raw = slice.raw;
        for (int y = minZ; y < maxZ; y++) {
            int cellZ = slice.originZ - PAD + y;
            int row = y * PADDED;
            for (int x = minX; x < maxX; x++) {
                raw[row + x] = coverage.at(slice.originX - PAD + x, cellZ);
            }
        }
    }

    private void dilate(int radius) {
        for (int y = 0; y < PADDED; y++) {
            int row = y * PADDED;
            for (int x = 0; x < PADDED; x++) {
                float best = 0;
                for (int d = -radius; d <= radius; d++) {
                    float value = work[row + Mth.clamp(x + d, 0, PADDED - 1)];
                    if (value > best) best = value;
                }
                scratch[row + x] = best;
            }
        }
        for (int y = 0; y < PADDED; y++) {
            for (int x = 0; x < PADDED; x++) {
                float best = 0;
                for (int d = -radius; d <= radius; d++) {
                    float value = scratch[Mth.clamp(y + d, 0, PADDED - 1) * PADDED + x];
                    if (value > best) best = value;
                }
                work[y * PADDED + x] = best;
            }
        }
    }

    private void blur(float radius) {
        int whole = (int) radius;
        float edge = radius - whole;
        float weight = 1f / (1f + 2f * whole + 2f * edge);
        int outer = whole + 1;

        // rows are copied into an edge-extended line so the window never needs clamping
        for (int y = 0; y < PADDED; y++) {
            int row = y * PADDED;
            System.arraycopy(work, row, line, LINE_PAD, PADDED);
            float first = work[row];
            float last = work[row + PADDED - 1];
            for (int i = 1; i <= LINE_PAD; i++) {
                line[LINE_PAD - i] = first;
                line[LINE_PAD + PADDED - 1 + i] = last;
            }

            float sum = 0;
            for (int d = -whole; d <= whole; d++) sum += line[LINE_PAD + d];
            for (int x = 0; x < PADDED; x++) {
                int center = LINE_PAD + x;
                scratch[row + x] = (sum + edge * (line[center - outer] + line[center + outer])) * weight;
                sum += line[center + outer] - line[center - whole];
            }
        }

        // columns keep running sums while walking down the rows, which keeps memory access sequential
        Arrays.fill(columnSums, 0f);
        for (int d = -whole; d <= whole; d++) {
            int source = Mth.clamp(d, 0, PADDED - 1) * PADDED;
            for (int x = 0; x < PADDED; x++) columnSums[x] += scratch[source + x];
        }
        for (int y = 0; y < PADDED; y++) {
            int row = y * PADDED;
            int above = Mth.clamp(y - outer, 0, PADDED - 1) * PADDED;
            int below = Mth.clamp(y + outer, 0, PADDED - 1) * PADDED;
            int leaving = Mth.clamp(y - whole, 0, PADDED - 1) * PADDED;
            for (int x = 0; x < PADDED; x++) {
                work[row + x] = (columnSums[x] + edge * (scratch[above + x] + scratch[below + x])) * weight;
                columnSums[x] += scratch[below + x] - scratch[leaving + x];
            }
        }
    }

    @Override
    public void close() {
        texture.close();
    }

    private static final class Slice {
        final float[] raw = new float[PADDED * PADDED];

        int originX;
        int originZ;
        long signature;
        long lastBuild;
        int builtDilate = -1;
        float builtBlur = -1;
        boolean populated;
    }
}
