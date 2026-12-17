# v19.9: conserta kotlin.comparisons (opcodes quebrados pelo compilador original -> VerifyError no Android)
import re
D='/tmp/apkw/dec/smali/kotlin/comparisons/ComparisonsKt__ComparisonsKt.smali'
s=open(D).read()
def body(mode, a, b):
    return f'''    .locals 3
    new-instance v0, Lcom/gonzaga/cerradods/KCmp;
    const/4 v1, {mode}
    invoke-direct {{v0, v1, {a}, {b}}}, Lcom/gonzaga/cerradods/KCmp;-><init>(ILjava/lang/Object;Ljava/lang/Object;)V
    return-object v0
.end method'''
subs = {
 '.method public static final varargs compareBy([Lkotlin/jvm/functions/Function1;)Ljava/util/Comparator;': (0,'p0','v2'),
 '.method public static final nullsFirst(Ljava/util/Comparator;)Ljava/util/Comparator;': (1,'p0','v2'),
 '.method public static final nullsLast(Ljava/util/Comparator;)Ljava/util/Comparator;': (2,'p0','v2'),
 '.method public static final then(Ljava/util/Comparator;Ljava/util/Comparator;)Ljava/util/Comparator;': (3,'p0','p1'),
 '.method public static final thenDescending(Ljava/util/Comparator;Ljava/util/Comparator;)Ljava/util/Comparator;': (4,'p0','p1'),
}
for head,(m,a,b) in subs.items():
    i=s.index(head); j=s.index('.end method', i)+len('.end method')
    bb=body(m,a,b)
    if b=='v2': bb=bb.replace('    new-instance v0', '    const/4 v2, 0x0\n    new-instance v0')
    s=s[:i]+head+'\n'+bb+s[j:]
assert 'disallowed odex opcode' not in s
open(D,'w').write(s); print('ok')
