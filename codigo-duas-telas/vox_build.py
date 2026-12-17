# Gera os dados do protótipo voxel a partir de um mapa da ROM do Pokémon Cerrado.
# uso: python3 vox_build.py GRUPO MAPA SAIDA_DIR
# Regras (inspiradas no Emerald 3DS, "o desenho é a verdade"):
#  - chão: o próprio desenho do mapa, plano;
#  - mata/arbustos (células bloqueadas e verdes): relevo por pixel tirado do brilho do desenho;
#  - prédios (células bloqueadas, não verdes): caixa cujo topo usa as linhas de telhado do desenho
#    e a frente usa as linhas de parede (projeção oblíqua: v = Z - Y);
#  - objetos pequenos (postes, placas, caixas de correio): recorte em pé com transparência.
import sys, json, struct, os
import numpy as np
from PIL import Image
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import mapa

g, m, out = int(sys.argv[1]), int(sys.argv[2]), sys.argv[3]
os.makedirs(out, exist_ok=True)
h = mapa.header(g, m)
L = mapa.Layout(mapa.u(h) - 0x08000000)
W, H = L.w, L.h
B = L.blocks & 0x7FF
coll = L.coll.copy()
elev = L.elev.copy()

full = L.render()                                   # desenho completo (3 camadas)
# camadas de cima com transparência, para os recortes em pé
def layer_rgba(mt, Lr):
    e = L.mt_entries(mt)
    img = np.zeros((16, 16, 4), np.uint8)
    for q in range(4):
        v = e[Lr * 4 + q]; ti = v & 0x3FF; hf = v >> 10 & 1; vf = v >> 11 & 1; pl = v >> 12
        t = L.tiles[ti]
        if hf: t = t[:, ::-1]
        if vf: t = t[::-1]
        y, x = (q // 2) * 8, (q % 2) * 8
        c = L.pal[pl][t]; msk = t > 0
        if Lr == 0: msk = np.ones_like(msk)
        blk = img[y:y + 8, x:x + 8]
        blk[..., :3][msk] = c[msk]; blk[..., 3][msk] = 255
    return img
def upper_rgba(mt):
    # recorte = camadas acima da camada opaca mais alta (o chão desenhado)
    lay = [layer_rgba(mt, k) for k in range(3)]
    k0 = 0
    for k in range(3):
        if (lay[k][..., 3] > 0).mean() > 0.97: k0 = k
    img = np.zeros((16, 16, 4), np.uint8)
    for k in range(k0 + 1, 3):
        a = lay[k][..., 3] > 0
        img[a] = lay[k][a]
    return img
def _unused_upper(mt):
    e = L.mt_entries(mt)
    img = np.zeros((16, 16, 4), np.uint8)
    for Lr in (1, 2):
        for q in range(4):
            v = e[Lr * 4 + q]; ti = v & 0x3FF; hf = v >> 10 & 1; vf = v >> 11 & 1; pl = v >> 12
            t = L.tiles[ti]
            if hf: t = t[:, ::-1]
            if vf: t = t[::-1]
            y, x = (q // 2) * 8, (q % 2) * 8
            c = L.pal[pl][t]
            msk = t > 0
            blk = img[y:y + 8, x:x + 8]
            blk[..., :3][msk] = c[msk]
            blk[..., 3][msk] = 255
    return img
upper = np.zeros((H * 16, W * 16, 4), np.uint8)
topcov = np.zeros((H, W))
for y in range(H):
    for x in range(W):
        upper[y * 16:y * 16 + 16, x * 16:x * 16 + 16] = upper_rgba(int(B[y, x]))
        topcov[y, x] = (layer_rgba(int(B[y, x]), 2)[..., 3] > 0).mean()

def cell(img, x, y): return img[y * 16:y * 16 + 16, x * 16:x * 16 + 16]

def hsv_stats(px):
    px = px.reshape(-1, 3).astype(float) / 255
    r, gg, b = px[:, 0], px[:, 1], px[:, 2]
    mx = px.max(1); mn = px.min(1)
    green = ((gg >= r) & (gg >= b) & (mx - mn > 0.12)).mean()
    blue = ((b > r + 0.08) & (b > gg - 0.02)).mean()
    return green, blue

# água: células azuis e livres
WATER_MB = {0x10, 0x11, 0x12, 0x13, 0x14, 0x15, 0x17, 0x19, 0x1A}
water = np.zeros((H, W), bool)
for y in range(H):
    for x in range(W):
        if L.behavior(int(B[y, x])) in WATER_MB: water[y, x] = True
blocked = (coll == 1) & ~water

# ---- relevo: montanha do tileset geral (metatiles 0x068-0x0bc), com o lado "de fora" (mais baixo) de cada borda ----
NOT_MT = {0x074, 0x076, 0x077, 0x07e, 0x07f, 0x089, 0x091, 0x093, 0x094, 0x09b, 0x09c, 0x09f, 0x0a1, 0x0a7, 0x0af, 0x0b7, 0x0bc}
OUT = {}
for k, v in {'N': [0x069, 0x06c, 0x081, 0x099], 'NW': [0x068, 0x06b, 0x080, 0x098, 0x0bb], 'NE': [0x06a, 0x06d, 0x082, 0x09a, 0x0ba],
             'W': [0x070, 0x073, 0x1e1, 0x084, 0x086, 0x088, 0x08c, 0x096, 0x0a0, 0x0a4, 0x0a6, 0x0ac],
             'E': [0x072, 0x075, 0x083, 0x085, 0x08a, 0x08b, 0x095, 0x0a2, 0x0a3, 0x0a5, 0x0ab, 0x0b2],
             'S': [0x079, 0x07c, 0x087, 0x08d, 0x08e, 0x08f, 0x090, 0x097, 0x09d, 0x09e, 0x0a9, 0x0ad, 0x0ae, 0x0b0, 0x0b1, 0x0b4, 0x0b5, 0x0b6, 0x0b8, 0x0b9],
             'SW': [0x078, 0x07b, 0x0a8, 0x0aa], 'SE': [0x07a, 0x07d, 0x092, 0x0b3]}.items():
    for i in v: OUT[i] = k
mount = np.zeros((H, W), bool)
for y in range(H):
    for x in range(W):
        b = int(B[y, x])
        if (0x068 <= b <= 0x0bc and b not in NOT_MT) or b in OUT: mount[y, x] = True
DIRS = {'N': (-1, 0), 'S': (1, 0), 'W': (0, -1), 'E': (0, 1)}
# pedregulho solto (pedaço pequeno do tileset de montanha, cercado de chão): não é chapada,
# vira pedra em relevo por pixel, no chão
rockcell = np.zeros((H, W), bool)
rockcomps = []
_gp = [cell(full, x, y).reshape(-1, 3) for y in range(H) for x in range(W) if coll[y, x] == 0 and not water[y, x]]
_gp = np.concatenate(_gp).astype(int) if _gp else np.zeros((1, 3), int)
_gk, _gc = np.unique((_gp // 8) @ np.array([1024, 32, 1]), return_counts=True)
_gset = set(_gk[np.argsort(-_gc)][:24].tolist())
_seen = np.zeros((H, W), bool)
for y in range(H):
    for x in range(W):
        if mount[y, x] and not _seen[y, x]:
            st = [(y, x)]; _seen[y, x] = True; cs = []
            while st:
                cy, cx = st.pop(); cs.append((cy, cx))
                for dy, dx in DIRS.values():
                    ny, nx = cy + dy, cx + dx
                    if 0 <= ny < H and 0 <= nx < W and mount[ny, nx] and not _seen[ny, nx]: _seen[ny, nx] = True; st.append((ny, nx))
            ys_ = [c[0] for c in cs]; xs_ = [c[1] for c in cs]
            bh, bw = max(ys_) - min(ys_) + 1, max(xs_) - min(xs_) + 1
            iso = not any(0 <= cy + dy < H and 0 <= cx + dx < W and mount[cy + dy, cx + dx] and (cy + dy, cx + dx) not in cs
                          for cy, cx in cs for dy in (-1, 0, 1) for dx in (-1, 0, 1))
            ledge = any(0x38 <= L.behavior(int(B[cy, cx])) <= 0x3F for cy, cx in cs)
            okshape = bh <= 2 and bw == 2
            if okshape and iso and not ledge and sum(coll[cy, cx] == 1 for cy, cx in cs) * 2 >= len(cs):
                px = np.concatenate([cell(full, cx, cy).reshape(-1, 3) for cy, cx in cs]).astype(int)
                greenish = ((px[:, 1] >= px[:, 0] + 6) & (px[:, 1] >= px[:, 2] + 6)).mean()
                nonG = px[~((px[:, 1] >= px[:, 0] + 6) & (px[:, 1] >= px[:, 2] + 6))]
                kq, kc = np.unique((nonG // 8) @ np.array([1024, 32, 1]), return_counts=True) if len(nonG) else (np.zeros(0, int), np.zeros(0, int))
                rcols = set(kq[kc >= 6].tolist()) - _gset
                y0_, y1_, x0_, x1_ = min(ys_), max(ys_), min(xs_), max(xs_)
                cliffy = False
                for ny in range(y0_ - 2, y1_ + 3):
                    for nx in range(x0_ - 1, x1_ + 2):
                        if (ny, nx) in cs or not (0 <= ny < H and 0 <= nx < W): continue
                        if y0_ - 1 <= ny <= y1_ + 1 and x0_ <= nx <= x1_: continue   # linha de cima/baixo da própria pedra
                        q = cell(full, nx, ny).reshape(-1, 3).astype(int)
                        if rcols and np.isin((q // 8) @ np.array([1024, 32, 1]), list(rcols)).mean() > 0.2: cliffy = True
                for ny in range(y0_ - 1, y1_ + 2):
                    for nx in range(x0_ - 1, x1_ + 2):
                        if (ny, nx) in cs or not (0 <= ny < H and 0 <= nx < W): continue
                        if ny in (y0_ - 1, y1_ + 1) and x0_ <= nx <= x1_: continue
                        if water[ny, nx]:
                            if ny in range(y0_, y1_ + 1) or x0_ <= nx <= x1_: cliffy = True
                            continue
                        if coll[ny, nx] == 1:
                            q = cell(full, nx, ny).reshape(-1, 3).astype(int)
                            if ((q[:, 1] >= q[:, 0] + 6) & (q[:, 1] >= q[:, 2] + 6)).mean() < 0.45: cliffy = True
                if greenish < 0.7 and not cliffy:
                    for cy, cx in cs: rockcell[cy, cx] = True; mount[cy, cx] = False
                    rockcomps.append(list(cs))
OPP = {'N': 'S', 'S': 'N', 'W': 'E', 'E': 'W'}
cut = set()      # arestas (cima, baixo): o primeiro é mais alto que o segundo
for y in range(H):
    for x in range(W):
        if not mount[y, x]: continue
        b = int(B[y, x]); tab = set(OUT.get(b, '')); outs = set(tab)
        if b in OUT:   # borda: também desce para vizinho que não é montanha (nunca para o lado de cima dela)
            for d, (dy, dx) in DIRS.items():
                ny, nx = y + dy, x + dx
                if 0 <= ny < H and 0 <= nx < W and not mount[ny, nx] and OPP[d] not in tab: outs.add(d)
        for d in outs:
            dy, dx = DIRS[d]; ny, nx = y + dy, x + dx
            if not (0 <= ny < H and 0 <= nx < W): continue
            # faces empilhadas (várias colunas listradas) contam como um degrau só
            if mount[ny, nx] and d in set(OUT.get(int(B[ny, nx]), '')): continue
            cut.add(((y, x), (ny, nx)))
# prédio/árvore que encosta na chapada mas tem a frente no chão da cidade está na frente dela, embaixo
_obj = (coll == 1) & ~water & ~mount
_lab = -np.ones((H, W), int); _k = 0
for y in range(H):
    for x in range(W):
        if _obj[y, x] and _lab[y, x] < 0:
            st = [(y, x)]; _lab[y, x] = _k; cs = []
            while st:
                cy, cx = st.pop(); cs.append((cy, cx))
                for dy, dx in DIRS.values():
                    ny, nx = cy + dy, cx + dx
                    if 0 <= ny < H and 0 <= nx < W and _obj[ny, nx] and _lab[ny, nx] < 0: _lab[ny, nx] = _k; st.append((ny, nx))
            grounded = any(cy + 1 < H and coll[cy + 1, cx] == 0 and not mount[cy + 1, cx] and not water[cy + 1, cx] for cy, cx in cs)
            touches = any(0 <= cy + dy < H and 0 <= cx + dx < W and mount[cy + dy, cx + dx] for cy, cx in cs for dy, dx in DIRS.values())
            if grounded and touches:
                for cy, cx in cs:
                    for dy, dx in DIRS.values():
                        ny, nx = cy + dy, cx + dx
                        if 0 <= ny < H and 0 <= nx < W and mount[ny, nx]: cut.add(((ny, nx), (cy, cx)))
            _k += 1
cutset = set(cut) | set((b, a) for a, b in cut)
par = list(range(H * W))
def fnd(i):
    while par[i] != i: par[i] = par[par[i]]; i = par[i]
    return i
for y in range(H):
    for x in range(W):
        for dy, dx in ((0, 1), (1, 0)):
            ny, nx = y + dy, x + dx
            if ny < H and nx < W and ((y, x), (ny, nx)) not in cutset:
                a, c = fnd(y * W + x), fnd(ny * W + nx)
                if a != c: par[a] = c
reg = np.array([fnd(i) for i in range(H * W)]).reshape(H, W)
cons = set()
for (a, b) in cut:
    ra, rb = reg[a], reg[b]
    if ra != rb: cons.add((ra, rb))
# nível 0 = região com mais chão andável; espalha +1/-1 pelas bordas a partir dela (sem ciclos)
walk = (coll == 0) & ~water & ~mount
cntw = {}
for y in range(H):
    for x in range(W):
        if walk[y, x]: cntw[reg[y, x]] = cntw.get(reg[y, x], 0) + 1
base = max(cntw, key=cntw.get) if cntw else reg[0, 0]
if os.environ.get('VDBG') == '5':
    print(sorted(cntw.values())[-4:], [(y, x) for y in range(H) for x in range(W) if walk[y, x] and reg[y, x] == base][:40])
adj = {}
for ra, rb in cons:
    adj.setdefault(ra, []).append((rb, -1)); adj.setdefault(rb, []).append((ra, +1))
lvl = {base: 0}; q = [base]
while q:
    r = q.pop(0)
    for o, dlt in adj.get(r, []):
        if o not in lvl:
            lvl[o] = max(0, min(5, lvl[r] + dlt)); q.append(o)
bfs = dict(lvl)
lp = {}
for it in range(len(cons) + 2):
    ch = False
    for ra, rb in cons:
        v = lp.get(rb, 0) + 1
        if v > lp.get(ra, 0): lp[ra] = v; ch = True
    if not ch: break
if os.environ.get('VDBG') == '3':
    import collections
    src, dst = tuple(map(int, os.environ.get('VSRC', '10,20').split(','))), tuple(map(int, os.environ.get('VDST', '26,20').split(','))); prev = {src: None}; dq = collections.deque([src])
    while dq:
        c = dq.popleft()
        if c == dst: break
        for dy, dx in DIRS.values():
            n = (c[0] + dy, c[1] + dx)
            if 0 <= n[0] < H and 0 <= n[1] < W and n not in prev and (c, n) not in cutset: prev[n] = c; dq.append(n)
    p = dst; path = []
    while p is not None and p in prev: path.append(p); p = prev[p]
    print([(a, b, '%03x' % B[a, b], int(mount[a, b])) for a, b in path[::-1]])
if os.environ.get('VDBG') == '2':
    ids = {r: i for i, r in enumerate(sorted(set(reg.flatten().tolist()), key=lambda r: -int((reg == r).sum())))}
    ch_ = '0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ'
    for y in range(H): print(''.join(ch_[min(61, ids[reg[y, x]])] for x in range(W)))
    print(sorted(set((ch_[min(61, ids[a])], ch_[min(61, ids[b])]) for a, b in cons)))
if ch or max(lp.values(), default=0) > 5:
    if os.environ.get('VDBG'): print('ciclo/alto: usando BFS', max(lp.values(), default=0))
    lvl = bfs
else:
    b0 = lp.get(base, 0)
    lvl = {r: max(0, v - b0) for r, v in lp.items()}
LEVEL = 0.8              # altura de um degrau de chapada, em tiles
hgt = np.array([[lvl.get(reg[y, x], 0) * LEVEL for x in range(W)] for y in range(H)])
blocked = blocked & ~mount & ~rockcell

# cada célula bloqueada: folhagem (verde) ou estrutura
_l1 = {}
def _upper_empty(mt):
    if mt not in _l1: _l1[mt] = (layer_rgba(mt, 2)[..., 3] == 0).all()
    return _l1[mt]
# cores do chão: só células andáveis desenhadas apenas na camada de baixo (telhado "por trás" fica de fora)
_free = [cell(full, x, y).reshape(-1, 3) for y in range(H) for x in range(W)
         if coll[y, x] == 0 and not water[y, x] and not mount[y, x] and _upper_empty(int(B[y, x]))]
_free = np.concatenate(_free).astype(int) if _free else np.zeros((1, 3), int)
_cols, _cnt = np.unique((_free[:, 0] // 8) * 1024 + (_free[:, 1] // 8) * 32 + _free[:, 2] // 8, return_counts=True)
_common = set(_cols[np.argsort(-_cnt)][:24].tolist())
def ground_like(px):
    k = (px[:, 0] // 8) * 1024 + (px[:, 1] // 8) * 32 + px[:, 2] // 8
    return np.isin(k, list(_common)).mean()
leafy = np.zeros((H, W), bool)
pinkcell = np.zeros((H, W), bool)
for y in range(H):
    for x in range(W):
        if blocked[y, x]:
            p = cell(full, x, y).reshape(-1, 3).astype(int)
            lum = p.mean(1); gm = (p[:, 1] >= p[:, 0] + 6) & (p[:, 1] >= p[:, 2] + 6)
            # folhagem tem sombra verde-escura; poste ou placa sobre a grama, não
            pale = ((p[:, 1] > 170) & (p[:, 2] > 0.6 * p[:, 1]) & (p[:, 0] < 0.85 * p[:, 1])).mean()
            # telhado verde (UPA) tem as linhas claras da grade; árvore não
            pink = ((p[:, 0] > 190) & (p[:, 2] > 140) & (p[:, 0] > p[:, 1] + 30) & (p[:, 2] > p[:, 1] - 10)).mean()
            leafy[y, x] = pale < 0.1 and (((lum < 95) & gm).mean() > 0.12 or (gm.mean() > 0.6 and lum.mean() < 115) or pink > 0.45)
            pinkcell[y, x] = leafy[y, x] and pink > 0.45
def components(maskc):
    lab = -np.ones((H, W), int); comps = []
    for y in range(H):
        for x in range(W):
            if maskc[y, x] and lab[y, x] < 0:
                st = [(y, x)]; lab[y, x] = len(comps); cs = []
                while st:
                    cy, cx = st.pop(); cs.append((cy, cx))
                    for dy, dx in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                        ny, nx = cy + dy, cx + dx
                        if 0 <= ny < H and 0 <= nx < W and maskc[ny, nx] and lab[ny, nx] < 0:
                            lab[ny, nx] = len(comps); st.append((ny, nx))
                comps.append(cs)
    return comps

# árvore rosa: o tronco e a sombra embaixo da copa também são árvore (senão viram buraco)
from scipy import ndimage as _ndi
_pk = _ndi.binary_dilation(pinkcell, iterations=1) & blocked & ~mount & ~water & ~pinkcell
for y, x in zip(*np.nonzero(_pk)):
    leafy[y, x] = True; pinkcell[y, x] = True
# faixa "verde" espremida entre partes de prédio (parede da UPA logo abaixo do telhado verde): é prédio
_st = blocked & ~leafy
for y in range(1, H - 1):
    for x in range(W):
        if blocked[y, x] and leafy[y, x] and _st[y - 1, x] and _st[y + 1, x]: leafy[y, x] = False
cls = np.zeros((H, W), int)      # 0 chão, 1 mata, 2 prédio, 3 objeto, 4 água
cls[water] = 4
cls[blocked & leafy] = 1
buildings, props = [], []
struct_mask = blocked & ~leafy
# chão com colisão invisível (calçada, grama cercada): metatile que também aparece andável e só usa as camadas de baixo
_gids = set(int(v) for v in np.unique(B[(coll == 0) & ~water]) if _upper_empty(int(v)))
_gimg = [L.metatile(v).astype(int) for v in _gids]
_vv, _cc = np.unique(B[(coll == 0) & ~water], return_counts=True)
_gfreq = {int(a): int(b) for a, b in zip(_vv, _cc)}   # quantas vezes cada metatile aparece andável
def _near_ground(mt):
    im = L.metatile(mt).astype(int)
    return any((np.abs(im - g).sum(2) > 40).mean() < 0.2 for g in _gimg)
_ng = {}
for y in range(H):
    for x in range(W):
        if struct_mask[y, x]:
            mt = int(B[y, x])
            if mt not in _ng: _ng[mt] = mt in _gids or (_upper_empty(mt) and _near_ground(mt))
            if _ng[mt]: struct_mask[y, x] = False
struct0 = struct_mask.copy()   # células de prédio antes de separar
def winrow(row, xa, xb):
    p = full[row * 16:row * 16 + 16, xa * 16:(xb + 1) * 16].reshape(-1, 3).astype(int)
    r, gg, b = p[:, 0], p[:, 1], p[:, 2]
    return ((b > r + 50) & (b > gg + 15) & (b > 150)).mean()
def _win_cell(y, x):
    p = full[y * 16:y * 16 + 16, x * 16:x * 16 + 16].reshape(-1, 3).astype(int)
    r, gg, b = p[:, 0], p[:, 1], p[:, 2]
    return ((b > r + 50) & (b > gg + 15) & (b > 150) & (gg > 120)).mean() > 0.03
def split_big(cs):
    # quarteirão colado: corta onde a parede (com janela) de um prédio encosta no telhado do prédio da frente,
    # depois acha cada prédio pela linha de frente e sobe parede e telhado
    S = set(cs); out = []
    wc = {c: _win_cell(*c) for c in cs}
    cutv = set((y, x) for (y, x) in cs if (y + 1, x) in S and wc[(y, x)] and not wc[(y + 1, x)]
               and (y + 2, x) in S)
    claimed = set()
    for _ in range(6):
        prog = False
        ys = sorted(set(c[0] for c in cs if c not in claimed), reverse=True)
        for y in ys:
            row = sorted(x for (yy, x) in cs if yy == y and (yy, x) not in claimed and
                         ((yy + 1, x) not in S or (yy + 1, x) in claimed or (yy, x) in cutv))
            runs = []
            for x in row:
                if runs and runs[-1][1] == x - 1: runs[-1][1] = x
                else: runs.append([x, x])
            for xa, xb in runs:
                if xb - xa < 1: continue
                wall, phase, top, nroof = 0, 'wall', y, 0
                for r in range(y, max(-1, y - 13), -1):
                    if r != y and any((r, x) in cutv for x in range(xa, xb + 1)): break
                    cov = sum(1 for x in range(xa, xb + 1) if (r, x) in S and (r, x) not in claimed) / (xb - xa + 1)
                    if cov < 0.6: break
                    w = winrow(r, xa, xb) > 0.02
                    if phase == 'wall' and not w and r != y: phase = 'roof'
                    elif phase == 'roof' and w: break
                    if phase == 'wall': wall += 1
                    else:
                        nroof += 1
                        if nroof > 4: break
                    top = r
                if y - top < 1: continue
                cells = [(r, x) for r in range(top, y + 1) for x in range(xa, xb + 1) if (r, x) in S and (r, x) not in claimed]
                claimed.update(cells); prog = True
                out.append((cells, wall))
        if not prog: break
    rest = [c for c in cs if c not in claimed]
    return out, rest
def _px(r0, r1, c0, c1):
    p = full[r0 * 16:r1 * 16, c0 * 16:c1 * 16].reshape(-1, 3).astype(int)
    return p[:, 0], p[:, 1], p[:, 2]
def redroof(r, gg, b): return ((r > gg + 40) & (r > b + 60)).mean()
def greenroof(r, gg, b):
    # telhado verde de verdade (UPA) tem as linhas claras da grade; grama e canteiro não
    pale = ((gg > 170) & (b > 0.6 * gg) & (r < 0.85 * gg)).mean()
    return ((gg > r + 50) & (gg > b + 20) & (gg > 110)).mean()
def winpx(r, gg, b): return ((b > r + 50) & (b > gg + 15) & (b > 150)).mean()
bigb = []
# mapas com lista de prédios conferida à mão (cidade muito colada, como Palmas): usa a lista
_ovf = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'overrides.json')
OVR = json.load(open(_ovf)).get('%d_%d' % (g, m)) if os.path.exists(_ovf) else None
if OVR:
    for x0, x1, t0, y1, wl in OVR:
        cells = [[y, x] for y in range(t0, y1 + 1) for x in range(x0, x1 + 1)
                 if blocked[y, x] and not mount[y, x] and not water[y, x]]
        for y, x in cells: cls[y, x] = 2; struct_mask[y, x] = False; leafy[y, x] = False
        buildings.append(dict(x0=x0, x1=x1, top=t0, y1=y1, wall=wl, cells=cells))
if os.environ.get('VDBG') == '4':
    for y in range(H): print(''.join('S' if struct_mask[y, x] else ('L' if leafy[y, x] and blocked[y, x] else ('-' if blocked[y, x] else '.')) for x in range(W)))
def _colored(cs):
    ys = [c[0] for c in cs]; xs = [c[1] for c in cs]
    r, gg, b = _px(min(ys), max(ys) + 1, min(xs), max(xs) + 1)
    return redroof(r, gg, b) + greenroof(r, gg, b) > 0.08
for cs in ([] if OVR else list(components(struct_mask))):
    ys0 = [c[0] for c in cs]
    xs0 = [c[1] for c in cs]
    fill0 = len(cs) / ((max(ys0) - min(ys0) + 1) * (max(xs0) - min(xs0) + 1))
    if len(cs) > 40 or (len(cs) >= 6 and max(ys0) - min(ys0) >= 5 and not _colored(cs)):
        got, rest = split_big(cs)
        for cells, wall in got:
            ys_ = [c[0] for c in cells]; xs_ = [c[1] for c in cells]
            xa_, xb_, ya_, yb_ = min(xs_), max(xs_), min(ys_), max(ys_)
            feat = max(winrow(r, xa_, xb_) for r in range(ya_, yb_ + 1))
            rr_, gg_, bb_ = _px(ya_, yb_ + 1, xa_, xb_ + 1)
            fill_ = len(cells) / ((yb_ - ya_ + 1) * (xb_ - xa_ + 1))
            if fill_ < 0.6 or (feat < 0.02 and redroof(rr_, gg_, bb_) + greenroof(rr_, gg_, bb_) < 0.1) or (yb_ - ya_ <= 1 and xb_ - xa_ >= 7):
                for y, x in cells: struct_mask[y, x] = False   # trilho, praça, cerca: chão
                continue
            for y, x in cells: cls[y, x] = 2; struct_mask[y, x] = False
            R = max(ys_) - min(ys_) + 1
            buildings.append(dict(x0=min(xs_), x1=max(xs_), top=min(ys_), y1=max(ys_), wall=max(1, min(wall, R - 1)),
                                  cells=[[int(y), int(x)] for y, x in cells]))
        for y, x in rest: struct_mask[y, x] = True
# telhado que sobrou logo atrás de um prédio separado entra nele (até 4 linhas)
_inb = np.zeros((H, W), bool)
for b in buildings:
    for y, x in b['cells']: _inb[y, x] = True
for b in ([] if OVR else buildings):
    for _ in range(4):
        r = b['top'] - 1
        if r < 0: break
        row = [x for x in range(b['x0'], b['x1'] + 1) if struct_mask[r, x] and not _inb[r, x]]
        if len(row) * 10 < 6 * (b['x1'] - b['x0'] + 1): break
        for x in row:
            struct_mask[r, x] = False; _inb[r, x] = True; cls[r, x] = 2; b['cells'].append([r, x])
        b['top'] = r
parts = [cs for cs in components(struct_mask)]
for cs in parts:
    if len(cs) > 160: continue
    ys = [c[0] for c in cs]; xs = [c[1] for c in cs]
    y0, y1, x0, x1 = min(ys), max(ys), min(xs), max(xs)
    n = len(cs)
    fill = n / ((y1 - y0 + 1) * (x1 - x0 + 1))
    if OVR and n > 4:
        for y, x in cs: cls[y, x] = 0
        continue
    if (fill < 0.55 and n > 4) or ((y1 - y0) <= 1 and (x1 - x0) >= 7):
        # cerca comprida, trilho ou sobra espalhada: fica no chão, desenhada
        for y, x in cs: cls[y, x] = 0
        continue
    if n >= 6 and (y1 - y0) >= 1 and (x1 - x0) >= 2 and not _colored(cs) and \
            max(winrow(r, x0, x1) for r in range(y0, y1 + 1)) < 0.02:
        for y, x in cs: cls[y, x] = 0      # sem janela e sem telhado colorido (trilho, muro): chão
        continue
    if n >= 6 and (y1 - y0) >= 2 and (x1 - x0) >= 2:
        _S = set(cs)
        _DOOR = (0x60, 0x69, 0x6C, 0x6D, 0x6E)
        while y1 - y0 >= 2 and sum(1 for x in range(x0, x1 + 1) if (y1, x) in _S or (not blocked[y1, x] and L.behavior(int(B[y1, x])) in _DOOR)) * 3 < (x1 - x0 + 1):
            for x in range(x0, x1 + 1):
                if (y1, x) in _S: cls[y1, x] = 3; props.append(dict(x0=x, x1=x, top=y1, y1=y1))
            cs = [c for c in cs if c[0] != y1]; y1 -= 1
            n = len(cs)
    if n >= 6 and (y1 - y0) >= 1 and (x1 - x0) >= 2:
        for y, x in cs: cls[y, x] = 2
        def roofness(row):
            r, gg, b = _px(row, row + 1, x0, x1 + 1)
            return redroof(r, gg, b) + greenroof(r, gg, b)
        def blueroof(row):
            r, gg, b = _px(row, row + 1, x0, x1 + 1)
            return ((b > r + 60) & (b > gg + 40) & (b > 140)).mean()
        top = y0
        top = y0
        while top - 1 >= 0 and not blocked[top - 1, x0:x1 + 1].any() and not water[top - 1, x0:x1 + 1].any() and (roofness(top - 1) + blueroof(top - 1) > 0.15 or topcov[top - 1, x0:x1 + 1].mean() > 0.35) and \
                sum(_gfreq.get(int(B[top - 1, xx]), 0) >= 10 for xx in range(x0, x1 + 1)) * 2 <= (x1 - x0 + 1):
            top -= 1
        R = y1 - top + 1
        wall = 0
        for row in range(y1, top - 1, -1):
            if roofness(row) < 0.28 and blueroof(row) < 0.4: wall += 1
            else: break
        if max(roofness(row) + blueroof(row) for row in range(top, y1 + 1)) < 0.15:
            # telhado cinza ou bege: a parede começa na primeira linha com janela
            first = next((row for row in range(top, y1 + 1) if winpx(*_px(row, row + 1, x0, x1 + 1)) > 0.03), None)
            if first is not None: wall = y1 - first + 1
        wall = max(1, min(wall, R - 1))
        # tira colunas da borda que não têm telhado (moitas e cercas grudadas no prédio)
        def colroof(col):
            r, gg, b = _px(top, top + max(1, R - wall), col, col + 1)
            return redroof(r, gg, b) + greenroof(r, gg, b) + ((b > r + 30) & (b > gg) & (b > 110)).mean()
        if max(colroof(c) for c in range(x0, x1 + 1)) >= 0.3:
            while x1 > x0 + 1 and colroof(x0) < 0.18: x0 += 1
            while x1 > x0 + 1 and colroof(x1) < 0.18: x1 -= 1
        for y, x in cs:
            if x < x0 or x > x1: cls[y, x] = 1 if hsv_stats(cell(full, x, y))[0] > 0.25 else 3
        buildings.append(dict(x0=x0, x1=x1, top=top, y1=y1, wall=wall, cells=[[int(y), int(x)] for y, x in cs]))
    else:
        for y, x in cs: cls[y, x] = 3
        top = y0
        # o topo de um poste/placa fica só na célula de cima, e só se ela não parecer chão
        if top - 1 >= 0 and not blocked[top - 1, x0:x1 + 1].any() and topcov[top - 1, x0:x1 + 1].max() > 0.05:
            top -= 1
        if y1 - top >= 3 and x1 == x0:
            for y, x in cs: cls[y, x] = 0      # corrimão comprido de ponte, cerca vertical: fica no chão
            continue
        if any(0 <= y + dy < H and 0 <= x + dx < W and mount[y + dy, x + dx] for y, x in cs for dy, dx in ((1, 0), (-1, 0), (0, 1), (0, -1))):
            for y, x in cs: cls[y, x] = 0       # ponta de pedra da chapada: fica no chão
            continue
        props.append(dict(x0=x0, x1=x1, top=top, y1=y1))

# frente/fundo do prédio que ficou de fora (linha de base com janelas, beiral): estica a caixa
def _loose(y, x):
    return blocked[y, x] and not leafy[y, x] and not mount[y, x] and not water[y, x] and cls[y, x] == 0
for b in ([] if OVR else buildings):
    for _ in range(2):
        r = b['y1'] + 1
        if r >= H: break
        row = [x for x in range(b['x0'], b['x1'] + 1) if _loose(r, x)]
        if len(row) * 2 < (b['x1'] - b['x0'] + 1): break
        for x in row: cls[r, x] = 2; b['cells'].append([r, x])
        b['y1'] = r; b['wall'] += 1
    for _ in range(2):
        r = b['top'] - 1
        if r < 0: break
        row = [x for x in range(b['x0'], b['x1'] + 1) if _loose(r, x)]
        if len(row) * 2 < (b['x1'] - b['x0'] + 1): break
        for x in row: cls[r, x] = 2; b['cells'].append([r, x])
        b['top'] = r
# borda de água funda bloqueada (azul e encostada na água) não é prédio
def _watery(b):
    r_, g_, b_ = _px(b['top'], b['y1'] + 1, b['x0'], b['x1'] + 1)
    blue = ((b_ > r_ + 60) & (b_ > g_ + 20)).mean()
    near = sum(1 for y, x in b['cells'] if any(0 <= y + dy < H and 0 <= x + dx < W and water[y + dy, x + dx]
                                                for dy, dx in ((1, 0), (-1, 0), (0, 1), (0, -1))))
    return blue > 0.5 and near >= 0.5 * max(1, len(b['cells']))
_keep = []
for b in buildings:
    if _watery(b):
        for y, x in b['cells']: cls[y, x] = 0
    else: _keep.append(b)
buildings[:] = _keep
# sobra de prédio que ficou chata no chão (telhado sem caixa): vira caixa simples
_rect = np.zeros((H, W), bool)
for b in buildings: _rect[b['top']:b['y1'] + 1, b['x0']:b['x1'] + 1] = True
_left = (struct0 | (blocked & ~leafy & ~mount & ~water)) & (cls == 0) & ~_rect
def _left_parts(cs):
    if len(cs) <= 8: return [cs]
    got, rest = split_big(cs)
    return [c for c, w in got] or [cs]
for cs0 in ([] if OVR else components(_left)):
  for cs in _left_parts(cs0):
    ys = [c[0] for c in cs]; xs = [c[1] for c in cs]
    y0, y1, x0, x1 = min(ys), max(ys), min(xs), max(xs)
    n = len(cs); hh_, ww_ = y1 - y0 + 1, x1 - x0 + 1
    if n < 3 or n < 0.5 * hh_ * ww_ or (hh_ <= 2 and ww_ >= 6) or (ww_ == 1 and hh_ >= 3): continue
    wall = 0
    for r in range(y1, y0 - 1, -1):
        if winrow(r, x0, x1) > 0.02: wall += 1
        else: break
    wall = max(1, min(wall, hh_ - 1)) if hh_ > 1 else 1
    _rr, _gg, _bb = _px(y0, y1 + 1, x0, x1 + 1)
    if max(winrow(r, x0, x1) for r in range(y0, y1 + 1)) < 0.02 and redroof(_rr, _gg, _bb) + greenroof(_rr, _gg, _bb) < 0.08 \
            and ((_bb > _rr + 60) & (_bb > _gg + 40) & (_bb > 140)).mean() < 0.15:
        continue    # sem janela nem telhado: canteiro cercado, muro, trilho
    nb_ = dict(x0=x0, x1=x1, top=y0, y1=y1, wall=wall, cells=[[int(y), int(x)] for y, x in cs])
    if _watery(nb_): continue
    for y, x in cs: cls[y, x] = 2
    buildings.append(nb_)
# chão: o desenho, com as células de prédio/objeto trocadas por grama comum
grass_cells = [(y, x) for y in range(H) for x in range(W) if cls[y, x] == 0 and not blocked[y, x]]
gcount = {}
for y, x in grass_cells:
    gcount[int(B[y, x])] = gcount.get(int(B[y, x]), 0) + 1
grass_id = max(gcount, key=gcount.get)
ground = full.copy()
gimg = L.metatile(grass_id)
def ring_fill(x0, x1, y0, y1):
    # chão de verdade em volta do prédio (grama, calçada...), para cobrir o que o desenho escondia atrás dele
    cnt = {}
    for y in range(y0 - 1, y1 + 2):
        for x in range(x0 - 1, x1 + 2):
            if 0 <= y < H and 0 <= x < W and not (y0 <= y <= y1 and x0 <= x <= x1) and coll[y, x] == 0 \
                    and not water[y, x] and not mount[y, x] and cls[y, x] == 0 and _upper_empty(int(B[y, x])):
                cnt[int(B[y, x])] = cnt.get(int(B[y, x]), 0) + 1
    # entre os vizinhos, o chão mais comum do mapa (calçada lisa, grama), não a borda de praça
    return L.metatile(max(cnt, key=lambda k: (_gfreq.get(k, 0), cnt[k]))) if cnt else gimg
for y in range(H):
    for x in range(W):
        if cls[y, x] == 3:
            ground[y * 16:y * 16 + 16, x * 16:x * 16 + 16] = ring_fill(x, x, y, y)
# sobra de prédio (telhado solto, beiral) encostada num prédio: sai do chão também
_bm = np.zeros((H, W), bool)
for b in buildings:
    _bm[b['top']:b['y1'] + 1, b['x0']:b['x1'] + 1] = True
from scipy import ndimage as _nd
_near = _nd.binary_dilation(_bm, iterations=1)
for y in range(H):
    for x in range(W):
        if struct0[y, x] and cls[y, x] == 0 and _near[y, x] and not _bm[y, x]:
            ground[y * 16:y * 16 + 16, x * 16:x * 16 + 16] = ring_fill(x, x, y, y)
# beiral desenhado na camada de cima (o jogador passa por baixo) perto de prédio: sai do chão
_near2 = _nd.binary_dilation(_bm, iterations=2)
for y in range(H):
    for x in range(W):
        if _near2[y, x] and not _bm[y, x] and not blocked[y, x] and not water[y, x] and not mount[y, x] \
                and topcov[y, x] > 0.3 and hsv_stats(cell(full, x, y))[0] < 0.35:
            ground[y * 16:y * 16 + 16, x * 16:x * 16 + 16] = ring_fill(x, x, y, y)
# prédio: tudo dentro do retângulo dele (telhado, beiral, parede) sai do chão
for b in buildings:
    fimg = ring_fill(b['x0'], b['x1'], b['top'], b['y1'])
    for y, x in b['cells']:
        ground[y * 16:y * 16 + 16, x * 16:x * 16 + 16] = fimg
    for y in range(b['top'], b['y1'] + 1):
        for x in range(b['x0'], b['x1'] + 1):
            if cls[y, x] not in (1, 4) and not mount[y, x]:
                ground[y * 16:y * 16 + 16, x * 16:x * 16 + 16] = fimg
def base_rgb(mt):
    lay = [layer_rgba(mt, k) for k in range(3)]
    k0 = 0
    for k in range(3):
        if (lay[k][..., 3] > 0).mean() > 0.97: k0 = k
    img = lay[0][..., :3].copy()
    for k in range(1, k0 + 1):
        a = lay[k][..., 3] > 0
        img[a] = lay[k][..., :3][a]
    return img
for p in props:
    for y in range(p['top'], p['y1'] + 1):
        for x in range(p['x0'], p['x1'] + 1):
            if not blocked[y, x]:
                ground[y * 16:y * 16 + 16, x * 16:x * 16 + 16] = base_rgb(int(B[y, x]))

# relevo da mata: brilho suavizado em resolução de 2 px
S = 2
hw, hh = W * 16 // S, H * 16 // S
lum = full.astype(float).mean(2)
lum = lum.reshape(hh, S, hw, S).mean((1, 3))
mask = np.kron((cls == 1).astype(np.uint8), np.ones((16 // S, 16 // S), np.uint8)).astype(bool)
# suaviza
from PIL import ImageFilter
li = Image.fromarray(np.clip(lum, 0, 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(1.2))
lum2 = np.asarray(li).astype(float)
hf = np.zeros((hh, hw), float)
lo, hi = np.percentile(lum2[mask], 5) if mask.any() else 0, np.percentile(lum2[mask], 97) if mask.any() else 1
t = np.clip((lum2 - lo) / max(1, hi - lo), 0, 1)
hf[mask] = 0.55 + 1.55 * t[mask]       # em tiles
# borda da mata cai um pouco (copa arredondada)
from scipy import ndimage
dist = ndimage.distance_transform_edt(mask)
hf[mask] *= np.clip(0.35 + dist[mask] / 6.0, 0, 1)
# ipê/árvore rosa: copa em domo (o brilho do desenho faria buracos no tronco escuro)
pm = np.kron(pinkcell & (cls == 1), np.ones((16 // S, 16 // S), np.uint8)).astype(bool)
if pm.any():
    dp = ndimage.distance_transform_edt(pm)
    hf[pm] = 0.45 + 1.25 * np.clip(dp[pm] / 5.0, 0, 1) ** 0.7
# moitas e cercas vivas (folhagem com poucas células) ficam baixas
for cs in components(cls == 1):
    if len(cs) <= 6:
        for y, x in cs:
            sl = (slice(y * 16 // S, (y + 1) * 16 // S), slice(x * 16 // S, (x + 1) * 16 // S))
            hf[sl] = np.minimum(hf[sl], 0.25 + 0.45 * t[sl])
# pedregulhos: domo sobre os pixels de pedra (a célula de montanha e o resto do desenho logo acima/abaixo)
for cs in rockcomps:
    ys_ = [c[0] for c in cs]; xs_ = [c[1] for c in cs]
    y0_, y1_, x0_, x1_ = max(0, min(ys_) - 1), min(H - 1, max(ys_) + 1), min(xs_), max(xs_)
    blk = full[y0_ * 16:(y1_ + 1) * 16, x0_ * 16:(x1_ + 1) * 16].astype(int)
    grass_ = (blk[..., 1] >= blk[..., 0] + 6) & (blk[..., 1] >= blk[..., 2] + 6) & (blk.mean(2) > 70)
    rocky = ((blk[..., 0] >= blk[..., 1] + 2) | (abs(blk[..., 0] - blk[..., 1]) < 10)) & (blk[..., 2] >= blk[..., 1] - 35)
    core = np.zeros(blk.shape[:2], bool)
    for cy, cx in cs: core[(cy - y0_) * 16:(cy - y0_ + 1) * 16, (cx - x0_) * 16:(cx - x0_ + 1) * 16] = True
    m_ = (core & ~grass_) | (~core & rocky & ~grass_)
    lab_, n_ = ndimage.label(m_)
    keep = np.zeros_like(m_)
    for i_ in range(1, n_ + 1):
        if (lab_[core] == i_).any(): keep |= lab_ == i_
    km = keep.reshape(keep.shape[0] // S, S, keep.shape[1] // S, S).mean((1, 3)) >= 0.5
    if km.sum() < 4: continue
    sl = (slice(y0_ * 16 // S, (y1_ + 1) * 16 // S), slice(x0_ * 16 // S, (x1_ + 1) * 16 // S))
    d = ndimage.distance_transform_edt(km)
    top = min(1.0, 0.25 + 0.06 * km.sum() ** 0.5)
    sub = hf[sl]
    sub[km] = 0.12 + (top - 0.12) * np.clip(d[km] / max(1.0, d.max()), 0, 1) ** 0.6
    hf[sl] = sub
hq = np.clip(np.round(hf * 40), 0, 255).astype(np.uint8)   # 1/40 de tile

win = np.zeros((H * 16, W * 16, 3), np.uint8)
for b in buildings:
    R = b['y1'] - b['top'] + 1; Dp = max(1, R - b['wall'] % 1000)
    y0p, y1p = (b['top'] + Dp) * 16, (b['y1'] + 1) * 16
    seg = full[y0p:y1p, b['x0'] * 16:(b['x1'] + 1) * 16].astype(int)
    r, gg, bb = seg[..., 0], seg[..., 1], seg[..., 2]
    m = (bb > r + 35) & (bb > gg + 5) & (bb > 150) & (gg > 110)
    w = win[y0p:y1p, b['x0'] * 16:(b['x1'] + 1) * 16]
    w[m] = (255, 196, 96)
Image.fromarray(win).save(out + '/win.png')
_fullsave = full.copy()
# ipê rosa em voxel: tronco e sombra escuros da copa viram rosa (senão as laterais parecem buracos)
for y, x in zip(*np.nonzero(pinkcell & (cls == 1))):
    blk = _fullsave[y * 16:y * 16 + 16, x * 16:x * 16 + 16]
    pk = blk.reshape(-1, 3).astype(int)
    pmask = (pk[:, 0] > 190) & (pk[:, 0] > pk[:, 1] + 30)
    col = np.median(pk[pmask], 0).astype(np.uint8) if pmask.any() else np.array([232, 160, 200], np.uint8)
    dark = blk.astype(int).mean(2) < 150
    blk[dark] = (col.astype(int) * 0.82).astype(np.uint8)
Image.fromarray(_fullsave).save(out + '/full.png')
Image.fromarray(ground).save(out + '/ground.png')
Image.fromarray(upper).save(out + '/upper.png')
Image.fromarray(hq).save(out + '/height.png')
lamps = []
for p in props:
    seg = upper[p['top'] * 16:(p['y1'] + 1) * 16, p['x0'] * 16:(p['x1'] + 1) * 16]
    # poste: objeto alto e estreito
    if (p['y1'] - p['top']) >= 1 and (p['x1'] - p['x0']) == 0:
        top_px = full[p['top'] * 16:(p['top'] + 1) * 16, p['x0'] * 16:(p['x0'] + 1) * 16].astype(int)
        bright = ((top_px.sum(2) > 600) | ((top_px[..., 2] > 180) & (top_px[..., 1] > 150))).mean()
        lamps.append([p['x0'] + 0.5, p['y1'] + 0.5, float(bright)])
# ---- sombra assada do sol no chão (4 px por amostra): prédios, mata e barrancos ----
R4 = 4
sw, sh = W * 16 // R4, H * 16 // R4
Hs = np.kron(hgt, np.ones((16 // R4, 16 // R4)))                        # relevo
hq4 = hq.reshape(hh, 1, hw, 1).repeat(1, 1).astype(float)
fh = hq.astype(float) / 40.0
fh4 = fh.reshape(hh, 1, hw, 1)
fh4 = np.kron(fh, np.ones((S // R4 if S >= R4 else 1, S // R4 if S >= R4 else 1))) if S >= R4 else fh[::R4 // S, ::R4 // S]
fh4 = fh4[:sh, :sw]
Hs = np.maximum(Hs, np.where(fh4 > 0, Hs + fh4, 0))
for b in buildings:
    R_ = b['y1'] - b['top'] + 1; Dp_ = max(1, R_ - b['wall'] % 1000)
    hb_ = hgt[min(H - 1, b['y1']), min(W - 1, (b['x0'] + b['x1'] + 1) // 2)]
    top_ = hb_ + b['wall'] % 1000 + min(1.1, Dp_ * 0.42)
    zF_, zB_ = b['y1'] + 1, b['y1'] + 1 - Dp_
    ya_, yb_ = int(zB_ * 16 / R4), int(zF_ * 16 / R4)
    xa_, xb_ = int(b['x0'] * 16 / R4), int((b['x1'] + 1) * 16 / R4)
    Hs[ya_:yb_, xa_:xb_] = np.maximum(Hs[ya_:yb_, xa_:xb_], top_)
sun = np.array([-0.38, 0.84, 0.5]); sun = sun / np.linalg.norm(sun)
yy, xx = np.mgrid[0:sh, 0:sw].astype(float)
px_ = (xx + 0.5) * R4 / 16.0; pz_ = (yy + 0.5) * R4 / 16.0
h0 = Hs.copy()
shade = np.zeros((sh, sw))
stepT = 0.25
for k in range(1, 40):
    t = k * stepT
    qx = px_ + sun[0] * t / max(1e-6, np.hypot(sun[0], sun[2])) * np.hypot(sun[0], sun[2])
    qx = px_ + sun[0] * t; qz = pz_ + sun[2] * t; qh = h0 + sun[1] * t
    ix = np.clip((qx * 16 / R4).astype(int), 0, sw - 1); iz = np.clip((qz * 16 / R4).astype(int), 0, sh - 1)
    inside = (qx >= 0) & (qx < W) & (qz >= 0) & (qz < H)
    hit = inside & (Hs[iz, ix] > qh + 0.05)
    shade = np.maximum(shade, hit.astype(float))
from PIL import ImageFilter as _IF
_sh = Image.fromarray((shade * 255).astype(np.uint8)).filter(_IF.GaussianBlur(0.8))
_sh.save(out + '/shadow.png')
data = dict(W=W, H=H, S=S, hgt=[round(float(v), 2) for v in hgt.flatten()], cls=cls.flatten().tolist(), buildings=buildings, props=props, lamps=lamps,
            elev=elev.flatten().tolist())
json.dump(data, open(out + '/map.json', 'w'))
print('niveis', sorted(set(lvl.values())), 'W', W, 'H', H, 'mata', int((cls == 1).sum()), 'predios', len(buildings), 'objetos', len(props), 'agua', int(water.sum()))
for b in buildings: print(' predio', b)
