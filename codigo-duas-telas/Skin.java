package com.gonzaga.cerradods;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import java.lang.reflect.Field;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import kotlin.jvm.functions.Function0;

/**
 * Visual "Cerrado ao pôr do sol" da 2ª tela (v19.9 visual).
 * Cada método devolve false quando não consegue desenhar; nesse caso o app
 * usa o desenho antigo, então um erro aqui nunca derruba a tela.
 */
public final class Skin {
    private Skin() {}

    static final Paint P = new Paint(Paint.ANTI_ALIAS_FLAG);
    static final Paint T = new Paint(Paint.ANTI_ALIAS_FLAG);
    static final Paint B = new Paint();
    static final Typeface BOLD = Typeface.create(Typeface.DEFAULT, Typeface.BOLD);
    static final RectF R = new RectF();
    static final RectF R2 = new RectF();
    static final Path PATH = new Path();
    static SimpleDateFormat hhmm;
    static Bitmap blueWall;
    static int blueW, blueH;
    static final int NAVY = 0xFF081A44, GOLD = 0xFFF7C531;
    static final int BLUE_TOP = 0xFF285CB5, BLUE_BOTTOM = 0xFF142F72;
    static final int BLUE_EDGE = 0xFF8EB8EB;
    static final int CREAM_TOP = 0xFFFFF9E9, CREAM_BOTTOM = 0xFFE8DFC9;
    static final int CREAM_EDGE = 0xFFD7BD83;
    static final RectF BOX_TMP = new RectF(), HP_TMP = new RectF(), HP_FILL = new RectF();
    static final RectF MOTIF_TMP = new RectF();
    static final Paint MOTIF = new Paint(Paint.ANTI_ALIAS_FLAG);
    static final Path MOTIF_PATH = new Path();
    static final Paint.FontMetrics METRICS = new Paint.FontMetrics();
    static final Locale PT = new Locale("pt", "BR");
    static final float[] TAB_WIDTHS = new float[5];
    static final Matrix GRAD_MATRIX = new Matrix();
    // Gradientes normalizados: cache limitado; nenhuma bitmap por quadro.
    static final int GRAD_CAP = 128;
    static final int[] GRAD_TOP = new int[GRAD_CAP], GRAD_BOTTOM = new int[GRAD_CAP];
    static final LinearGradient[] GRAD = new LinearGradient[GRAD_CAP];
    static int gradNext;
    static void vertical(Paint p, float y0, float y1, int top, int bottom) {
        int idx = -1;
        for (int i = 0; i < GRAD_CAP; i++) {
            if (GRAD[i] != null && GRAD_TOP[i] == top && GRAD_BOTTOM[i] == bottom) { idx = i; break; }
        }
        if (idx < 0) {
            idx = gradNext; gradNext = (gradNext + 1) % GRAD_CAP;
            GRAD_TOP[idx] = top; GRAD_BOTTOM[idx] = bottom;
            GRAD[idx] = new LinearGradient(0, 0, 0, 1, top, bottom, Shader.TileMode.CLAMP);
        }
        GRAD_MATRIX.setScale(1f, Math.max(1f, y1 - y0));
        GRAD_MATRIX.postTranslate(0f, y0);
        GRAD[idx].setLocalMatrix(GRAD_MATRIX);
        p.setColor(0xFFFFFFFF);
        p.setShader(GRAD[idx]);
    }

    static Field fMode, fHits, fU, fC, fPressed;
    static boolean fieldsOk, fieldsTried;

