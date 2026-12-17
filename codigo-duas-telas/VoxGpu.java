package com.gonzaga.cerradods;

import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.opengl.Matrix;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Voxel do Cerrado desenhado pela GPU (OpenGL ES 2.0), no lugar do 3D por software no mundo aberto.
 * Inspirado no Emerald 3DS (Zallax e colaboradores, CC BY-NC-SA 4.0): o desenho do mapa é a verdade.
 * O cenário vem dos mapas prontos em assets/vox; o jogador, as pessoas e o que mais estiver no OAM do GBA
 * viram figuras em pé no lugar certo; a caixa de texto (BG0) é desenhada por cima.
 * Renderiza num framebuffer fora da tela e entrega o quadro para a tela do jogo. Qualquer erro: volta ao 3D antigo.
 */
public final class VoxGpu {
    public static volatile boolean on = true;
    // câmera: escolhida no painel (aba Mapa) e guardada nas preferências
    public static final String[] CAM_NAME = {"Padrão", "Perto", "Longe", "Baixa", "Alta", "De cima"};
    static final float[] CAM_DIST = {15f, 10.5f, 21f, 13f, 17f, 27f};
    static final float[] CAM_PITCH = {0.78f, 0.74f, 0.82f, 0.5f, 1.08f, 1.32f};
    public static volatile int camPreset;
    static boolean prefsLoaded;

