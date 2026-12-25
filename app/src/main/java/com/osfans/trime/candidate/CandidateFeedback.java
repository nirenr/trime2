/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.candidate;

import android.os.VibrationEffect;
import android.view.HapticFeedbackConstants;
import android.view.SoundEffectConstants;
import android.view.View;
import com.osfans.trime.theme.KeyStyle;
import com.osfans.trime.theme.ThemeManager;

/** Click feedback only: scrolling, selection by hardware keys and cancelled touches stay silent. */
public final class CandidateFeedback {
    private CandidateFeedback() {}
    public static void bind(View view){view.setSoundEffectsEnabled(false);}
    public static KeyStyle style(){return ThemeManager.getStyle().getKeyStyle("candidate");}
    public static void play(View view,KeyStyle style){
        if(style.isVibrationEnabled()){
            VibrationEffect effect=style.getVibrationEffect();
            if(effect!=null)ThemeManager.vibrate(effect);
            else view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP,HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
        }
        if(style.isSoundEnabled()){
            int sound=style.getSoundEffect();
            if(sound>0)ThemeManager.play(sound);
            else {
                boolean previous=view.isSoundEffectsEnabled();
                view.setSoundEffectsEnabled(true);
                try{view.playSoundEffect(SoundEffectConstants.CLICK);}finally{view.setSoundEffectsEnabled(previous);}
            }
        }
    }
}
