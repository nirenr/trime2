package com.osfans.trime.keyboard;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/** Native line-icon fallback; theme PNGs with the same name take precedence. */
public final class MenuIconDrawable extends Drawable {
    private final String name;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int size;
    public MenuIconDrawable(String name,int color,int size){this.name=name;this.size=size;paint.setColor(color);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.6f);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);setBounds(0,0,size,size);}
    @Override public void draw(Canvas c){c.save();c.translate(getBounds().left,getBounds().top);c.scale(getBounds().width()/24f,getBounds().height()/24f);
        if(name.startsWith("initial:")){
            String label=name.substring(8).trim(),initial=label.isEmpty()?"?":label.substring(0,label.offsetByCodePoints(0,1));
            paint.setStyle(Paint.Style.FILL);paint.setTextAlign(Paint.Align.CENTER);paint.setTextSize(18);paint.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
            Paint.FontMetrics fm=paint.getFontMetrics();c.drawText(initial,12,12-(fm.ascent+fm.descent)/2,paint);paint.setStyle(Paint.Style.STROKE);c.restore();return;
        }
        switch(name){
            case "state-off":case "state-on":c.drawRoundRect(2,6,22,18,6,6,paint);if(name.equals("state-on"))paint.setStyle(Paint.Style.FILL);c.drawCircle(name.equals("state-on")?16:8,12,3,paint);paint.setStyle(Paint.Style.STROKE);break;
            case "脚本":c.drawRoundRect(3,3,21,21,3,3,paint);c.drawLine(9,8,6,12,paint);c.drawLine(6,12,9,16,paint);c.drawLine(15,8,18,12,paint);c.drawLine(18,12,15,16,paint);break;
            case "工具":c.drawRoundRect(3,7,21,21,2,2,paint);c.drawRoundRect(8,3,16,7,1,1,paint);c.drawLine(3,12,21,12,paint);c.drawLine(10,11,10,15,paint);c.drawLine(14,11,14,15,paint);c.drawLine(10,15,14,15,paint);break;
            case "方案组":case "folder":Path folder=new Path();folder.moveTo(3,7);folder.lineTo(3,5);folder.quadTo(3,3,5,3);folder.lineTo(10,3);folder.lineTo(13,6);folder.lineTo(20,6);folder.quadTo(22,6,22,8);folder.lineTo(19,20);folder.lineTo(3,20);folder.close();c.drawPath(folder,paint);c.drawLine(3,10,21,10,paint);break;
            case "输入方案":c.drawLine(3,6,15,6,paint);c.drawLine(9,3,9,6,paint);c.drawLine(5,9,13,17,paint);c.drawLine(13,6,5,17,paint);c.drawLine(15,21,19,11,paint);c.drawLine(19,11,23,21,paint);c.drawLine(17,17,21,17,paint);break;
            case "lock":c.drawRoundRect(6,10,18,21,2,2,paint);c.drawArc(8,3,16,15,180,180,false,paint);c.drawLine(12,14,12,17,paint);break;
            case "toggle":c.drawRoundRect(2,6,22,18,6,6,paint);c.drawCircle(8,12,3,paint);break;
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
            case "单手":c.drawRoundRect(3,3,21,21,2,2,paint);c.drawLine(15,3,15,21,paint);c.drawLine(8,8,11,12,paint);c.drawLine(11,12,8,16,paint);break;
            case "悬浮":c.drawRoundRect(3,3,21,21,2,2,paint);c.drawLine(3,9,21,9,paint);c.drawLine(9,9,9,21,paint);break;
            case "符号":c.drawLine(9,3,7,21,paint);c.drawLine(17,3,15,21,paint);c.drawLine(3,9,21,9,paint);c.drawLine(3,15,21,15,paint);break;
            case "语音":case "语 音":c.drawRoundRect(9,2,15,15,3,3,paint);c.drawArc(5,6,19,20,0,180,false,paint);c.drawLine(12,20,12,23,paint);break;
            case "撤销":Path undo=new Path();undo.moveTo(8,5);undo.lineTo(3,10);undo.lineTo(8,15);c.drawPath(undo,paint);c.drawArc(3,10,21,24,180,220,false,paint);break;
            case "▽":case "收起":Path down=new Path();down.moveTo(5,9);down.lineTo(12,16);down.lineTo(19,9);c.drawPath(down,paint);break;
            default:c.drawRoundRect(3,4,21,18,3,3,paint);c.drawLine(5,18,5,22,paint);c.drawLine(5,22,10,18,paint);break;
        }c.restore();
    }
    @Override public int getIntrinsicWidth(){return size;}@Override public int getIntrinsicHeight(){return size;}
    @Override public void setAlpha(int value){paint.setAlpha(value);}@Override public void setColorFilter(ColorFilter value){paint.setColorFilter(value);}@Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
