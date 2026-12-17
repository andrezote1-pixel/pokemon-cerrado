package com.gonzaga.cerradods;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Um mapa do voxel do Cerrado (gerado da ROM por vox_build.py e empacotado em assets/vox/G_M).
 * Monta as malhas que a GPU desenha: chão com relevo e barrancos, água, mata em colunas,
 * prédios (topo = telhado do desenho, frente = parede, projeção oblíqua do Emerald 3DS) e objetos em pé.
 * Vértice intercalado: x, y, z, nx, ny, nz, u, v (8 floats).
 */
final class VoxMap {
    int g, m, W, H, S, hw, hh;
    float[] hgt;
    byte[] cls, hf;
    int[][] bld, props, con;
    float[][] lamps;
    float[] ground, water, forest, build, prop;
    int nGround, nWater, nForest, nBuild, nProp;   // número de vértices
    boolean indoor;
    float ox, oz;                                   // deslocamento deste mapa (mapas vizinhos)

    static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[16384];
        int n;
        while ((n = in.read(b)) > 0) o.write(b, 0, n);
        in.close();
        return o.toByteArray();
    }

    static VoxMap parse(byte[] data, int g, int m) {
        ByteBuffer bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        if (bb.getInt() != 0x31584F56) return null;          // 'VOX1'
        VoxMap v = new VoxMap();
        v.g = g; v.m = m;
        v.W = bb.getInt(); v.H = bb.getInt(); v.S = bb.getInt();
        int n = v.W * v.H;
        v.hgt = new float[n];
        for (int i = 0; i < n; i++) v.hgt[i] = (bb.get() & 255) / 10f;
        v.cls = new byte[n];
        bb.get(v.cls);
        v.hw = v.W * 16 / v.S; v.hh = v.H * 16 / v.S;
        v.hf = new byte[v.hw * v.hh];
        bb.get(v.hf);
        int k = bb.getInt();
        v.bld = new int[k][5];
        for (int i = 0; i < k; i++) for (int j = 0; j < 5; j++) v.bld[i][j] = bb.getInt();
        k = bb.getInt();
        v.props = new int[k][4];
        for (int i = 0; i < k; i++) for (int j = 0; j < 4; j++) v.props[i][j] = bb.getInt();
        k = bb.getInt();
        v.lamps = new float[k][2];
        for (int i = 0; i < k; i++) { v.lamps[i][0] = bb.getFloat(); v.lamps[i][1] = bb.getFloat(); }
        k = bb.getInt();
        v.con = new int[k][4];
        for (int i = 0; i < k; i++) for (int j = 0; j < 4; j++) v.con[i][j] = bb.getInt();
        if (bb.remaining() >= 4) v.indoor = (bb.getInt() & 1) != 0;   // v19.8: sala (mapa interno)
        return v;
    }

    float hAt(float x, float z) {
        int xi = (int) Math.floor(x), zi = (int) Math.floor(z);
        if (xi < 0) xi = 0; if (zi < 0) zi = 0; if (xi >= W) xi = W - 1; if (zi >= H) zi = H - 1;
        return hgt[zi * W + xi];
    }

    // ------------------------------------------------------------ montagem
    static final class Buf {
        float[] a = new float[8 * 4096];
        int n;   // floats
        void v(float x, float y, float z, float nx, float ny, float nz, float u, float w) {
            if (n + 8 > a.length) { float[] b = new float[a.length * 2]; System.arraycopy(a, 0, b, 0, n); a = b; }
            a[n++] = x; a[n++] = y; a[n++] = z; a[n++] = nx; a[n++] = ny; a[n++] = nz; a[n++] = u; a[n++] = w;
        }
        void tri(float[] p, float[] q, float[] r, float[] up, float[] uq, float[] ur, float[] nn) {
            v(p[0], p[1], p[2], nn[0], nn[1], nn[2], up[0], up[1]);
            v(q[0], q[1], q[2], nn[0], nn[1], nn[2], uq[0], uq[1]);
            v(r[0], r[1], r[2], nn[0], nn[1], nn[2], ur[0], ur[1]);
        }
        void quad(float[] a1, float[] b1, float[] c1, float[] d1, float[] ua, float[] ub, float[] uc, float[] ud, float[] nn) {
            tri(a1, b1, c1, ua, ub, uc, nn);
            tri(a1, c1, d1, ua, uc, ud, nn);
        }
        float[] out() { return a; }   // sem cópia: quem usa lê só os n primeiros (nGround etc.)
    }

    static float[] P(float x, float y, float z) { return new float[]{x, y, z}; }

    float PW, PH;
    float[] uv(float px, float py) { return new float[]{px / PW, py / PH}; }

    void build() {
        PW = W * 16f; PH = H * 16f;
        buildGround(); buildWater(); buildForest(); buildBuildings(); buildProps();
    }

    void buildGround() {
        Buf b = new Buf();
        float[] up = {0, 1, 0};
        final float K = 6;
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            if (cls[y * W + x] == 6) continue;                  // vazio da sala / embaixo da parede em pé
            float h = hgt[y * W + x], X = x * 16, Y = y * 16;
            b.quad(P(x, h, y), P(x, h, y + 1), P(x + 1, h, y + 1), P(x + 1, h, y),
                    uv(X, Y), uv(X, Y + 16), uv(X + 16, Y + 16), uv(X + 16, Y), up);
            if (h <= 0) continue;
            float s = y + 1 < H ? hgt[(y + 1) * W + x] : 0, nn = y > 0 ? hgt[(y - 1) * W + x] : 0;
            float e = x + 1 < W ? hgt[y * W + x + 1] : 0, w = x > 0 ? hgt[y * W + x - 1] : 0;
            if (s < h) b.quad(P(x, s, y + 1), P(x + 1, s, y + 1), P(x + 1, h, y + 1), P(x, h, y + 1),
                    uv(X, Y + 16), uv(X + 16, Y + 16), uv(X + 16, Y + 16 - K), uv(X, Y + 16 - K), new float[]{0, 0, 1});
            if (nn < h) b.quad(P(x + 1, nn, y), P(x, nn, y), P(x, h, y), P(x + 1, h, y),
                    uv(X + 16, Y + K), uv(X, Y + K), uv(X, Y), uv(X + 16, Y), new float[]{0, 0, -1});
            if (e < h) b.quad(P(x + 1, e, y + 1), P(x + 1, e, y), P(x + 1, h, y), P(x + 1, h, y + 1),
                    uv(X + 16 - K, Y + 16), uv(X + 16 - K, Y), uv(X + 16, Y), uv(X + 16, Y + 16), new float[]{1, 0, 0});
            if (w < h) b.quad(P(x, w, y), P(x, w, y + 1), P(x, h, y + 1), P(x, h, y),
                    uv(X + K, Y), uv(X + K, Y + 16), uv(X, Y + 16), uv(X, Y), new float[]{-1, 0, 0});
        }
        ground = b.out(); nGround = b.n / 8;
    }

    void buildWater() {
        Buf b = new Buf();
        float[] up = {0, 1, 0}, z0 = {0, 0};
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) if (cls[y * W + x] == 4) {
            float yy = 0.03f + hgt[y * W + x];
            b.quad(P(x, yy, y), P(x, yy, y + 1), P(x + 1, yy, y + 1), P(x + 1, yy, y), z0, z0, z0, z0, up);
        }
        water = b.out(); nWater = b.n / 8;
    }

    float fBase(int x, int y) { return hAt(x * S / 16f, y * S / 16f); }
    boolean fOwn(int x, int y) { return (hf[y * hw + x] & 255) > 0; }
    float fH(int x, int y) {
        if (x < 0 || y < 0 || x >= hw || y >= hh) return 0;
        float b = fBase(x, y);
        int v = hf[y * hw + x] & 255;
        return v > 0 ? b + Math.round(v / 40f * 8f) / 8f : b;
    }

    void buildForest() {
        Buf b = new Buf();
        float VS = S / 16f;
        for (int y = 0; y < hh; y++) for (int x = 0; x < hw; x++) {
            if (!fOwn(x, y)) continue;
            float z = fH(x, y), zb = fBase(x, y);
            float x0 = x * VS, x1 = x0 + VS, y0 = y * VS, y1 = y0 + VS;
            float u = (x + 0.5f) / hw, v = (y + 0.5f) / hh;
            float[] t = {u, v};
            b.quad(P(x0, z, y0), P(x0, z, y1), P(x1, z, y1), P(x1, z, y0), t, t, t, t, new float[]{0, 1, 0});
            float[][] sides = {
                    {fH(x, y + 1), x0, y1, x1, y1, 0, 1},
                    {fH(x, y - 1), x1, y0, x0, y0, 0, -1},
                    {fH(x + 1, y), x1, y1, x1, y0, 1, 0},
                    {fH(x - 1, y), x0, y0, x0, y1, -1, 0}};
            for (float[] sd : sides) {
                float nz = Math.max(sd[0], zb);
                if (nz >= z) continue;
                b.quad(P(sd[1], nz, sd[2]), P(sd[3], nz, sd[4]), P(sd[3], z, sd[4]), P(sd[1], z, sd[2]), t, t, t, t,
                        new float[]{sd[5], 0, sd[6]});
            }
        }
        forest = b.out(); nForest = b.n / 8;
    }

    void buildBuildings() {
        Buf b = new Buf();
        for (int[] q : bld) {
            int bx0 = q[0], bx1 = q[1], top = q[2], by1 = q[3], wall = q[4];
            if (wall >= 2000) {     // torre redonda (farol): cilindro com o desenho da parede em volta e o telhado em cima
                int wr = wall - 2000, R = by1 - top + 1, Dp = Math.max(1, R - wr);
                float rad = (bx1 - bx0 + 1) / 2f, cx = bx0 + rad, cz = by1 + 1 - rad;
                float hb = hAt(cx, cz), Hh = hb + wr;
                float wy0 = (top + Dp) * 16, wy1 = (by1 + 1) * 16;
                int N = 20;
                for (int i = 0; i < N; i++) {
                    double a0 = Math.PI * i / N * 2 - Math.PI, a1 = Math.PI * (i + 1) / N * 2 - Math.PI;
                    float x0 = cx + (float) Math.sin(a0) * rad, z0 = cz + (float) Math.cos(a0) * rad;
                    float x1 = cx + (float) Math.sin(a1) * rad, z1 = cz + (float) Math.cos(a1) * rad;
                    // frente: coluna do desenho pela posição x; atrás: espelho
                    float u0 = (cx + (float) Math.sin(a0) * rad) * 16, u1 = (cx + (float) Math.sin(a1) * rad) * 16;
                    u0 = Math.max(bx0 * 16 + 3f, Math.min((bx1 + 1) * 16 - 3f, u0)); u1 = Math.max(bx0 * 16 + 3f, Math.min((bx1 + 1) * 16 - 3f, u1));
                    float am = (float) ((a0 + a1) / 2);
                    float[] nn = {(float) Math.sin(am), 0, (float) Math.cos(am)};
                    b.quad(P(x0, hb, z0), P(x1, hb, z1), P(x1, Hh, z1), P(x0, Hh, z0),
                            uv(u0, wy1), uv(u1, wy1), uv(u1, wy0), uv(u0, wy0), nn);
                    // telhado: cone baixo com as linhas de telhado do desenho
                    float ry0 = top * 16, ry1 = (top + Dp) * 16, rcx = cx * 16;
                    float peak = Hh + Math.min(1.2f, Dp * 0.5f);
                    float tu0 = rcx + (float) Math.sin(a0) * rad * 16, tu1 = rcx + (float) Math.sin(a1) * rad * 16;
                    float tv0 = (ry0 + ry1) / 2 + (float) Math.cos(a0) * (ry1 - ry0) / 2, tv1 = (ry0 + ry1) / 2 + (float) Math.cos(a1) * (ry1 - ry0) / 2;
                    b.tri(P(x0, Hh, z0), P(x1, Hh, z1), P(cx, peak, cz), uv(tu0, tv0), uv(tu1, tv1), uv(rcx, (ry0 + ry1) / 2),
                            norm((float) Math.sin(am), 0.8f, (float) Math.cos(am)));
                }
                continue;
            }
            if (wall >= 1000) {     // parede do fundo da sala: painel em pé com o desenho
                float n = wall - 1000, x0 = bx0, x1 = bx1 + 1, z = by1 + 1, wy0 = top * 16, wy1 = (by1 + 1) * 16;
                b.quad(P(x0, 0, z), P(x1, 0, z), P(x1, n, z), P(x0, n, z),
                        uv(x0 * 16, wy1), uv(x1 * 16, wy1), uv(x1 * 16, wy0), uv(x0 * 16, wy0), new float[]{0, 0, 1});
                b.quad(P(x0, n, z), P(x1, n, z), P(x1, n, z - 0.25f), P(x0, n, z - 0.25f),
                        uv(x0 * 16, wy0), uv(x1 * 16, wy0), uv(x1 * 16, wy0 + 1), uv(x0 * 16, wy0 + 1), new float[]{0, 1, 0});
                continue;
            }
            int R = by1 - top + 1, Dp = Math.max(1, R - wall);
            float hb = hAt((bx0 + bx1 + 1) / 2f, by1), Hh = wall + hb, B0 = hb;
            float x0 = bx0, x1 = bx1 + 1, zF = by1 + 1, zB = zF - Dp;
            float ridge = Hh + Math.min(1.1f, Dp * 0.42f), zM = (zF + zB) / 2;
            float wy0 = (top + Dp) * 16, wy1 = (by1 + 1) * 16;
            // frente (parede)
            b.quad(P(x0, B0, zF), P(x1, B0, zF), P(x1, Hh, zF), P(x0, Hh, zF),
                    uv(x0 * 16, wy1), uv(x1 * 16, wy1), uv(x1 * 16, wy0), uv(x0 * 16, wy0), new float[]{0, 0, 1});
            // telhado de duas águas
            float ry0 = top * 16, rym = (top + Dp / 2f) * 16, ry1 = (top + Dp) * 16;
            float[] nf = norm(0, zF - zM, ridge - Hh), nb = norm(0, zM - zB, ridge - Hh);
            b.quad(P(x0, Hh, zF), P(x1, Hh, zF), P(x1, ridge, zM), P(x0, ridge, zM),
                    uv(x0 * 16, ry1), uv(x1 * 16, ry1), uv(x1 * 16, rym), uv(x0 * 16, rym), new float[]{0, nf[1], nf[2]});
            b.quad(P(x1, Hh, zB), P(x0, Hh, zB), P(x0, ridge, zM), P(x1, ridge, zM),
                    uv(x1 * 16, ry0), uv(x0 * 16, ry0), uv(x0 * 16, rym), uv(x1 * 16, rym), new float[]{0, nb[1], -nb[2]});
            // laterais e oitões: coluna da borda da parede esticada
            float ul = x0 * 16 + 1, ur = x1 * 16 - 1;
            b.quad(P(x0, B0, zB), P(x0, B0, zF), P(x0, Hh, zF), P(x0, Hh, zB),
                    uv(ul, wy1), uv(ul + 0.01f, wy1), uv(ul + 0.01f, wy0), uv(ul, wy0), new float[]{-1, 0, 0});
            b.tri(P(x0, Hh, zB), P(x0, Hh, zF), P(x0, ridge, zM), uv(ul, wy0), uv(ul, wy0), uv(ul, ry0), new float[]{-1, 0, 0});
            b.quad(P(x1, B0, zF), P(x1, B0, zB), P(x1, Hh, zB), P(x1, Hh, zF),
                    uv(ur, wy1), uv(ur - 0.01f, wy1), uv(ur - 0.01f, wy0), uv(ur, wy0), new float[]{1, 0, 0});
            b.tri(P(x1, Hh, zF), P(x1, Hh, zB), P(x1, ridge, zM), uv(ur, wy0), uv(ur, wy0), uv(ur, ry0), new float[]{1, 0, 0});
            // fundo liso
            b.quad(P(x1, B0, zB), P(x0, B0, zB), P(x0, Hh, zB), P(x1, Hh, zB),
                    uv(x0 * 16 + 2, wy1), uv(x0 * 16 + 1, wy1), uv(x0 * 16 + 1, wy0), uv(x0 * 16 + 2, wy0), new float[]{0, 0, -1});
        }
        build = b.out(); nBuild = b.n / 8;
    }

    static float[] norm(float x, float y, float z) {
        float l = (float) Math.sqrt(x * x + y * y + z * z);
        if (l == 0) return new float[]{0, 1, 0};
        return new float[]{x / l, y / l, z / l};
    }

    void buildProps() {
        Buf b = new Buf();
        for (int[] p : props) {
            float x0 = p[0], x1 = p[1] + 1, zc = p[3] + 0.55f, top = p[2];
            float hb = hAt(p[0] + 0.5f, p[3]), ht = p[3] + 1 - top + hb;
            float u0 = x0 * 16 / PW, u1 = x1 * 16 / PW, v0 = (p[3] + 1) * 16 / PH, v1 = top * 16 / PH;
            b.quad(P(x0, hb, zc), P(x1, hb, zc), P(x1, ht, zc), P(x0, ht, zc),
                    new float[]{u0, v0}, new float[]{u1, v0}, new float[]{u1, v1}, new float[]{u0, v1}, new float[]{0, 0, 1});
        }
        prop = b.out(); nProp = b.n / 8;
    }
}
