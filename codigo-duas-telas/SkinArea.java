package com.gonzaga.cerradods;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import kotlin.jvm.functions.Function0;

/**
 * Aba Mapa: alterna entre o mapa e os Pokémon da área, e mostra os passos do Repelente.
 * Baseado nas opções AREA WILD LIST e REPEL STEPS do Emerald 3DS
 * (https://github.com/ZallaxDev/emerald-3ds, Zallax e colaboradores, CC BY-NC-SA 4.0),
 * reescrito para o app Android do Pokémon Cerrado.
 */
public final class SkinArea {
    private SkinArea() {}

    static final int A_VIEW = 1, A_METHOD = 2, A_NIGHT = 3;

    static boolean showArea;
    static int method = -1;          // -1: primeiro método com Pokémon
    static int nightMode = -1;       // -1 automático, 0 dia, 1 noite
    static int lastMapKey = -1;

    static Field fSnap, fHost, fRom;
    static boolean fTried, fOk;

    // memória: gSaveBlock1Ptr e posição das variáveis do jogo (VarSet na ROM: id - 0x4000 + 0xDA1 halfwords)
    static final int SAVEBLOCK1_PTR = 0x030040C4;
    static final int VARS_OFFSET = 0x1B42;
    static final int VAR_REPEL_STEP_COUNT = 0x4021;
    static final byte[] B4 = new byte[4];
    static final byte[] B2 = new byte[2];
    static long repelReadAt;
    static int repelSteps;

    static void onTap(int action, int arg) {
        if (action == A_VIEW) { showArea = arg == 1; }
        else if (action == A_METHOD) { method = arg; }
        else if (action == A_NIGHT) { nightMode = nightMode == 1 ? 0 : 1; }
        else if (action == 77) { if (VoxGpu.failed) { VoxGpu.failed = false; VoxGpu.setOn(true); } else VoxGpu.setOn(!VoxGpu.on); }
        else if (action == 78) { VoxGpu.nextCamera(); }
        else if (action == 79) { SkinFollow.toggle(); }
        else if (action == 80) { SkinMapa.sel = SkinMapa.sel == arg ? -1 : arg; }
    }

    static boolean fields() {
        if (fTried) return fOk;
        fTried = true;
        try {
            fSnap = PanelView.class.getDeclaredField("snap"); fSnap.setAccessible(true);
            fHost = PanelView.class.getDeclaredField("host"); fHost.setAccessible(true);
            fRom = RomData.class.getDeclaredField("rom"); fRom.setAccessible(true);
            fOk = Skin.fields();
        } catch (Throwable e) {
            fOk = false;
        }
        return fOk;
    }

    static int readRepel() {
        long now = System.currentTimeMillis();
        if (now - repelReadAt < 400) return repelSteps;
        repelReadAt = now;
        try {
            Core.INSTANCE.readMem(SAVEBLOCK1_PTR, B4);
            int sb1 = (B4[0] & 255) | (B4[1] & 255) << 8 | (B4[2] & 255) << 16 | (B4[3] & 255) << 24;
            if (sb1 < 0x02000000 || sb1 >= 0x02040000) { repelSteps = 0; return 0; }
            Core.INSTANCE.readMem(sb1 + VARS_OFFSET + (VAR_REPEL_STEP_COUNT - 0x4000) * 2, B2);
            int v = (B2[0] & 255) | (B2[1] & 255) << 8;
            repelSteps = v > 0 && v <= 1000 ? v : 0;
        } catch (Throwable e) {
            repelSteps = 0;
        }
        return repelSteps;
    }

    @SuppressWarnings("unchecked")
    static void hit(PanelView pv, RectF r, Function0 f) throws Exception {
        ArrayList<Object> hits = (ArrayList<Object>) Skin.fHits.get(pv);
        hits.add(new PanelView$Hit(new RectF(r), f));
    }

    static String areaName(RomData rom, World w) {
        try {
            List<?> areas = rom.getAreas();
            int id = w.getArea();
            for (Object o : areas) {
                RomData$Area a = (RomData$Area) o;
                if (a.getId() == id) return a.getName();
            }
        } catch (Throwable e) { }
        return "Mapa atual";
    }

