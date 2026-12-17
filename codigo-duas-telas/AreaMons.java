package com.gonzaga.cerradods;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pokémon selvagens do mapa atual, lidos da tabela de encontros da ROM
 * (pokeemerald-expansion: 4 horários x 5 tipos de encontro por mapa).
 * Ideia da "AREA WILD LIST" do Emerald 3DS (Zallax e colaboradores, CC BY-NC-SA 4.0),
 * reescrita para ler a ROM do Pokémon Cerrado.
 */
public final class AreaMons {
    private AreaMons() {}

    public static final String[] METHOD_NAMES = {"Grama", "Surf", "Pedras", "Vara Velha", "Vara Boa", "Super Vara"};
    static final int[] LAND = {20, 20, 10, 10, 10, 10, 5, 5, 4, 4, 1, 1};
    static final int[] WATER = {60, 30, 5, 4, 1};
    static final int[] OLD = {70, 30};
    static final int[] GOOD = {60, 20, 20};
    static final int[] SUPER = {40, 40, 15, 4, 1};

    static volatile int base = -2;      // -2: não procurado, -1: não achado
    static volatile int stride = 84;
    static volatile int times = 4;
    static volatile int types = 5;
    static volatile boolean scanning;

    public static final class Slot {
        public int species, minLv, maxLv, chance;
    }

    public static final class Table {
        public int group, num;
        public boolean night;            // usando a tabela da noite
        public boolean hasNight;
        public final List<List<Slot>> methods = new ArrayList<List<Slot>>();  // 6 listas, na ordem de METHOD_NAMES
    }

    static int u32(byte[] r, int o) {
        return (r[o] & 255) | (r[o + 1] & 255) << 8 | (r[o + 2] & 255) << 16 | (r[o + 3] & 255) << 24;
    }

    static int u16(byte[] r, int o) {
        return (r[o] & 255) | (r[o + 1] & 255) << 8;
    }

    static boolean isPtr(byte[] r, int v) {
        return v >= 0x08000000 && v < 0x08000000 + r.length - 8;
    }

    static boolean infoOk(byte[] r, int p) {
        if (p == 0) return true;
        if (!isPtr(r, p)) return false;
        int o = p - 0x08000000;
        int rate = r[o] & 255;
        int wp = u32(r, o + 4);
        if (rate > 100 || !isPtr(r, wp)) return false;
        int w = wp - 0x08000000;
        int mn = r[w] & 255, mx = r[w + 1] & 255, sp = u16(r, w + 2);
        return mn <= mx && mx <= 100 && sp < 2000;
    }

    static boolean entryOk(byte[] r, int q, int st, int np) {
        if (q < 0 || q + st > r.length) return false;
        int g = r[q] & 255, m = r[q + 1] & 255;
        if (g > 60 || m > 200) return false;
        boolean any = false;
        for (int i = 0; i < np; i++) {
            int p = u32(r, q + 4 + 4 * i);
            if (p != 0) any = true;
            if (!infoOk(r, p)) return false;
        }
        return any;
    }

    /** Procura a tabela uma vez; leva uma fração de segundo na ROM de 32 MB. */
    static synchronized void scan(byte[] r) {
        if (base != -2) return;
        int[][] shapes = {{84, 4, 5}, {24, 1, 5}, {20, 1, 4}};
        for (int[] sh : shapes) {
            int st = sh[0], np = sh[1] * sh[2];
            int bestStart = -1, bestN = 0;
            for (int o = 0; o + st * 3 < r.length; o += 4) {
                if (!entryOk(r, o, st, np) || !entryOk(r, o + st, st, np) || !entryOk(r, o + 2 * st, st, np)) continue;
                if (entryOk(r, o - st, st, np)) continue;
                // conta até o terminador FF FF
                int q = o, n = 0;
                while (q + st <= r.length && !((r[q] & 255) == 0xFF && (r[q + 1] & 255) == 0xFF) && n < 2000) {
                    if (!entryOk(r, q, st, np)) {
                        // entradas com espaços vazios (espécie 0) ainda contam se o mapa for plausível
                        if ((r[q] & 255) > 60) { n = -1; break; }
                    }
                    q += st; n++;
                }
                if (n > bestN) { bestN = n; bestStart = o; }
                if (n > 0) o = q;
            }
            if (bestN >= 10) {
                stride = st; times = sh[1]; types = sh[2]; base = bestStart;
                return;
            }
        }
        base = -1;
    }

