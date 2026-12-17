package com.gonzaga.cerradods;

import android.graphics.Canvas;
import android.graphics.RectF;
import android.view.MotionEvent;

import java.util.ArrayDeque;
import java.util.ArrayList;

/**
 * Teclado de toque da 2ª tela (ideia do Emerald 3DS, CC BY-NC-SA).
 * Quando o jogo abre a tela de nome (jogador, apelido de Pokémon, caixa), o painel vira um teclado.
 * Cada tecla tocada é "digitada" no jogo apertando os botões de verdade: o app lê na memória
 * a página e a posição do cursor do teclado do jogo, anda até a letra e aperta A, em malha fechada.
 * Endereços conferidos na ROM do Pokémon Cerrado (sNamingScreen e gSprites).
 */
final class SkinKb {
    static final int PTR = 0x0203846C;          // sNamingScreen
    static final int SPRITES = 0x0203BF38;      // gSprites
    static final int OFF_TEXT = 0x1800, OFF_PAGE = 0x1E22, OFF_CURSOR = 0x1E23;

    // páginas do teclado do jogo (valor de currentPage: 2 minúsculas, 1 maiúsculas, 0 símbolos)
    static final String[][] PAGES = {
            {"abcdef é", "ghijkl ã", "mnopqrsá", "tuvwxyzç"},
            {"ABCDEF É", "GHIJKL Á", "MNOPQRSÓ", "TUVWXYZÚ"},
            {"01234í", "56789õ", "!?♂♀/-", "…êó.,ú"}};
    static final int[] PAGE_VAL = {2, 1, 0};

    static final int ACT_DEL = 1, ACT_OK = 2, ACT_SHIFT = 3, ACT_SYM = 4, ACT_ABC = 5;

    static volatile boolean active;
    static volatile String typed = "";
    static long lastCheck;
    static int mode;                 // 0 minúsculas, 1 maiúsculas, 2 números e símbolos
    static final ArrayDeque<int[]> pending = new ArrayDeque<>();
    static Thread worker;

    static final class Key {
        final RectF r = new RectF();
        String label; String ch; int act;
    }
    static final ArrayList<Key> keys = new ArrayList<>();
    static Key pressed;

    // ------------------------------------------------------------ memória
    static final byte[] B4 = new byte[4], B16 = new byte[16];

    static int r32(int a) {
        try {
            if (Core.INSTANCE.readMem(a, B4) < 4) return 0;
            return (B4[0] & 255) | (B4[1] & 255) << 8 | (B4[2] & 255) << 16 | (B4[3] & 255) << 24;
        } catch (Throwable e) { return 0; }
    }

    static int r8(int a) {
        try {
            byte[] b = new byte[1];
            if (Core.INSTANCE.readMem(a, b) < 1) return -1;
            return b[0] & 255;
        } catch (Throwable e) { return -1; }
    }

    static int r16(int a) {
        try {
            byte[] b = new byte[2];
            if (Core.INSTANCE.readMem(a, b) < 2) return 0;
            return (short) ((b[0] & 255) | (b[1] & 255) << 8);
        } catch (Throwable e) { return 0; }
    }

    /** Endereço da tela de nome aberta, ou 0. */
    static int screen() {
        int p = r32(PTR);
        if (p < 0x02000000 || p >= 0x0203C000) return 0;
        int t = r32(p + 0x1E28);                  // template da tela, sempre na ROM
        if ((t & 0xFE000000) != 0x08000000) return 0;
        return p;
    }

    static void refresh() {
        long now = System.currentTimeMillis();
        if (now - lastCheck < 120) return;
        lastCheck = now;
        int p = screen();
        boolean was = active;
        active = p != 0;
        if (active) {
            try {
                byte[] b = new byte[16];
                Core.INSTANCE.readMem(p + OFF_TEXT, b);
                typed = decode(b);
            } catch (Throwable e) { }
            if (!was) {
                synchronized (pending) { pending.clear(); }
                int pg = r8(p + OFF_PAGE);
                mode = pg == 1 ? 1 : pg == 0 ? 2 : 0;
            }
            startWorker();
        }
    }

