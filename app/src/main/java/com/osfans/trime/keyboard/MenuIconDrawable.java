package com.osfans.trime.keyboard;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/** Native line-icon fallback; theme PNGs with the same name take precedence. */
public final class MenuIconDrawable extends Drawable {
    private final String name;
    private final String fallbackText;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int size;
    public MenuIconDrawable(String name,int color,int size){this(name,name,color,size);}
    public MenuIconDrawable(String name,String fallbackText,int color,int size){this.name=name;this.fallbackText=fallbackText;this.size=size;paint.setColor(color);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.6f);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);setBounds(0,0,size,size);}
    private void modeKeyboard(Canvas c,float left,float top,float right,float bottom){
        c.drawRoundRect(left,top,right,bottom,1.6f,1.6f,paint);
        float width=right-left,height=bottom-top;
        paint.setStyle(Paint.Style.FILL);
        for(int row=0;row<2;row++)for(int col=0;col<3;col++)
            c.drawCircle(left+width*(col+1)/4,top+height*(.28f+row*.22f),.52f,paint);
        paint.setStyle(Paint.Style.STROKE);
        c.drawLine(left+width*.32f,top+height*.77f,left+width*.68f,top+height*.77f,paint);
    }
    private void modeIcon(Canvas c,boolean floating,boolean enabled){
        // The keyboard depicts the current layout; arrows depict the next action.
        c.drawRoundRect(3,2,21,22,2.6f,2.6f,paint);
        if(!enabled){
            modeKeyboard(c,5.5f,11,18.5f,19);
            if(floating){
                c.drawLine(12,5,12,9,paint);
                c.drawLine(10,7,12,5,paint);c.drawLine(12,5,14,7,paint);
            }else{
                c.drawLine(6,7,10,7,paint);
                c.drawLine(8,5,10,7,paint);c.drawLine(10,7,8,9,paint);
                c.drawLine(14,7,18,7,paint);
                c.drawLine(16,5,14,7,paint);c.drawLine(14,7,16,9,paint);
            }
        }else if(floating){
            modeKeyboard(c,6.5f,6,17.5f,14);
            c.drawLine(12,16,12,20,paint);
            c.drawLine(10,18,12,20,paint);c.drawLine(12,20,14,18,paint);
        }else{
            modeKeyboard(c,12,11,18.5f,19);
            c.drawLine(6,15,9,15,paint);
            c.drawLine(7.5f,13.5f,6,15,paint);c.drawLine(6,15,7.5f,16.5f,paint);
        }
    }
    private void stateText(Canvas c,String text){
        if(text.isEmpty())text="?";
        if(text.codePointCount(0,text.length())>4)text=text.substring(0,text.offsetByCodePoints(0,1))+text.substring(text.offsetByCodePoints(text.length(),-1));
        paint.setStyle(Paint.Style.FILL);paint.setTextAlign(Paint.Align.CENTER);paint.setTextSize(18);paint.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        float width=paint.measureText(text);if(width>22)paint.setTextSize(18*22/width);
        Paint.FontMetrics fm=paint.getFontMetrics();c.drawText(text,12,12-(fm.ascent+fm.descent)/2,paint);paint.setStyle(Paint.Style.STROKE);
    }
    private String firstGlyph(String text){
        if(text==null||text.isEmpty())return "?";
        int end=text.offsetByCodePoints(0,1);
        return text.substring(0,end);
    }
    @Override public void draw(Canvas c){c.save();c.translate(getBounds().left,getBounds().top);c.scale(getBounds().width()/24f,getBounds().height()/24f);
        String glyph=name.startsWith("state:")?name.substring(6):name;
        if(name.startsWith("initial:")){
            String label=name.substring(8).trim(),initial=label.isEmpty()?"?":label.substring(0,label.offsetByCodePoints(0,1));
            paint.setStyle(Paint.Style.FILL);paint.setTextAlign(Paint.Align.CENTER);paint.setTextSize(18);paint.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
            Paint.FontMetrics fm=paint.getFontMetrics();c.drawText(initial,12,12-(fm.ascent+fm.descent)/2,paint);paint.setStyle(Paint.Style.STROKE);c.restore();return;
        }
        switch(glyph){
            case "单手":case "单手开":case "单手关":{
                modeIcon(c,false,!glyph.equals("单手关"));break;
            }
            case "悬浮":case "悬浮开":case "悬浮关":{
                modeIcon(c,true,!glyph.equals("悬浮关"));break;
            }
            case "音效开":case "音效关":case "有音效":case "无音效":{
                Path speaker=new Path();speaker.moveTo(3,9);speaker.lineTo(7,9);speaker.lineTo(12,5);speaker.lineTo(12,19);speaker.lineTo(7,15);speaker.lineTo(3,15);speaker.close();c.drawPath(speaker,paint);
                if(glyph.equals("音效开")||glyph.equals("有音效")){c.drawArc(11,8,19,16,-55,110,false,paint);c.drawArc(9,4,23,20,-55,110,false,paint);}
                else{c.drawLine(16,9,22,15,paint);c.drawLine(22,9,16,15,paint);}break;
            }
            case "振动开":case "振动关":case "有振动":case "无振动":case "有震动":case "无震动":{
                c.drawRoundRect(8,4,16,20,2,2,paint);c.drawPoint(12,17,paint);
                if(glyph.equals("振动开")||glyph.equals("有振动")||glyph.equals("有震动")){
                    Path waves=new Path();waves.moveTo(4,7);waves.lineTo(2,10);waves.lineTo(4,13);waves.lineTo(2,16);waves.moveTo(20,7);waves.lineTo(22,10);waves.lineTo(20,13);waves.lineTo(22,16);c.drawPath(waves,paint);
                }else c.drawLine(3,3,21,21,paint);break;
            }
            case "AI手写":case "AI手写识别（测试）":{
                Path pen=new Path();pen.moveTo(4,16);pen.lineTo(16,4);pen.lineTo(20,8);
                pen.lineTo(8,20);pen.lineTo(3,21);pen.close();c.drawPath(pen,paint);
                c.drawLine(14,6,18,10,paint);c.drawLine(12,21,21,21,paint);break;
            }
            case "云输入设置":case "云输入":case "云输入开":case "云输入关":{
                Path cloud=new Path();cloud.moveTo(6,18);cloud.cubicTo(0,18,0,10,6,10);cloud.cubicTo(6,2,17,2,18,10);cloud.cubicTo(24,10,24,18,18,18);cloud.close();c.drawPath(cloud,paint);
                if(glyph.equals("云输入关")){c.drawLine(3,3,21,21,paint);}else{c.drawLine(8,12,11,15,paint);c.drawLine(11,15,16,10,paint);}break;
            }
            case "云词历史开":case "云词历史关":{
                c.drawArc(4,4,21,21,-140,310,false,paint);c.drawLine(3,4,3,10,paint);c.drawLine(3,10,9,10,paint);
                c.drawLine(12,7,12,13,paint);c.drawLine(12,13,16,15,paint);
                if(glyph.equals("云词历史关"))c.drawLine(3,3,21,21,paint);break;
            }
            case "AI云输入":case "AI云输入开":case "AI云输入关":{
                Path cloud=new Path();cloud.moveTo(5,18);cloud.cubicTo(0,18,0,10,5,10);cloud.cubicTo(5,2,17,2,18,10);cloud.cubicTo(24,10,24,18,19,18);c.drawPath(cloud,paint);
                paint.setStyle(Paint.Style.FILL);paint.setTextAlign(Paint.Align.CENTER);paint.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));paint.setTextSize(7);c.drawText("AI",12,15,paint);paint.setStyle(Paint.Style.STROKE);
                if(glyph.equals("AI云输入关"))c.drawLine(3,3,21,21,paint);
                else {c.drawLine(17,21,19,23,paint);c.drawLine(19,23,23,19,paint);}break;
            }
            case "飘雪":case "飘雪开":case "飘雪关":
                c.drawCircle(12,12,2.5f,paint);c.drawLine(12,3,12,21,paint);c.drawLine(3,12,21,12,paint);
                c.drawLine(5.6f,5.6f,18.4f,18.4f,paint);c.drawLine(18.4f,5.6f,5.6f,18.4f,paint);
                if(glyph.equals("飘雪关"))c.drawLine(3,3,21,21,paint);break;
            case "下雨":case "下雨开":case "下雨关":case "键盘下雨":{
                c.drawLine(7,5,4,12,paint);c.drawLine(13,3,10,10,paint);c.drawLine(19,5,16,12,paint);
                if(glyph.equals("下雨关"))c.drawLine(3,3,21,21,paint);break;
            }
            case "键盘特效":case "星光":case "星光开":case "星光关":case "星光闪烁":{
                c.drawLine(12,2,12,22,paint);c.drawLine(2,12,22,12,paint);c.drawLine(5,5,19,19,paint);c.drawLine(19,5,5,19,paint);
                if(glyph.equals("星光关"))c.drawLine(3,3,21,21,paint);break;
            }
            case "流星":case "流星开":case "流星关":case "流星划过":{
                c.drawLine(4,19,16,7,paint);c.drawLine(4,19,4,14,paint);c.drawLine(4,19,9,19,paint);c.drawCircle(18,6,2,paint);
                if(glyph.equals("流星关"))c.drawLine(3,3,21,21,paint);break;
            }
            case "萤火虫":case "萤火虫开":case "萤火虫关":{
                c.drawCircle(12,12,4,paint);c.drawCircle(12,12,8,paint);c.drawLine(3,3,6,6,paint);c.drawLine(18,18,21,21,paint);
                if(glyph.equals("萤火虫关"))c.drawLine(3,3,21,21,paint);break;
            }
            case "樱花":case "樱花开":case "樱花关":case "樱花飘落":{
                for(int i=0;i<5;i++){double a=-Math.PI/2+i*Math.PI*2/5;c.drawCircle(12+(float)Math.cos(a)*4.5f,12+(float)Math.sin(a)*4.5f,3,paint);}c.drawCircle(12,12,1.5f,paint);
                if(glyph.equals("樱花关"))c.drawLine(3,3,21,21,paint);break;
            }
            case "全屏开":case "全屏关":{
                c.drawRect(3,3,21,21,paint);c.drawLine(7,3,7,21,paint);c.drawLine(17,3,17,21,paint);c.drawLine(3,7,21,7,paint);c.drawLine(3,17,21,17,paint);
                if(glyph.equals("全屏关"))c.drawLine(3,3,21,21,paint);break;
            }
            case "全部关闭":c.drawCircle(12,12,9,paint);c.drawLine(5,19,19,5,paint);break;
            case "state-off":case "state-on":c.drawRoundRect(2,6,22,18,6,6,paint);if(name.equals("state-on"))paint.setStyle(Paint.Style.FILL);c.drawCircle(name.equals("state-on")?16:8,12,3,paint);paint.setStyle(Paint.Style.STROKE);break;
            case "脚本":c.drawRoundRect(3,3,21,21,3,3,paint);c.drawLine(9,8,6,12,paint);c.drawLine(6,12,9,16,paint);c.drawLine(15,8,18,12,paint);c.drawLine(18,12,15,16,paint);break;
            case "工具":c.drawRoundRect(3,7,21,21,2,2,paint);c.drawRoundRect(8,3,16,7,1,1,paint);c.drawLine(3,12,21,12,paint);c.drawLine(10,11,10,15,paint);c.drawLine(14,11,14,15,paint);c.drawLine(10,15,14,15,paint);break;
            case "方案组":case "folder":Path folder=new Path();folder.moveTo(3,7);folder.lineTo(3,5);folder.quadTo(3,3,5,3);folder.lineTo(10,3);folder.lineTo(13,6);folder.lineTo(20,6);folder.quadTo(22,6,22,8);folder.lineTo(19,20);folder.lineTo(3,20);folder.close();c.drawPath(folder,paint);c.drawLine(3,10,21,10,paint);break;
            case "输入方案":c.drawLine(3,6,15,6,paint);c.drawLine(9,3,9,6,paint);c.drawLine(5,9,13,17,paint);c.drawLine(13,6,5,17,paint);c.drawLine(15,21,19,11,paint);c.drawLine(19,11,23,21,paint);c.drawLine(17,17,21,17,paint);break;
            case "lock":c.drawRoundRect(6,10,18,21,2,2,paint);c.drawArc(8,3,16,15,180,180,false,paint);c.drawLine(12,14,12,17,paint);break;
            case "方案开关":case "toggle":c.drawRoundRect(2,6,22,18,6,6,paint);c.drawCircle(8,12,3,paint);break;
            case "plus":c.drawRoundRect(3,3,21,21,3,3,paint);c.drawLine(7,12,17,12,paint);c.drawLine(12,7,12,17,paint);break;
            case "方案切换":case "languages":c.drawLine(3,6,15,6,paint);c.drawLine(9,3,9,6,paint);c.drawLine(5,9,13,17,paint);c.drawLine(13,6,5,17,paint);c.drawLine(15,21,19,11,paint);c.drawLine(19,11,23,21,paint);c.drawLine(17,17,21,17,paint);break;
            case "返回键盘":case "arrow-left":c.drawLine(20,12,4,12,paint);c.drawLine(4,12,10,6,paint);c.drawLine(4,12,10,18,paint);break;
            case "切换方案":case "chevrons-up-down":c.drawLine(8,8,12,4,paint);c.drawLine(12,4,16,8,paint);c.drawLine(8,16,12,20,paint);c.drawLine(12,20,16,16,paint);break;
            case "已选方案":case "check":c.drawLine(5,12,10,17,paint);c.drawLine(10,17,20,7,paint);break;
            case "日期":c.drawRoundRect(3,5,21,21,2,2,paint);c.drawLine(3,10,21,10,paint);c.drawLine(8,2,8,7,paint);c.drawLine(16,2,16,7,paint);break;
            case "收藏":case "星标":Path star=new Path();for(int i=0;i<10;i++){double a=-Math.PI/2+i*Math.PI/5;float r=i%2==0?10:4.5f;float x=12+(float)Math.cos(a)*r,y=12+(float)Math.sin(a)*r;if(i==0)star.moveTo(x,y);else star.lineTo(x,y);}star.close();c.drawPath(star,paint);break;
            case "快捷键":c.drawRoundRect(2,5,22,19,3,3,paint);c.drawLine(6,10,18,10,paint);c.drawLine(7,14,17,14,paint);break;
            case "菜单配置":case "设置":c.drawLine(3,7,21,7,paint);c.drawLine(3,17,21,17,paint);c.drawCircle(8,7,3,paint);c.drawCircle(16,17,3,paint);break;
            case "主题":case "主題":c.drawRoundRect(3,3,21,21,3,3,paint);c.drawCircle(8,8,2,paint);Path hill=new Path();hill.moveTo(4,18);hill.lineTo(10,12);hill.lineTo(14,15);hill.lineTo(20,9);c.drawPath(hill,paint);break;
            case "配色":case "样式":c.drawOval(3,3,21,21,paint);c.drawCircle(8,8,1,paint);c.drawCircle(14,6,1,paint);c.drawCircle(18,11,1,paint);c.drawCircle(9,15,2,paint);break;
            case "剪贴板":case "粘贴":c.drawRoundRect(5,5,19,22,2,2,paint);c.drawRoundRect(8,2,16,7,1,1,paint);break;
            case "符号":c.drawLine(9,3,7,21,paint);c.drawLine(17,3,15,21,paint);c.drawLine(3,9,21,9,paint);c.drawLine(3,15,21,15,paint);break;
            case "语音":case "语 音":c.drawRoundRect(9,2,15,15,3,3,paint);c.drawArc(5,6,19,20,0,180,false,paint);c.drawLine(12,20,12,23,paint);break;
            case "撤销":Path undo=new Path();undo.moveTo(8,5);undo.lineTo(3,10);undo.lineTo(8,15);c.drawPath(undo,paint);c.drawArc(3,10,21,24,180,220,false,paint);break;
            case "▽":case "收起":Path down=new Path();down.moveTo(5,9);down.lineTo(12,16);down.lineTo(19,9);c.drawPath(down,paint);break;
            // Unknown names are menu labels without a matching image or
            // built-in glyph. Use their first character as the fallback so
            // long labels never become a cramped full-name icon.
            default:stateText(c,firstGlyph(name.startsWith("state:")?glyph:fallbackText));break;
        }c.restore();
    }
    @Override public int getIntrinsicWidth(){return size;}@Override public int getIntrinsicHeight(){return size;}
    @Override public void setAlpha(int value){paint.setAlpha(value);}@Override public void setColorFilter(ColorFilter value){paint.setColorFilter(value);}@Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
