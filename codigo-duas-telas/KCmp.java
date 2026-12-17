package com.gonzaga.cerradods;

import java.util.Comparator;
import kotlin.jvm.functions.Function1;

/**
 * Substitui os comparadores com lambda de kotlin.comparisons que o compilador original
 * deixou quebrados (o Android recusava a classe inteira com VerifyError).
 * modo 0 compareBy, 1 nullsFirst, 2 nullsLast, 3 then, 4 thenDescending.
 */
@SuppressWarnings({"rawtypes", "unchecked"})
public final class KCmp implements Comparator {
    final int mode; final Object a, b;

    public KCmp(int mode, Object a, Object b) { this.mode = mode; this.a = a; this.b = b; }

    static int cv(Object x, Object y) {
        if (x == y) return 0;
        if (x == null) return -1;
        if (y == null) return 1;
        return ((Comparable) x).compareTo(y);
    }

    public int compare(Object x, Object y) {
        switch (mode) {
            case 0: {
                Object[] s = (Object[]) a;
                for (Object f : s) {
                    int r = cv(((Function1) f).invoke(x), ((Function1) f).invoke(y));
                    if (r != 0) return r;
                }
                return 0;
            }
            case 1:
                if (x == y) return 0;
                if (x == null) return -1;
                if (y == null) return 1;
                return ((Comparator) a).compare(x, y);
            case 2:
                if (x == y) return 0;
                if (x == null) return 1;
                if (y == null) return -1;
                return ((Comparator) a).compare(x, y);
            case 3: {
                int r = ((Comparator) a).compare(x, y);
                return r != 0 ? r : ((Comparator) b).compare(x, y);
            }
            default: {
                int r = ((Comparator) a).compare(x, y);
                return r != 0 ? r : ((Comparator) b).compare(y, x);
            }
        }
    }
}