    /** Texto do jogo: usa o Charmap do app e as letras próprias do Cerrado (ã, í, õ). */
    static String decode(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte v : b) {
            int c = v & 255;
            if (c == 0xFF) break;
            if (c == 0x00) { sb.append(' '); continue; }
            if (c == 0x0A) { sb.append('ã'); continue; }
            if (c == 0x1F) { sb.append('í'); continue; }
            if (c == 0x18) { sb.append('õ'); continue; }
            String s = null;
            try { s = Charmap.INSTANCE.decodeLoose(new byte[]{v}, 0, 1); } catch (Throwable e) { }
            sb.append(s == null || s.isEmpty() ? "?" : s);
        }
        return sb.toString();
    }

    // ------------------------------------------------------------ alvo de cada letra
    static int[] target(String ch) {
        for (int pi = 0; pi < 3; pi++) {
            String[] rows = PAGES[pi];
            for (int y = 0; y < rows.length; y++) {
                int x = rows[y].indexOf(ch);
                if (x >= 0 && !(ch.equals(" ") && pi == 2)) return new int[]{PAGE_VAL[pi], x, y};
            }
        }
        return null;
    }

    static void enqueue(int[] t) {
        synchronized (pending) { if (pending.size() < 24) pending.addLast(t); }
    }

    // ------------------------------------------------------------ quem aperta os botões
    static void startWorker() {
        if (worker != null && worker.isAlive()) return;
        worker = new Thread(new Runnable() { public void run() { loop(); } }, "teclado-toque");
        worker.setDaemon(true);
        worker.start();
    }

    static final int A = 256, B = 1, SELECT = 4, START = 8, UP = 16, DOWN = 32, LEFT = 64, RIGHT = 128;

    static void press(int mask) {
        Input.INSTANCE.queue(new int[]{mask});
    }

    static boolean suspended, prevSuspend;

    static void loop() {
        long waitUntil = 0;
        boolean okStarted = false;
        int steps = 0;
        int idle = 0;
        while (true) {
            try { Thread.sleep(25); } catch (InterruptedException e) { return; }
            int[] t;
            synchronized (pending) { t = pending.peekFirst(); }
            if (t == null) {
                if (suspended) { try { Input.INSTANCE.setSuspendRun(prevSuspend); } catch (Throwable e) { } suspended = false; }
                okStarted = false; steps = 0;
                if (++idle > 400 && !active) return;   // sai depois de uns 10 s sem uso fora da tela de nome
                continue;
            }
            idle = 0;
            if (!suspended) {   // com a corrida (B segurado) ligada, cada tecla iria junto com B e apagaria letras
                try { prevSuspend = Input.INSTANCE.getSuspendRun(); Input.INSTANCE.setSuspendRun(true); suspended = true; } catch (Throwable e) { }
            }
            if (System.currentTimeMillis() < waitUntil) continue;
            try { if (Input.INSTANCE.macroBusy()) continue; } catch (Throwable e) { continue; }
            int p = screen();
            if (p == 0) { synchronized (pending) { pending.clear(); } continue; }
            if (++steps > 60) { synchronized (pending) { pending.pollFirst(); } steps = 0; continue; }
            if (t[0] == -1) {
                if (t[1] == ACT_DEL) {
                    press(B); pop(); waitUntil = System.currentTimeMillis() + 120;
                } else {
                    if (!okStarted) { press(START); okStarted = true; waitUntil = System.currentTimeMillis() + 150; }
                    else { press(A); pop(); okStarted = false; waitUntil = System.currentTimeMillis() + 300; }
                }
                continue;
            }
            int page = r8(p + OFF_PAGE), sid = r8(p + OFF_CURSOR);
            if (page < 0 || sid < 0 || sid > 63) continue;
            int sp = SPRITES + sid * 0x44 + 0x2E;
            int x = r16(sp), y = r16(sp + 2);
            int btn = page == 0 ? 6 : 8;
            if (page != t[0]) { press(SELECT); waitUntil = System.currentTimeMillis() + 450; }
            else if (x >= btn) press(LEFT);
            else if (y != t[2]) press(t[2] > y ? DOWN : UP);
            else if (x != t[1]) press(t[1] > x ? RIGHT : LEFT);
            else { press(A); pop(); waitUntil = System.currentTimeMillis() + 110; }
        }
    }

    static void pop() {
        synchronized (pending) { pending.pollFirst(); }
    }

    // ------------------------------------------------------------ desenho
    static final String[][] L_ROWS = {
            {"q", "w", "e", "r", "t", "y", "u", "i", "o", "p"},
            {"a", "s", "d", "f", "g", "h", "j", "k", "l", "ç"}};
    static final String[][] U_ROWS = {
            {"Q", "W", "E", "R", "T", "Y", "U", "I", "O", "P"},
            {"A", "S", "D", "F", "G", "H", "J", "K", "L", "Ú"}};
    static final String[][] S_ROWS = {
            {"1", "2", "3", "4", "5", "6", "7", "8", "9", "0"},
            {"!", "?", "♂", "♀", "/", "-", "…", ".", ",", "õ"}};

    static Key key(float l, float t, float r, float b, String label, String ch, int act) {
        Key k = new Key();
        k.r.set(l, t, r, b); k.label = label; k.ch = ch; k.act = act;
        keys.add(k);
        return k;
    }

    static void layout(float w, float h) {
        keys.clear();
        float pad = Math.min(w, h) * 0.025f;
        float top = h * 0.30f, bottom = h - pad;
        float rowH = (bottom - top) / 4f;
        float gap = Math.max(3f, rowH * 0.12f);
        float colW = (w - pad * 2) / 10f;
        String[][] rows = mode == 0 ? L_ROWS : mode == 1 ? U_ROWS : S_ROWS;
        for (int ry = 0; ry < 2; ry++)
            for (int i = 0; i < 10; i++) {
                float l = pad + i * colW, tt = top + ry * rowH;
                key(l + gap / 2, tt + gap / 2, l + colW - gap / 2, tt + rowH - gap / 2, rows[ry][i], rows[ry][i], 0);
            }
        // 3ª linha
        float tt = top + 2 * rowH;
        if (mode < 2) {
            key(pad + gap / 2, tt + gap / 2, pad + colW * 1.5f - gap / 2, tt + rowH - gap / 2, mode == 1 ? "abc" : "ABC", null, ACT_SHIFT);
            String[] z = mode == 0 ? new String[]{"z", "x", "c", "v", "b", "n", "m"} : new String[]{"Z", "X", "C", "V", "B", "N", "M"};
            for (int i = 0; i < 7; i++) {
                float l = pad + colW * 1.5f + i * colW;
                key(l + gap / 2, tt + gap / 2, l + colW - gap / 2, tt + rowH - gap / 2, z[i], z[i], 0);
            }
        } else {
            String[] z = {"í", "ê", "ó", "ú"};
            key(pad + gap / 2, tt + gap / 2, pad + colW * 1.5f - gap / 2, tt + rowH - gap / 2, "abc", null, ACT_ABC);
            for (int i = 0; i < 4; i++) {
                float l = pad + colW * 1.5f + i * colW;
                key(l + gap / 2, tt + gap / 2, l + colW - gap / 2, tt + rowH - gap / 2, z[i], z[i], 0);
            }
        }
        key(pad + colW * 8.5f + gap / 2, tt + gap / 2, w - pad - gap / 2, tt + rowH - gap / 2, "⌫", null, ACT_DEL);
        // 4ª linha
        tt = top + 3 * rowH;
        float x = pad;
        if (mode < 2) {
            key(x + gap / 2, tt + gap / 2, x + colW * 1.5f - gap / 2, tt + rowH - gap / 2, "123", null, ACT_SYM);
            x += colW * 1.5f;
            String[] acc = mode == 0 ? new String[]{"é", "ã", "á"} : new String[]{"É", "Á", "Ó"};
            for (String a : acc) { key(x + gap / 2, tt + gap / 2, x + colW - gap / 2, tt + rowH - gap / 2, a, a, 0); x += colW; }
        } else {
            key(x + gap / 2, tt + gap / 2, x + colW * 4.5f - gap / 2, tt + rowH - gap / 2, "ABC", null, ACT_SHIFT);
            x += colW * 4.5f;
        }
        float okW = colW * 2f;
        key(x + gap / 2, tt + gap / 2, w - pad - okW - gap / 2, tt + rowH - gap / 2, "espaço", " ", 0);
        key(w - pad - okW + gap / 2, tt + gap / 2, w - pad - gap / 2, tt + rowH - gap / 2, "OK", null, ACT_OK);
    }

    public static void post(PanelView pv, Canvas c) {
        try {
            refresh();
            if (!active) return;
            float w = c.getWidth(), h = c.getHeight();
            // O teclado mantém a paisagem mesmo quando aberto a partir de outra aba.
            boolean previousWall = Skin.wallMode;
            try { Skin.wallMode = true; Skin.background(c); }
            finally { Skin.wallMode = previousWall; }
            layout(w, h);
            float pad = Math.min(w, h) * 0.025f;
            // cabeçalho com o nome sendo digitado
            RectF hb = new RectF(pad, pad, w - pad, h * 0.27f);
            Skin.box(c, hb, hb.height() * 0.22f, Skin.CREAM_TOP, Skin.CREAM_BOTTOM, Skin.CREAM_EDGE, Math.max(2f, h * 0.006f), true);
            Skin.ipeMark(c,hb.right-hb.width()*.045f,hb.top+hb.height()*.17f,hb.height()*.065f,Skin.GOLD);
            Skin.text(c, "Digite o nome", hb.left + hb.width() * 0.04f, hb.top + hb.height() * 0.28f, hb.height() * 0.2f, 0xFF1A46A6, hb.width() * 0.6f, 0, Skin.BOLD, 0);
            int busy;
            synchronized (pending) { busy = pending.size(); }
            if (busy > 0) Skin.text(c, "digitando…", hb.right - hb.width() * 0.09f, hb.top + hb.height() * 0.28f, hb.height() * 0.16f, 0xFF5A6E99, hb.width() * 0.35f, 2, Skin.BOLD, 0);
            boolean blink = (System.currentTimeMillis() / 450) % 2 == 0;
            Skin.text(c, typed + (blink ? "_" : " "), hb.centerX(), hb.top + hb.height() * 0.66f, hb.height() * 0.38f, 0xFF0B2F7A, hb.width() * 0.9f, 1, Skin.pix(), 0);
            for (Key k : keys) {
                int col;
                if (k.act == ACT_OK) col = 0xFFF6B81C;
                else if (k.act == ACT_DEL) col = 0xFFE0524A;
                else if (k.act != 0) col = 0xFF285CB5;
                else col = 0xFFF6EEDC;
                if (k == pressed) col = Skin.darken(col, 0.18f);
                float rad = k.r.height() * 0.24f;
                float bw=k.r.height()*.04f;
                int edge=k.act==ACT_OK || k.act==0 ? Skin.CREAM_EDGE : Skin.lighten(col,.48f);
                Skin.box(c, k.r, rad, Skin.lighten(col, 0.13f), Skin.darken(col, 0.10f), edge, bw, k != pressed);
                Skin.gloss(c,k.r,rad,bw);
                boolean lt = Skin.light(col);
                float size = k.r.height() * (k.ch != null && k.ch.length() == 1 ? 0.5f : 0.36f);
                Skin.text(c, k.label, k.r.centerX(), k.r.centerY(), size, lt ? 0xFF0B2F7A : 0xFFFFFFFF, k.r.width() * 0.86f, 1, Skin.BOLD, lt ? 0 : 0x55000000);
            }
            pv.postInvalidateDelayed(60);
        } catch (Throwable e) { }
    }

    public static boolean touch(PanelView pv, MotionEvent ev) {
        try {
            if (!active) return false;
            float x = ev.getX(), y = ev.getY();
            Key hit = null;
            for (Key k : keys) if (k.r.contains(x, y)) { hit = k; break; }
            int a = ev.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE) pressed = hit;
            else if (a == MotionEvent.ACTION_UP) {
                pressed = null;
                if (hit != null) {
                    try { pv.performHapticFeedback(1); } catch (Throwable e) { }
                    if (hit.act == ACT_SHIFT) mode = mode == 0 ? 1 : 0;
                    else if (hit.act == ACT_SYM) mode = 2;
                    else if (hit.act == ACT_ABC) mode = 0;
                    else if (hit.act == ACT_DEL) enqueue(new int[]{-1, ACT_DEL});
                    else if (hit.act == ACT_OK) enqueue(new int[]{-1, ACT_OK});
                    else if (hit.ch != null) {
                        int[] t = target(hit.ch);
                        if (t != null) enqueue(t);
                    }
                }
            } else if (a == MotionEvent.ACTION_CANCEL) pressed = null;
            pv.invalidate();
            return true;
        } catch (Throwable e) {
            return false;
        }
    }
}
