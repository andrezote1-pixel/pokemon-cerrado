package com.gonzaga.cerradods;

import android.graphics.Bitmap;
import java.lang.reflect.Field;
import java.util.List;

/**
 * Pokémon que segue o jogador no 3D novo (v19.8).
 * O primeiro Pokémon da equipe (vivo e fora do ovo) anda um quadrado atrás do jogador,
 * seguindo o mesmo caminho. Os desenhos vêm da própria ROM (sprites de mapa dos Pokémon:
 * 6 quadros 32x32 — baixo, baixo, cima, cima, esquerda, esquerda; direita = esquerda espelhada).
 */
public final class SkinFollow {
    private SkinFollow() {}

    // ---------------------------------------------------------------- preferências
    public static volatile boolean on = true;
    static boolean prefsLoaded;

    static void loadPrefs() {
        if (prefsLoaded) return;
        prefsLoaded = true;
        try {
            android.content.SharedPreferences p = VoxGpu.prefs();
            // A ROM já desenha o seguidor nativo; o seguidor extra do painel 3D fica desligado
            on = false;
        } catch (Throwable e) { }
    }

    public static void toggle() {
        loadPrefs();
        on = !on;
        try {
            android.content.SharedPreferences p = VoxGpu.prefs();
            if (p != null) p.edit().putBoolean("follow", on).apply();
        } catch (Throwable e) { }
    }

    // ---------------------------------------------------------------- dados da ROM
    static final int OFF_GENDER = 18, OFF_OW = 192, OFF_OW_F = 228, OFF_PAL = 264, OFF_PAL_SHINY = 268;
    static Field fRom, fSnap;

    static byte[] romBytes(RomData rd) {
        try {
            if (fRom == null) { fRom = RomData.class.getDeclaredField("rom"); fRom.setAccessible(true); }
            return (byte[]) fRom.get(rd);
        } catch (Throwable e) { return null; }
    }

    static int u16(byte[] b, int o) { return (b[o] & 255) | (b[o + 1] & 255) << 8; }
    static int u32(byte[] b, int o) { return (b[o] & 255) | (b[o + 1] & 255) << 8 | (b[o + 2] & 255) << 16 | (b[o + 3] & 255) << 24; }

    /** Endereço (na ROM) da ficha da espécie, ou -1. */
    static int speciesAt(RomData rd, byte[] rom, int sp) {
        try {
            int base = rd.getStatsBase(), st = rd.getStatsStride();
            if (base <= 0 || st < OFF_PAL_SHINY + 4) return -1;
            int e = base + sp * st;
            return e + st <= rom.length ? e : -1;
        } catch (Throwable e) { return -1; }
    }

    /** 1 = macho, 2 = fêmea, 0 = sem sexo / desconhecido. */
    public static int gender(Mon m) {
        try {
            if (m == null || m.isEgg()) return 0;
            Object ro = Skin.romOrNull();
            if (!(ro instanceof RomData)) return 0;
            RomData rd = (RomData) ro;
            byte[] rom = romBytes(rd);
            if (rom == null) return 0;
            int e = speciesAt(rd, rom, m.getSpecies());
            if (e < 0) return 0;
            int ratio = rom[e + OFF_GENDER] & 255;
            if (ratio == 255) return 0;
            if (ratio == 254) return 2;
            if (ratio == 0) return 1;
            return (m.getPersonality() & 255) < ratio ? 2 : 1;
        } catch (Throwable e) { return 0; }
    }

    // ---------------------------------------------------------------- quem segue
    static int curKey = -1;               // espécie*4 + brilhante*2 + fêmea
    static Bitmap sheet;                  // 192x32
    public static int[] sheetPx = new int[192 * 32];
    public static volatile boolean sheetDirty;

    static Mon lead() {
        try {
            Object pv = Skin.lastPv;
            if (pv == null) return null;
            if (fSnap == null) { fSnap = PanelView.class.getDeclaredField("snap"); fSnap.setAccessible(true); }
            Object s = fSnap.get(pv);
            if (!(s instanceof Snapshot)) return null;
            List<?> party = ((Snapshot) s).getParty();
            if (party == null) return null;
            for (Object o : party) {
                Mon m = (Mon) o;
                if (m != null && !m.isEgg() && m.getHp() > 0 && m.getSpecies() > 0) return m;
            }
        } catch (Throwable e) { }
        return null;
    }

    /** Monta os 6 quadros do Pokémon que segue; devolve false se não houver. */
    static boolean prepare() {
        Mon m = lead();
        if (m == null) return false;
        boolean shiny = false;
        try { shiny = DuoPanel.partyShiny(m); } catch (Throwable e) { }
        boolean fem = gender(m) == 2;
        int key = m.getSpecies() * 4 + (shiny ? 2 : 0) + (fem ? 1 : 0);
        if (key == curKey) return curKey >= 0 && sheetOk;
        curKey = key;
        sheetOk = build(m.getSpecies(), shiny, fem);
        sheetDirty = sheetOk;
        return sheetOk;
    }

    static boolean sheetOk;

