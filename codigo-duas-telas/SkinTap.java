package com.gonzaga.cerradods;

import kotlin.Unit;
import kotlin.jvm.functions.Function0;

/** Ação de toque das telas novas (registrada na lista de toques do painel). */
final class SkinTap implements Function0 {
    final int action, arg;

    SkinTap(int action, int arg) {
        this.action = action;
        this.arg = arg;
    }

    public Object invoke() {
        try { SkinArea.onTap(action, arg); } catch (Throwable e) { }
        return Unit.INSTANCE;
    }
}
