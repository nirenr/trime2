package com.osfans.trime.ui;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;

/** Paint behind the system's IME navigation controls when bar colors are transparent. */
public final class ImeNavigationBackground {
    private final Window window;
    private Surface surface;
    private boolean active;
    private int originalAppearance;

    public ImeNavigationBackground(Window window){this.window=window;}

    public void show(int color){
        View decor=window.getDecorView();
        if(!(decor instanceof ViewGroup))return;
        if(!active){
            originalAppearance=Build.VERSION.SDK_INT>=30&&window.getInsetsController()!=null
                    ?window.getInsetsController().getSystemBarsAppearance()&WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                    :decor.getSystemUiVisibility()&View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            active=true;
        }
        if(surface==null){
            surface=new Surface(decor);
            surface.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            surface.setOnApplyWindowInsetsListener((view,insets)->{surface.insets(insets);return insets;});
        }
        if(surface.getParent()!=decor){
            if(surface.getParent() instanceof ViewGroup)((ViewGroup)surface.getParent()).removeView(surface);
            // The framework's IME buttons and the input contents remain above this surface.
            ((ViewGroup)decor).addView(surface,0,new FrameLayout.LayoutParams(-1,-1));
            surface.requestApplyInsets();
        }
        surface.paint.setColor(color);surface.invalidate();
        if(Build.VERSION.SDK_INT>=23&&decor.getRootWindowInsets()!=null)surface.insets(decor.getRootWindowInsets());
        boolean darkIcons=light(color);
        if(Build.VERSION.SDK_INT>=30&&window.getInsetsController()!=null){
            window.getInsetsController().setSystemBarsAppearance(darkIcons?WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS:0,WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        }else if(Build.VERSION.SDK_INT>=26){
            int flags=decor.getSystemUiVisibility();
            decor.setSystemUiVisibility(darkIcons?flags|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR:flags&~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
    }

    public void hide(){
        if(surface!=null&&surface.getParent() instanceof ViewGroup)((ViewGroup)surface.getParent()).removeView(surface);
        if(!active)return;
        active=false;
        if(Build.VERSION.SDK_INT>=30&&window.getInsetsController()!=null){
            window.getInsetsController().setSystemBarsAppearance(originalAppearance,WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        }else if(Build.VERSION.SDK_INT>=26){
            View decor=window.getDecorView();
            decor.setSystemUiVisibility(decor.getSystemUiVisibility()&~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR|originalAppearance);
        }
    }

    private static boolean light(int color){
        double luminance=0;
        int[] components={Color.red(color),Color.green(color),Color.blue(color)};
        double[] weights={.2126,.7152,.0722};
        for(int i=0;i<3;i++){double v=components[i]/255.;luminance+=weights[i]*(v<=.04045?v/12.92:Math.pow((v+.055)/1.055,2.4));}
        return luminance>.179;
    }

    private static final class Surface extends View {
        private final Paint paint=new Paint();
        private int left,right,bottom;
        Surface(View decor){super(decor.getContext());}
        void insets(WindowInsets insets){
            if(Build.VERSION.SDK_INT>=30){
                android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars());
                left=bars.left;right=bars.right;bottom=bars.bottom;
            }else{left=insets.getSystemWindowInsetLeft();right=insets.getSystemWindowInsetRight();bottom=insets.getSystemWindowInsetBottom();}
            invalidate();
        }
        @Override protected void onDraw(Canvas canvas){
            super.onDraw(canvas);
            if(bottom>0)canvas.drawRect(0,Math.max(0,getHeight()-bottom),getWidth(),getHeight(),paint);
            if(left>0)canvas.drawRect(0,0,left,getHeight(),paint);
            if(right>0)canvas.drawRect(Math.max(0,getWidth()-right),0,getWidth(),getHeight(),paint);
        }
    }
}