    // ------------------------------------------------------------ util
    static int lighten(int c, float f) {
        int a = c >>> 24, r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
        r = (int) (r + (255 - r) * f); g = (int) (g + (255 - g) * f); b = (int) (b + (255 - b) * f);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    static int darken(int c, float f) {
        int a = c >>> 24, r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
        r = (int) (r * (1 - f)); g = (int) (g * (1 - f)); b = (int) (b * (1 - f));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    static boolean light(int c) {
        int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
        return (r * 3 + g * 6 + b) / 10 > 170;
    }

    static Typeface pix() { return game(); }

    // ------------------------------------------------------------ tema "Cerrado ao pôr do sol" (v19.8)
    static Typeface gameTf; static boolean gameTried;
    /** Fonte gorda do tema (Lilita One, nos assets do APK); se faltar, negrito comum. */
    static Typeface game() {
        if (!gameTried) {
            gameTried = true;
            try {
                Class<?> at = Class.forName("android.app.ActivityThread");
                android.content.Context ctx = (android.content.Context) at.getMethod("currentApplication").invoke(null);
                gameTf = Typeface.createFromAsset(ctx.getAssets(), "fonts/LilitaOne-Regular.ttf");
            } catch (Throwable e) { gameTf = null; }
        }
        return gameTf != null ? gameTf : BOLD;
    }

    static final int OUTLINE = 0xF0081A44;
    static final Paint TO = new Paint(Paint.ANTI_ALIAS_FLAG);
    static final Paint TT = new Paint(Paint.ANTI_ALIAS_FLAG);

    static int lum(int c) { return (((c >> 16) & 255) * 3 + ((c >> 8) & 255) * 6 + (c & 255)) / 10; }

    /** Contorno escuro atrás do texto (o texto em si é desenhado depois). */
    static void outline(Canvas c, String s, float x, float by, Paint src, float sz) {
        TO.set(src);
        TO.setShader(null);
        TO.setStyle(Paint.Style.STROKE);
        TO.setStrokeJoin(Paint.Join.ROUND);
        TO.setStrokeWidth(sz * 0.115f);
        TO.setColor(OUTLINE);
        c.drawText(s, x, by, TO);
    }

    static final String[][] RECASE = {
        {"TODOS", "Todos"}, {"VISTOS", "Vistos"}, {"PEGOS", "Pegos"}, {"ATACANDO", "Atacando"},
        {"DEFENDENDO", "Defendendo"}, {"LIMPAR", "Limpar"}, {"ZERAR", "Zerar"}, {"QUEM USAR CONTRA", "Quem usa contra"}};

    /** Gancho de PanelDs.text: todo texto do painel passa por aqui. */
    public static boolean text(Canvas c, String s, float x, float y, Paint p) {
        try {
            if (c == null || s == null || p == null) return false;
            if (appIcon(c, s, x, y, p)) return true;
            for (String[] rc : RECASE) {
                if (s.equals(rc[0])) { s = rc[1]; break; }
                if (s.startsWith(rc[0] + " ")) { s = rc[1] + " " + s.substring(rc[0].length() + 1) + "?"; break; }
            }
            TT.set(p);
            TT.setTypeface(game());
            TT.setShader(null);
            int col = p.getColor();
            float sz = p.getTextSize();
            if (s.startsWith("Vistos/capturados: jogue")) {
                // aviso longo da Pokédex: frase curta e maior, no mesmo espaço
                float w0 = TT.measureText(s);
                s = "Jogue um pouco para contar a Pokédex";
                float w1 = TT.measureText(s);
                if (w1 > 0) { sz = Math.min(sz * w0 / w1, sz * 1.9f); TT.setTextSize(sz); }
            }
            if (lum(col) > 150 && (col >>> 24) > 100) outline(c, s, x, y, TT, sz);
            c.drawText(s, x, y, TT);
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    /** Texto com sombra, encolhendo até caber em maxW. align: 0 esq, 1 centro, 2 dir. y = centro vertical. */
    static void text(Canvas c, String s, float x, float y, float size, int color, float maxW, int align, Typeface tf, int shadow) {
        if (s == null) return;
        T.setTypeface(game());
        T.setShader(null);
        T.setStyle(Paint.Style.FILL);
        float sz = size;
        T.setTextSize(sz);
        if (maxW > 0) {
            while (T.measureText(s) > maxW && sz > size * 0.25f) { sz *= 0.93f; T.setTextSize(sz); }
        }
        T.setTextAlign(align == 0 ? Paint.Align.LEFT : align == 1 ? Paint.Align.CENTER : Paint.Align.RIGHT);
        T.getFontMetrics(METRICS);
        float by = y - (METRICS.ascent + METRICS.descent) / 2f;
        if (lum(color) > 150) outline(c, s, x, by, T, sz);
        T.setColor(color);
        c.drawText(s, x, by, T);
    }

    /** Caixa arredondada com degradê, borda clara e brilho em cima. */
    static void box(Canvas c, RectF r, float rad, int top, int bot, int border, float bw, boolean shadow) {
        if (r.width() <= 0 || r.height() <= 0) return;
        rad = Math.max(0f, Math.min(rad, Math.min(r.width(), r.height()) * 0.5f));
        bw = Math.max(0f, Math.min(bw, Math.min(r.width(), r.height()) * 0.15f));
        P.setShader(null); P.setStyle(Paint.Style.FILL);
        if (shadow && bw > 0) {
            P.setColor(0x78051130);
            BOX_TMP.set(r.left, r.top + bw * 1.25f, r.right, r.bottom + bw * 1.25f);
            c.drawRoundRect(BOX_TMP, rad, rad, P);
        }
        vertical(P, r.top, r.bottom, top, bot);
        c.drawRoundRect(r, rad, rad, P);
        P.setShader(null);
        if (bw > 0) {
            P.setStyle(Paint.Style.STROKE); P.setStrokeWidth(bw); P.setColor(border);
            BOX_TMP.set(r.left + bw / 2, r.top + bw / 2, r.right - bw / 2, r.bottom - bw / 2);
            c.drawRoundRect(BOX_TMP, Math.max(0, rad - bw / 2), Math.max(0, rad - bw / 2), P);
        }
        P.setStyle(Paint.Style.FILL);
    }

    // Filete superior discreto, sem a antiga faixa branca de plástico.
    static void gloss(Canvas c, RectF r, float rad, float bw) {
        if (r.width() <= bw * 5 || r.height() <= bw * 5) return;
        P.setShader(null); P.setStyle(Paint.Style.FILL);
        P.setColor(0x32FFFFFF);
        float inset = Math.max(rad * 0.55f, bw * 2f);
        float h = Math.min(r.height() * 0.065f, bw * 0.85f);
        BOX_TMP.set(r.left + inset, r.top + bw * 1.7f, r.right - inset, r.top + bw * 1.7f + h);
        if (BOX_TMP.width() > 0 && h > 0) c.drawRoundRect(BOX_TMP, h / 2, h / 2, P);
    }

    // Marca regional: cinco pétalas, desenhadas em Canvas (sem assets).
    static void ipeMark(Canvas c, float x, float y, float size, int col) {
        MOTIF.setShader(null); MOTIF.setStyle(Paint.Style.FILL); MOTIF.setColor(col);
        for (int i = 0; i < 5; i++) {
            double a = -Math.PI / 2 + i * Math.PI * 2 / 5;
            c.drawCircle(x + (float)Math.cos(a) * size * 0.48f, y + (float)Math.sin(a) * size * 0.48f, size * 0.34f, MOTIF);
        }
        MOTIF.setColor(0xFF9A6725); c.drawCircle(x, y, size * 0.17f, MOTIF);
    }

    // Friso de chapadas no rodapé de cartões grandes; não participa do toque.
    static void ridge(Canvas c, RectF r, float rad, int color) {
        float h = Math.min(r.height() * 0.16f, r.width() * 0.15f);
        if (h <= 0) return;
        c.save();
        MOTIF_PATH.reset(); MOTIF_PATH.addRoundRect(r, rad, rad, Path.Direction.CW); c.clipPath(MOTIF_PATH);
        MOTIF_PATH.reset();
        float l=r.left, b=r.bottom, w=r.width();
        MOTIF_PATH.moveTo(l,b); MOTIF_PATH.lineTo(l,b-h*.35f);
        MOTIF_PATH.lineTo(l+w*.13f,b-h*.35f); MOTIF_PATH.lineTo(l+w*.24f,b-h);
        MOTIF_PATH.lineTo(l+w*.48f,b-h); MOTIF_PATH.lineTo(l+w*.60f,b-h*.34f);
        MOTIF_PATH.lineTo(l+w*.78f,b-h*.34f); MOTIF_PATH.lineTo(l+w*.86f,b-h*.72f);
        MOTIF_PATH.lineTo(r.right,b-h*.72f); MOTIF_PATH.lineTo(r.right,b); MOTIF_PATH.close();
        MOTIF.setShader(null); MOTIF.setStyle(Paint.Style.FILL); MOTIF.setColor(color); c.drawPath(MOTIF_PATH,MOTIF);
        c.restore();
    }

    static boolean fields() {
        if (fieldsTried) return fieldsOk;
        fieldsTried = true;
        try {
            Class<?> k = PanelView.class;
            fMode = k.getDeclaredField("mode"); fMode.setAccessible(true);
            fHits = k.getDeclaredField("hits"); fHits.setAccessible(true);
            fU = k.getDeclaredField("u"); fU.setAccessible(true);
            fC = k.getDeclaredField("c"); fC.setAccessible(true);
            fPressed = k.getDeclaredField("pressed"); fPressed.setAccessible(true);
            fieldsOk = true;
        } catch (Throwable e) {
            fieldsOk = false;
        }
        return fieldsOk;
    }

    static int typeOfColor(int color) {
        try {
            int[] cols = Types.INSTANCE.getCOLORS();
            for (int i = 0; i < cols.length; i++) if ((cols[i] | 0xFF000000) == (color | 0xFF000000)) return i;
        } catch (Throwable e) { }
        return -1;
    }

    static String typeName(int t) {
        try {
            String[] n = Types.INSTANCE.getNAMES();
            if (t >= 0 && t < n.length) return n[t].toUpperCase(PT);
        } catch (Throwable e) { }
        return "";
    }

    static int typeColor(int t) {
        try {
            int[] cols = Types.INSTANCE.getCOLORS();
            if (t >= 0 && t < cols.length) return cols[t];
        } catch (Throwable e) { }
        return 0xFF8A97B5;
    }

    static void pill(Canvas c, RectF r, int color, String label, float size) {
        float rad = r.height() * 0.32f;
        box(c, r, rad, lighten(color, 0.12f), darken(color, 0.12f), 0x66FFFFFF, Math.max(1.5f, r.height() * 0.05f), false);
        gloss(c, r, rad, Math.max(1.5f, r.height() * 0.05f));
        boolean lt = light(color);
        text(c, label, r.centerX(), r.centerY(), size, lt ? 0xFF3C2A00 : 0xFFFFFFFF, r.width() * 0.9f, 1, BOLD, lt ? 0 : 0x55000000);
    }

    // ------------------------------------------------------------ fundo
    static volatile boolean wallMode;          // aba MENU / APPS: paisagem do Cerrado ao fundo
    static Bitmap wall; static int wallW, wallH;

    public static boolean background(Canvas c) {
        try {
            int h = c.getHeight(), w = c.getWidth();
            if (w <= 0 || h <= 0) return false;
            if (wallMode) {
                if (wall == null || wallW != w || wallH != h) {
                    Bitmap next = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                    paintWallpaper(new Canvas(next), w, h);
                    wall = next; wallW = w; wallH = h;
                }
                c.drawBitmap(wall, 0, 0, null);
            } else {
                if (blueWall == null || blueW != w || blueH != h) {
                    Bitmap next = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                    paintBlue(new Canvas(next), w, h);
                    blueWall = next; blueW = w; blueH = h;
                }
                c.drawBitmap(blueWall, 0, 0, null);
            }
            return true;
        } catch (Throwable e) { return false; }
    }

    // Fundo de leitura: azul profundo, linhas diagonais e horizonte quase tonal.
    static void paintBlue(Canvas c, int w, int h) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFFFFFFFF);
        p.setShader(new LinearGradient(0,0,w*.78f,h,new int[]{0xFF101E51,0xFF17458D,0xFF19366F},null,Shader.TileMode.CLAMP));
        c.drawRect(0,0,w,h,p); p.setShader(null);
        float u=h/100f;
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(u*.6f); p.setColor(0x0D9BC8FF);
        for(float x=-h;x<w;x+=u*5.5f) c.drawLine(x,h,x+h,0,p);
        p.setStyle(Paint.Style.FILL);
        MOTIF_TMP.set(0,h*.82f,w,h); ridge(c,MOTIF_TMP,0,0x44202A59);
        // Halo quente no canto inferior, longe das áreas centrais de leitura.
        p.setColor(0xFFFFFFFF);
        p.setShader(new RadialGradient(w*.93f,h*.99f,h*.33f,0x35EBAF42,0x00EBAF42,Shader.TileMode.CLAMP));
        c.drawRect(0,0,w,h,p); p.setShader(null);
        for(int i=0;i<4;i++) ipeMark(c,w-(2.4f+i*2.3f)*u,h-(1.4f+(i%2)*1.1f)*u,u*.7f,0x55F7C531);
    }

    // pequeno gerador fixo (a paisagem sai sempre igual)
    static long seed;
    static float rnd() { seed = (seed * 6364136223846793005L + 1442695040888963407L); return ((seed >>> 33) & 0xFFFFFF) / (float) 0x1000000; }

    /** Paisagem do Cerrado ao pôr do sol: céu, chapadas, savana, ipês amarelos e flores na frente. */
    static void paintWallpaper(Canvas c, int w, int h) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Path path = new Path();
        seed = 20261216L;
        float hz = h * 0.66f;                                   // linha do horizonte
        // céu
        p.setColor(0xFFFFFFFF);
        p.setShader(new LinearGradient(0, 0, 0, hz, new int[]{0xFF14245E, 0xFF3A3486, 0xFF8A4A8E, 0xFFE0705E, 0xFFF7A24A, 0xFFFFD27A},
                new float[]{0f, 0.28f, 0.5f, 0.72f, 0.88f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, hz + 2, p);
        p.setShader(null);
        // estrelinhas no alto
        for (int i = 0; i < 40; i++) {
            float x = rnd() * w, y = rnd() * hz * 0.35f, r = 0.8f + rnd() * 1.6f;
            p.setColor(((int) (90 + rnd() * 120) << 24) | 0xFFFFFF);
            c.drawCircle(x, y, r * h / 1080f, p);
        }
        // sol com brilho
        float sx = w * 0.76f, sy = hz - h * 0.035f, sr = h * 0.075f;
        p.setColor(0xFFFFFFFF);
        p.setShader(new RadialGradient(sx, sy, sr * 3.2f, new int[]{0x99FFE6A0, 0x33FFB060, 0x00FFB060}, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(sx, sy, sr * 3.2f, p);
        p.setColor(0xFFFFFFFF);
        p.setShader(new RadialGradient(sx, sy - sr * 0.3f, sr, 0xFFFFF4C8, 0xFFFFC55A, Shader.TileMode.CLAMP));
        c.drawCircle(sx, sy, sr, p);
        p.setShader(null);
        // nuvens alongadas
        for (int i = 0; i < 6; i++) {
            float cx = rnd() * w, cy = hz * (0.4f + rnd() * 0.3f), cw = w * (0.08f + rnd() * 0.1f), ch = h * (0.006f + rnd() * 0.008f);
            for (int k = 0; k < 4; k++) {
                p.setColor(k % 2 == 0 ? 0x30FFD0B0 : 0x26FFB8A0);
                float ox = (rnd() - 0.5f) * cw * 0.8f, oy = (rnd() - 0.5f) * ch * 2f, sw = cw * (0.5f + rnd() * 0.5f);
                c.drawOval(new RectF(cx + ox - sw, cy + oy - ch, cx + ox + sw, cy + oy + ch), p);
            }
        }
        // silhueta distante, atrás das chapadas principais
        path.reset(); path.moveTo(0,hz); path.lineTo(0,hz-h*.045f);
        for(int i=0;i<=12;i++) path.lineTo(w*i/12f,hz-h*(.035f+.023f*(i%3)));
        path.lineTo(w,hz); path.close(); p.setColor(0xFF75547F); c.drawPath(path,p);
        // chapadas ao fundo (topo reto, encosta inclinada)
        int[] mesaCol = {0xFF8C5A86, 0xFFA2566A};
        float[][] mesas = {{0.02f, 0.30f, 0.105f}, {0.36f, 0.58f, 0.075f}, {0.62f, 0.70f, 0.05f}, {0.84f, 1.05f, 0.09f}};
        for (int k = 0; k < mesas.length; k++) {
            float a = mesas[k][0] * w, b = mesas[k][1] * w, mh = mesas[k][2] * h, sl = mh * 0.9f;
            path.reset();
            path.moveTo(a - sl, hz + 1); path.lineTo(a, hz - mh); path.lineTo(a + sl * 0.3f, hz - mh * 1.04f);
            path.lineTo(b - sl * 0.4f, hz - mh * 1.02f); path.lineTo(b, hz - mh); path.lineTo(b + sl * 1.2f, hz + 1); path.close();
            p.setColor(mesaCol[k % 2]);
            c.drawPath(path, p);
            // estratos de arenito, recortados na silhueta
            c.save(); c.clipPath(path);
            p.setColor(0x30FFD298);
            for(int j=1;j<=3;j++) {
                float yy=hz-mh+j*mh*.19f;
                c.drawRect(a-sl,yy,b+sl*1.2f,yy+mh*.045f,p);
            }
            p.setColor(0x29602E51);
            for(int j=0;j<5;j++) {
                float xx=a+(b-a)*j/5f;
                c.drawRect(xx,hz-mh*.86f,xx+mh*.07f,hz,p);
            }
            c.restore();
            // faixa clara no topo (pedra iluminada)
            p.setColor(0x55FFC08A);
            if (b - sl * .5f > a + sl * .1f) c.drawRect(a + sl * 0.1f, hz - mh * 1.03f, b - sl * 0.5f, hz - mh * 0.93f, p);
        }
        // névoa no horizonte
        p.setColor(0xFFFFFFFF);
        p.setShader(new LinearGradient(0, hz - h * 0.05f, 0, hz + h * 0.02f, 0x00FFC27A, 0x88FFC27A, Shader.TileMode.CLAMP));
        c.drawRect(0, hz - h * 0.05f, w, hz + h * 0.02f, p);
        // savana
        p.setColor(0xFFFFFFFF);
        p.setShader(new LinearGradient(0, hz, 0, h, new int[]{0xFFD9A24A, 0xFFB08A34, 0xFF7E7A2C, 0xFF56662A}, new float[]{0f, 0.25f, 0.6f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, hz, w, h, p);
        p.setShader(null);
        // curvas de terreno em planos sucessivos
        path.reset(); path.moveTo(0,h*.81f); path.quadTo(w*.24f,h*.70f,w*.53f,h*.83f); path.quadTo(w*.8f,h*.94f,w,h*.77f); path.lineTo(w,h); path.lineTo(0,h); path.close();
        p.setColor(0x33635C30); c.drawPath(path,p);
        // capim
        p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < 420; i++) {
            float y = hz + (h - hz) * (float) Math.pow(rnd(), 0.8f), x = rnd() * w;
            float t = (y - hz) / (h - hz), len = h * (0.006f + t * 0.028f);
            p.setStrokeWidth(1f + t * 3f);
            p.setColor(rnd() < 0.5f ? 0xAA8A6A22 : 0xAAE8C25A);
            c.drawLine(x, y, x + (rnd() - 0.5f) * len * 0.6f, y - len, p);
        }
        p.setStyle(Paint.Style.FILL); p.setStrokeCap(Paint.Cap.BUTT);
        // arvorezinhas do cerrado ao longe
        for (int i = 0; i < 16; i++) {
            float x = rnd() * w, t = rnd() * 0.35f, y = hz + (h - hz) * t + h * 0.01f, sc = h * (0.018f + t * 0.06f);
            tree(c, p, path, x, y, sc, rnd() < 0.3f, 0.65f);
        }
        // ipês grandes
        tree(c, p, path, w * 0.13f, h * 0.97f, h * 0.30f, true, 1f);
        tree(c, p, path, w * 0.93f, h * 0.93f, h * 0.22f, true, 1f);
        tree(c, p, path, w * 0.55f, hz + h * 0.06f, h * 0.08f, true, 0.9f);
        // flores na frente (cantos de baixo)
        for (int i = 0; i < 70; i++) {
            float side = rnd() < 0.5f ? rnd() * w * 0.3f : w - rnd() * w * 0.3f;
            float y = h - rnd() * h * 0.12f, r = h * (0.009f + rnd() * 0.012f);
            flower(c, p, side, y, r);
        }
    }

    static void flower(Canvas c, Paint p, float x, float y, float r) {
        p.setColor(0xFFF3B10E);
        for (int k = 0; k < 5; k++) {
            double a = k * Math.PI * 2 / 5;
            c.drawCircle(x + (float) Math.cos(a) * r * 0.7f, y + (float) Math.sin(a) * r * 0.7f, r * 0.62f, p);
        }
        p.setColor(0xFFFFE15A); c.drawCircle(x - r * 0.15f, y - r * 0.15f, r * 0.55f, p);
        p.setColor(0xFFB35A10); c.drawCircle(x, y, r * 0.22f, p);
    }

    /** Árvore torta do cerrado; ipe=true dá a copa amarela florida. */
    static void tree(Canvas c, Paint p, Path path, float x, float y, float s, boolean ipe, float light) {
        // tronco torto
        p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(ipe ? 0xFF4A2E1C : 0xFF3E3A1E);
        p.setStrokeWidth(Math.max(1.5f, s * 0.07f));
        path.reset(); path.moveTo(x, y); path.quadTo(x - s * 0.12f, y - s * 0.35f, x + s * 0.05f, y - s * 0.6f);
        c.drawPath(path, p);
        p.setStrokeWidth(Math.max(1f, s * 0.04f));
        c.drawLine(x + s * 0.02f, y - s * 0.5f, x - s * 0.3f, y - s * 0.72f, p);
        c.drawLine(x + s * 0.04f, y - s * 0.55f, x + s * 0.32f, y - s * 0.75f, p);
        p.setStyle(Paint.Style.FILL); p.setStrokeCap(Paint.Cap.BUTT);
        // copa: várias bolinhas
        float cy = y - s * 0.8f;
        int n = ipe ? (int) Math.max(14, Math.min(90, s * 0.45f)) : 7;
        int[] cols = ipe ? new int[]{0xFFC98A08, 0xFFF0B414, 0xFFFFD43A, 0xFFFFE884} : new int[]{0xFF4A5A20, 0xFF5E6E28, 0xFF6E7A30};
        for (int pass = 0; pass < cols.length; pass++) {
            p.setColor(cols[pass]);
            int m = n / (pass + 1);
            for (int i = 0; i < m; i++) {
                double a = rnd() * Math.PI * 2; float rr = rnd();
                float px = x + (float) Math.cos(a) * s * 0.45f * rr;
                float py = cy + (float) Math.sin(a) * s * 0.2f * rr - pass * s * 0.03f;
                c.drawCircle(px, py, s * (ipe ? 0.07f : 0.13f) * (1f - pass * 0.15f), p);
            }
        }
    }

    /** Substitui PanelDs.rr: caixas cheias com degradê e borda clara. */
    public static boolean rr(Canvas c, RectF r, int color, float rad, Paint paint) {
        try {
            if ((color >>> 24) < 250 || r.height() < c.getHeight() * .0055f || r.width() < c.getHeight() * .0055f) return false;
            float bw = Math.max(c.getHeight() * .0014f, Math.min(r.width(), r.height()) * 0.03f);
            bw = Math.min(bw, c.getWidth() * 0.0045f);
            int cr=(color>>16)&255, cg=(color>>8)&255, cb=color&255;
            boolean paper = lum(color)>185 && cr>=cg && cg>=cb && cr-cb<70 && cg-cb<45;
            boolean large = r.height()>c.getHeight()*.12f;
            box(c, r, rad, paper ? lighten(color,.35f) : lighten(color,.15f),
                    paper ? darken(color,.055f) : darken(color,.15f),
                    paper ? CREAM_EDGE : lighten(color,.47f), bw, large);
            if (large && wallMode && !paper) ridge(c,r,rad,0x240B2046);
            if (!paper) gloss(c,r,rad,bw);
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    // ------------------------------------------------------------ barra de abas
    static void icon(Canvas c, int kind, float cx, float cy, float s, boolean on) {
        P.setShader(null);
        P.setStyle(Paint.Style.FILL);
        float h = s / 2f;
        switch (kind) {
            case 0: { // pokébola
                P.setColor(0xFFFFFFFF); c.drawCircle(cx, cy, h, P);
                R2.set(cx - h, cy - h, cx + h, cy + h);
                P.setColor(0xFFEF3B2C); c.drawArc(R2, 180, 180, true, P);
                P.setStyle(Paint.Style.STROKE); P.setStrokeWidth(s * 0.09f); P.setColor(0xFF13254A);
                c.drawCircle(cx, cy, h, P); c.drawLine(cx - h, cy, cx + h, cy, P);
                P.setStyle(Paint.Style.FILL); P.setColor(0xFFFFFFFF); c.drawCircle(cx, cy, s * 0.15f, P);
                P.setStyle(Paint.Style.STROKE); P.setColor(0xFF13254A); c.drawCircle(cx, cy, s * 0.15f, P);
                P.setStyle(Paint.Style.FILL);
                break;
            }
            case 1: { // pokédex
                R2.set(cx - h, cy - h * 0.78f, cx + h, cy + h * 0.78f);
                P.setColor(0xFFE8402C); c.drawRoundRect(R2, s * 0.14f, s * 0.14f, P);
                P.setStyle(Paint.Style.STROKE); P.setStrokeWidth(s * 0.07f); P.setColor(0xFFFFFFFF);
                c.drawRoundRect(R2, s * 0.14f, s * 0.14f, P); P.setStyle(Paint.Style.FILL);
                R2.set(cx - h * 0.62f, cy - h * 0.46f, cx + h * 0.18f, cy + h * 0.28f);
                P.setColor(0xFF9FE0FF); c.drawRoundRect(R2, s * 0.06f, s * 0.06f, P);
                P.setColor(0xFFFFD84A); c.drawCircle(cx + h * 0.55f, cy - h * 0.25f, s * 0.08f, P);
                break;
            }
            case 2: { // mapa
                PATH.reset();
                PATH.moveTo(cx - h, cy - h * 0.62f); PATH.lineTo(cx - h * 0.33f, cy - h * 0.85f);
                PATH.lineTo(cx + h * 0.33f, cy - h * 0.62f); PATH.lineTo(cx + h, cy - h * 0.85f);
                PATH.lineTo(cx + h, cy + h * 0.62f); PATH.lineTo(cx + h * 0.33f, cy + h * 0.85f);
                PATH.lineTo(cx - h * 0.33f, cy + h * 0.62f); PATH.lineTo(cx - h, cy + h * 0.85f); PATH.close();
                P.setColor(0xFF7CD36A); c.drawPath(PATH, P);
                P.setStyle(Paint.Style.STROKE); P.setStrokeWidth(s * 0.06f); P.setColor(0xFFFFFFFF); c.drawPath(PATH, P);
                P.setColor(0xFF3D8A2A);
                c.drawLine(cx - h * 0.33f, cy - h * 0.85f, cx - h * 0.33f, cy + h * 0.62f, P);
                c.drawLine(cx + h * 0.33f, cy - h * 0.62f, cx + h * 0.33f, cy + h * 0.85f, P);
                P.setStyle(Paint.Style.FILL); P.setColor(0xFFE8402C);
                c.drawCircle(cx, cy - h * 0.15f, s * 0.15f, P);
                PATH.reset(); PATH.moveTo(cx - s * 0.13f, cy - h * 0.05f); PATH.lineTo(cx + s * 0.13f, cy - h * 0.05f); PATH.lineTo(cx, cy + h * 0.45f); PATH.close();
                c.drawPath(PATH, P);
                P.setColor(0xFFFFFFFF); c.drawCircle(cx, cy - h * 0.15f, s * 0.06f, P);
                break;
            }
            case 3: { // batalha (espadas)
                P.setStyle(Paint.Style.STROKE); P.setStrokeCap(Paint.Cap.ROUND);
                P.setStrokeWidth(s * 0.13f); P.setColor(on ? 0xFFFFFFFF : 0xFFE6EEFC);
                c.drawLine(cx - h * 0.8f, cy - h * 0.8f, cx + h * 0.45f, cy + h * 0.45f, P);
                c.drawLine(cx + h * 0.8f, cy - h * 0.8f, cx - h * 0.45f, cy + h * 0.45f, P);
                P.setColor(0xFFFFD84A);
                c.drawLine(cx + h * 0.1f, cy + h * 0.65f, cx + h * 0.65f, cy + h * 0.1f, P);
                c.drawLine(cx - h * 0.1f, cy + h * 0.65f, cx - h * 0.65f, cy + h * 0.1f, P);
                P.setColor(0xFF8A4D00);
                c.drawLine(cx + h * 0.6f, cy + h * 0.6f, cx + h * 0.85f, cy + h * 0.85f, P);
                c.drawLine(cx - h * 0.6f, cy + h * 0.6f, cx - h * 0.85f, cy + h * 0.85f, P);
                P.setStrokeCap(Paint.Cap.BUTT); P.setStyle(Paint.Style.FILL);
                break;
            }
            case 4: { // menu (grade de botões)
                float q = s * 0.36f, gp = s * 0.1f;
                for (int yy = 0; yy < 2; yy++) for (int xx = 0; xx < 2; xx++) {
                    float lx = cx - q - gp / 2 + xx * (q + gp), ly = cy - q - gp / 2 + yy * (q + gp);
                    R2.set(lx, ly, lx + q, ly + q);
                    P.setColor(xx + yy == 1 ? 0xFFFFD84A : (on ? 0xFF3A2600 : 0xFFFFFFFF));
                    c.drawRoundRect(R2, q * 0.25f, q * 0.25f, P);
                }
                break;
            }
            default: { // engrenagem
                int col = on ? 0xFF4A2C00 : 0xFFFFFFFF;
                P.setColor(col);
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI * 2 * i / 8;
                    float x = cx + (float) Math.cos(a) * h * 0.78f, y = cy + (float) Math.sin(a) * h * 0.78f;
                    c.save(); c.rotate((float) Math.toDegrees(a), x, y);
                    R2.set(x - s * 0.11f, y - s * 0.1f, x + s * 0.11f, y + s * 0.1f);
                    c.drawRoundRect(R2, s * 0.03f, s * 0.03f, P);
                    c.restore();
                }
                c.drawCircle(cx, cy, h * 0.74f, P);
                P.setColor(on ? 0xFFF6B81C : 0xFF1F55B9);
                c.drawCircle(cx, cy, h * 0.3f, P);
            }
        }
    }

    static final String[] TAB_NAMES = {"Equipe", "Pokédex", "Mapa", "Batalha", "Menu"};
    static Field fApp, fText;
    static volatile Object lastPv;      // painel atual (o 3D lê a equipe por aqui)

    static void tab(Canvas c, RectF r, boolean on, float rad, float bw) {
        if (on) box(c, r, rad, 0xFFFFE994, 0xFFF2B326, 0xFFFFF3B0, bw, true);
        else box(c, r, rad, BLUE_TOP, BLUE_BOTTOM, BLUE_EDGE, bw, true);
        gloss(c, r, rad, bw);
    }

    @SuppressWarnings("unchecked")
    public static boolean topBar(PanelView pv, float w, float h, float pad) {
        try {
            if (!fields()) return false;
            Canvas c = (Canvas) fC.get(pv);
            if (c == null) return false;
            lastPv = pv;
            Object mode = fMode.get(pv);
            ArrayList<Object> hits = (ArrayList<Object>) fHits.get(pv);
            PanelView$Mode[] modes = {PanelView$Mode.CAMPO, PanelView$Mode.DEX, PanelView$Mode.MAPA, PanelView$Mode.BATALHA, PanelView$Mode.MENU};
            // fonte do tema também nas medidas de texto do painel antigo
            try {
                if (fText == null) { fText = PanelView.class.getDeclaredField("text"); fText.setAccessible(true); }
                Paint tp = (Paint) fText.get(pv);
                if (tp != null && tp.getTypeface() != game()) tp.setTypeface(game());
            } catch (Throwable e) { }
            String app = null;
            try {
                if (fApp == null) { fApp = PanelView.class.getDeclaredField("app"); fApp.setAccessible(true); }
                app = (String) fApp.get(pv);
            } catch (Throwable e) { }
            boolean wm = mode == PanelView$Mode.MENU || (mode == PanelView$Mode.APPS && app == null);
            if (wm != wallMode) { wallMode = wm; pv.invalidate(); }

            // faixa escura atrás das abas
            float stripB = h + 0.1f * pad;
            P.setShader(null); P.setStyle(Paint.Style.FILL);
            P.setColor(0xFF081A44);
            c.drawRect(0, 0, w, stripB, P);
            P.setColor(0xFF476EA8);
            c.drawRect(0, stripB - pad * .18f, w, stripB, P);
            P.setColor(GOLD); c.drawRect(0,stripB-pad*.08f,w,stripB,P);

            float top = 0.45f * pad, bot = h - 0.35f * pad, th = bot - top;
            float gap = 0.35f * pad;
            float clockW = th * 1.75f;
            float gearW = th * 0.95f;
            float x = pad * 0.8f;
            float tabsW = w - pad * 0.8f - x - clockW - gearW - gap * 6;
            float rad = th * 0.31f;
            float bw = Math.max(2f, th * 0.04f);
            float fs = th * 0.44f;
            float is = th * 0.4f;

            // largura de cada aba proporcional ao nome (Pokédex e Batalha não ficam espremidas)
            T.setTypeface(game()); T.setTextSize(fs);
            float[] nat = TAB_WIDTHS; float sum = 0;
            for (int i = 0; i < 5; i++) { nat[i] = is + th * 0.14f + T.measureText(TAB_NAMES[i]) + th * 0.62f; sum += nat[i]; }
            float k = tabsW / sum;
            for (int i = 0; i < 5; i++) {
                boolean on = mode == modes[i] || (i == 3 && mode == PanelView$Mode.OPONENTE);
                float tw = nat[i] * k;
                R.set(x, top, x + tw, bot);
                tab(c, R, on, rad, bw);
                T.setTypeface(game());
                float sz = fs * Math.min(1f, k);
                T.setTextSize(sz);
                float maxText = tw - is - th * 0.5f;
                while (T.measureText(TAB_NAMES[i]) > maxText && sz > 8) { sz *= 0.94f; T.setTextSize(sz); }
                float total = is + th * 0.14f + T.measureText(TAB_NAMES[i]);
                float sx = R.centerX() - total / 2f;
                icon(c, i, sx + is / 2f, R.centerY(), is, on);
                text(c, TAB_NAMES[i], sx + is + th * 0.14f, R.centerY(), sz, on ? 0xFF3A2600 : 0xFFFFFFFF, 0, 0, BOLD, on ? 0 : OUTLINE);
                hits.add(new PanelView$Hit(new RectF(R), (Function0) new PanelView$drawTopBar$1(modes[i], pv)));
                x += tw + gap;
            }
            // engrenagem (ferramentas / opções)
            boolean gOn = mode == PanelView$Mode.APPS;
            R.set(x, top, x + gearW, bot);
            tab(c, R, gOn, rad, bw);
            icon(c, 9, R.centerX(), R.centerY(), th * 0.58f, gOn);
            hits.add(new PanelView$Hit(new RectF(R), (Function0) new PanelView$drawTopBar$1(PanelView$Mode.APPS, pv)));
            x += gearW + gap;
            // relógio: pequeno emblema de ipê à esquerda, fora do texto
            if (w-pad*.8f-x > th*1.4f) ipeMark(c,x+th*.14f,(top+bot)/2,th*.11f,GOLD);
            if (hhmm == null) hhmm = new SimpleDateFormat("HH:mm", PT);
            text(c, hhmm.format(new Date()), w - pad * 0.8f, (top + bot) / 2f, th * 0.56f, 0xFFFFE4A0, Math.max(1f,w - pad - x - th*.23f), 2, BOLD, OUTLINE);
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    // ------------------------------------------------------------ cartão da equipe
    static Object romOrNull() {
        try {
            Function0 f = Voxel3D.INSTANCE.getRomProvider();
            return f == null ? null : f.invoke();
        } catch (Throwable e) {
            return null;
        }
    }

    static int hpCol(float f) {
        if (f > 0.5f) return 0xFF2FBF2A;
        if (f > 0.2f) return 0xFFF2B512;
        return 0xFFE8402C;
    }

    static void hpBar(Canvas c, RectF r, float frac) {
        if (r.width()<=0 || r.height()<=0) return;
        float rad = r.height()/2f;
        P.setShader(null); P.setStyle(Paint.Style.FILL); P.setColor(NAVY);
        c.drawRoundRect(r,rad,rad,P);
        float in = Math.min(r.width(),r.height())*.14f;
        HP_TMP.set(r.left+in,r.top+in,r.right-in,r.bottom-in);
        P.setColor(0xFF24416B); c.drawRoundRect(HP_TMP,rad-in,rad-in,P);
        frac=Math.max(0f,Math.min(1f,frac));
        if(frac>0f) {
            HP_FILL.set(HP_TMP.left,HP_TMP.top,HP_TMP.left+HP_TMP.width()*frac,HP_TMP.bottom);
            int col=hpCol(frac);
            vertical(P,HP_TMP.top,HP_TMP.bottom,lighten(col,.30f),darken(col,.12f));
            c.save(); c.clipRect(HP_FILL); c.drawRoundRect(HP_TMP,rad-in,rad-in,P); c.restore();
            P.setShader(null);
        }
    }

    static void hpBadge(Canvas c, RectF r) {
        float rad = r.height() * 0.3f;
        box(c, r, rad, 0xFFFFE065, 0xFFF2AE12, 0xFFFFF2A8, Math.max(1.5f, r.height() * 0.05f), false);
        text(c, "PS", r.centerX(), r.centerY(), r.height() * 0.6f, 0xFF5A3400, 0, 1, BOLD, 0);
    }

    static void star(Canvas c, float cx, float cy, float r, int color) {
        PATH.reset();
        for (int i = 0; i < 10; i++) {
            double a = -Math.PI / 2 + Math.PI * i / 5;
            float rr = (i % 2 == 0) ? r : r * 0.45f;
            float x = cx + (float) Math.cos(a) * rr, y = cy + (float) Math.sin(a) * rr;
            if (i == 0) PATH.moveTo(x, y); else PATH.lineTo(x, y);
        }
        PATH.close();
        P.setShader(null); P.setStyle(Paint.Style.FILL); P.setColor(color);
        c.drawPath(PATH, P);
    }

    public static boolean teamCard(Canvas c, RectF r, Mon m, float u) {
        try {
            if (c == null || r == null || m == null) return false;
            float W = r.width(), H = r.height();
            if (W < 60 || H < 60) return false;
            Object romO = romOrNull();
            RomData rom = romO instanceof RomData ? (RomData) romO : null;
            boolean egg = m.isEgg();
            boolean fainted = !egg && (m.getFainted() || m.getHp() <= 0);

            // cartão: azul-noite com borda azul-clara
            float rad = Math.min(W, H) * 0.08f;
            float bw = Math.max(2.5f, W * 0.014f);
            if (fainted) box(c, r, rad, 0xFF4E5C7E, 0xFF323C58, 0xFF9AA8C8, bw, true);
            else box(c, r, rad, BLUE_TOP, BLUE_BOTTOM, BLUE_EDGE, bw, true);
            P.setStyle(Paint.Style.STROKE); P.setStrokeWidth(bw * 0.7f); P.setColor(0xFF0A2366);
            R2.set(r.left + bw * 1.3f, r.top + bw * 1.3f, r.right - bw * 1.3f, r.bottom - bw * 1.3f);
            c.drawRoundRect(R2, rad - bw, rad - bw, P);
            P.setStyle(Paint.Style.FILL);
            gloss(c, r, rad, bw);
            ridge(c,r,rad,fainted ? 0x145B6D91 : 0x2269A3E5);

            float padX = W * 0.06f;

            // nome
            String name = m.getName();
            if (name == null || name.length() == 0) name = "?";
            int gen = egg ? 0 : SkinFollow.gender(m);
            float nameMax = W - padX * 2 - (gen != 0 ? H * 0.12f : 0);
            text(c, name, r.left + padX, r.top + H * 0.115f, H * 0.135f, 0xFFFFFFFF, nameMax, 0, BOLD, OUTLINE);
            if (gen != 0) {
                float nw = Math.min(nameMax, T.measureText(name));
                text(c, gen == 1 ? "\u2642" : "\u2640", r.left + padX + nw + H * 0.025f, r.top + H * 0.115f, H * 0.11f,
                        gen == 1 ? 0xFF6EC0FF : 0xFFFF8CB8, 0, 0, BOLD, OUTLINE);
            }

            // sprite grande, sem disco, com sombra no chão
            float D = Math.min(H * 0.5f, W * 0.6f);
            float dcx = r.left + padX + D * 0.48f, dcy = r.top + H * 0.2f + D / 2f;
            // medalhão discreto atrás do sprite, sem alterar a escala nem a hitbox.
            P.setColor(fainted ? 0x26344560 : 0x55102354);
            c.drawCircle(dcx,dcy,D*.48f,P);
            P.setStyle(Paint.Style.STROKE); P.setStrokeWidth(D*.014f); P.setColor(fainted ? 0x338E9CBB : 0x668BB7EB);
            c.drawCircle(dcx,dcy,D*.48f,P); P.setStyle(Paint.Style.FILL);
            P.setColor(0x55061538);
            R2.set(dcx - D * 0.34f, dcy + D * 0.36f, dcx + D * 0.34f, dcy + D * 0.48f);
            c.drawOval(R2, P);
            Bitmap bmp = null;
            if (rom != null && !egg) {
                try { bmp = rom.sprite(m.getSpecies(), false); } catch (Throwable e) { bmp = null; }
                if (bmp == null) { try { bmp = DuoPanel.icon(rom, m.getSpecies()); } catch (Throwable e) { bmp = null; } }
            }
            if (bmp != null) {
                float sz = D * 1.02f;
                int bwid = bmp.getWidth(), bhei = bmp.getHeight();
                float sc = sz / Math.max(bwid, bhei);
                float dw = bwid * sc, dh = bhei * sc;
                R2.set(dcx - dw / 2f, dcy - dh / 2f, dcx + dw / 2f, dcy + dh / 2f);
                B.setFilterBitmap(false);
                B.setAlpha(fainted ? 110 : 255);
                c.drawBitmap(bmp, null, R2, B);
                B.setAlpha(255);
            } else if (egg) {
                P.setColor(0xFFFFF6DC);
                R2.set(dcx - D * 0.2f, dcy - D * 0.27f, dcx + D * 0.2f, dcy + D * 0.27f);
                c.drawOval(R2, P);
            }
            try {
                if (!egg && DuoPanel.partyShiny(m)) star(c, dcx + D * 0.4f, dcy - D * 0.36f, D * 0.11f, 0xFFFFD84A);
            } catch (Throwable e) { }

            // nível
            float colL = r.left + padX + D * 0.98f, colR = r.right - padX * 0.6f, colC = (colL + colR) / 2f, colW = colR - colL;
            text(c, "Nv", colC, r.top + H * 0.3f, H * 0.085f, 0xFFFFFFFF, colW, 1, BOLD, OUTLINE);
            text(c, egg ? "-" : String.valueOf(m.getLevel()), colC, r.top + H * 0.42f, H * 0.17f, 0xFFFFD84A, colW, 1, BOLD, OUTLINE);
            String st = null;
            try { st = m.getStatusLabel(); } catch (Throwable e) { }
            if (!egg && st != null && st.length() > 0 && !fainted) {
                R.set(colC - colW * 0.45f, r.top + H * 0.52f, colC + colW * 0.45f, r.top + H * 0.6f);
                pill(c, R, 0xFF8E44AD, st, R.height() * 0.66f);
            }

            // tipos: chips centralizados
            float ty = r.top + H * 0.655f, tH = H * 0.1f;
            int[] types = egg ? null : m.getTypes();
            if (fainted) {
                float pw = Math.min(W - padX * 2, W * 0.7f);
                R.set(r.centerX() - pw / 2, ty, r.centerX() + pw / 2, ty + tH);
                pill(c, R, 0xFFE8402C, "DESMAIOU", tH * 0.6f);
            } else if (types != null && types.length > 0) {
                int n = Math.min(2, types.length);
                if (n == 2 && types[0] == types[1]) n = 1;
                float g = W * 0.03f;
                float pw = Math.min((W - padX * 2 - g * (n - 1)) / n, W * 0.42f);
                float lx = r.centerX() - (pw * n + g * (n - 1)) / 2f;
                for (int i = 0; i < n; i++) {
                    R.set(lx, ty, lx + pw, ty + tH);
                    pill(c, R, typeColor(types[i]), typeName(types[i]), tH * 0.6f);
                    lx += pw + g;
                }
            } else if (egg) {
                text(c, "Ainda vai chocar", r.centerX(), ty + tH / 2f, tH * 0.6f, 0xFFDBE8FF, W - padX * 2, 1, BOLD, OUTLINE);
            }

            // PS (pontos de saúde)
            if (!egg) {
                float hy = r.top + H * 0.8f, hh = H * 0.085f;
                R.set(r.left + padX, hy, r.left + padX + hh * 1.5f, hy + hh);
                hpBadge(c, R);
                float bh = hh * 0.62f;
                float bl = R.right + W * 0.025f, br = r.right - padX;
                R2.set(bl, hy + (hh - bh) / 2f, br, hy + (hh + bh) / 2f);
                RectF bar = R2;
                float frac = m.getMaxHp() > 0 ? (float) m.getHp() / m.getMaxHp() : 0f;
                hpBar(c, bar, frac);
                text(c, m.getHp() + "/" + m.getMaxHp(), r.centerX(), r.top + H * 0.935f, H * 0.08f, 0xFFFFFFFF, W - padX * 2, 1, BOLD, OUTLINE);
            }
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    // ------------------------------------------------------------ botões
    static void deco(Canvas c, int type, RectF r) {
        float h = r.height();
        P.setShader(null);
        P.setStyle(Paint.Style.FILL);
        int col = 0x20FFFFFF;
        String n = typeName(type);
        if (n.startsWith("SOMBRIO") || n.startsWith("LUTADOR") || n.startsWith("DRAG")) {
            P.setStyle(Paint.Style.STROKE); P.setStrokeCap(Paint.Cap.ROUND); P.setStrokeWidth(h * 0.07f); P.setColor(col);
            for (int i = 0; i < 3; i++) {
                float x0 = r.left + h * (0.25f + i * 0.22f);
                c.drawLine(x0, r.bottom - h * 0.12f, x0 + h * 0.42f, r.top + h * 0.12f, P);
            }
            P.setStrokeCap(Paint.Cap.BUTT); P.setStyle(Paint.Style.FILL);
        } else if (n.startsWith("FANTASMA")) {
            float cx = r.right - h * 0.55f, cy = r.centerY() + h * 0.18f, s = h * 0.24f;
            P.setColor(col);
            PATH.reset();
            PATH.addCircle(cx, cy - s * 0.2f, s, Path.Direction.CW);
            c.drawPath(PATH, P);
            R2.set(cx - s, cy - s * 0.2f, cx + s, cy + s * 1.1f);
            c.drawRect(R2, P);
            P.setColor(0x33000000);
            c.drawCircle(cx - s * 0.35f, cy - s * 0.25f, s * 0.15f, P);
            c.drawCircle(cx + s * 0.35f, cy - s * 0.25f, s * 0.15f, P);
        } else if (n.startsWith("INSETO") || n.startsWith("VOADOR")) {
            P.setStyle(Paint.Style.STROKE); P.setStrokeCap(Paint.Cap.ROUND); P.setStrokeWidth(h * 0.05f); P.setColor(col);
            for (int i = 0; i < 3; i++) {
                float y = r.top + h * (0.3f + i * 0.2f);
                c.drawLine(r.left + h * 0.15f, y, r.left + h * 0.85f, y + (i - 1) * h * 0.04f, P);
            }
            P.setStrokeCap(Paint.Cap.BUTT); P.setStyle(Paint.Style.FILL);
        } else if (n.startsWith("FOGO")) {
            P.setColor(col);
            for (int i = 0; i < 3; i++) {
                float x = r.left + h * (0.25f + i * 0.3f), b = r.bottom - h * 0.12f, t = r.top + h * (0.25f + (i % 2) * 0.15f);
                PATH.reset(); PATH.moveTo(x - h * 0.12f, b); PATH.quadTo(x - h * 0.2f, (b + t) / 2, x, t); PATH.quadTo(x + h * 0.2f, (b + t) / 2, x + h * 0.12f, b); PATH.close();
                c.drawPath(PATH, P);
            }
        } else if (n.startsWith("EL")) {
            P.setColor(col);
            float x = r.left + h * 0.3f, y = r.top + h * 0.15f;
            PATH.reset(); PATH.moveTo(x + h * 0.25f, y); PATH.lineTo(x, y + h * 0.4f); PATH.lineTo(x + h * 0.18f, y + h * 0.4f);
            PATH.lineTo(x + h * 0.05f, y + h * 0.72f); PATH.lineTo(x + h * 0.4f, y + h * 0.28f); PATH.lineTo(x + h * 0.22f, y + h * 0.28f); PATH.close();
            c.drawPath(PATH, P);
        } else if (n.startsWith("PLANTA")) {
            P.setColor(col);
            for (int i = 0; i < 2; i++) {
                float cx = r.left + h * (0.38f + i * 0.35f), cy = r.centerY() + (i == 0 ? h * 0.08f : -h * 0.1f);
                c.save(); c.rotate(i == 0 ? -35 : 25, cx, cy);
                R2.set(cx - h * 0.12f, cy - h * 0.28f, cx + h * 0.12f, cy + h * 0.28f);
                c.drawOval(R2, P);
                c.restore();
            }
        } else if (n.startsWith("ÁGUA") || n.startsWith("AGUA") || n.startsWith("GELO")) {
            P.setColor(col);
            for (int i = 0; i < 2; i++) {
                float cx = r.right - h * (0.45f + i * 0.4f), cy = r.centerY() + (i == 0 ? h * 0.05f : h * 0.15f), s = h * (i == 0 ? 0.2f : 0.14f);
                PATH.reset(); PATH.moveTo(cx, cy - s * 1.6f); PATH.quadTo(cx + s, cy - s * 0.2f, cx + s, cy + s * 0.3f);
                PATH.arcTo(new RectF(cx - s, cy - s * 0.7f, cx + s, cy + s * 1.3f), 0, 180); PATH.quadTo(cx - s, cy - s * 0.2f, cx, cy - s * 1.6f); PATH.close();
                c.drawPath(PATH, P);
            }
        } else {
            P.setColor(0x33000000);
            float cx = r.right - h * 0.55f, cy = r.bottom - h * 0.32f;
            c.drawCircle(cx, cy, h * 0.17f, P);
            c.drawCircle(cx + h * 0.28f, cy - h * 0.22f, h * 0.12f, P);
            c.drawCircle(cx - h * 0.3f, cy - h * 0.3f, h * 0.07f, P);
            c.drawCircle(cx + h * 0.05f, cy + h * 0.12f, h * 0.09f, P);
        }
    }

    // ------------------------------------------------------------ ícones dos botões grandes (menu e apps)
    static final String[] MENU_KEYS = {"POKÉDEX", "EQUIPE", "MOCHILA", "MAPA", "RÁDIO", "DEXNAV", "WHATS", "CARTÃO", "SALVAR"};
    static final Paint GI = new Paint(Paint.ANTI_ALIAS_FLAG);
    static final int ICON_FILL = 0xFFF6F8FF, ICON_LINE = 0xFF1A2A5C;

    static int menuKey(String t) {
        if (t == null) return -1;
        for (int i = 0; i < MENU_KEYS.length; i++) if (MENU_KEYS[i].equals(t)) return i;
        return -1;
    }

    static void gfill(Canvas c, int col) { GI.setShader(null); GI.setStyle(Paint.Style.FILL); GI.setColor(col); }
    static void gline(Canvas c, float w) { GI.setShader(null); GI.setStyle(Paint.Style.STROKE); GI.setStrokeWidth(w); GI.setStrokeJoin(Paint.Join.ROUND); GI.setStrokeCap(Paint.Cap.ROUND); GI.setColor(ICON_LINE); }
    static void rrIcon(Canvas c, float l, float t, float r, float b, float rad, int col, float lw) {
        R2.set(l, t, r, b); gfill(c, col); c.drawRoundRect(R2, rad, rad, GI); gline(c, lw); c.drawRoundRect(R2, rad, rad, GI);
    }
    static void circIcon(Canvas c, float x, float y, float rad, int col, float lw) {
        gfill(c, col); c.drawCircle(x, y, rad, GI); gline(c, lw); c.drawCircle(x, y, rad, GI);
    }

    /** Ícone desenhado em vetor, claro com contorno escuro. k: 0..8 menu, 10 contador, 11 emulador, 12 cubo 3D. */
    static void glyph(Canvas c, int k, float cx, float cy, float s) {
        float h = s / 2f, lw = Math.max(2f, s * 0.06f);
        switch (k) {
            case 0: { // pokébola
                gfill(c, ICON_FILL); c.drawCircle(cx, cy, h, GI);
                R2.set(cx - h, cy - h, cx + h, cy + h); gfill(c, 0xFFE8402C); c.drawArc(R2, 180, 180, true, GI);
                gline(c, lw * 1.2f); c.drawCircle(cx, cy, h, GI); c.drawLine(cx - h, cy, cx + h, cy, GI);
                circIcon(c, cx, cy, h * 0.3f, ICON_FILL, lw * 1.2f);
                break;
            }
            case 1: { // equipe (duas pessoas)
                circIcon(c, cx - h * 0.42f, cy - h * 0.35f, h * 0.26f, 0xFFD8E4FF, lw);
                rrIcon(c, cx - h * 0.85f, cy - h * 0.02f, cx + h * 0.02f, cy + h * 0.62f, h * 0.3f, 0xFFD8E4FF, lw);
                circIcon(c, cx + h * 0.3f, cy - h * 0.45f, h * 0.32f, ICON_FILL, lw);
                rrIcon(c, cx - h * 0.25f, cy - h * 0.05f, cx + h * 0.85f, cy + h * 0.75f, h * 0.36f, ICON_FILL, lw);
                break;
            }
            case 2: { // mochila
                gline(c, lw * 1.4f); R2.set(cx - h * 0.35f, cy - h * 0.95f, cx + h * 0.35f, cy - h * 0.35f); c.drawArc(R2, 180, 180, false, GI);
                rrIcon(c, cx - h * 0.8f, cy - h * 0.6f, cx + h * 0.8f, cy + h * 0.85f, h * 0.35f, 0xFFF9E6B0, lw);
                rrIcon(c, cx - h * 0.5f, cy + h * 0.05f, cx + h * 0.5f, cy + h * 0.6f, h * 0.15f, 0xFFF2C25A, lw);
                gline(c, lw); c.drawLine(cx - h * 0.5f, cy + h * 0.25f, cx + h * 0.5f, cy + h * 0.25f, GI);
                break;
            }
            case 3: { // mapa dobrado
                PATH.reset();
                PATH.moveTo(cx - h * 0.9f, cy - h * 0.55f); PATH.lineTo(cx - h * 0.3f, cy - h * 0.8f); PATH.lineTo(cx + h * 0.3f, cy - h * 0.55f);
                PATH.lineTo(cx + h * 0.9f, cy - h * 0.8f); PATH.lineTo(cx + h * 0.9f, cy + h * 0.55f); PATH.lineTo(cx + h * 0.3f, cy + h * 0.8f);
                PATH.lineTo(cx - h * 0.3f, cy + h * 0.55f); PATH.lineTo(cx - h * 0.9f, cy + h * 0.8f); PATH.close();
                gfill(c, 0xFF8EDB74); c.drawPath(PATH, GI);
                gfill(c, 0xFF6EC1F0); R2.set(cx - h * 0.3f, cy - h * 0.1f, cx + h * 0.9f, cy + h * 0.3f); c.drawRect(R2, GI);
                gline(c, lw); c.drawPath(PATH, GI);
                c.drawLine(cx - h * 0.3f, cy - h * 0.8f, cx - h * 0.3f, cy + h * 0.55f, GI);
                c.drawLine(cx + h * 0.3f, cy - h * 0.55f, cx + h * 0.3f, cy + h * 0.8f, GI);
                gfill(c, 0xFFE8402C); c.drawCircle(cx + h * 0.05f, cy - h * 0.2f, h * 0.2f, GI);
                gline(c, lw * 0.8f); c.drawCircle(cx + h * 0.05f, cy - h * 0.2f, h * 0.2f, GI);
                break;
            }
            case 4: { // rádio (torre com ondas)
                gline(c, lw * 1.3f);
                c.drawLine(cx, cy - h * 0.25f, cx - h * 0.45f, cy + h * 0.9f, GI);
                c.drawLine(cx, cy - h * 0.25f, cx + h * 0.45f, cy + h * 0.9f, GI);
                c.drawLine(cx - h * 0.25f, cy + h * 0.35f, cx + h * 0.25f, cy + h * 0.35f, GI);
                GI.setColor(ICON_FILL); GI.setStrokeWidth(lw * 0.7f);
                c.drawLine(cx, cy - h * 0.25f, cx - h * 0.45f, cy + h * 0.9f, GI);
                c.drawLine(cx, cy - h * 0.25f, cx + h * 0.45f, cy + h * 0.9f, GI);
                circIcon(c, cx, cy - h * 0.35f, h * 0.16f, 0xFFFFD84A, lw);
                for (int i = 1; i <= 2; i++) {
                    float rr = h * (0.35f + i * 0.25f);
                    R2.set(cx - rr, cy - h * 0.35f - rr, cx + rr, cy - h * 0.35f + rr);
                    gline(c, lw * 1.5f); c.drawArc(R2, -150, 50, false, GI); c.drawArc(R2, -30, -50, false, GI);
                    GI.setColor(ICON_FILL); GI.setStrokeWidth(lw * 0.8f); c.drawArc(R2, -150, 50, false, GI); c.drawArc(R2, -30, -50, false, GI);
                }
                break;
            }
            case 5: { // dexnav (aparelho)
                rrIcon(c, cx - h * 0.6f, cy - h * 0.9f, cx + h * 0.6f, cy + h * 0.9f, h * 0.2f, ICON_FILL, lw);
                rrIcon(c, cx - h * 0.42f, cy - h * 0.7f, cx + h * 0.42f, cy + h * 0.05f, h * 0.08f, 0xFF7FD0F5, lw * 0.8f);
                circIcon(c, cx - h * 0.2f, cy + h * 0.45f, h * 0.14f, 0xFFE8402C, lw * 0.8f);
                circIcon(c, cx + h * 0.22f, cy + h * 0.45f, h * 0.14f, 0xFF4E7BD8, lw * 0.8f);
                break;
            }
            case 6: { // whats (balão de conversa)
                PATH.reset(); PATH.addCircle(cx, cy - h * 0.08f, h * 0.78f, Path.Direction.CW);
                gfill(c, ICON_FILL); c.drawPath(PATH, GI);
                PATH.reset(); PATH.moveTo(cx - h * 0.55f, cy + h * 0.35f); PATH.lineTo(cx - h * 0.8f, cy + h * 0.85f); PATH.lineTo(cx - h * 0.1f, cy + h * 0.62f); PATH.close();
                c.drawPath(PATH, GI);
                gline(c, lw); c.drawCircle(cx, cy - h * 0.08f, h * 0.78f, GI);
                gfill(c, ICON_LINE);
                for (int i = -1; i <= 1; i++) c.drawCircle(cx + i * h * 0.35f, cy - h * 0.08f, h * 0.11f, GI);
                break;
            }
            case 7: { // cartão
                rrIcon(c, cx - h * 0.95f, cy - h * 0.62f, cx + h * 0.95f, cy + h * 0.62f, h * 0.14f, ICON_FILL, lw);
                circIcon(c, cx - h * 0.48f, cy - h * 0.12f, h * 0.2f, 0xFFF2C25A, lw * 0.8f);
                rrIcon(c, cx - h * 0.75f, cy + h * 0.12f, cx - h * 0.2f, cy + h * 0.42f, h * 0.12f, 0xFFF2C25A, lw * 0.8f);
                gline(c, lw);
                c.drawLine(cx + h * 0.05f, cy - h * 0.25f, cx + h * 0.75f, cy - h * 0.25f, GI);
                c.drawLine(cx + h * 0.05f, cy + h * 0.05f, cx + h * 0.75f, cy + h * 0.05f, GI);
                c.drawLine(cx + h * 0.05f, cy + h * 0.33f, cx + h * 0.5f, cy + h * 0.33f, GI);
                break;
            }
            case 8: { // salvar (engrenagem)
                PATH.reset();
                for (int i = 0; i < 16; i++) {
                    double a0 = Math.PI * 2 * i / 16;
                    float rr = (i % 2 == 0) ? h * 0.92f : h * 0.68f;
                    float x1 = cx + (float) Math.cos(a0 - 0.12) * rr, y1 = cy + (float) Math.sin(a0 - 0.12) * rr;
                    float x2 = cx + (float) Math.cos(a0 + 0.12) * rr, y2 = cy + (float) Math.sin(a0 + 0.12) * rr;
                    if (i == 0) PATH.moveTo(x1, y1); else PATH.lineTo(x1, y1);
                    PATH.lineTo(x2, y2);
                }
                PATH.close();
                gfill(c, ICON_FILL); c.drawPath(PATH, GI); gline(c, lw); c.drawPath(PATH, GI);
                circIcon(c, cx, cy, h * 0.3f, 0xFF5A6E8A, lw);
                break;
            }
            case 10: { // contador (aparelhinho com visor verde)
                rrIcon(c, cx - h * 0.85f, cy - h * 0.6f, cx + h * 0.85f, cy + h * 0.65f, h * 0.22f, ICON_FILL, lw);
                rrIcon(c, cx - h * 0.62f, cy - h * 0.4f, cx + h * 0.62f, cy + h * 0.38f, h * 0.1f, 0xFF7FD36A, lw * 0.8f);
                T.setTypeface(game()); T.setTextSize(h * 0.55f); T.setTextAlign(Paint.Align.CENTER); T.setColor(0xFF1E4A1A); T.setShader(null);
                c.drawText("123", cx, cy + h * 0.17f, T);
                break;
            }
            case 11: { // emulador (portátil de duas telas)
                rrIcon(c, cx - h * 0.75f, cy - h * 0.95f, cx + h * 0.75f, cy - h * 0.02f, h * 0.15f, ICON_FILL, lw);
                rrIcon(c, cx - h * 0.55f, cy - h * 0.8f, cx + h * 0.55f, cy - h * 0.17f, h * 0.06f, 0xFF6EC1F0, lw * 0.7f);
                rrIcon(c, cx - h * 0.75f, cy + h * 0.05f, cx + h * 0.75f, cy + h * 0.95f, h * 0.15f, ICON_FILL, lw);
                rrIcon(c, cx - h * 0.35f, cy + h * 0.2f, cx + h * 0.35f, cy + h * 0.7f, h * 0.06f, 0xFF4E7BD8, lw * 0.7f);
                gline(c, lw); c.drawLine(cx - h * 0.62f, cy + h * 0.45f, cx - h * 0.45f, cy + h * 0.45f, GI);
                circIcon(c, cx + h * 0.55f, cy + h * 0.42f, h * 0.07f, 0xFFE8402C, lw * 0.5f);
                break;
            }
            case 12: { // cubo 3D
                float t = h * 0.9f;
                PATH.reset(); PATH.moveTo(cx, cy - t); PATH.lineTo(cx + t * 0.9f, cy - t * 0.5f); PATH.lineTo(cx, cy); PATH.lineTo(cx - t * 0.9f, cy - t * 0.5f); PATH.close();
                gfill(c, 0xFFFFF1B0); c.drawPath(PATH, GI); gline(c, lw); c.drawPath(PATH, GI);
                PATH.reset(); PATH.moveTo(cx - t * 0.9f, cy - t * 0.5f); PATH.lineTo(cx, cy); PATH.lineTo(cx, cy + t); PATH.lineTo(cx - t * 0.9f, cy + t * 0.5f); PATH.close();
                gfill(c, 0xFFF7C531); c.drawPath(PATH, GI); gline(c, lw); c.drawPath(PATH, GI);
                PATH.reset(); PATH.moveTo(cx + t * 0.9f, cy - t * 0.5f); PATH.lineTo(cx, cy); PATH.lineTo(cx, cy + t); PATH.lineTo(cx + t * 0.9f, cy + t * 0.5f); PATH.close();
                gfill(c, 0xFFDE9A12); c.drawPath(PATH, GI); gline(c, lw); c.drawPath(PATH, GI);
                break;
            }
        }
        GI.setStyle(Paint.Style.FILL);
    }

    /** Os emojis dos blocos da aba APPS viram ícones do tema. */
    static boolean appIcon(Canvas c, String s, float x, float y, Paint p) {
        if (s.length() > 4 || s.length() == 0 || s.charAt(0) < 0x2000) return false;
        int k;
        int cp = s.codePointAt(0);
        if (cp == 0x1F522) k = 10; else if (cp == 0x1F3AE) k = 11; else if (cp == 0x1F9CA) k = 12; else return false;
        p.getFontMetrics(METRICS);
        float cy = y + (METRICS.ascent + METRICS.descent) / 2f;
        float sz = p.getTextSize() * 1.25f;
        float cx = p.getTextAlign() == Paint.Align.CENTER ? x : p.getTextAlign() == Paint.Align.RIGHT ? x - sz / 2 : x + sz / 2;
        glyph(c, k, cx, cy, sz);
        return true;
    }

    static String titleCase(String t) {
        if (t == null || t.length() < 2) return t;
        if (t.equals("MOCHILA") || t.equals("POKÉMON") || t.equals("FUGIR") || t.equals("TODOS") || t.equals("VISTOS") || t.equals("PEGOS") || t.equals("ATACANDO") || t.equals("DEFENDENDO") || t.equals("LIMPAR") || t.equals("ZERAR")) return t.charAt(0) + t.substring(1).toLowerCase(PT);
        return t;
    }

    @SuppressWarnings("unchecked")
    public static boolean button(PanelView pv, RectF r, int color, String title, String sub, int textColor, boolean enabled, Function0 fn) {
        try {
            if (!fields()) return false;
            Canvas c = (Canvas) fC.get(pv);
            if (c == null) return false;
            Object pressed = fPressed.get(pv);
            boolean isPressed = r.equals(pressed);
            int base = !enabled ? 0xFF8A97B5 : (isPressed ? darken(color, 0.18f) : color);
            float H = r.height(), W = r.width();
            float rad = Math.min(H * 0.3f, Math.min(W, H) * 0.22f);
            float bw = Math.min(H * 0.04f, c.getHeight() * 0.0045f);

            int type = -1;
            boolean move = sub != null && sub.startsWith("PP");
            if (move) type = typeOfColor(color);
            int mk = sub == null ? menuKey(title) : -1;
            boolean tile = mk >= 0 && H > c.getHeight() * 0.14f;

            box(c, r, rad, lighten(base, 0.15f), darken(base, 0.20f), lighten(base, 0.47f), bw, !isPressed);
            if (tile) ridge(c,r,rad,0x240B2046);
            P.setStyle(Paint.Style.STROKE); P.setStrokeWidth(bw * 0.6f); P.setColor(darken(base, 0.45f));
            R2.set(r.left + bw * 1.2f, r.top + bw * 1.2f, r.right - bw * 1.2f, r.bottom - bw * 1.2f);
            c.drawRoundRect(R2, Math.max(0, rad - bw), Math.max(0, rad - bw), P);
            P.setStyle(Paint.Style.FILL);
            if (type >= 0) {
                c.save();
                c.clipRect(r.left + bw, r.top + bw, r.right - bw, r.bottom - bw);
                deco(c, type, r);
                c.restore();
            }
            gloss(c, r, rad, bw);

            boolean lt = light(base);
            int tc = textColor;
            boolean lightText = lum(tc) > 150;
            int ol = lightText ? OUTLINE : 0;
            String t = tile ? title : titleCase(title);
            if (tile) {
                // bloco do menu: ícone em cima, nome embaixo
                float is = Math.min(H * 0.46f, W * 0.46f);
                glyph(c, mk, r.centerX(), r.top + H * 0.4f, is);
                text(c, t, r.centerX(), r.top + H * 0.8f, Math.min(H * 0.2f, W * 0.17f), 0xFFFFFFFF, W * 0.88f, 1, BOLD, OUTLINE);
            } else if (move) {
                // golpe: nome à esquerda, tipo no canto, PP embaixo
                float padL = W * 0.06f;
                float big = Math.min(H * 0.34f, W * 0.12f);
                float nameW = W * .88f;
                if (type >= 0) {
                    float ph = Math.min(H * 0.24f, W * 0.09f);
                    String tn = typeName(type);
                    T.setTypeface(game()); T.setTextSize(ph * 0.62f);
                    float pw = Math.min(W*.38f,T.measureText(tn) + ph * 1.1f);
                    R.set(r.right - bw * 3.5f - pw, r.top + bw * 3.5f, r.right - bw * 3.5f, r.top + bw * 3.5f + ph);
                    nameW = Math.max(W*.35f,R.left-r.left-padL-bw);
                    pill(c, R, darken(base, 0.3f), tn, ph * 0.62f);
                }
                text(c, t, r.left + padL, r.centerY() - H * 0.1f, big, lt ? 0xFF2A1C00 : 0xFFFFFFFF, nameW, 0, BOLD, lt ? 0 : OUTLINE);
                text(c, sub, r.left + padL, r.centerY() + H * 0.24f, big * 0.56f, lt ? 0xE62A1C00 : 0xF2FFFFFF, W * 0.8f, 0, BOLD, lt ? 0 : OUTLINE);
            } else {
                float big = Math.min(H * 0.36f, W * 0.14f);
                int col = lt && !lightText ? tc : (lt ? 0xFF3A2600 : 0xFFFFFFFF);
                int o = lum(col) > 150 ? OUTLINE : 0;
                if (sub == null) {
                    text(c, t, r.centerX(), r.centerY(), big, col, W * 0.86f, 1, BOLD, o);
                } else {
                    text(c, t, r.centerX(), r.centerY() - H * 0.13f, big * 0.92f, col, W * 0.86f, 1, BOLD, o);
                    text(c, sub, r.centerX(), r.centerY() + H * 0.22f, big * 0.56f, (col & 0x00FFFFFF) | 0xE6000000, W * 0.86f, 1, BOLD, o);
                }
            }
            if (enabled) {
                ArrayList<Object> hits = (ArrayList<Object>) fHits.get(pv);
                hits.add(new PanelView$Hit(new RectF(r), fn));
            }
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    /** Usado no lugar de DuoPanel.teamCard: tenta o visual novo e, se falhar, usa o antigo. */
    public static boolean teamCardOr(Canvas c, RectF r, Mon m, float u) {
        if (teamCard(c, r, m, u)) return true;
        return DuoPanel.teamCard(c, r, m, u);
    }
}
