package com.gonzaga.cerradods;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import java.util.ArrayList;
import java.util.List;

/**
 * Mapa ilustrado da aba Mapa (v19.8): o Tocantins desenhado — capim, árvores do cerrado,
 * ipês, os rios Tocantins e Araguaia, as chapadas e as dunas do Jalapão — com as estradas
 * e as cidades por cima, nas posições do mapa da ROM.
 */
public final class SkinMapa {
    private SkinMapa() {}

    public static volatile int sel = -1;            // lugar tocado (índice na lista de áreas)
    static Bitmap art; static int artKey;
    static final Paint P = new Paint(Paint.ANTI_ALIAS_FLAG);
    static final RectF R = new RectF();
    static final Path CLIP = new Path(), MARKER = new Path();

    static final class A { int id, x, y, w, h; String name; boolean route; }

    static List<A> areas(RomData rom) {
        List<A> out = new ArrayList<A>();
        try {
            for (Object o : rom.getAreas()) {
                RomData$Area a = (RomData$Area) o;
                A q = new A();
                q.id = a.getId(); q.x = a.getX(); q.y = a.getY(); q.w = Math.max(1, a.getW()); q.h = Math.max(1, a.getH());
                q.name = a.getName() == null ? "" : a.getName();
                q.route = q.name.startsWith("BR") || ((q.w == 1) != (q.h == 1)) && Math.max(q.w, q.h) >= 2;
                out.add(q);
            }
        } catch (Throwable e) { }
        return out;
    }

    static boolean has(String n, String... keys) {
        String s = n.toLowerCase(new java.util.Locale("pt", "BR"));
        for (String k : keys) if (s.contains(k)) return true;
        return false;
    }

