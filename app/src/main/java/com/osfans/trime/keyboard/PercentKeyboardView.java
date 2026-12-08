package com.osfans.trime.keyboard;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import org.luaj.Globals;
import java.util.ArrayList;
import java.util.List;

/** Recompute percentage geometry from the actual parent measure, without recreating keys. */
public abstract class PercentKeyboardView extends KeyboardView {
    private static final class Cell {
        final View view;
        final double x,y,width,height;
        Cell(View view,double x,double y,double width,double height){this.view=view;this.x=x;this.y=y;this.width=width;this.height=height;}
    }
    private final List<Cell> cells=new ArrayList<>();
    protected PercentKeyboardView(Context context,Globals globals){super(context,globals);}
    protected final void addPercentView(View view,double x,double y,double width,double height,boolean behind){
        cells.add(new Cell(view,x,y,width,height));
        addView(view,behind?0:getChildCount(),new FrameLayout.LayoutParams(0,0,Gravity.TOP|Gravity.LEFT));
    }
    @Override protected void onMeasure(int widthSpec,int heightSpec){
        int width=Math.max(0,MeasureSpec.getSize(widthSpec)-getPaddingLeft()-getPaddingRight());
        int height=Math.max(0,MeasureSpec.getSize(heightSpec)-getPaddingTop()-getPaddingBottom());
        for(Cell cell:cells){
            FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)cell.view.getLayoutParams();
            int left=(int)Math.round(width*cell.x/100),top=(int)Math.round(height*cell.y/100);
            lp.leftMargin=left;lp.topMargin=top;
            lp.width=Math.max(0,(int)Math.round(width*(cell.x+cell.width)/100)-left);
            lp.height=Math.max(0,(int)Math.round(height*(cell.y+cell.height)/100)-top);
        }
        super.onMeasure(widthSpec,heightSpec);
    }
}
