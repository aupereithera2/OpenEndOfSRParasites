package com.example.transcenmod.client;

public final class TranscenProjection {
    public static final int MAX_VERTICES = 16384;

    private TranscenProjection() {}

    public static int project(float[] triangles, float[] modelView, float[] projection,
            int width, int height, float[] output, int maxVertices) {
        if (triangles == null || modelView == null || projection == null || output == null
                || modelView.length < 16 || projection.length < 16
                || width <= 0 || height <= 0 || maxVertices <= 0) {
            return 0;
        }
        float[] mvp = new float[16];
        for (int col = 0; col < 4; col++) {
            int base = col * 4;
            float m0 = modelView[base];
            float m1 = modelView[base + 1];
            float m2 = modelView[base + 2];
            float m3 = modelView[base + 3];
            mvp[base]     = projection[0] * m0 + projection[4] * m1 + projection[8]  * m2 + projection[12] * m3;
            mvp[base + 1] = projection[1] * m0 + projection[5] * m1 + projection[9]  * m2 + projection[13] * m3;
            mvp[base + 2] = projection[2] * m0 + projection[6] * m1 + projection[10] * m2 + projection[14] * m3;
            mvp[base + 3] = projection[3] * m0 + projection[7] * m1 + projection[11] * m2 + projection[15] * m3;
        }

        float[] polyA = new float[16 * 6];
        float[] polyB = new float[16 * 6];
        int limit = Math.min(maxVertices, output.length / 6);
        int outCount = 0;

        for (int i = 0; i + 14 < triangles.length; i += 15) {
            for (int k = 0; k < 3; k++) {
                int src = i + k * 5;
                float x = triangles[src];
                float y = triangles[src + 1];
                float z = triangles[src + 2];
                int dst = k * 6;
                polyA[dst]     = mvp[0] * x + mvp[4] * y + mvp[8]  * z + mvp[12];
                polyA[dst + 1] = mvp[1] * x + mvp[5] * y + mvp[9]  * z + mvp[13];
                polyA[dst + 2] = mvp[2] * x + mvp[6] * y + mvp[10] * z + mvp[14];
                polyA[dst + 3] = mvp[3] * x + mvp[7] * y + mvp[11] * z + mvp[15];
                polyA[dst + 4] = triangles[src + 3];
                polyA[dst + 5] = triangles[src + 4];
            }

            int vertCount = 3;
            for (int plane = 0; plane < 6 && vertCount >= 3; plane++) {
                float[] in = (plane & 1) == 0 ? polyA : polyB;
                float[] out = (plane & 1) == 0 ? polyB : polyA;
                int nextCount = 0;

                int prev = vertCount - 1;
                float prevDist = clipDistance(in, prev * 6, plane);
                boolean prevInside = prevDist >= 0.0f;

                for (int curr = 0; curr < vertCount; curr++) {
                    int currOff = curr * 6;
                    int prevOff = prev * 6;
                    float currDist = clipDistance(in, currOff, plane);
                    boolean currInside = currDist >= 0.0f;

                    if (currInside != prevInside) {
                        float denom = prevDist - currDist;
                        float t = Math.abs(denom) > 1e-12f ? prevDist / denom : 0.0f;
                        if (t < 0.0f) t = 0.0f;
                        if (t > 1.0f) t = 1.0f;
                        if (nextCount < 16) {
                            int d = nextCount * 6;
                            for (int c = 0; c < 6; c++) {
                                out[d + c] = in[prevOff + c] + t * (in[currOff + c] - in[prevOff + c]);
                            }
                            nextCount++;
                        }
                    }
                    if (currInside && nextCount < 16) {
                        System.arraycopy(in, currOff, out, nextCount * 6, 6);
                        nextCount++;
                    }
                    prev = curr;
                    prevDist = currDist;
                    prevInside = currInside;
                }
                vertCount = nextCount;
            }

            if (vertCount < 3) {
                continue;
            }

            float x0 = polyA[0], y0 = polyA[1], z0 = polyA[2], w0 = polyA[3], u0 = polyA[4], v0 = polyA[5];
            if (w0 <= 1e-6f) continue;

            for (int tri = 1; tri + 1 < vertCount; tri++) {
                if (outCount + 3 > limit) {
                    return outCount;
                }
                int b = tri * 6;
                int c = (tri + 1) * 6;
                float wb = polyA[b + 3];
                float wc = polyA[c + 3];
                if (wb <= 1e-6f || wc <= 1e-6f) continue;

                emit(output, outCount * 6, x0, y0, z0, w0, u0, v0, width, height);
                emit(output, (outCount + 1) * 6, polyA[b], polyA[b + 1], polyA[b + 2], wb, polyA[b + 4], polyA[b + 5], width, height);
                emit(output, (outCount + 2) * 6, polyA[c], polyA[c + 1], polyA[c + 2], wc, polyA[c + 4], polyA[c + 5], width, height);
                outCount += 3;
            }
        }
        return outCount;
    }

    private static float clipDistance(float[] v, int off, int plane) {
        float w = v[off + 3];
        switch (plane) {
            case 0: return w + v[off];
            case 1: return w - v[off];
            case 2: return w + v[off + 1];
            case 3: return w - v[off + 1];
            case 4: return w + v[off + 2];
            default: return w - v[off + 2];
        }
    }

    private static void emit(float[] out, int off, float cx, float cy, float cz, float cw,
            float u, float v, int width, int height) {
        float invW = 1.0f / cw;
        float ndcX = cx * invW;
        float ndcY = cy * invW;
        float ndcZ = cz * invW;
        if (ndcZ >= 0.99999f) ndcZ = 0.99999f;
        if (ndcZ < -1.0f) ndcZ = -1.0f;
        out[off]     = (ndcX * 0.5f + 0.5f) * width;
        out[off + 1] = (0.5f - ndcY * 0.5f) * height;
        out[off + 2] = ndcZ;
        out[off + 3] = invW;
        out[off + 4] = u;
        out[off + 5] = v;
    }
}