    static void segment(Canvas c, RectF r, String label, boolean on, float th) {
        float rad = r.height() * 0.42f;
        float bw = Math.max(2f, r.height() * 0.04f);
        Skin.tab(c, r, on, rad * .76f, bw);
        Skin.text(c, label, r.centerX(), r.centerY(), th, on ? 0xFF3A2600 : 0xFFFFFFFF, r.width() * 0.88f, 1, Skin.BOLD, on ? 0 : Skin.OUTLINE);
    }

    /**
     * Chamado no início de drawMapa. Desenha a barra de cima; no modo Pokémon da área
     * desenha a lista e devolve true (o mapa antigo não é desenhado). No modo mapa
     * encolhe o retângulo e devolve false.
     */
    public static boolean mapaPre(PanelView pv, RectF r) {
        try {
            if (!fields() || r == null) return false;
            Canvas c = (Canvas) Skin.fC.get(pv);
            if (c == null) return false;
            float u = Skin.fU.getFloat(pv);
            float barH = Math.max(7.5f * u, r.height() * 0.085f);
            float gap = 1.4f * u;

            int steps = readRepel();
            float x = r.left;
            boolean gpu = VoxGpu.on && !VoxGpu.failed;
            float cameraWeight = VoxGpu.camPreset == 0 ? 1f : 1.35f;
            float totalWeight = 1f + 1.15f + (gpu ? .6f + cameraWeight : 1f) + (steps > 0 ? 1.05f : 0f);
            int count = (gpu ? 4 : 3) + (steps > 0 ? 1 : 0);
            float segW = Math.min(30f * u, (r.width() - gap * (count - 1)) / totalWeight);
            RectF s1 = new RectF(x, r.top, x + segW, r.top + barH);
            RectF s2 = new RectF(s1.right + gap, r.top, s1.right + gap + segW * 1.15f, r.top + barH);
            segment(c, s1, "Mapa", !showArea, barH * 0.46f);
            segment(c, s2, "PokéÁrea", showArea, barH * 0.46f);
            hit(pv, s1, new SkinTap(A_VIEW, 0));
            hit(pv, s2, new SkinTap(A_VIEW, 1));
            // 3D desenhado pela GPU (voxel do Cerrado) ou o 3D antigo
            RectF s3 = new RectF(s2.right + gap, r.top, s2.right + gap + segW * (VoxGpu.on && !VoxGpu.failed ? 0.6f : 1.0f), r.top + barH);
            segment(c, s3, VoxGpu.failed ? "3D: erro" : VoxGpu.on ? "3D" : "3D antigo", VoxGpu.on && !VoxGpu.failed, barH * 0.46f);
            hit(pv, s3, new SkinTap(77, 0));
            if (VoxGpu.on && !VoxGpu.failed) {
                RectF s4 = new RectF(s3.right + gap, r.top, s3.right + gap + segW * (VoxGpu.camPreset == 0 ? 1.0f : 1.35f), r.top + barH);
                segment(c, s4, VoxGpu.camPreset == 0 ? "Câmera" : "Câmera: " + VoxGpu.CAM_NAME[VoxGpu.camPreset], false, barH * 0.46f);
                hit(pv, s4, new SkinTap(78, 0));
                // o jogo já tem o Pokémon seguidor nativo (desenhado pela própria ROM) — sem botão duplicado
            }
            if (steps > 0) {
                RectF rp = new RectF(r.right - segW * 1.05f, r.top, r.right, r.top + barH);
                float rad = barH * 0.32f;
                Skin.box(c, rp, rad, 0xFF9B5DE5, 0xFF6A35B8, 0xFFD5B8FF, Math.max(2f, barH * 0.035f), true);
                Skin.gloss(c, rp, rad, Math.max(2f, barH * 0.035f));
                Skin.text(c, "Repelente: " + steps + (steps == 1 ? " passo" : " passos"), rp.centerX(), rp.centerY(), barH * 0.36f, 0xFFFFFFFF, rp.width() * 0.9f, 1, Skin.BOLD, 0x66000000);
            }
            float top = r.top + barH + gap;
            if (!showArea) {
                // mapa ilustrado (se não der, o app desenha o mapa antigo)
                try {
                    Object host = fHost.get(pv);
                    RomData rom = host == null ? null : ((PanelHost) host).rom();
                    Snapshot snap = (Snapshot) fSnap.get(pv);
                    World w = snap == null ? null : PanelDs.liveWorld(snap.getWorld());
                    if (SkinMapa.draw(pv, c, new RectF(r.left, top, r.right, r.bottom), u, rom, w)) return true;
                } catch (Throwable e) { }
                r.top = top;
                return false;
            }
            RectF body = new RectF(r.left, top, r.right, r.bottom);
            drawArea(pv, c, body, u);
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    static void drawArea(PanelView pv, Canvas c, RectF r, float u) throws Exception {
        Object host = fHost.get(pv);
        RomData rom = host == null ? null : ((PanelHost) host).rom();
        Snapshot snap = (Snapshot) fSnap.get(pv);
        World w = snap == null ? null : PanelDs.liveWorld(snap.getWorld());
        float rad = 2.6f * u;
        Skin.box(c, r, rad, Skin.BLUE_TOP, Skin.BLUE_BOTTOM, Skin.BLUE_EDGE, u * .35f, true);
        Skin.ridge(c,r,rad,0x255D9ADA);
        if (rom == null || w == null) {
            Skin.text(c, "Entre no jogo para ver os Pokémon da área.", r.centerX(), r.centerY(), 3.4f * u, 0xFFDBE8FF, r.width() * 0.9f, 1, Skin.BOLD, 0x660A2A6B);
            return;
        }
        byte[] bytes = (byte[]) fRom.get(rom);
        if (!AreaMons.ready(bytes)) {
            Skin.text(c, AreaMons.failed() ? "Tabela de encontros não encontrada nesta ROM." : "Lendo os encontros da ROM…", r.centerX(), r.centerY(), 3.4f * u, 0xFFDBE8FF, r.width() * 0.9f, 1, Skin.BOLD, 0x660A2A6B);
            return;
        }
        int key = w.getGroup() * 256 + w.getNum();
        if (key != lastMapKey) { lastMapKey = key; method = -1; nightMode = -1; }
        AreaMons.Table t = AreaMons.forMap(bytes, w.getGroup(), w.getNum(), nightMode);

        float pad = 2.2f * u;
        float headH = 7f * u;
        String title = areaName(rom, w);
        Skin.text(c, title, r.left + pad, r.top + pad + headH * 0.45f, headH * 0.62f, 0xFFFFFFFF, r.width() * 0.55f, 0, Skin.pix(), 0xAA0A2A6B);
        if (t != null && t.hasNight) {
            RectF rn = new RectF(r.right - pad - 26f * u, r.top + pad, r.right - pad, r.top + pad + headH * 0.9f);
            Skin.pill(c, rn, t.night ? 0xFF2C3E8F : 0xFFF2AE12, t.night ? "Noite  ·  tocar p/ dia" : "Dia  ·  tocar p/ noite", rn.height() * 0.42f);
            hit(pv, rn, new SkinTap(A_NIGHT, 0));
        }
        if (t == null) {
            Skin.text(c, "Nenhum Pokémon selvagem neste lugar.", r.centerX(), r.centerY(), 3.6f * u, 0xFFDBE8FF, r.width() * 0.9f, 1, Skin.BOLD, 0x660A2A6B);
            return;
        }
        // métodos disponíveis
        List<Integer> avail = new ArrayList<Integer>();
        for (int i = 0; i < 6; i++) if (!t.methods.get(i).isEmpty()) avail.add(i);
        if (avail.isEmpty()) {
            Skin.text(c, "Nenhum Pokémon selvagem neste lugar.", r.centerX(), r.centerY(), 3.6f * u, 0xFFDBE8FF, r.width() * 0.9f, 1, Skin.BOLD, 0x660A2A6B);
            return;
        }
        if (method < 0 || !avail.contains(method)) method = avail.get(0);

        float ty = r.top + pad + headH + 0.8f * u, tH = 6.4f * u;
        float tg = 1.2f * u;
        float tw = Math.min(30f * u, (r.width() - 2 * pad - tg * (avail.size() - 1)) / avail.size());
        float tx = r.left + pad;
        for (int m : avail) {
            RectF rt = new RectF(tx, ty, tx + tw, ty + tH);
            segment(c, rt, AreaMons.METHOD_NAMES[m], m == method, tH * 0.42f);
            hit(pv, rt, new SkinTap(A_METHOD, m));
            tx += tw + tg;
        }

        List<AreaMons.Slot> list = t.methods.get(method);
        float gy = ty + tH + 1.6f * u;
        int cols = 3;
        int rows = Math.max(2, (list.size() + cols - 1) / cols);
        float cg = 1.4f * u;
        float cw = (r.width() - 2 * pad - cg * (cols - 1)) / cols;
        float ch = Math.min(22f * u, (r.bottom - pad - gy - cg * (rows - 1)) / rows);
        for (int i = 0; i < list.size(); i++) {
            AreaMons.Slot s = list.get(i);
            float cx = r.left + pad + (i % cols) * (cw + cg);
            float cy = gy + (i / cols) * (ch + cg);
            if (cy + ch > r.bottom + 1) break;
            card(c, new RectF(cx, cy, cx + cw, cy + ch), s, rom, w, u);
        }
    }

    static void card(Canvas c, RectF r, AreaMons.Slot s, RomData rom, World w, float u) {
        int nat = 0;
        try { nat = rom.natDex(s.species); } catch (Throwable e) { }
        boolean seen = nat > 0 && w.isSeen(nat);
        boolean caught = nat > 0 && w.isCaught(nat);
        float rad = Math.min(r.height(), r.width()) * 0.16f;
        float bw = Math.max(2f, r.height() * 0.03f);
        Skin.box(c, r, rad, 0xFF3263B2, 0xFF173772, Skin.BLUE_EDGE, bw, true);
        Skin.gloss(c, r, rad, bw);
        float H = r.height();
        float D = H * 0.78f;
        float dcx = r.left + H * 0.12f + D / 2f, dcy = r.centerY();
        Skin.P.setShader(null);
        Skin.P.setStyle(Paint.Style.FILL);
        Skin.P.setColor(0xFF102A59);
        c.drawCircle(dcx, dcy, D / 2f, Skin.P);
        Skin.P.setColor(0xFF254980);
        c.drawCircle(dcx, dcy, D / 2f - bw, Skin.P);
        Bitmap bmp = null;
        try { bmp = rom.sprite(s.species, false); } catch (Throwable e) { }
        if (bmp == null) { try { bmp = DuoPanel.icon(rom, s.species); } catch (Throwable e) { } }
        if (bmp != null) {
            float sz = D * 0.92f;
            float sc = sz / Math.max(bmp.getWidth(), bmp.getHeight());
            float dw = bmp.getWidth() * sc, dh = bmp.getHeight() * sc;
            RectF d = new RectF(dcx - dw / 2f, dcy - dh / 2f, dcx + dw / 2f, dcy + dh / 2f);
            Skin.B.setFilterBitmap(false);
            if (!seen) {
                Skin.B.setColorFilter(new android.graphics.PorterDuffColorFilter(0xFF0A1D4A, android.graphics.PorterDuff.Mode.SRC_IN));
            }
            c.drawBitmap(bmp, null, d, Skin.B);
            Skin.B.setColorFilter(null);
        }
        if (caught) {
            float br = H * 0.12f;
            float bx = dcx + D * 0.36f, by = dcy - D * 0.36f;
            RectF bb = new RectF(bx - br, by - br, bx + br, by + br);
            Skin.P.setColor(0xFFFFFFFF); c.drawCircle(bx, by, br, Skin.P);
            Skin.P.setColor(0xFFEF3B2C); c.drawArc(bb, 180, 180, true, Skin.P);
            Skin.P.setStyle(Paint.Style.STROKE); Skin.P.setStrokeWidth(br * 0.22f); Skin.P.setColor(0xFF13254A);
            c.drawCircle(bx, by, br, Skin.P); c.drawLine(bx - br, by, bx + br, by, Skin.P);
            Skin.P.setStyle(Paint.Style.FILL);
        }
        float tl = dcx + D / 2f + H * 0.1f, tr = r.right - H * 0.1f;
        String name = "???";
        if (seen) { try { name = rom.speciesName(s.species); } catch (Throwable e) { name = "?"; } }
        Skin.text(c, name, tl, r.top + H * 0.27f, H * 0.2f, 0xFFFFFFFF, tr - tl, 0, Skin.pix(), 0xAA0A2A6B);
        String lv = s.minLv == s.maxLv ? "Nv " + s.minLv : "Nv " + s.minLv + "–" + s.maxLv;
        Skin.text(c, lv, tl, r.top + H * 0.53f, H * 0.16f, 0xFFFFD84A, tr - tl, 0, Skin.pix(), 0xAA0A2A6B);
        RectF pc = new RectF(tl, r.top + H * 0.68f, Math.min(tr, tl + H * 0.75f), r.top + H * 0.88f);
        Skin.pill(c, pc, 0xFF4B9D58, s.chance + "%", pc.height() * 0.6f);
    }
}