    static android.content.SharedPreferences prefs() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            android.content.Context c = (android.content.Context) at.getMethod("currentApplication").invoke(null);
            return c.getSharedPreferences("voxgpu", 0);
        } catch (Throwable e) { return null; }
    }

    static void loadPrefs() {
        if (prefsLoaded) return;
        prefsLoaded = true;
        android.content.SharedPreferences p = prefs();
        if (p != null) { camPreset = Math.max(0, Math.min(CAM_NAME.length - 1, p.getInt("cam", 0))); on = p.getBoolean("on", true); }
    }

    public static void nextCamera() {
        loadPrefs();
        camPreset = (camPreset + 1) % CAM_NAME.length;
        android.content.SharedPreferences p = prefs();
        if (p != null) p.edit().putInt("cam", camPreset).apply();
    }

    public static void setOn(boolean v) {
        loadPrefs();
        on = v;
        android.content.SharedPreferences p = prefs();
        if (p != null) p.edit().putBoolean("on", v).apply();
    }
    static volatile boolean failed;
    static volatile String error;
    static final HashSet<String> available = new HashSet<>();
    static boolean listed;

    // ------------------------------------------------------------ dados do Voxel3D (preenchidos pelo emulador)
    static Field fIo, fOam, fPal, fVram, fPos, fPosOk, fHave;
    static Method mWorld;

    static boolean fields() {
        if (fIo != null) return true;
        try {
            Class<?> c = Voxel3D.class;
            fIo = c.getDeclaredField("io"); fOam = c.getDeclaredField("oam"); fPal = c.getDeclaredField("pal");
            fVram = c.getDeclaredField("vram"); fPos = c.getDeclaredField("posBuf"); fPosOk = c.getDeclaredField("posOk");
            fHave = c.getDeclaredField("haveData");
            for (Field f : new Field[]{fIo, fOam, fPal, fVram, fPos, fPosOk, fHave}) f.setAccessible(true);
            return true;
        } catch (Throwable e) { fail(e); return false; }
    }

    static void fail(Throwable e) {
        failed = true;
        try { android.util.Log.e("VoxGpu", "falhou", e); } catch (Throwable t) { }
        error = String.valueOf(e);
        try {   // guarda o erro em Android/data/com.gonzaga.cerradods/files/voxgpu_erro.txt
            Class<?> at = Class.forName("android.app.ActivityThread");
            android.content.Context c = (android.content.Context) at.getMethod("currentApplication").invoke(null);
            java.io.File f = new java.io.File(c.getExternalFilesDir(null), "voxgpu_erro.txt");
            java.io.PrintWriter w = new java.io.PrintWriter(new java.io.FileWriter(f, true));
            w.println(new java.util.Date() + "  " + error);
            e.printStackTrace(w);
            w.close();
        } catch (Throwable t) { }
    }

    static int u16(byte[] b, int o) { return (b[o] & 255) | (b[o + 1] & 255) << 8; }

    static AssetManager assets() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object app = at.getMethod("currentApplication").invoke(null);
            return ((android.content.Context) app).getAssets();
        } catch (Throwable e) { return null; }
    }

    // ------------------------------------------------------------ entrada (chamada no lugar de Voxel3D.draw)
    static Paint PAINT;

    static Paint BLACK;
    static final java.util.Set<String> bad = java.util.Collections.synchronizedSet(new HashSet<String>());
    static volatile boolean drewNow;
    /** A GPU desenhou este quadro inteiro (cenário, figuras e janelas do jogo)? */
    public static boolean drew() { return drewNow; }

    static String lastWhy = "";
    /** Registro de diagnóstico (logcat, etiqueta VoxGpu): só escreve quando o estado muda. */
    static void why(String s) {
        if (s.equals(lastWhy)) return;
        lastWhy = s;
        try { android.util.Log.i("VoxGpu", s); } catch (Throwable e) { }
    }

    public static boolean draw(Canvas canvas, Rect rect) {
        drewNow = false;
        loadPrefs();
        if (failed || !on) return false;
        try {
            if (!fields()) return false;
            if (!fHave.getBoolean(null) || !fPosOk.getBoolean(null)) { why("sem dados/posicao"); return false; }
            if (!Voxel3D.INSTANCE.isOverworld()) { why("fora do mapa (menu/batalha)"); return false; }
            Object prov = Voxel3D.INSTANCE.getWorldProvider();
            if (prov == null) return false;
            World w = (World) ((kotlin.jvm.functions.Function0) prov).invoke();
            if (w == null || w.getSb1() < 0) { why("mundo nulo"); return false; }
            int g = w.getGroup(), m = w.getNum();
            int wg = g, wm = m, dg = -1, dm = -1;
            // O "mundo" do painel só é atualizado de tempos em tempos; ao atravessar a divisa de um mapa
            // ele ficava para trás e a câmera mostrava o mapa errado. Aqui o mapa atual é lido direto da
            // memória do jogo, no mesmo instante da posição (SaveBlock1: pos em +0, mapa em +4/+5).
            locOk = false;
            try {
                if (Core.INSTANCE.readMem(0x2000000 + w.getSb1(), loc) >= 8) {
                    dg = loc[4] & 255; dm = loc[5] & 255;
                    if (dg == g && dm == m) locOk = true;
                    else if (hasMap(dg, dm) && scene != null) {
                        boolean known = false;
                        for (Part p : scene) if (p.map.g == dg && p.map.m == dm) known = true;
                        if (known) { g = dg; m = dm; locOk = true; }
                    }
                }
            } catch (Throwable e) { locOk = false; }
            if (!hasMap(g, m)) { why("sem mapa " + g + "_" + m + " mundo=" + wg + "_" + wm + " direto=" + dg + "_" + dm); return false; }
            if (!ensureGl()) return false;
            if (bad.contains(g + "_" + m)) { why("mapa com defeito " + g + "_" + m); return false; }
            if (!ensureScene(g, m)) {
                why("carregando " + g + "_" + m + " mundo=" + wg + "_" + wm + " direto=" + dg + "_" + dm + " cena=" + sceneKey);
                EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                if (BLACK == null) { BLACK = new Paint(); BLACK.setColor(0xFF000000); }
                canvas.drawRect(rect, BLACK);
                drewNow = true;
                return true; }
            why("ok " + g + "_" + m + " mundo=" + wg + "_" + wm + " direto=" + dg + "_" + dm + " loc=" + locOk + " partes=" + scene.size());
            int rw = rect.width(), rh = rect.height();
            float sc = Math.min(1f, 1280f / Math.max(1, rw));
            int fw = Math.max(64, Math.round(rw * sc)), fh = Math.max(48, Math.round(rh * sc));
            try { render(fw, fh); }
            finally { EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT); }
            if (PAINT == null) PAINT = new Paint(Paint.FILTER_BITMAP_FLAG);
            canvas.drawBitmap(out, null, rect, PAINT);
            drewNow = true;
            return true;
        } catch (Throwable e) {
            fail(e);
            return false;
        }
    }

    static final byte[] loc = new byte[8];
    static boolean locOk;

    static boolean hasMap(int g, int m) {
        if (!listed) {
            listed = true;
            try {
                AssetManager am = assets();
                String[] l = am == null ? null : am.list("vox");
                if (l != null) for (String s : l) available.add(s);
            } catch (Throwable e) { }
        }
        return available.contains(g + "_" + m);
    }

    // ------------------------------------------------------------ EGL fora da tela
    static EGLDisplay dpy;
    static EGLContext ctx;
    static EGLSurface surf;
    static Thread glThread;

    static boolean ensureGl() {
        if (ctx != null) {
            if (!EGL14.eglMakeCurrent(dpy, surf, surf, ctx)) { fail(new RuntimeException("eglMakeCurrent " + EGL14.eglGetError())); return false; }
            return true;
        }
        dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] ver = new int[2];
        if (!EGL14.eglInitialize(dpy, ver, 0, ver, 1)) { fail(new RuntimeException("eglInitialize")); return false; }
        int[] at = {EGL14.EGL_RENDERABLE_TYPE, 4 /* ES2 */, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_DEPTH_SIZE, 16, EGL14.EGL_NONE};
        EGLConfig[] cf = new EGLConfig[1];
        int[] n = new int[1];
        if (!EGL14.eglChooseConfig(dpy, at, 0, cf, 0, 1, n, 0) || n[0] < 1) { fail(new RuntimeException("eglChooseConfig")); return false; }
        ctx = EGL14.eglCreateContext(dpy, cf[0], EGL14.EGL_NO_CONTEXT, new int[]{0x3098 /* CLIENT_VERSION */, 2, EGL14.EGL_NONE}, 0);
        surf = EGL14.eglCreatePbufferSurface(dpy, cf[0], new int[]{EGL14.EGL_WIDTH, 16, EGL14.EGL_HEIGHT, 16, EGL14.EGL_NONE}, 0);
        if (ctx == null || ctx == EGL14.EGL_NO_CONTEXT || surf == null) { fail(new RuntimeException("eglCreate")); ctx = null; return false; }
        if (!EGL14.eglMakeCurrent(dpy, surf, surf, ctx)) { fail(new RuntimeException("eglMakeCurrent")); ctx = null; return false; }
        initProgram();
        return !failed;
    }

    // ------------------------------------------------------------ shaders
    static final String VS =
            "uniform mat4 uMvp; uniform vec3 uSun; uniform float uAmb, uDif; uniform vec3 uCam; uniform vec3 uOff;\n" +
            "attribute vec3 aPos; attribute vec3 aNrm; attribute vec2 aUv;\n" +
            "varying vec2 vUv; varying float vL; varying float vFog;\n" +
            "void main(){ vec3 p = aPos + uOff; gl_Position = uMvp * vec4(p, 1.0); vUv = aUv;\n" +
            " vL = uAmb + uDif * max(dot(normalize(aNrm), uSun), 0.0);\n" +
            " vFog = clamp((distance(p, uCam) - 30.0) / 40.0, 0.0, 1.0); }\n";
    static final String FS =
            "precision mediump float;\n" +
            "uniform sampler2D uTex; uniform sampler2D uWin; uniform sampler2D uShadow; uniform float uShadowI; uniform float uWinI; uniform float uAlphaTest; uniform float uSolid;\n" +
            "uniform vec4 uColor; uniform vec3 uLight; uniform vec3 uFog; uniform vec4 uFade;\n" +
            "varying vec2 vUv; varying float vL; varying float vFog;\n" +
            "void main(){ vec4 c = uSolid > 0.5 ? uColor : texture2D(uTex, vUv);\n" +
            " if (c.a < uAlphaTest) discard;\n" +
            " vec3 col = c.rgb * vL * uLight;\n" +
            " if (uShadowI > 0.0) col *= 1.0 - uShadowI * texture2D(uShadow, vUv).r;\n" +
            " if (uWinI > 0.0) col += texture2D(uWin, vUv).rgb * uWinI;\n" +
            " col = mix(col, uFog, vFog); col = mix(col, uFade.rgb, uFade.a);\n" +
            " gl_FragColor = vec4(col, c.a); }\n";
    static final String HVS = "attribute vec2 aPos; attribute vec2 aUv; varying vec2 vUv;\n" +
            "void main(){ gl_Position = vec4(aPos, 0.0, 1.0); vUv = aUv; }\n";
    static final String HFS = "precision mediump float; uniform sampler2D uTex; uniform vec4 uFade; varying vec2 vUv;\n" +
            "void main(){ vec4 c = texture2D(uTex, vUv); if (c.a < 0.5) discard; gl_FragColor = vec4(mix(c.rgb, uFade.rgb, uFade.a), 1.0); }\n";

    static int prog, hprog;
    static int uShadow, uShadowI;
    static int aPos, aNrm, aUv, uMvp, uSun, uAmb, uDif, uCam, uOff, uTex, uWin, uWinI, uAlphaTest, uSolid, uColor, uLight, uFog, uFade;
    static int haPos, haUv, huTex, huFade;

    static int shader(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) throw new RuntimeException("shader: " + GLES20.glGetShaderInfoLog(s));
        return s;
    }

    static int link(String vs, String fs) {
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, shader(GLES20.GL_VERTEX_SHADER, vs));
        GLES20.glAttachShader(p, shader(GLES20.GL_FRAGMENT_SHADER, fs));
        GLES20.glLinkProgram(p);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new RuntimeException("link: " + GLES20.glGetProgramInfoLog(p));
        return p;
    }

    static void initProgram() {
        try {
            prog = link(VS, FS);
            aPos = GLES20.glGetAttribLocation(prog, "aPos"); aNrm = GLES20.glGetAttribLocation(prog, "aNrm"); aUv = GLES20.glGetAttribLocation(prog, "aUv");
            uMvp = GLES20.glGetUniformLocation(prog, "uMvp"); uSun = GLES20.glGetUniformLocation(prog, "uSun");
            uAmb = GLES20.glGetUniformLocation(prog, "uAmb"); uDif = GLES20.glGetUniformLocation(prog, "uDif");
            uCam = GLES20.glGetUniformLocation(prog, "uCam"); uOff = GLES20.glGetUniformLocation(prog, "uOff");
            uTex = GLES20.glGetUniformLocation(prog, "uTex"); uWin = GLES20.glGetUniformLocation(prog, "uWin");
            uWinI = GLES20.glGetUniformLocation(prog, "uWinI"); uAlphaTest = GLES20.glGetUniformLocation(prog, "uAlphaTest");
            uSolid = GLES20.glGetUniformLocation(prog, "uSolid"); uColor = GLES20.glGetUniformLocation(prog, "uColor");
            uLight = GLES20.glGetUniformLocation(prog, "uLight"); uFog = GLES20.glGetUniformLocation(prog, "uFog");
            uFade = GLES20.glGetUniformLocation(prog, "uFade");
            uShadow = GLES20.glGetUniformLocation(prog, "uShadow"); uShadowI = GLES20.glGetUniformLocation(prog, "uShadowI");
            hprog = link(HVS, HFS);
            haPos = GLES20.glGetAttribLocation(hprog, "aPos"); haUv = GLES20.glGetAttribLocation(hprog, "aUv");
            huTex = GLES20.glGetUniformLocation(hprog, "uTex"); huFade = GLES20.glGetUniformLocation(hprog, "uFade");
        } catch (Throwable e) { fail(e); }
    }

    // ------------------------------------------------------------ cena: mapa atual + vizinhos
    static final class Part {
        VoxMap map;
        Bitmap full, ground, upper, win, shadow;
        int tFull, tGround, tUpper, tWin, tShadow;
        int vGround, vWater, vForest, vBuild, vProp;
        boolean uploaded;
    }

    static String sceneKey, loadingKey;
    static ArrayList<Part> scene, loaded;
    static boolean loadedFinal = true;
    static final ExecutorService exec = Executors.newSingleThreadExecutor();

    static boolean ensureScene(final int g, final int m) {
        final String key = g + "_" + m;
        if (key.equals(sceneKey) && scene != null) {
            synchronized (VoxGpu.class) {      // vizinhos completos do mapa novo ficaram prontos
                if (loaded != null && key.equals(loadingKey)) {
                    for (Part p : scene) if (!loaded.contains(p)) freePart(p);
                    scene = loaded; loaded = null; if (loadedFinal) loadingKey = null;
                    for (Part p : scene) upload(p);
                }
            }
            return true;
        }
        if (scene != null) {                     // atravessou a divisa para um mapa vizinho já carregado
            Part nb = null;
            for (Part p : scene) if (p.map.g == g && p.map.m == m) nb = p;
            if (nb != null) {
                float dx = nb.map.ox, dz = nb.map.oz;
                offX -= Math.round(dx * 16f); offY -= Math.round(dz * 16f);
                camX -= dx; camZ -= dz; offKey = key; needCal = false;
                ArrayList<Part> ns = new ArrayList<>();
                ns.add(nb);
                for (Part p : scene) if (p != nb) ns.add(p);
                for (Part p : ns) { p.map.ox -= dx; p.map.oz -= dz; }
                scene = ns; sceneKey = key;
                startLoad(key, g, m, nb);
                return true;
            }
        }
        synchronized (VoxGpu.class) {
            if (loaded != null && key.equals(loadingKey)) {
                if (scene != null) for (Part p : scene) if (!loaded.contains(p)) freePart(p);
                scene = loaded; loaded = null; sceneKey = key; if (loadedFinal) loadingKey = null;
                for (Part p : scene) upload(p);
                return true;
            }
            if (key.equals(loadingKey)) return false;
        }
        startLoad(key, g, m, null);
        return false;
    }

    static void startLoad(final String key, final int g, final int m, final Part reuse) {
        synchronized (VoxGpu.class) {
            if (key.equals(loadingKey)) return;
            loadingKey = key; loaded = null;
        }
        final ArrayList<Part> keep = new ArrayList<>();
        if (scene != null && reuse != null) keep.addAll(scene);
        exec.execute(new Runnable() {
            public void run() {
                ArrayList<Part> list = new ArrayList<>();
                try {
                    AssetManager am = assets();
                    Part main = reuse != null ? reuse : loadPart(am, g, m);
                    if (main != null) {
                        list.add(main);
                        if (reuse == null && main.map.con.length > 0) synchronized (VoxGpu.class) {
                            if (key.equals(loadingKey)) { ArrayList<Part> first = new ArrayList<>(); first.add(main); loaded = first; loadedFinal = false; }
                        }
                        for (int[] c : main.map.con) {
                            if (!available.contains(c[2] + "_" + c[3])) continue;
                            Part p = null;
                            for (Part k : keep) if (k.map.g == c[2] && k.map.m == c[3]) p = k;
                            if (p == null) p = loadPart(am, c[2], c[3]);
                            if (p == null) continue;
                            VoxMap a = main.map, b = p.map;
                            float ox, oz;
                            if (c[0] == 1) { ox = c[1]; oz = a.H; }
                            else if (c[0] == 2) { ox = c[1]; oz = -b.H; }
                            else if (c[0] == 3) { ox = -b.W; oz = c[1]; }
                            else if (c[0] == 4) { ox = a.W; oz = c[1]; }
                            else continue;
                            b.ox = ox; b.oz = oz;
                            list.add(p);
                        }
                    }
                } catch (Throwable e) { error = String.valueOf(e); }
                synchronized (VoxGpu.class) {
                    if (list.isEmpty()) bad.add(key);                 // não insiste num mapa que não abre
                    if (key.equals(loadingKey)) { loaded = list.isEmpty() ? null : list; loadedFinal = true; if (list.isEmpty()) loadingKey = null; }
                }
            }
        });
    }

    static Bitmap bmp(AssetManager am, String path) throws Exception {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inScaled = false;
        o.inPreferredConfig = Bitmap.Config.ARGB_8888;
        o.inPremultiplied = false;
        return BitmapFactory.decodeStream(am.open(path), null, o);
    }

    static Part loadPart(AssetManager am, int g, int m) throws Exception {
        String d = "vox/" + g + "_" + m + "/";
        VoxMap v = VoxMap.parse(VoxMap.readAll(am.open(d + "map.bin")), g, m);
        if (v == null) return null;
        v.build();
        Part p = new Part();
        p.map = v;
        try { p.full = bmp(am, d + "full.png"); } catch (Throwable e) { p.full = null; }
        try { p.ground = bmp(am, d + "ground.png"); } catch (Throwable e) { p.ground = null; }
        if (p.full == null && p.ground == null) throw new RuntimeException("sem desenho " + d);
        if (p.ground == null) p.ground = p.full.copy(Bitmap.Config.ARGB_8888, false);
        if (p.full == null) p.full = p.ground.copy(Bitmap.Config.ARGB_8888, false);   // salas: um desenho só
        p.upper = bmp(am, d + "upper.png"); p.win = bmp(am, d + "win.png");
        try { p.shadow = bmp(am, d + "shadow.png"); } catch (Throwable e) { p.shadow = null; }
        return p;
    }

    static int texture(Bitmap b, boolean linear) {
        int[] t = new int[1];
        GLES20.glGenTextures(1, t, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0]);
        int f = linear ? GLES20.GL_LINEAR : GLES20.GL_NEAREST;
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, f);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, f);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        if (b != null) GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0);
        return t[0];
    }

    static FloatBuffer scratch;

    static int vbo(float[] a, int nVerts) {
        int n = nVerts * 8;
        if (a == null || n <= 0) return 0;
        int[] b = new int[1];
        GLES20.glGenBuffers(1, b, 0);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, b[0]);
        if (scratch == null || scratch.capacity() < n)
            scratch = ByteBuffer.allocateDirect(Math.max(n, 1 << 18) * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        scratch.clear(); scratch.put(a, 0, n); scratch.position(0);
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, n * 4, scratch, GLES20.GL_STATIC_DRAW);
        return b[0];
    }

    static void upload(Part p) {
        if (p.uploaded) return;
        p.tFull = texture(p.full, false); p.tGround = texture(p.ground, false);
        p.tUpper = texture(p.upper, false); p.tWin = texture(p.win, false);
        p.tShadow = p.shadow != null ? texture(p.shadow, true) : 0;
        if (p.shadow != null) p.shadow.recycle();
        VoxMap v = p.map;
        p.vGround = vbo(v.ground, v.nGround); p.vWater = vbo(v.water, v.nWater); p.vForest = vbo(v.forest, v.nForest);
        p.vBuild = vbo(v.build, v.nBuild); p.vProp = vbo(v.prop, v.nProp);
        p.full.recycle(); p.ground.recycle(); p.upper.recycle(); p.win.recycle();
        v.ground = v.water = v.forest = v.build = v.prop = null;
        p.uploaded = true;
    }

    static void freePart(Part p) {
        if (!p.uploaded) return;
        GLES20.glDeleteTextures(5, new int[]{p.tFull, p.tGround, p.tUpper, p.tWin, p.tShadow}, 0);
        GLES20.glDeleteBuffers(5, new int[]{p.vGround, p.vWater, p.vForest, p.vBuild, p.vProp}, 0);
        p.uploaded = false;
    }

    // ------------------------------------------------------------ câmera (mesma calibração do 3D antigo)
    static final float[] SHADOW_I = {0.42f, 0.36f, 0.22f};
    static int lastHx = -1, lastHy = -1, still, offX, offY, uX, uY;
    static String offKey;
    static float camX, camZ;
    static boolean camInit;

    static int lastPx = Integer.MIN_VALUE, lastPy, posStill, phX = 0, phY = 8;
    static boolean needCal;
    static long lastCamNs;

    /**
     * Câmera: segue a rolagem do fundo (BG2HOFS/VOFS), que no jogo dá a volta a cada 256 pixels,
     * e acerta a posição absoluta pela posição do jogador (SaveBlock1.pos).
     * A posição muda no começo do passo e a rolagem só chega lá no fim, então no meio do passo
     * a conta leva em conta quanto falta para a rolagem alinhar.
     */
    static void camera(byte[] io, byte[] pos, String key) {
        int hx = u16(io, 24) & 255, hy = u16(io, 26) & 255;
        int dx = 0, dy = 0;
        long now = System.nanoTime();
        boolean gap = now - lastCamNs > 150000000L;       // ficou sem desenhar (batalha, menu): recomeça a contagem
        lastCamNs = now;
        if (lastHx < 0) { uX = hx; uY = hy; }
        else {
            dx = hx - lastHx; dy = hy - lastHy;
            if (dx > 128) dx -= 256; if (dx < -128) dx += 256;
            if (dy > 128) dy -= 256; if (dy < -128) dy += 256;
            if (Math.abs(dx) > 12 || Math.abs(dy) > 12 || gap) {
                if (gap) needCal = true;
                // o jogo zera/refaz a rolagem ao trocar de tela (porta, menu, batalha): isso não é andar
                phX = (phX + dx) & 15; phY = (phY + dy) & 15;
                dx = 0; dy = 0;
            } else { uX += dx; uY += dy; }
            still = (dx == 0 && dy == 0) ? still + 1 : 0;
        }
        lastHx = hx; lastHy = hy;
        int px = (short) u16(pos, 0), py = (short) u16(pos, 2);
        posStill = (px == lastPx && py == lastPy) ? posStill + 1 : 0;
        lastPx = px; lastPy = py;

        boolean changed = !key.equals(offKey);
        if (changed) { needCal = true; offKey = key; }
        if (still >= 40 && posStill >= 40) { phX = hx & 15; phY = hy & 15; }   // parado há tempo: esta é a rolagem alinhada
        int remX = (hx - phX) & 15, remY = (hy - phY) & 15;
        boolean aligned = remX == 0 && remY == 0;
        boolean ok = false;
        int ax = uX, ay = uY;                        // rolagem (acumulada) que corresponde à posição lida
        if (aligned) ok = posStill >= 4 && still >= 4;      // parado de verdade
        else {
            ok = true;
            if (remX != 0) { if (dx > 0) ax = uX + (16 - remX); else if (dx < 0) ax = uX - remX; else ok = false; }
            if (remY != 0) { if (dy > 0) ay = uY + (16 - remY); else if (dy < 0) ay = uY - remY; else ok = false; }
        }
        boolean standing = aligned && posStill >= 20 && still >= 8;
        if (needCal || standing) {
            if (ok) {
                int nx = px * 16 - ax, ny = py * 16 - (ay - 8);
                if (nx != offX || ny != offY || changed) { offX = nx; offY = ny; camInit = false; logCal(key, px, py, hx, hy, "certa"); }
                needCal = false;
            } else if (changed) {                     // ainda não dá para ter certeza: vale a conta simples por poucos quadros
                offX = px * 16 - uX; offY = py * 16 - (uY - 8); camInit = false; logCal(key, px, py, hx, hy, "provisoria");
            }
        }
        float cx = (offX + uX + 8) / 16f, cz = (uY - 8 + offY + 16) / 16f;
        if (!camInit) { camX = cx; camZ = cz; camInit = true; }
        else { camX += (cx - camX) * 0.6f; camZ += (cz - camZ) * 0.6f; }
        sprCx = offX + uX + 8; sprCy = uY - 8 + offY + 16;
    }

    static void logCal(String key, int px, int py, int hx, int hy, String t) {
        try { android.util.Log.i("VoxGpu", "calibra " + t + " " + key + " px=" + px + " py=" + py + " hx=" + hx + " hy=" + hy + " off=" + offX + "," + offY); } catch (Throwable e) { }
    }

    static int calX = Integer.MIN_VALUE, calY;
    static int sprCx, sprCy;   // centro do jogador em pixels do mapa (pés)

    // ------------------------------------------------------------ figuras do OAM e caixa de texto (BG0)
    static final int[][] SIZES = {{8, 8, 16, 16, 32, 32, 64, 64}, {16, 8, 32, 8, 32, 16, 64, 32}, {8, 16, 8, 32, 16, 32, 32, 64}};
    static final int AW = 512, AH = 256;
    static int[] atlas = new int[AW * AH];
    static Bitmap atlasBmp, hudBmp;
    static int tAtlas, tHud;
    static int[] hud = new int[240 * 160];
    static float[] spr = new float[8 * 6 * 128];
    static int sprN;
    static final float[] feet = new float[4 * 128];   // x, z, y do chão, meia largura

    static int c555(byte[] pal, int off) {
        int v = u16(pal, off);
        int r = (v & 31) << 3, g = ((v >> 5) & 31) << 3, b = ((v >> 10) & 31) << 3;
        return 0xFF000000 | (r | r >> 5) << 16 | (g | g >> 5) << 8 | (b | b >> 5);
    }

    static void sprV(int k, float x, float y, float z, float u, float v) {
        spr[k] = x; spr[k + 1] = y; spr[k + 2] = z; spr[k + 3] = 0; spr[k + 4] = 0.6f; spr[k + 5] = 0.8f; spr[k + 6] = u; spr[k + 7] = v;
    }

    static void sprites(byte[] oam, byte[] vram, byte[] pal, VoxMap base) {
        sprN = 0;
        java.util.Arrays.fill(atlas, 0);
        int ax = 0, ay = 0, rowH = 0;
        for (int i = 127; i >= 0; i--) {      // de trás para frente: o OAM 0 fica por cima
            int a0 = u16(oam, i * 8), a1 = u16(oam, i * 8 + 2), a2 = u16(oam, i * 8 + 4);
            int om = (a0 >> 8) & 3;
            if (om != 0) continue;                       // escondido ou afim
            if (((a0 >> 10) & 3) == 2) continue;         // janela de objeto
            if ((a0 & 0x2000) != 0) continue;            // 8bpp: não é gente do mapa
            int shape = (a0 >> 14) & 3, size = (a1 >> 14) & 3;
            if (shape == 3) continue;
            int w = SIZES[shape][size * 2], h = SIZES[shape][size * 2 + 1];
            if (h <= 8 || w > 32 || h > 64) continue;    // sombra e coisas pequenas demais
            int sy = a0 & 255, sx = a1 & 511;
            if (sy >= 160) sy -= 256;
            if (sx >= 240) sx -= 512;
            if (sx + w <= 0 || sx >= 240 || sy + h <= 0 || sy >= 160) continue;
            if (((a2 >> 10) & 3) == 0) continue;         // prioridade 0: interface
            if (ax + w > AW) { ax = 0; ay += rowH; rowH = 0; }
            if (ay + h > AH) break;
            int tile = a2 & 1023, bank = a2 >> 12;
            boolean hf = (a1 & 0x1000) != 0, vf = (a1 & 0x2000) != 0;
            int tw = w / 8;
            boolean any = false;
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                int t = tile + (y >> 3) * tw + (x >> 3);
                int off = 0x10000 + (t & 1023) * 32 + (y & 7) * 4 + ((x & 7) >> 1);
                if (off >= vram.length) continue;
                int b = vram[off] & 255;
                int ci = (x & 1) == 0 ? b & 15 : b >> 4;
                if (ci == 0) continue;
                int dx = hf ? w - 1 - x : x, dy = vf ? h - 1 - y : y;
                atlas[(ay + dy) * AW + ax + dx] = c555(pal, 0x200 + bank * 32 + ci * 2);
                any = true;
            }
            if (!any) continue;
            if (w == 16 && h == 16) {
                int tot = 0, green = 0;
                for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                    int c = atlas[(ay + y) * AW + ax + x];
                    if (c == 0) continue;
                    tot++;
                    int r = (c >> 16) & 255, gg = (c >> 8) & 255, b = c & 255;
                    if (gg > r + r / 4 && b >= r) green++;
                }
                if (tot > 0 && green * 10 >= tot * 7) {             // efeito de capim/ondinha: some
                    for (int y = 0; y < 16; y++) java.util.Arrays.fill(atlas, (ay + y) * AW + ax, (ay + y) * AW + ax + 16, 0);
                    continue;
                }
            }
            // posição no mundo: pés do jogador = (sprCx, sprCy); o jogador fica em (120, 88) na tela
            float wx = (sprCx + (sx + w / 2f - 120f)) / 16f;
            float wz = (sprCy + (sy + h - 88f)) / 16f - 0.3f;
            float gy = base.hAt(wx, wz - 0.2f);
            float hw = w / 32f, ht = h / 16f;
            float u0 = ax / (float) AW, u1 = (ax + w) / (float) AW, v0 = ay / (float) AH, v1 = (ay + h) / (float) AH;
            feet[sprN * 4] = wx; feet[sprN * 4 + 1] = wz; feet[sprN * 4 + 2] = gy; feet[sprN * 4 + 3] = hw;
            int k = sprN * 48;
            sprV(k, wx - hw, gy, wz, u0, v1); sprV(k + 8, wx + hw, gy, wz, u1, v1); sprV(k + 16, wx + hw, gy + ht, wz, u1, v0);
            sprV(k + 24, wx - hw, gy, wz, u0, v1); sprV(k + 32, wx + hw, gy + ht, wz, u1, v0); sprV(k + 40, wx - hw, gy + ht, wz, u0, v0);
            sprN++;
            ax += w; rowH = Math.max(rowH, h);
        }
    }

    static int tFollow;
    static Bitmap followBmp;
    static FloatBuffer folBuf;
    static final float[] folV = new float[48];

    static void drawFollower(float x, float y, float z) {
        if (tFollow == 0) tFollow = texture(null, false);
        tex(0, tFollow);
        if (SkinFollow.sheetDirty || followBmp == null) {
            if (followBmp == null) followBmp = Bitmap.createBitmap(192, 32, Bitmap.Config.ARGB_8888);
            followBmp.setPixels(SkinFollow.sheetPx, 0, 192, 0, 0, 192, 32);
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, followBmp, 0);
            SkinFollow.sheetDirty = false;
        }
        float u0 = SkinFollow.frame * 32f / 192f, u1 = (SkinFollow.frame + 1) * 32f / 192f;
        if (SkinFollow.flip) { float t = u0; u0 = u1; u1 = t; }
        float hw = 1.0f, ht = 2.0f;
        float[][] vv = {{x - hw, y, z, u0, 1}, {x + hw, y, z, u1, 1}, {x + hw, y + ht, z, u1, 0},
                {x - hw, y, z, u0, 1}, {x + hw, y + ht, z, u1, 0}, {x - hw, y + ht, z, u0, 0}};
        int k = 0;
        for (float[] q : vv) { folV[k++] = q[0]; folV[k++] = q[1]; folV[k++] = q[2]; folV[k++] = 0; folV[k++] = 0.6f; folV[k++] = 0.8f; folV[k++] = q[3]; folV[k++] = q[4]; }
        if (folBuf == null) folBuf = ByteBuffer.allocateDirect(48 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        folBuf.clear(); folBuf.put(folV); folBuf.position(0);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 32, folBuf);
        folBuf.position(3); GLES20.glVertexAttribPointer(aNrm, 3, GLES20.GL_FLOAT, false, 32, folBuf);
        folBuf.position(6); GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, 32, folBuf);
        GLES20.glUniform3f(uOff, 0f, 0f, 0f);
        GLES20.glUniform1f(uAlphaTest, 0.5f);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6);
        GLES20.glUniform1f(uAlphaTest, 0f);
    }

    static boolean bg0(byte[] io, byte[] vram, byte[] pal) {
        int disp = u16(io, 0);
        if ((disp & 0x100) == 0) { java.util.Arrays.fill(hud, 0); return false; }
        int cnt = u16(io, 8);
        int cb = ((cnt >> 2) & 3) * 0x4000, sb = ((cnt >> 8) & 31) * 0x800;
        int hofs = u16(io, 0x10) & 511, vofs = u16(io, 0x12) & 511;   // a placa com o nome do lugar desce rolando o BG0
        boolean any = false;
        for (int y = 0; y < 160; y++) {
            int my = (y + vofs) & 255;
            for (int x = 0; x < 240; x++) {
                int mx = (x + hofs) & 255;
                int e = u16(vram, sb + ((my >> 3) * 32 + (mx >> 3)) * 2);
                int t = e & 1023;
                int px = mx & 7, py = my & 7;
                if ((e & 0x400) != 0) px = 7 - px;
                if ((e & 0x800) != 0) py = 7 - py;
                int off = cb + t * 32 + py * 4 + (px >> 1);
                int c = 0;
                if (off < 0x10000) {
                    int b = vram[off] & 255;
                    int ci = (px & 1) == 0 ? b & 15 : b >> 4;
                    if (ci != 0) { c = c555(pal, (e >> 12) * 32 + ci * 2); any = true; }
                }
                hud[y * 240 + x] = c;
            }
        }
        return any;
    }

    /**
     * Figuras de interface (prioridade 0: o retrato de quem fala, ícones de janela): ficam por cima das janelas,
     * no mesmo lugar da tela 2D. As figuras do mapa (prioridade 1 a 3) viram bonecos em pé no cenário.
     */
    static boolean hudObj(byte[] oam, byte[] vram, byte[] pal) {
        boolean any = false;
        for (int i = 127; i >= 0; i--) {
            int a0 = u16(oam, i * 8), a1 = u16(oam, i * 8 + 2), a2 = u16(oam, i * 8 + 4);
            if (((a0 >> 8) & 3) != 0) continue;            // escondida ou com giro
            if (((a0 >> 10) & 3) != 0) continue;           // transparente/janela de objeto
            if ((a0 & 0x2000) != 0) continue;              // 8bpp
            if (((a2 >> 10) & 3) != 0) continue;           // só prioridade 0
            int shape = (a0 >> 14) & 3, size = (a1 >> 14) & 3;
            if (shape == 3) continue;
            int w = SIZES[shape][size * 2], h = SIZES[shape][size * 2 + 1];
            int sy = a0 & 255, sx = a1 & 511;
            if (sy >= 160) sy -= 256;
            if (sx >= 240) sx -= 512;
            if (sx + w <= 0 || sx >= 240 || sy + h <= 0 || sy >= 160) continue;
            int tile = a2 & 1023, bank = a2 >> 12, tw = w / 8;
            boolean hf = (a1 & 0x1000) != 0, vf = (a1 & 0x2000) != 0;
            for (int y = 0; y < h; y++) {
                int Y = sy + (vf ? h - 1 - y : y);
                if (Y < 0 || Y >= 160) continue;
                for (int x = 0; x < w; x++) {
                    int X = sx + (hf ? w - 1 - x : x);
                    if (X < 0 || X >= 240) continue;
                    int t = tile + (y >> 3) * tw + (x >> 3);
                    int off = 0x10000 + (t & 1023) * 32 + (y & 7) * 4 + ((x & 7) >> 1);
                    if (off >= vram.length) continue;
                    int b = vram[off] & 255;
                    int ci = (x & 1) == 0 ? b & 15 : b >> 4;
                    if (ci == 0) continue;
                    hud[Y * 240 + X] = c555(pal, 0x200 + bank * 32 + ci * 2);
                    any = true;
                }
            }
        }
        return any;
    }


    // ------------------------------------------------------------ efeitos: sombra redonda, luz dos postes, vaga-lumes
    static int tBlob, tGlow;
    static float[] fx = new float[8 * 6 * 256];
    static int fxN;
    static FloatBuffer fxb;

    static int radial(int r, int g, int b, float pow) {
        int n = 32;
        int[] px = new int[n * n];
        for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
            float dx = (x + 0.5f) / n * 2 - 1, dy = (y + 0.5f) / n * 2 - 1;
            float d = (float) Math.sqrt(dx * dx + dy * dy);
            float a = (float) Math.pow(Math.max(0f, 1f - d), pow);
            px[y * n + x] = ((int) (a * 255) << 24) | (r << 16) | (g << 8) | b;
        }
        Bitmap bm = Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888);
        int t = texture(bm, true);
        bm.recycle();
        return t;
    }

    static void fxV(int k, float x, float y, float z, float u, float v) {
        fx[k] = x; fx[k + 1] = y; fx[k + 2] = z; fx[k + 3] = 0; fx[k + 4] = 1; fx[k + 5] = 0; fx[k + 6] = u; fx[k + 7] = v;
    }

    static void fxQuad(float x0, float y0, float z0, float x1, float y1, float z1, float x2, float y2, float z2, float x3, float y3, float z3) {
        if (fxN >= 256) return;
        int k = fxN * 48;
        fxV(k, x0, y0, z0, 0, 1); fxV(k + 8, x1, y1, z1, 1, 1); fxV(k + 16, x2, y2, z2, 1, 0);
        fxV(k + 24, x0, y0, z0, 0, 1); fxV(k + 32, x2, y2, z2, 1, 0); fxV(k + 40, x3, y3, z3, 0, 0);
        fxN++;
    }

    static void fxDraw(int tex) {
        if (fxN == 0) return;
        if (fxb == null) fxb = ByteBuffer.allocateDirect(fx.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        fxb.clear(); fxb.put(fx, 0, fxN * 48); fxb.position(0);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        tex(0, tex);
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 32, fxb);
        fxb.position(3); GLES20.glVertexAttribPointer(aNrm, 3, GLES20.GL_FLOAT, false, 32, fxb);
        fxb.position(6); GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, 32, fxb);
        GLES20.glUniform3f(uOff, 0f, 0f, 0f);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, fxN * 6);
        fxN = 0;
    }

    static void blobs(int tod, int count) {
        if (tBlob == 0) { tBlob = radial(0, 0, 0, 1.2f); tGlow = radial(255, 206, 120, 2.0f); }
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glDepthMask(false);
        // sombra redonda embaixo de cada figura
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glUniform1f(uAlphaTest, 0f);
        for (int i = 0; i < count; i++) {
            float x = feet[i * 4], z = feet[i * 4 + 1] + 0.05f, y = feet[i * 4 + 2] + 0.02f, hw = Math.min(0.55f, feet[i * 4 + 3] * 0.95f);
            fxQuad(x - hw, y, z + 0.26f, x + hw, y, z + 0.26f, x + hw, y, z - 0.26f, x - hw, y, z - 0.26f);
        }
        GLES20.glUniform1f(uAmb, tod == 2 ? 0.55f : 0.45f); GLES20.glUniform1f(uDif, 0f);
        fxDraw(tBlob);
        GLES20.glDepthMask(true);
        GLES20.glDisable(GLES20.GL_BLEND);
    }

    static float fxDim = 1f;

    static void effects(int tod, float time, float camXw, float camZw, VoxMap base) {
        if (tBlob == 0) { tBlob = radial(0, 0, 0, 1.2f); tGlow = radial(255, 206, 120, 2.0f); }
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glDepthMask(false);
        // luz dos postes e vaga-lumes (aditivo, sem iluminação)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE);
        GLES20.glUniform1f(uAmb, 1f); GLES20.glUniform1f(uDif, 0f);
        GLES20.glUniform3f(uLight, fxDim, fxDim, fxDim);
        GLES20.glUniform4f(uFade, 0f, 0f, 0f, 0f);
        if (tod >= 1) {
            float gs = tod == 2 ? 1.3f : 0.8f;
            for (Part p : scene) for (float[] l : p.map.lamps) {
                float lx = l[0] + p.map.ox, lz = l[1] + p.map.oz;
                if (Math.abs(lx - camXw) > 22 || Math.abs(lz - camZw) > 22) continue;
                float ly = p.map.hAt(l[0], l[1]) + 1.75f;
                fxQuad(lx - gs, ly - gs, lz + 0.6f, lx + gs, ly - gs, lz + 0.6f, lx + gs, ly + gs, lz + 0.6f, lx - gs, ly + gs, lz + 0.6f);
                // poça de luz no chão
                float gy = ly - 1.73f, r = gs * 1.6f;
                fxQuad(lx - r, gy, lz + r, lx + r, gy, lz + r, lx + r, gy, lz - r, lx - r, gy, lz - r);
            }
        }
        if (tod == 2) {
            int c0x = (int) Math.floor(camXw / 3f), c0z = (int) Math.floor(camZw / 3f);
            for (int gz = c0z - 3; gz <= c0z + 3; gz++) for (int gx = c0x - 4; gx <= c0x + 4; gx++) {
                int hsh = gx * 73856093 ^ gz * 19349663;
                hsh ^= hsh >>> 13; hsh *= 0x5bd1e995; hsh ^= hsh >>> 15;
                if ((hsh & 1) != 0) continue;                       // metade das quadras, sempre as mesmas
                float bx = gx * 3 + ((hsh >>> 4) & 3) * 0.75f, bz = gz * 3 + ((hsh >>> 8) & 3) * 0.75f;
                if (bx < 0 || bz < 0 || bx >= base.W || bz >= base.H) continue;
                int c = base.cls[(int) bz * base.W + (int) bx];
                if (c == 2 || c == 4 || c == 6) continue;
                float ph = ((hsh >>> 12) & 255) * 0.0246f;
                float x = bx + 0.5f + 0.6f * (float) Math.sin(time * 0.6f + ph);
                float z = bz + 0.5f + 0.6f * (float) Math.cos(time * 0.5f + ph * 1.7f);
                float y = base.hAt(x, z) + 0.6f + 0.35f * (float) Math.sin(time * 1.1f + ph * 2.3f);
                float blink = 0.5f + 0.5f * (float) Math.sin(time * 2.7f + ph * 3.1f);
                float r = 0.09f + 0.08f * blink;
                fxQuad(x - r, y - r, z, x + r, y - r, z, x + r, y + r, z, x - r, y + r, z);
            }
        }
        fxDraw(tGlow);
        GLES20.glDepthMask(true);
        GLES20.glDisable(GLES20.GL_BLEND);
    }

    // ------------------------------------------------------------ desenho
    static int fbo, fboTex, fboDepth, fbW, fbH;
    static Bitmap out;
    static ByteBuffer read;
    static final float[] proj = new float[16], view = new float[16], mvp = new float[16];
    static FloatBuffer dyn, hudQ;

    static void ensureFbo(int w, int h) {
        if (fbo != 0 && w == fbW && h == fbH) return;
        if (fbo != 0) {
            GLES20.glDeleteFramebuffers(1, new int[]{fbo}, 0);
            GLES20.glDeleteRenderbuffers(2, new int[]{fboTex, fboDepth}, 0);
        }
        int[] t = new int[2];
        GLES20.glGenFramebuffers(1, t, 0); fbo = t[0];
        GLES20.glGenRenderbuffers(2, t, 0); fboTex = t[0]; fboDepth = t[1];
        GLES20.glBindRenderbuffer(GLES20.GL_RENDERBUFFER, fboTex);
        GLES20.glRenderbufferStorage(GLES20.GL_RENDERBUFFER, GLES20.GL_RGB565, w, h);
        GLES20.glBindRenderbuffer(GLES20.GL_RENDERBUFFER, fboDepth);
        GLES20.glRenderbufferStorage(GLES20.GL_RENDERBUFFER, GLES20.GL_DEPTH_COMPONENT16, w, h);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo);
        GLES20.glFramebufferRenderbuffer(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_RENDERBUFFER, fboTex);
        GLES20.glFramebufferRenderbuffer(GLES20.GL_FRAMEBUFFER, GLES20.GL_DEPTH_ATTACHMENT, GLES20.GL_RENDERBUFFER, fboDepth);
        if (GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) != GLES20.GL_FRAMEBUFFER_COMPLETE)
            throw new RuntimeException("fbo incompleto");
        fbW = w; fbH = h;
        out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        read = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder());
    }

    static void bindMesh(int vb) {
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vb);
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 32, 0);
        GLES20.glVertexAttribPointer(aNrm, 3, GLES20.GL_FLOAT, false, 32, 12);
        GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, 32, 24);
    }

    static void tex(int unit, int t) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t);
    }

    // paleta do jogo: gPlttBufferFaded (copiada para a tela a cada quadro) e, logo antes, a sem escurecer
    static int plttAddr = 0x020384EC;
    static int plttState, plttTries, plttUnf;
    static final byte[] plttF = new byte[1024], plttU = new byte[416];
    static byte[] ewram;
    static float pFa, pFr, lastRatio = 1f, baseRatio = 1f;
    static int ratioStill;

    static void palFade(byte[] pal) {
        pFa = 0f; pFr = 0f;
        try {
            if (plttState == 0 && (plttTries++ % 30) == 0) {   // acha/confere o endereço: tem de bater com a paleta da tela
                int nz = 0;
                for (int i = 0; i < 1024; i++) if (pal[i] != 0) nz++;
                if (nz > 96) {
                    int got = Core.INSTANCE.readMem(plttAddr, plttF), eq = 0;
                    for (int i = 0; i < 1024; i++) if (plttF[i] == pal[i]) eq++;
                    if (got >= 1024 && eq >= 1000) { plttState = 1; why("paleta conferida em " + Integer.toHexString(plttAddr)); }
                    else {
                        why("paleta nao bate no endereco fixo: lidos=" + got + " iguais=" + eq + " tentativas=" + plttTries);
                        if (ewram == null) ewram = new byte[0x40000];
                        int n = Core.INSTANCE.readMem(0x2000000, ewram);
                        int found = -1;
                        for (int o = 0x400; o + 1024 <= n && found < 0; o += 4) {
                            int k = 0;
                            while (k < 1024 && ewram[o + k] == pal[k]) k++;
                            if (k >= 1024) found = o;
                            else if (k > 200) {                  // quase: aceita se bater 1000 de 1024
                                int e2 = 0;
                                for (int i = 0; i < 1024; i++) if (ewram[o + i] == pal[i]) e2++;
                                if (e2 >= 1000) found = o;
                            }
                        }
                        if (found >= 0) { plttAddr = 0x2000000 + found; plttState = 1; why("paleta achada em " + Integer.toHexString(plttAddr)); }
                        else if (plttTries > 9000) plttState = -1;
                    }
                }
            }
            if (plttState != 1) return;
            if (plttUnf == 0 && (plttTries++ % 20) == 0) {        // a paleta sem escurecer fica logo antes ou logo depois
                int[] cand = {plttAddr - 0x400, plttAddr + 0x400};
                for (int c : cand) {
                    if (Core.INSTANCE.readMem(c, plttF) < 1024) continue;
                    int eq = 0, nz = 0;
                    for (int i = 0; i < 1024; i++) { if (plttF[i] == pal[i]) eq++; if (plttF[i] != 0) nz++; }
                    if (nz > 96 && eq >= 960) { plttUnf = c; why("paleta original em " + Integer.toHexString(c)); break; }
                }
            }
            if (plttUnf == 0) return;
            if (Core.INSTANCE.readMem(plttUnf, plttU) < plttU.length) return;
            int su = 0, sh = 0, n = 208;         // paletas 0 a 12 do fundo (as do mapa)
            for (int i = 0; i < n; i++) {
                int u = u16(plttU, i * 2), h = u16(pal, i * 2);
                su += (u & 31) + ((u >> 5) & 31) + ((u >> 10) & 31);
                sh += (h & 31) + ((h >> 5) & 31) + ((h >> 10) & 31);
            }
            if (su < 300) return;
            float ratio = sh / (float) su;
            // "normal" do lugar: o clima (sombra, chuva) deixa a paleta um pouco mais escura o tempo todo;
            // só conta como escurecer o que foge desse normal. O normal é o valor que fica parado.
            if (Math.abs(ratio - lastRatio) < 0.004f) ratioStill++; else ratioStill = 0;
            lastRatio = ratio;
            if (ratioStill >= 24 && ratio > 0.45f && ratio < 1.25f) baseRatio += (ratio - baseRatio) * 0.2f;
            float rel = ratio / baseRatio;
            float max = n * 93f / (su * baseRatio);          // quanto seria tudo branco
            if (rel < 1f) { pFa = 1f - rel; pFr = 0f; }
            else if (rel > 1f && max > 1.02f) { pFa = (rel - 1f) / (max - 1f); pFr = 1f; }
            if (pFa < 0.06f) pFa = 0f;
            if (pFa > 1f) pFa = 1f;
        } catch (Throwable e) { pFa = 0f; }
    }

    static final float[][] T_SKY = {{0.56f, 0.82f, 0.96f}, {0.96f, 0.64f, 0.36f}, {0.05f, 0.10f, 0.25f}};
    static final float[][] T_LIGHT = {{1f, 1f, 1f}, {1f, 0.82f, 0.62f}, {0.62f, 0.72f, 1f}};
    static final float[] T_AMB = {0.62f, 0.52f, 0.40f}, T_DIF = {0.55f, 0.48f, 0.22f}, T_WIN = {0f, 0.35f, 1.0f}, T_BLACK = {0f, 0f, 0f};
    static final float[][] T_SUN = {{-0.38f, 0.84f, 0.5f}, {-0.85f, 0.42f, 0.33f}, {0.35f, 0.88f, 0.3f}};

    static void render(int w, int h) throws Exception {
        ensureFbo(w, h);
        byte[] io = (byte[]) fIo.get(null), oam = (byte[]) fOam.get(null), pal = (byte[]) fPal.get(null);
        byte[] vram = (byte[]) fVram.get(null), pos = (byte[]) fPos.get(null);
        Part mainP = scene.get(0);
        VoxMap base = mainP.map;
        camera(io, pos, sceneKey);

        // hora do dia (relógio do aparelho)
        int hr = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        int tod = (hr >= 20 || hr < 5) ? 2 : (hr >= 17 ? 1 : 0);
        boolean indoor = base.indoor;
        if (indoor) tod = 0;                                     // dentro de casa a luz não muda com a hora
        float[][] SKY = T_SKY, LIGHT = T_LIGHT, SUN = T_SUN;
        float[] amb = T_AMB, dif = T_DIF, winI = T_WIN;

        // escurecer/clarear da troca de tela (BLDCNT/BLDY)
        int bld = u16(io, 0x50), by = Math.min(16, u16(io, 0x54) & 31);
        int eff = (bld >> 6) & 3;
        float fa = (eff == 2 || eff == 3) ? by / 16f : 0f;
        float fr = eff == 2 ? 1f : 0f;
        // O jogo escurece a tela nas portas e menus mexendo na paleta (as figuras já vêm escuras);
        // o cenário 3D acompanha, senão ficava claro com as figuras pretas por cima.
        palFade(pal);
        float sfa = fa, sfr = fr;
        if (pFa > sfa) { sfa = pFa; sfr = pFr; }
        fxDim = 1f - sfa;

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo);
        GLES20.glViewport(0, 0, w, h);
        float[] sk = indoor ? T_BLACK : SKY[tod];
        GLES20.glClearColor(sk[0] * (1 - sfa) + sfr * sfa, sk[1] * (1 - sfa) + sfr * sfa, sk[2] * (1 - sfa) + sfr * sfa, 1f);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_CULL_FACE);

        float tx = camX, tz = camZ - 0.5f, ty = base.hAt(tx, tz) + 0.6f;
        loadPrefs();
        float pitch = CAM_PITCH[camPreset], dist = CAM_DIST[camPreset];
        if (indoor) dist *= 0.8f;
        float ex = tx, ey = ty + dist * (float) Math.sin(pitch), ez = tz + dist * (float) Math.cos(pitch);
        Matrix.perspectiveM(proj, 0, 32f, w / (float) h, 0.5f, 140f);
        Matrix.scaleM(proj, 0, 1f, -1f, 1f);            // glReadPixels lê de baixo para cima: desenha de ponta-cabeça
        Matrix.setLookAtM(view, 0, ex, ey, ez, tx, ty, tz, 0f, 1f, 0f);
        Matrix.multiplyMM(mvp, 0, proj, 0, view, 0);

        GLES20.glUseProgram(prog);
        GLES20.glUniformMatrix4fv(uMvp, 1, false, mvp, 0);
        float[] s = SUN[tod];
        float sl = (float) Math.sqrt(s[0] * s[0] + s[1] * s[1] + s[2] * s[2]);
        GLES20.glUniform3f(uSun, s[0] / sl, s[1] / sl, s[2] / sl);
        GLES20.glUniform1f(uAmb, amb[tod]); GLES20.glUniform1f(uDif, dif[tod]);
        GLES20.glUniform3f(uCam, ex, ey, ez);
        GLES20.glUniform3f(uLight, LIGHT[tod][0], LIGHT[tod][1], LIGHT[tod][2]);
        GLES20.glUniform3f(uFog, sk[0], sk[1], sk[2]);
        GLES20.glUniform4f(uFade, sfr, sfr, sfr, sfa);
        GLES20.glUniform1i(uTex, 0); GLES20.glUniform1i(uWin, 1); GLES20.glUniform1i(uShadow, 2); GLES20.glUniform1f(uShadowI, 0f);
        GLES20.glEnableVertexAttribArray(aPos); GLES20.glEnableVertexAttribArray(aNrm); GLES20.glEnableVertexAttribArray(aUv);

        for (Part p : scene) {
            VoxMap v = p.map;
            GLES20.glUniform3f(uOff, v.ox, 0f, v.oz);
            GLES20.glUniform1f(uSolid, 0f); GLES20.glUniform1f(uWinI, 0f); GLES20.glUniform1f(uAlphaTest, 0.0f);
            if (p.vGround != 0) {
                tex(0, p.tGround);
                if (p.tShadow != 0 && !indoor) { tex(2, p.tShadow); GLES20.glUniform1f(uShadowI, SHADOW_I[tod]); }
                bindMesh(p.vGround); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, v.nGround);
                GLES20.glUniform1f(uShadowI, 0f);
            }
            if (p.vForest != 0) { tex(0, p.tFull); bindMesh(p.vForest); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, v.nForest); }
            if (p.vBuild != 0) {
                tex(0, p.tFull); tex(1, p.tWin); GLES20.glUniform1f(uWinI, winI[tod]);
                bindMesh(p.vBuild); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, v.nBuild);
                GLES20.glUniform1f(uWinI, 0f);
            }
            if (p.vProp != 0) {
                tex(0, p.tUpper); GLES20.glUniform1f(uAlphaTest, 0.5f);
                bindMesh(p.vProp); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, v.nProp);
                GLES20.glUniform1f(uAlphaTest, 0f);
            }
        }

        // figuras (jogador, pessoas) em pé; a paleta delas já vem escurecida pelo jogo
        GLES20.glUniform4f(uFade, fr, fr, fr, fa);
        sprites(oam, vram, pal, base);
        // Pokémon que segue: um quadrado atrás do jogador, no mesmo caminho
        SkinFollow.tick(sprCx, sprCy);
        boolean fol = false;
        float folX = 0, folZ = 0, folY = 0;
        try {
            SkinFollow.update(sceneKey, sprCx, sprCy, base);
            fol = SkinFollow.visible && sprN > 0 && sprN < 128;
        } catch (Throwable e) { fol = false; }
        if (fol) {
            folX = SkinFollow.fx / 16f; folZ = SkinFollow.fz / 16f - 0.3f; folY = base.hAt(folX, folZ - 0.2f);
            feet[sprN * 4] = folX; feet[sprN * 4 + 1] = folZ; feet[sprN * 4 + 2] = folY; feet[sprN * 4 + 3] = 0.62f;
        }
        blobs(tod, sprN + (fol ? 1 : 0));
        GLES20.glUniform1f(uAmb, amb[tod]); GLES20.glUniform1f(uDif, dif[tod]);
        if (sprN > 0) {
            if (atlasBmp == null) { atlasBmp = Bitmap.createBitmap(AW, AH, Bitmap.Config.ARGB_8888); tAtlas = texture(null, false);
                tex(0, tAtlas); GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, atlasBmp, 0); }
            atlasBmp.setPixels(atlas, 0, AW, 0, 0, AW, AH);
            tex(0, tAtlas);
            GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, atlasBmp);
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
            if (dyn == null) dyn = ByteBuffer.allocateDirect(spr.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
            dyn.clear(); dyn.put(spr, 0, sprN * 48); dyn.position(0);
            GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 32, dyn);
            dyn.position(3); GLES20.glVertexAttribPointer(aNrm, 3, GLES20.GL_FLOAT, false, 32, dyn);
            dyn.position(6); GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, 32, dyn);
            GLES20.glUniform3f(uOff, 0f, 0f, 0f);
            GLES20.glUniform1f(uAlphaTest, 0.5f);
            // Entre si, as figuras seguem a ordem do próprio jogo (quem o jogo desenha por cima fica por cima:
            // o jogador sentado no Pokémon do Surf, por exemplo). Por isso a cor é desenhada sem gravar
            // profundidade; depois a profundidade é gravada à parte, para a água e as luzes respeitarem as figuras.
            GLES20.glDepthMask(false);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, sprN * 6);
            GLES20.glDepthMask(true);
            GLES20.glColorMask(false, false, false, false);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, sprN * 6);
            GLES20.glColorMask(true, true, true, true);
            GLES20.glUniform1f(uAlphaTest, 0f);
        }
        if (fol) drawFollower(folX, folY, folZ);

        // efeitos (sombras redondas, postes acesos, vaga-lumes); restaura a luz depois
        if (!indoor) effects(tod, (System.nanoTime() % 1000000000000L) / 1e9f, tx, tz, base);
        GLES20.glUniform1f(uAmb, amb[tod]); GLES20.glUniform1f(uDif, dif[tod]);
        GLES20.glUniform3f(uLight, LIGHT[tod][0], LIGHT[tod][1], LIGHT[tod][2]);
        GLES20.glUniform4f(uFade, sfr, sfr, sfr, sfa);

        // água por cima, transparente
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glDepthMask(false);
        GLES20.glUniform1f(uSolid, 1f);
        GLES20.glUniform4f(uColor, 0.37f, 0.72f, 1f, 0.32f);
        for (Part p : scene) if (p.vWater != 0) {
            GLES20.glUniform3f(uOff, p.map.ox, 0f, p.map.oz);
            bindMesh(p.vWater); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, p.map.nWater);
        }
        GLES20.glUniform1f(uSolid, 0f);
        GLES20.glDepthMask(true);
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glDisableVertexAttribArray(aPos); GLES20.glDisableVertexAttribArray(aNrm); GLES20.glDisableVertexAttribArray(aUv);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);

        // caixa de texto e menus do jogo (BG0) por cima de tudo
        boolean hudA = bg0(io, vram, pal), hudB = hudObj(oam, vram, pal);
        if (hudA || hudB) {
            if (hudBmp == null) { hudBmp = Bitmap.createBitmap(240, 160, Bitmap.Config.ARGB_8888); tHud = texture(null, false);
                tex(0, tHud); GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, hudBmp, 0); }
            hudBmp.setPixels(hud, 0, 240, 0, 0, 240, 160);
            tex(0, tHud);
            GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, hudBmp);
            GLES20.glDisable(GLES20.GL_DEPTH_TEST);
            GLES20.glUseProgram(hprog);
            GLES20.glUniform1i(huTex, 0);
            GLES20.glUniform4f(huFade, fr, fr, fr, fa);
            // tela inteira; y invertido porque a leitura é de baixo para cima
            if (hudQ == null) {
                float[] q = {-1, -1, 0, 0, 1, -1, 1, 0, 1, 1, 1, 1, -1, -1, 0, 0, 1, 1, 1, 1, -1, 1, 0, 1};
                hudQ = ByteBuffer.allocateDirect(q.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
                hudQ.put(q);
            }
            FloatBuffer qb = hudQ;
            qb.position(0);
            GLES20.glEnableVertexAttribArray(haPos); GLES20.glEnableVertexAttribArray(haUv);
            GLES20.glVertexAttribPointer(haPos, 2, GLES20.GL_FLOAT, false, 16, qb);
            qb.position(2); GLES20.glVertexAttribPointer(haUv, 2, GLES20.GL_FLOAT, false, 16, qb);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6);
            GLES20.glDisableVertexAttribArray(haPos); GLES20.glDisableVertexAttribArray(haUv);
            GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        }

        read.clear();
        GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, read);
        read.position(0);
        out.copyPixelsFromBuffer(read);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
    }
}