    // ---------------------------------------------------------------- desenho principal
    /** Desenha o mapa no retângulo r. Devolve false se não houver dados (o app desenha o antigo). */
    public static boolean draw(PanelView pv, Canvas c, RectF r, float u, RomData rom, World w) throws Exception {
        if (rom == null) return false;
        List<A> L = areas(rom);
        if (L.size() < 3) return false;
        int minX = 999, minY = 999, maxX = -999, maxY = -999;
        for (A a : L) { minX = Math.min(minX, a.x); minY = Math.min(minY, a.y); maxX = Math.max(maxX, a.x + a.w); maxY = Math.max(maxY, a.y + a.h); }
        int cols = maxX - minX + 2, rows = maxY - minY + 2;

        float infoH = Math.max(9f * u, r.height() * 0.13f), gap = 1.2f * u;
        RectF frame = new RectF(r.left, r.top, r.right, r.bottom - infoH - gap);
        float rad = 2.6f * u, bw = Math.max(2.5f, u * 0.45f);
        Skin.box(c, frame, rad, Skin.BLUE_TOP, Skin.BLUE_BOTTOM, Skin.CREAM_EDGE, bw, true);
        RectF in = new RectF(frame.left + bw * 2.2f, frame.top + bw * 2.2f, frame.right - bw * 2.2f, frame.bottom - bw * 2.2f);
        float cs = Math.min(in.width() / cols, in.height() / rows);
        float ox = in.centerX() - cols * cs / 2f - (minX - 1) * cs, oy = in.centerY() - rows * cs / 2f - (minY - 1) * cs;

        // fundo ilustrado (guardado; só refaz se o tamanho mudar)
        int key = (int) in.width() * 31 + (int) in.height() * 7 + L.size();
        for (A a : L) {
            key = 31 * key + a.id; key = 31 * key + a.x; key = 31 * key + a.y;
            key = 31 * key + a.w; key = 31 * key + a.h; key = 31 * key + a.name.hashCode();
        }
        if (art == null || artKey != key) {
            int aw = Math.max(16, (int) in.width()), ah = Math.max(16, (int) in.height());
            Bitmap next = Bitmap.createBitmap(aw, ah, Bitmap.Config.ARGB_8888);
            paintArt(new Canvas(next), aw, ah, L, ox - in.left, oy - in.top, cs);
            art = next; artKey = key;
        }
        c.save();
        R.set(in);
        CLIP.reset(); CLIP.addRoundRect(R, rad * 0.7f, rad * 0.7f, Path.Direction.CW);
        c.clipPath(CLIP);
        c.drawBitmap(art, in.left, in.top, null);

        // estradas
        P.setShader(null);
        P.setStyle(Paint.Style.STROKE); P.setStrokeCap(Paint.Cap.ROUND); P.setStrokeJoin(Paint.Join.ROUND);
        for (int pass = 0; pass < 3; pass++) {
            P.setStrokeWidth(cs * (pass == 0 ? 0.56f : pass == 1 ? 0.40f : 0.16f));
            P.setColor(pass == 0 ? 0xFF725632 : pass == 1 ? 0xFFE7BD73 : 0xFFFFE1A0);
            for (A a : L) if (a.route) {
                float x0 = ox + (a.x + 0.5f) * cs, y0 = oy + (a.y + 0.5f) * cs, x1 = ox + (a.x + a.w - 0.5f) * cs, y1 = oy + (a.y + a.h - 0.5f) * cs;
                c.drawLine(x0, y0, x1, y1, P);
            }
        }
        P.setStyle(Paint.Style.FILL);
        // cidades e lugares
        int cur = w == null ? -1 : w.getArea();
        for (int i = 0; i < L.size(); i++) {
            A a = L.get(i);
            if (a.route) continue;
            float x0 = ox + a.x * cs, y0 = oy + a.y * cs, x1 = x0 + a.w * cs, y1 = y0 + a.h * cs;
            float s = Math.min(Math.min(x1 - x0, y1 - y0), cs * 1.2f) * 0.78f;
            float cx = (x0 + x1) / 2f, cy = (y0 + y1) / 2f;
            int col = has(a.name, "lago", "praia", "ilha", "rio", "cachoeira") ? 0xFF3E8FE0
                    : has(a.name, "serra", "gruta", "caverna", "morro", "pedra", "t\u00fanel") ? 0xFFB0703A
                    : has(a.name, "mata", "jardim", "parque", "reserva", "covil", "bosque") ? 0xFF2F8A3A : 0xFFE8402C;
            R.set(cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2);
            P.setColor(0x66000000); R.offset(0, cs * 0.08f); c.drawRoundRect(R, s * 0.25f, s * 0.25f, P); R.offset(0, -cs * 0.08f);
            P.setColor(0xFFFFFFFF); c.drawRoundRect(R, s * 0.25f, s * 0.25f, P);
            R.inset(s * 0.14f, s * 0.14f);
            P.setColor(col); c.drawRoundRect(R, s * 0.18f, s * 0.18f, P);
            if (col == 0xFFE8402C) {      // telhadinho de casa na cidade
                P.setColor(0xFFFFE4C0);
                Path ph = MARKER; ph.reset();
                ph.moveTo(cx - s * 0.2f, cy + s * 0.15f); ph.lineTo(cx - s * 0.2f, cy - s * 0.02f); ph.lineTo(cx, cy - s * 0.2f);
                ph.lineTo(cx + s * 0.2f, cy - s * 0.02f); ph.lineTo(cx + s * 0.2f, cy + s * 0.15f); ph.close();
                c.drawPath(ph, P);
            }
            if (i == sel) {
                P.setStyle(Paint.Style.STROKE); P.setStrokeWidth(Math.max(2f, cs * 0.12f)); P.setColor(0xFFFFE15A);
                R.set(cx - s * 0.72f, cy - s * 0.72f, cx + s * 0.72f, cy + s * 0.72f);
                c.drawRoundRect(R, s * 0.3f, s * 0.3f, P);
                P.setStyle(Paint.Style.FILL);
            }
        }
        // estrada selecionada
        if (sel >= 0 && sel < L.size() && L.get(sel).route) {
            A a = L.get(sel);
            P.setStyle(Paint.Style.STROKE); P.setStrokeWidth(cs * 0.22f); P.setColor(0xFFFFE15A);
            c.drawLine(ox + (a.x + 0.5f) * cs, oy + (a.y + 0.5f) * cs, ox + (a.x + a.w - 0.5f) * cs, oy + (a.y + a.h - 0.5f) * cs, P);
            P.setStyle(Paint.Style.FILL);
        }
        // onde o jogador está: pokébola pulsando
        A here = null;
        for (A a : L) if (a.id == cur) { here = a; break; }
        if (here != null) {
            float cx = ox + (here.x + here.w / 2f) * cs, cy = oy + (here.y + here.h / 2f) * cs;
            float t = (System.currentTimeMillis() % 1200) / 1200f;
            P.setColor(((int) ((1 - t) * 150) << 24) | 0xFFFFFF);
            c.drawCircle(cx, cy, cs * (0.5f + t * 0.9f), P);
            Skin.icon(c, 0, cx, cy, cs * 0.9f, false);
        }
        c.restore();

        // toques: cada lugar mostra o nome
        for (int i = 0; i < L.size(); i++) {
            A a = L.get(i);
            float pad = a.route ? cs * 0.2f : 0;
            RectF hr = new RectF(ox + a.x * cs - pad, oy + a.y * cs - pad, ox + (a.x + a.w) * cs + pad, oy + (a.y + a.h) * cs + pad);
            SkinArea.hit(pv, hr, new SkinTap(80, i));
        }

        // caixa de informação
        RectF ib = new RectF(r.left, r.bottom - infoH, r.right, r.bottom);
        Skin.box(c, ib, 2.2f * u, Skin.CREAM_TOP, Skin.CREAM_BOTTOM, Skin.CREAM_EDGE, Math.max(2f, u * 0.35f), true);
        String where = here != null ? here.name : "lugar sem área no mapa";
        float pad = 2.2f * u;
        if (sel >= 0 && sel < L.size() && L.get(sel).id != cur) {
            Skin.text(c, "Selecionado: " + L.get(sel).name, ib.left + pad, ib.top + infoH * 0.36f, infoH * 0.34f, 0xFF1A2A5C, ib.width() - pad * 2, 0, Skin.BOLD, 0);
            Skin.text(c, "Você está em: " + where, ib.left + pad, ib.top + infoH * 0.72f, infoH * 0.24f, 0xFF5A6E99, ib.width() - pad * 2, 0, Skin.BOLD, 0);
        } else {
            Skin.text(c, "Você está em: " + where, ib.left + pad, ib.top + infoH * 0.36f, infoH * 0.34f, 0xFF1A2A5C, ib.width() - pad * 2, 0, Skin.BOLD, 0);
            Skin.text(c, "Toque num lugar do mapa para ver o nome", ib.left + pad, ib.top + infoH * 0.72f, infoH * 0.24f, 0xFF5A6E99, ib.width() - pad * 2, 0, Skin.BOLD, 0);
        }
        return true;
    }

