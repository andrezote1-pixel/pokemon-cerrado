# v20.1: (1) janelas do jogo: quando a GPU desenha o quadro, o remendo antigo (copiar pedaços da tela 2D) não roda
#        (2) atalhos da aba Menu: espera o menu do jogo abrir antes de mandar as teclas
D='/tmp/apkw/dec/smali/com/gonzaga/cerradods/'
p=D+'BattleUi.smali'; s=open(p).read()
old='''.method public static overlay(Landroid/graphics/Canvas;Landroid/graphics/Rect;)V
    .locals 13

    .prologue
'''
new=old+'''    invoke-static {}, Lcom/gonzaga/cerradods/VoxGpu;->drew()Z

    move-result v0

    if-eqz v0, :cerr_overlay

    return-void

    :cerr_overlay
'''
assert old in s and 'cerr_overlay' not in s
open(p,'w').write(s.replace(old,new))

p=D+'MenuNav.smali'; s=open(p).read()
a=s.index('.method public final step([B)V'); b=s.index('.end method',a)
m=s[a:b]
old='''    const/4 v14, 0x3

    sput v14, Lcom/gonzaga/cerradods/MenuNav;->wait:I'''
assert m.count(old)==1
m=m.replace(old,'''    const/16 v14, 0x12

    sput v14, Lcom/gonzaga/cerradods/MenuNav;->wait:I''')
open(p,'w').write(s[:a]+m+s[b:]); print('ok')
