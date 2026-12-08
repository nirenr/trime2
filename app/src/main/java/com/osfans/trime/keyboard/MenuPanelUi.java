package com.osfans.trime.keyboard;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.DynamicDrawableSpan;
import android.text.style.ImageSpan;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.luaj.LuaTable;
import org.luaj.LuaValue;
import com.osfans.trime.theme.Style;
import java.io.File;

/** Shared native menu components for the keyboard, file editor preview and UI verification. */
public final class MenuPanelUi {
    public interface Media {
        void icon(TextView target,String name,int color,int pixels);
        void background(View target,String filename);
        void font(TextView target,LuaValue face);
    }
    private final Context context;
    private final LuaValue menu;
    private final Media media;
    public MenuPanelUi(Context context,LuaValue menu,Media media){this.context=context;this.menu=menu;this.media=media;}
    public int dp(float v){return Math.round(context.getResources().getDisplayMetrics().density*v);}
    private LuaValue face(String path){LuaValue v=menu;for(String part:path.split("\\.")){if(!v.istable())return LuaValue.NIL;v=v.get(part);}return v;}
    private int color(LuaValue f,String key,int fallback){return f.istable()?f.get(key).optint(fallback):fallback;}
    private int number(LuaValue f,String key,int fallback){return f.istable()?f.get(key).optint(fallback):fallback;}
    private String string(LuaValue f,String key,String fallback){return f.istable()?f.get(key).optjstring(fallback):fallback;}
    private int ink(LuaValue f){return color(f,"text_color",0xff182230);}
    private int muted(LuaValue f){return color(f,"secondary_text_color",menu.get("secondary_text_color").optint(ink(f)));}
    public static void allowShadows(ViewGroup view){view.setClipChildren(false);view.setClipToPadding(false);view.setClipToOutline(false);}
    public static ScrollView scrollViewport(Context context){
        ScrollView view=new ScrollView(context){
            @Override protected void onScrollChanged(int x,int y,int oldX,int oldY){
                super.onScrollChanged(x,y,oldX,oldY);
                if(getChildCount()>0)LiquidGlassFrameLayout.invalidateGlassTree(getChildAt(0));
            }
            @Override protected void onSizeChanged(int width,int height,int oldWidth,int oldHeight){
                super.onSizeChanged(width,height,oldWidth,oldHeight);
                // Ancestors allow shadows, but scrolled cards must stay below the header.
                setClipBounds(new Rect(0,0,width,height));
            }
        };
        view.setFillViewport(false);view.setClipToPadding(false);return view;
    }
    public static int shadowInset(View view){
        return (int)Math.ceil(maximumElevation(view)*2);
    }
    private static float maximumElevation(View view){
        float elevation=Math.max(0,view.getZ());
        if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++)elevation=Math.max(elevation,maximumElevation(group.getChildAt(i)));}
        return elevation;
    }
    public static void insetShadows(ScrollView viewport,LinearLayout content){
        int inset=shadowInset(content);
        // ScrollView clips its child to that child's bounds. The shadow space must
        // belong to the content itself so the last row can scroll fully into view.
        // Spot shadows project farther downward near the bottom of the screen.
        content.setPadding(inset,inset,inset,inset*2);
        ViewGroup.MarginLayoutParams lp=(ViewGroup.MarginLayoutParams)viewport.getLayoutParams();
        if(lp.leftMargin!=-inset||lp.rightMargin!=-inset){lp.leftMargin=-inset;lp.rightMargin=-inset;viewport.setLayoutParams(lp);}
    }
    public LinearLayout column(){LinearLayout v=new LinearLayout(context);v.setOrientation(LinearLayout.VERTICAL);allowShadows(v);return v;}
    private LinearLayout line(){LinearLayout v=new LinearLayout(context);v.setGravity(Gravity.CENTER_VERTICAL);allowShadows(v);return v;}
    private TextView text(String value,LuaValue face,int size,int textColor){
        TextView view=new TextView(context);view.setText(value);view.setTextSize(size);view.setIncludeFontPadding(false);view.setTextColor(textColor);
        if(face.istable()&&face.get("pressed").istable())view.setTextColor(new ColorStateList(new int[][]{new int[]{android.R.attr.state_pressed},new int[]{}},new int[]{color(face.get("pressed"),"text_color",textColor),textColor}));
        view.setGravity(Gravity.CENTER_VERTICAL);view.setSingleLine(true);view.setEllipsize(TextUtils.TruncateAt.END);view.setDuplicateParentStateEnabled(true);
        if(media!=null)media.font(view,face);return view;
    }
    private GradientDrawable shape(LuaValue f,int fill){GradientDrawable d=new GradientDrawable();d.setColor(fill);d.setCornerRadius(dp(number(f,"corner_radius",6)));int stroke=number(f,"stroke_width",0);if(stroke>0)d.setStroke(dp(stroke),color(f,"stroke_color",0));return d;}
    private void background(View target,LuaValue f){
        LuaValue value=f.istable()?f.get("background"):LuaValue.NIL;
        target.setBackground(shape(f,value.type()==LuaValue.TNUMBER?value.toint():0));
        target.setElevation(dp(number(f,"elevation",0)));
        if(android.os.Build.VERSION.SDK_INT>=28){target.setOutlineAmbientShadowColor(color(f,"shadow_color",0));target.setOutlineSpotShadowColor(color(f,"shadow_color",0));}
        if(value.type()==LuaValue.TSTRING&&media!=null)media.background(target,value.tojstring());
    }
    private View surface(View content,LuaValue f){
        if(!f.get("liquid_glass").optboolean(false))return content;
        LiquidGlassFrameLayout glass=new LiquidGlassFrameLayout(context){
            @Override public void setPressed(boolean pressed){super.setPressed(pressed);setGlassPressed(pressed);}
            @Override public boolean dispatchTouchEvent(MotionEvent event){
                if(event.getActionMasked()==MotionEvent.ACTION_DOWN||event.getActionMasked()==MotionEvent.ACTION_MOVE)setGlassHotspot(event.getX(),event.getY());
                boolean handled=super.dispatchTouchEvent(event);
                if(!isClickable()){
                    if(event.getActionMasked()==MotionEvent.ACTION_DOWN&&handled)setGlassPressed(true);
                    else if(event.getActionMasked()==MotionEvent.ACTION_UP||event.getActionMasked()==MotionEvent.ACTION_CANCEL)setGlassPressed(false);
                }
                return handled;
            }
        };
        allowShadows(glass);glass.configure(new Style(f));glass.setHighlightOnly(f.get("glass_highlight_only").optboolean(false));
        background(glass,f);content.setBackground(null);content.setElevation(0);content.setDuplicateParentStateEnabled(true);
        glass.addView(content,new FrameLayout.LayoutParams(-1,-1));return glass;
    }
    private View activate(View content,LuaValue f,Runnable click){
        View target=surface(content,f);
        if(target==content)background(target,f);LuaValue background=f.get("background");
        if(background.type()!=LuaValue.TSTRING){
            LuaValue pressed=f.get("pressed");StateListDrawable states=new StateListDrawable();
            states.addState(new int[]{android.R.attr.state_pressed},shape(f,color(pressed,"background",color(f,"background",0))));
            states.addState(new int[]{},shape(f,f.get("glass_highlight_only").optboolean(false)&&target instanceof LiquidGlassFrameLayout?0:color(f,"background",0)));target.setBackground(states);
        }
        target.setClickable(true);target.setFocusable(true);target.setOnClickListener(v->{if(click!=null)click.run();});
        return target;
    }
    public TextView icon(String image,int color,int size){
        return icon(image,image,color,size);
    }
    private TextView icon(String image,String fallback,int color,int size){
        TextView view=text("",LuaValue.NIL,size,color);view.setGravity(Gravity.CENTER);view.setContentDescription(null);
        SpannableString span=new SpannableString(" ");span.setSpan(new ImageSpan(new MenuIconDrawable(fallback,color,dp(size)),DynamicDrawableSpan.ALIGN_CENTER),0,1,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);view.setText(span);
        if(media!=null)media.icon(view,image,color,dp(size));return view;
    }
    public View header(boolean choosing,Runnable back,Runnable configure){
        return header(choosing?"切换方案":"菜单",choosing,back,configure);
    }
    public View header(String label,boolean choosing,Runnable back,Runnable configure){
        LuaValue f=face("title");LinearLayout row=line();background(row,f);
        LuaTable actionFace=new LuaTable();for(LuaValue key:f.checktable().keys())actionFace.set(key,f.get(key));actionFace.set("liquid_glass",LuaValue.FALSE);
        TextView backButton=icon(string(f,"back_icon","返回键盘"),ink(f),20);backButton.setDuplicateParentStateEnabled(false);backButton.setContentDescription(choosing?"返回菜单":"返回键盘");activate(backButton,actionFace,back);row.addView(backButton,new LinearLayout.LayoutParams(dp(40),-1));
        TextView title=text(label,f,number(f,"text_size",15),ink(f));row.addView(title,new LinearLayout.LayoutParams(0,-1,1));
        if(!choosing){TextView config=icon(string(f,"config_icon","菜单配置"),ink(f),20);config.setDuplicateParentStateEnabled(false);config.setContentDescription("管理菜单按钮");activate(config,actionFace,configure);row.addView(config,new LinearLayout.LayoutParams(dp(44),-1));}
        return surface(row,f);
    }
    public View choice(String name,String kind,boolean selected,Runnable click){
        View view=schema(name,true,selected,click);
        view.setContentDescription(kind+"："+name+(selected?"，已选择":"，选择此"+kind));return view;
    }
    public View entry(String label,String current,String image,Runnable click){
        LuaValue f=face("entry");LinearLayout tile=column();tile.setGravity(Gravity.CENTER);tile.setPadding(dp(3),dp(3),dp(3),dp(3));
        tile.addView(icon(image,ink(f),22),new LinearLayout.LayoutParams(-1,dp(24)));
        TextView title=text(label,f,number(f,"text_size",12),ink(f));title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(-1,-2);tp.topMargin=dp(2);tile.addView(title,tp);
        TextView value=text(current,f,number(f,"secondary_text_size",11),muted(f));value.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams vp=new LinearLayout.LayoutParams(-1,-2);vp.topMargin=dp(1);tile.addView(value,vp);
        View target=activate(tile,f,click);target.setContentDescription(label+"，当前："+current+"，点击选择");return target;
    }
    public View schema(String name,boolean choice,boolean selected,Runnable click){
        return schema(name,choice,selected,null,click);
    }
    public View resource(String name,String kind,File image,Runnable click){
        View view=schema(name,true,false,image,click);
        view.setContentDescription(kind+"："+name+(kind.equals("工具")?"，打开工具":"，运行脚本"));return view;
    }
    private View schema(String name,boolean choice,boolean selected,File image,Runnable click){
        LuaValue f=face("schema");LinearLayout row=line();row.setPadding(dp(12),dp(6),dp(10),dp(6));
        TextView mark;
        if(choice){
            String display=name==null?"":name.trim();
            String initial=display.isEmpty()?"?":display.substring(0,display.offsetByCodePoints(0,1));
            mark=text(initial,f,20,color(f,"icon_color",ink(f)));mark.setGravity(Gravity.CENTER);
            mark.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        }else mark=icon(string(f,"icon","方案切换"),color(f,"icon_color",ink(f)),20);
        if(image!=null){
            Bitmap bitmap=resourceIcon(image,dp(34));
            if(bitmap!=null){
                BitmapDrawable drawable=new BitmapDrawable(context.getResources(),bitmap);
                float scale=Math.min(dp(34)/(float)bitmap.getWidth(),dp(34)/(float)bitmap.getHeight());
                drawable.setBounds(0,0,Math.max(1,Math.round(bitmap.getWidth()*scale)),Math.max(1,Math.round(bitmap.getHeight()*scale)));
                SpannableString span=new SpannableString(" ");span.setSpan(new ImageSpan(drawable,DynamicDrawableSpan.ALIGN_CENTER),0,1,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);mark.setText(span);
            }
        }
        mark.setBackground(shape(new LuaTable(),color(f,"icon_background_color",0)));row.addView(mark,new LinearLayout.LayoutParams(dp(34),dp(34)));
        LinearLayout copy=column();copy.setDuplicateParentStateEnabled(true);copy.setGravity(Gravity.CENTER_VERTICAL);LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,-1,1);cp.leftMargin=dp(10);cp.rightMargin=dp(6);row.addView(copy,cp);
        if(!choice)copy.addView(text("输入方案",f,number(f,"label_text_size",11),muted(f)),new LinearLayout.LayoutParams(-1,-2));
        copy.addView(text(name,f,number(f,"text_size",15),ink(f)),new LinearLayout.LayoutParams(-1,-2));
        row.addView(icon(choice?(selected?"已选方案":""):"切换方案",muted(f),17),new LinearLayout.LayoutParams(dp(20),-1));
        if(choice&&!selected)row.getChildAt(2).setVisibility(View.INVISIBLE);
        View target=activate(row,f,click);target.setContentDescription(choice?name+(selected?"，已选择":"，选择此方案"):"切换输入方案，当前："+name);
        if(target instanceof LiquidGlassFrameLayout&&f.get("glass_highlight_only").optboolean(false))target.setSelected(choice&&selected);
        return target;
    }
    private static Bitmap resourceIcon(File file,int pixels){
        try{
            BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;
            BitmapFactory.decodeFile(file.getAbsolutePath(),bounds);
            if(bounds.outWidth<=0||bounds.outHeight<=0)return null;
            BitmapFactory.Options options=new BitmapFactory.Options();options.inSampleSize=1;
            while(Math.max(bounds.outWidth,bounds.outHeight)/options.inSampleSize>pixels*2)options.inSampleSize*=2;
            return BitmapFactory.decodeFile(file.getAbsolutePath(),options);
        }catch(RuntimeException error){return null;}
    }
    public void options(LinearLayout parent,String[][] states,Runnable[] clicks,int height,int spacing){
        int index=0;
        for(int count:MenuStyle.switchRowSizes(states.length)){
            LinearLayout row=line();
            LinearLayout.LayoutParams rowLp=new LinearLayout.LayoutParams(-1,height);rowLp.bottomMargin=spacing;parent.addView(row,rowLp);
            for(int i=0;i<count;i++,index++){
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);lp.setMargins(dp(3),0,dp(3),0);
                row.addView(option(states[index][0],states[index][1],clicks==null?null:clicks[index]),lp);
            }
        }
    }
    public View option(String current,String next,Runnable click){
        LuaValue f=face("switch");LinearLayout tile=column();tile.setGravity(Gravity.CENTER);tile.setPadding(dp(2),dp(3),dp(2),dp(3));
        TextView label=text(current,f,number(f,"text_size",14),ink(f));label.setGravity(Gravity.CENTER);tile.addView(label,new LinearLayout.LayoutParams(-1,-2));
        if(!next.isEmpty()){
            TextView alternate=text("↔ "+next,f,number(f,"secondary_text_size",11),muted(f));alternate.setGravity(Gravity.CENTER);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(3);tile.addView(alternate,lp);
        }
        View target=activate(tile,f,click);target.setContentDescription("方案开关，当前："+current+(next.isEmpty()?"":"，点击切换为："+next));return target;
    }
    public View tile(String label,String image,LuaValue buttonFace,Runnable click){
        return tile(label,image,buttonFace,null,click);
    }
    public View tile(String label,String image,LuaValue buttonFace,Boolean enabled,Runnable click){
        return tile(label,image,image,buttonFace,enabled,click);
    }
    public View tile(String label,String image,String fallback,LuaValue buttonFace,Boolean enabled,Runnable click){
        LuaValue f=buttonFace.istable()?buttonFace:face("key");LinearLayout tile=new LinearLayout(context){
            @Override protected void onMeasure(int widthSpec,int heightSpec){
                if(getChildCount()>0){android.view.ViewGroup.LayoutParams lp=getChildAt(0).getLayoutParams();int requested=dp(Math.max(12,Math.min(80,menu.get("icon_width").optint(48))));lp.width=View.MeasureSpec.getMode(widthSpec)==View.MeasureSpec.UNSPECIFIED?requested:Math.min(requested,Math.max(0,View.MeasureSpec.getSize(widthSpec)-getPaddingLeft()-getPaddingRight()));}
                super.onMeasure(widthSpec,heightSpec);
            }
        };allowShadows(tile);tile.setOrientation(LinearLayout.VERTICAL);tile.setGravity(Gravity.CENTER);tile.setPadding(dp(3),dp(3),dp(3),dp(3));
        int iconSize=Math.max(12,Math.min(64,menu.get("icon_size").optint(24)));
        int iconHeight=Math.max(iconSize,Math.min(80,menu.get("icon_height").optint(24)));
        TextView picture=icon(image,fallback,ink(f),iconSize);picture.setDuplicateParentStateEnabled(true);
        int plateWidth=Math.max(iconSize+12,Math.min(80,menu.get("icon_width").optint(48)));
        if(enabled==null)tile.addView(picture,new LinearLayout.LayoutParams(dp(plateWidth),dp(iconHeight)));
        else{
            FrameLayout iconArea=new FrameLayout(context);iconArea.setDuplicateParentStateEnabled(true);
            iconArea.addView(picture,new FrameLayout.LayoutParams(dp(plateWidth),-1,Gravity.CENTER));
            int accent=ink(f),onInk=Color.red(accent)*.299+Color.green(accent)*.587+Color.blue(accent)*.114>150?Color.BLACK:Color.WHITE;
            TextView badge=text(enabled?"开":"关",LuaValue.NIL,9,enabled?onInk:muted(f));badge.setGravity(Gravity.CENTER);badge.setPadding(dp(3),0,dp(3),0);badge.setMinWidth(dp(18));
            GradientDrawable plate=new GradientDrawable();plate.setCornerRadius(dp(5));plate.setColor(enabled?accent:Color.TRANSPARENT);if(!enabled)plate.setStroke(dp(1),muted(f));badge.setBackground(plate);badge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            iconArea.addView(badge,new FrameLayout.LayoutParams(-2,dp(15),Gravity.TOP|Gravity.RIGHT));tile.addView(iconArea,new LinearLayout.LayoutParams(-1,dp(iconHeight)));
        }
        if(menu.get("show_labels").optboolean(true)){
            TextView caption=text(label,f,number(f,"text_size",12),ink(f));caption.setGravity(Gravity.CENTER);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(3);tile.addView(caption,lp);
        }
        // Icon and caption share one card, including its pressed background and touch target.
        View target=activate(tile,f,click);target.setContentDescription(enabled==null?label:label+(enabled?"，已开启，点击关闭":"，已关闭，点击开启"));
        if(enabled!=null){target.setActivated(enabled);if(android.os.Build.VERSION.SDK_INT>=30)target.setStateDescription(enabled?"已开启":"已关闭");}
        return target;
    }
    public View divider(){View line=new View(context);line.setBackgroundColor(menu.get("divider_color").optint(0x22607188));return line;}
}