    // ---------------------------------------------------------------- arte de fundo (uma vez)
    static long seed;
    static float rnd() { seed = seed * 6364136223846793005L + 1442695040888963407L; return ((seed >>> 33) & 0xFFFFFF) / (float) 0x1000000; }

    static boolean occupied(List<A> L, float gx, float gy, float m) {
        for (A a : L) if (gx > a.x - m && gx < a.x + a.w + m && gy > a.y - m && gy < a.y + a.h + m) return true;
        return false;
    }

    static float riverX(float gy, float baseX, float amp, float ph) {
        return baseX + (float) Math.sin(gy * 0.55f + ph) * amp + (float) Math.sin(gy * 0.21f + ph * 2.1f) * amp * 0.8f;
    }

    static void paintArt(Canvas c, int w, int h, List<A> L, float ox, float oy, float cs) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        seed = 777;
        // capim
        p.setColor(0xFFFFFFFF);
        p.setShader(new LinearGradient(0, 0, 0, h, new int[]{0xFF92B75F, 0xFF739C50, 0xFF5C8546}, null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
        for (int i = 0; i < 260; i++) {
            float x = rnd() * w, y = rnd() * h, r = cs * (0.4f + rnd() * 1.6f);
            p.setColor(rnd() < 0.5f ? 0x22325D32 : 0x25F3CB78);
            c.drawCircle(x, y, r, p);
        }
        // capim em pequenos tufos no solo, sem interferir nas rotas
        p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeWidth(cs*.035f);
        for(int i=0;i<180;i++) {
            float x=rnd()*w,y=rnd()*h;
            if (occupied(L,(x-ox)/cs,(y-oy)/cs,.30f)) continue;
            p.setColor(rnd()<.5f?0x557D632B:0x66E6C67E);
            c.drawLine(x,y,x-cs*.12f,y-cs*.19f,p); c.drawLine(x,y,x+cs*.06f,y-cs*.24f,p);
        }
        p.setStyle(Paint.Style.FILL);
        int minX = 999, minY = 999, maxX = -999, maxY = -999;
        A palmas = null, lagoa = null;
        for (A a : L) {
            minX = Math.min(minX, a.x); minY = Math.min(minY, a.y); maxX = Math.max(maxX, a.x + a.w); maxY = Math.max(maxY, a.y + a.h);
            if (has(a.name, "palmas")) palmas = a;
            if (has(a.name, "lagoa", "confus")) lagoa = a;
        }
        // dunas e chapadas do Jalapão (lugares do leste com esses nomes)
        for (A a : L) {
            if (has(a.name, "jalap", "mateiros", "duna")) {
                for (int k = 0; k < 4; k++) {
                    float cx = ox + (a.x + a.w / 2f + (rnd() - 0.5f) * 4) * cs, cy = oy + (a.y + a.h / 2f + (rnd() - 0.5f) * 3) * cs;
                    p.setColor(0xCCF2B65E);
                    c.drawOval(new RectF(cx - cs * 1.3f, cy - cs * 0.5f, cx + cs * 1.3f, cy + cs * 0.5f), p);
                    p.setColor(0x99FFD58A);
                    c.drawOval(new RectF(cx - cs * 0.9f, cy - cs * 0.42f, cx + cs * 0.7f, cy - cs * 0.05f), p);
                }
            }
            if (has(a.name, "serra", "estrondo", "jalap", "divisa", "chapada", "morro")) {
                for (int k = 0; k < 2; k++) {
                    float cx = ox + (a.x + a.w / 2f + (rnd() - 0.5f) * 5) * cs, cy = oy + (a.y + a.h / 2f + (rnd() - 0.5f) * 4) * cs;
                    if (occupied(L, (cx - ox) / cs, (cy - oy) / cs, 0.6f)) continue;
                    mesa(c, p, cx, cy, cs * (1.4f + rnd()), cs * (0.7f + rnd() * 0.4f));
                }
            }
        }
        // rios: Araguaia na divisa oeste, Tocantins passando a oeste de Palmas
        float tocX = palmas != null ? palmas.x - 0.9f : (minX + maxX) / 2f;
        float[][] rivers = {{minX - 0.4f, 0.7f, 1.3f, 0.42f}, {tocX, 1.1f, 0.4f, 0.55f}};
        for (float[] rv : rivers) {
            Path path = new Path();
            boolean first = true;
            for (float gy = minY - 2; gy <= maxY + 2; gy += 0.25f) {
                float gx = riverX(gy, rv[0], rv[1], rv[2]);
                float px = ox + gx * cs, py = oy + gy * cs;
                if (first) { path.moveTo(px, py); first = false; } else path.lineTo(px, py);
            }
            p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
            p.setStrokeWidth(cs * rv[3] * 1.6f); p.setColor(0xFF2D6FB8); c.drawPath(path, p);
            p.setStrokeWidth(cs * rv[3] * 1.15f); p.setColor(0xFF4A98E6); c.drawPath(path, p);
            p.setStrokeWidth(cs * rv[3] * 0.4f); p.setColor(0x6699D2FF); c.drawPath(path, p);
            p.setStyle(Paint.Style.FILL);
        }
        if (lagoa != null) {
            float cx = ox + (lagoa.x + lagoa.w / 2f + 1.4f) * cs, cy = oy + (lagoa.y + lagoa.h / 2f) * cs;
            p.setColor(0xFF2D6FB8); c.drawOval(new RectF(cx - cs * 1.1f, cy - cs * 0.7f, cx + cs * 1.1f, cy + cs * 0.7f), p);
            p.setColor(0xFF4A98E6); c.drawOval(new RectF(cx - cs * 0.95f, cy - cs * 0.58f, cx + cs * 0.95f, cy + cs * 0.58f), p);
        }
        // árvores do cerrado e ipês nos espaços livres
        int n = (int) ((maxX - minX + 4) * (maxY - minY + 4) * 0.9f);
        for (int i = 0; i < n; i++) {
            float gx = minX - 2 + rnd() * (maxX - minX + 4), gy = minY - 2 + rnd() * (maxY - minY + 4);
            if (occupied(L, gx, gy, 0.35f)) continue;
            boolean water = false;
            for (float[] rv : rivers) if (Math.abs(gx - riverX(gy, rv[0], rv[1], rv[2])) < rv[3] + 0.35f) water = true;
            if (water) continue;
            float x = ox + gx * cs, y = oy + gy * cs, s = cs * (0.32f + rnd() * 0.22f);
            boolean ipe = rnd() < 0.18f;
            p.setColor(0x44000000); c.drawOval(new RectF(x - s * 0.8f, y + s * 0.55f, x + s * 0.8f, y + s * 0.95f), p);
            p.setColor(0xFF6B4A2A); c.drawRect(x - s * 0.09f, y, x + s * 0.09f, y + s * 0.8f, p);
            p.setColor(ipe ? 0xFFD99A0E : 0xFF2F6E2A); c.drawCircle(x, y, s * 0.7f, p);
            p.setColor(ipe ? 0xFFF7C928 : 0xFF3F8A34); c.drawCircle(x - s * 0.12f, y - s * 0.12f, s * 0.52f, p);
            p.setColor(ipe ? 0xFFFFE680 : 0xFF81AD55); c.drawCircle(x - s * 0.25f, y - s * 0.25f, s * 0.22f, p);
            if(ipe) {
                p.setColor(0xFFFFEAA0);
                c.drawCircle(x+s*.28f,y-s*.24f,s*.15f,p);
                c.drawCircle(x-s*.32f,y+s*.14f,s*.13f,p);
            }
        }
    }

    static void mesa(Canvas c, Paint p, float cx, float cy, float w, float h) {
        Path path = new Path();
        path.moveTo(cx - w, cy + h * 0.5f); path.lineTo(cx - w * 0.65f, cy - h * 0.5f); path.lineTo(cx + w * 0.6f, cy - h * 0.5f);
        path.lineTo(cx + w, cy + h * 0.5f); path.close();
        p.setColor(0xFFA4583C); c.drawPath(path, p);
        p.setColor(0xFFD08A5A); c.drawRect(cx - w * 0.62f, cy - h * 0.5f, cx + w * 0.57f, cy - h * 0.22f, p);
        c.save(); c.clipPath(path);
        p.setColor(0xFF7A3F2A); c.drawRect(cx - w, cy + h * 0.32f, cx + w, cy + h * 0.5f, p);
        p.setColor(0xFFBD7950); c.drawRect(cx-w,cy+h*.04f,cx+w,cy+h*.15f,p);
        p.setColor(0x44713C2A);
        for(int i=0;i<4;i++) { float x=cx-w*.55f+i*w*.32f; c.drawRect(x,cy-h*.20f,x+w*.055f,cy+h*.5f,p); }
        c.restore();
    }
}