    public static boolean ready(final byte[] r) {
        if (base != -2) return base >= 0;
        if (!scanning && r != null) {
            scanning = true;
            Thread t = new Thread(new Runnable() {
                public void run() {
                    try { scan(r); } catch (Throwable e) { base = -1; }
                }
            }, "cerrado-area-scan");
            t.setDaemon(true);
            t.start();
        }
        return false;
    }

    public static boolean failed() {
        return base == -1;
    }

    static int timeIndexNow() {
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        if (h >= 20 || h < 4) return 3;
        if (h >= 18) return 2;
        if (h >= 10) return 1;
        return 0;
    }

    static void addSlots(byte[] r, int infoPtr, int from, int[] rates, List<Slot> out) {
        if (infoPtr == 0) return;
        int o = infoPtr - 0x08000000;
        int w = u32(r, o + 4) - 0x08000000;
        Map<Integer, Slot> merged = new LinkedHashMap<Integer, Slot>();
        for (int i = 0; i < rates.length; i++) {
            int e = w + 4 * (from + i);
            if (e + 4 > r.length) break;
            int mn = r[e] & 255, mx = r[e + 1] & 255, sp = u16(r, e + 2);
            if (sp == 0 || mn == 0) continue;
            Slot s = merged.get(sp);
            if (s == null) {
                s = new Slot();
                s.species = sp; s.minLv = mn; s.maxLv = mx; s.chance = 0;
                merged.put(sp, s);
            }
            s.minLv = Math.min(s.minLv, mn);
            s.maxLv = Math.max(s.maxLv, mx);
            s.chance += rates[i];
        }
        List<Slot> list = new ArrayList<Slot>(merged.values());
        // maior chance primeiro
        for (int i = 1; i < list.size(); i++) {
            Slot k = list.get(i);
            int j = i - 1;
            while (j >= 0 && list.get(j).chance < k.chance) { list.set(j + 1, list.get(j)); j--; }
            list.set(j + 1, k);
        }
        out.addAll(list);
    }

    /** forceNight: -1 automático pelo relógio, 0 dia, 1 noite. */
    public static Table forMap(byte[] r, int group, int num, int forceNight) {
        if (base < 0 || r == null) return null;
        int q = base;
        for (int k = 0; k < 2000; k++, q += stride) {
            if (q + stride > r.length) return null;
            int g = r[q] & 255, m = r[q + 1] & 255;
            if (g == 0xFF && m == 0xFF) return null;
            if (g != group || m != num) continue;
            Table t = new Table();
            t.group = g; t.num = m;
            int nightBase = q + 4 + 4 * (3 * types);
            boolean hasNight = false;
            if (times >= 4) {
                for (int i = 0; i < types; i++) if (u32(r, nightBase + 4 * i) != 0) hasNight = true;
            }
            t.hasNight = hasNight;
            int ti = 0;
            boolean night = forceNight == 1 || (forceNight == -1 && timeIndexNow() == 3);
            if (night && hasNight) ti = 3;
            t.night = ti == 3;
            if (times >= 4 && ti == 0) {
                // horário atual sem tabela própria usa a padrão (índice 0)
                int now = forceNight == -1 ? timeIndexNow() : 0;
                if (now > 0 && now < 3) {
                    boolean has = false;
                    for (int i = 0; i < types; i++) if (u32(r, q + 4 + 4 * (now * types + i)) != 0) has = true;
                    if (has) ti = now;
                }
            }
            int p0 = q + 4 + 4 * (ti * types);
            for (int i = 0; i < 6; i++) t.methods.add(new ArrayList<Slot>());
            addSlots(r, u32(r, p0), 0, LAND, t.methods.get(0));
            addSlots(r, u32(r, p0 + 4), 0, WATER, t.methods.get(1));
            addSlots(r, u32(r, p0 + 8), 0, WATER, t.methods.get(2));
            int fish = u32(r, p0 + 12);
            addSlots(r, fish, 0, OLD, t.methods.get(3));
            addSlots(r, fish, 2, GOOD, t.methods.get(4));
            addSlots(r, fish, 5, SUPER, t.methods.get(5));
            return t;
        }
        return null;
    }
}