    static boolean build(int sp, boolean shiny, boolean fem) {
        try {
            Object ro = Skin.romOrNull();
            if (!(ro instanceof RomData)) return false;
            RomData rd = (RomData) ro;
            byte[] rom = romBytes(rd);
            if (rom == null) return false;
            int e = speciesAt(rd, rom, sp);
            if (e < 0) return false;
            int ow = OFF_OW;
            if (fem && u16(rom, e + OFF_OW_F) == 0xFFFF && u32(rom, e + OFF_OW_F + 28) != 0) ow = OFF_OW_F;
            if (u16(rom, e + ow) != 0xFFFF || u16(rom, e + ow + 6) != 512) return false;
            int imgs = u32(rom, e + ow + 28) - 0x08000000;
            int palP = u32(rom, e + (shiny ? OFF_PAL_SHINY : OFF_PAL)) - 0x08000000;
            if (shiny && (palP < 0 || palP >= rom.length)) palP = u32(rom, e + OFF_PAL) - 0x08000000;
            if (imgs < 0 || imgs + 8 > rom.length || palP < 0 || palP + 32 > rom.length) return false;
            int data = u32(rom, imgs) - 0x08000000;
            if (data < 0 || data + 512 * 6 > rom.length) return false;
            int[] pal = new int[16];
            for (int k = 1; k < 16; k++) {
                int v = u16(rom, palP + k * 2);
                int r = (v & 31) << 3, g = ((v >> 5) & 31) << 3, b = ((v >> 10) & 31) << 3;
                pal[k] = 0xFF000000 | (r | r >> 5) << 16 | (g | g >> 5) << 8 | (b | b >> 5);
            }
            java.util.Arrays.fill(sheetPx, 0);
            for (int f = 0; f < 6; f++) {
                int d = data + 512 * f;
                for (int t = 0; t < 16; t++) {
                    int tx = (t & 3) * 8, ty = (t >> 2) * 8;
                    for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) {
                        int b = rom[d + t * 32 + y * 4 + (x >> 1)] & 255;
                        int ci = (x & 1) == 0 ? b & 15 : b >> 4;
                        if (ci != 0) sheetPx[(ty + y) * 192 + f * 32 + tx + x] = pal[ci];
                    }
                }
            }
            return true;
        } catch (Throwable e) { return false; }
    }

    // ---------------------------------------------------------------- caminho do jogador
    static final int MAXP = 96;
    static final float[] px = new float[MAXP], pz = new float[MAXP];
    static int n;
    static String pathKey;
    static float walked;                  // distância andada (para o passo da animação)

    public static float fx, fz;           // posição do seguidor em pixels do mapa (pés)
    public static int frame;              // 0..5
    public static boolean flip, visible;

    /** Chamado a cada quadro com os pés do jogador (pixels do mapa). */
    public static void update(String key, float x, float z, VoxMap base) {
        loadPrefs();
        visible = false;
        if (!on || base == null) return;
        if (!key.equals(pathKey) || n == 0 || Math.abs(x - px[n - 1]) > 24 || Math.abs(z - pz[n - 1]) > 24) {
            pathKey = key; n = 0; px[0] = x; pz[0] = z; n = 1; walked = 0;
        } else if (x != px[n - 1] || z != pz[n - 1]) {
            float d = Math.abs(x - px[n - 1]) + Math.abs(z - pz[n - 1]);
            walked += d;
            if (n == MAXP) { System.arraycopy(px, 1, px, 0, MAXP - 1); System.arraycopy(pz, 1, pz, 0, MAXP - 1); n--; }
            px[n] = x; pz[n] = z; n++;
        }
        // anda 16 pixels para trás no caminho
        float need = 16f, cx = x, cz = z, dirx = 0, dirz = 1;
        boolean ok = false;
        for (int i = n - 1; i >= 1; i--) {
            float ax = px[i], az = pz[i], bx = px[i - 1], bz = pz[i - 1];
            float seg = Math.abs(ax - bx) + Math.abs(az - bz);
            if (seg <= 0) continue;
            dirx = ax - bx; dirz = az - bz;
            if (seg >= need) {
                float t = need / seg;
                cx = ax + (bx - ax) * t; cz = az + (bz - az) * t;
                ok = true;
                break;
            }
            need -= seg;
        }
        if (!ok) return;                  // ainda não andou um quadrado desde a chegada
        fx = cx; fz = cz;
        // não entra na água (surfando) nem fica fora do mapa
        int tx = (int) Math.floor(fx / 16f), tz = (int) Math.floor((fz - 1) / 16f);
        if (tx < 0 || tz < 0 || tx >= base.W || tz >= base.H) return;
        if (base.cls[tz * base.W + tx] == 4) return;
        if (!prepare()) return;
        // direção e passo
        int dir;
        if (Math.abs(dirx) > Math.abs(dirz)) dir = dirx < 0 ? 2 : 3; else dir = dirz > 0 ? 0 : 1;
        boolean moving = stillFrames < 3;
        int step = moving ? ((int) (walked / 8f)) & 1 : (int) ((System.currentTimeMillis() / 450) & 1);
        frame = (dir == 0 ? 0 : dir == 1 ? 2 : 4) + step;
        flip = dir == 3;
        visible = true;
    }

    static int stillFrames;
    static float lastX, lastZ;

    /** Conta quadros parados (chamado antes de update). */
    public static void tick(float x, float z) {
        if (x == lastX && z == lastZ) stillFrames++; else stillFrames = 0;
        lastX = x; lastZ = z;
    }
}
