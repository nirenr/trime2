package com.osfans.trime.editor;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.util.*;
import java.util.function.Consumer;

/** The approved menu-button manager: fixed controls, editable grid, catalog and inline form. */
final class MenuButtonEditorView extends LinearLayout {
    interface Host {
        boolean remove(int index);
        boolean move(int from,int to);
        boolean add(String catalogId);
        boolean apply(int index,boolean adding,String label,String icon,String kind,String payload);
        boolean isStateToggle(String kind,String payload);
        void chooseEvent(Consumer<String> result);
        MenuButtonConfig.Presentation describeEvent(String event);
        MenuButtonConfig.Presentation describeAction(String kind,String payload);
        void chooseTarget(String kind,Consumer<String> result);
        void chooseImage(String current,int index,String label,String kind,String payload,Consumer<String> result);
        void bindImage(TextView target,String name,int color,int size);
    }
    private final EditorAppearance ui;
    private final Host host;
    private final LinearLayout grid,catalog,form,actions;
    private final TextView count,selectedName,formHeading;
    private final Button previous,next,edit,submit;
    private final Button formToggle;
    private final EditText name,content;
    private final Spinner kind;
    private final Button icon;
    private final TextView contentLabel;
    private final Button eventPicker;
    private List<MenuButtonConfig.Item> items=Collections.emptyList();
    private int selected=1,editingIndex=-1;
    private boolean filling,busy;
    private String iconName=MenuButtonConfig.DEFAULT_ICON;
    private final String[] actionKinds=MenuButtonConfig.KINDS;
    private String initialForm="";
    private String suggestedName="",suggestedIcon=MenuButtonConfig.DEFAULT_ICON;
    private static final String NAME_HINT="留空使用功能默认名称";
    private int formSession;

    MenuButtonEditorView(Context context,Host host){
        super(context);this.host=host;ui=new EditorAppearance(context);setOrientation(VERTICAL);
        setPadding(0,0,0,ui.dp(12));
        section("固定功能",null);
        LinearLayout fixed=column();fixed.setBackground(ui.shape(ui.surface,14,0));addView(fixed,new LayoutParams(-1,-2));
        fixedRow(fixed,"方案组","方案组");fixedRow(fixed,"输入方案","languages");
        fixedRow(fixed,"主题","主题");fixedRow(fixed,"样式","样式");
        LinearLayout heading=row();heading.setPadding(ui.dp(2),ui.dp(20),ui.dp(2),ui.dp(10));addView(heading);
        count=ui.label("已添加 0",14,ui.ink,true);heading.addView(count,new LayoutParams(0,-2,1));heading.addView(ui.label("选择按钮可调整顺序",11,ui.muted,false));
        grid=column();addView(grid,new LayoutParams(-1,-2));
        LinearLayout order=row();order.setPadding(0,ui.dp(6),0,0);addView(order);
        selectedName=ui.label("",12,ui.muted,false);selectedName.setSingleLine(true);selectedName.setEllipsize(TextUtils.TruncateAt.END);order.addView(selectedName,new LayoutParams(0,-2,1));
        previous=small("前移",()->move(-1));next=small("后移",()->move(1));edit=small("编辑",this::editSelected);order.addView(previous);order.addView(next);order.addView(edit);
        section("添加功能",null);catalog=column();addView(catalog,new LayoutParams(-1,-2));
        LinearLayout formBox=column();formBox.setBackground(ui.shape(ui.surface,14,0));LayoutParams boxLp=new LayoutParams(-1,-2);boxLp.topMargin=ui.dp(18);addView(formBox,boxLp);
        LinearLayout formBar=row();formBar.setPadding(ui.dp(12),ui.dp(4),ui.dp(8),ui.dp(4));formBox.addView(formBar);
        formHeading=ui.label("自定义按钮",14,ui.ink,true);formHeading.setCompoundDrawablesWithIntrinsicBounds(glyph("plus",18),null,null,null);formHeading.setCompoundDrawablePadding(ui.dp(8));
        formHeading.setMinHeight(ui.dp(44));formHeading.setGravity(Gravity.CENTER_VERTICAL);formBar.addView(formHeading,new LayoutParams(0,-2,1));
        formToggle=small("展开",this::toggleForm);formToggle.setContentDescription("展开或收起自定义按钮表单");formBar.addView(formToggle);
        form=column();form.setPadding(ui.dp(12),0,ui.dp(12),ui.dp(14));formBox.addView(form);form.setVisibility(GONE);
        label(form,"按钮名称");name=input("留空使用功能默认名称",false);form.addView(name);
        LinearLayout pair=row();LayoutParams pairLp=new LayoutParams(-1,-2);pairLp.topMargin=ui.dp(12);form.addView(pair,pairLp);
        LinearLayout iconColumn=column(),actionColumn=column();LayoutParams left=new LayoutParams(0,-2,1);left.rightMargin=ui.dp(10);pair.addView(iconColumn,left);pair.addView(actionColumn,new LayoutParams(0,-2,1));
        label(iconColumn,"图标");icon=small("默认",this::chooseIcon);icon.setContentDescription("选择主题图标");icon.setSingleLine(true);icon.setEllipsize(TextUtils.TruncateAt.END);ui.clickable(icon,ui.page,8,ui.outline);iconColumn.addView(icon,new LayoutParams(-1,ui.dp(44)));
        label(actionColumn,"功能");kind=spinner(new String[]{"输入文本","发送快捷键","运行脚本","按键事件","保留原有动作","切换到方案组","切换到方案","切换到主题","切换到样式","切换到键盘"});actionColumn.addView(kind,new LayoutParams(-1,ui.dp(44)));
        contentLabel=ui.label("文本内容",12,ui.muted,false);contentLabel.setPadding(0,ui.dp(12),0,ui.dp(5));form.addView(contentLabel);
        content=input("例如：周末愉快！",true);form.addView(content);
        eventPicker=small("选择预设按键",()->{
            final int session=formSession;final String action=actionKinds[kind.getSelectedItemPosition()];
            Consumer<String> result=value->{if(session==formSession&&!busy&&isFormOpen()&&action.equals(actionKinds[kind.getSelectedItemPosition()]))content.setText(value);};
            if(MenuButtonConfig.targeted(action))host.chooseTarget(action,result);else host.chooseEvent(result);
        });form.addView(eventPicker);eventPicker.setVisibility(GONE);
        actions=row();LayoutParams actionsLp=new LayoutParams(-1,-2);actionsLp.topMargin=ui.dp(12);form.addView(actions,actionsLp);
        Button cancel=small("取消",this::collapse);actions.addView(cancel,new LayoutParams(0,ui.dp(44),1));
        submit=small("添加到菜单",this::applyForm);submit.setTextColor(ui.onAccent);ui.clickable(submit,ui.accent,10,0);LayoutParams submitLp=new LayoutParams(0,ui.dp(44),2);submitLp.leftMargin=ui.dp(8);actions.addView(submit,submitLp);
        kind.setOnItemSelectedListener(new Selection(){public void selected(int position){updateAction(kind.getSelectedItemPosition());if(!filling)matchEvent();}});
        content.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){matchEvent();}public void afterTextChanged(Editable text){}});
    }
    private abstract static class Selection implements AdapterView.OnItemSelectedListener {public void onItemSelected(AdapterView<?> a,View v,int position,long id){selected(position);}public void onNothingSelected(AdapterView<?> a){}abstract void selected(int position);}
    private LinearLayout column(){LinearLayout v=new LinearLayout(getContext());v.setOrientation(VERTICAL);return v;}
    private LinearLayout row(){LinearLayout v=new LinearLayout(getContext());v.setOrientation(HORIZONTAL);v.setGravity(Gravity.CENTER_VERTICAL);return v;}
    private void label(LinearLayout parent,String value){TextView v=ui.label(value,12,ui.muted,false);v.setPadding(0,0,0,ui.dp(5));parent.addView(v);}
    private EditText input(String hint,boolean multi){EditText v=new EditText(getContext());v.setTextSize(15);v.setTextColor(ui.ink);v.setHintTextColor(ui.muted);v.setHint(hint);v.setSingleLine(!multi);v.setMinHeight(ui.dp(44));v.setPadding(ui.dp(10),ui.dp(8),ui.dp(10),ui.dp(8));v.setBackground(ui.shape(ui.page,8,ui.outline));return v;}
    private Spinner spinner(String[] options){Spinner v=new Spinner(getContext());v.setBackground(ui.shape(ui.page,8,ui.outline));v.setAdapter(new ArrayAdapter<String>(getContext(),android.R.layout.simple_spinner_dropdown_item,options){@Override public View getView(int p,View c,ViewGroup parent){TextView t=ui.label(getItem(p),13,ui.ink,false);t.setGravity(Gravity.CENTER_VERTICAL);t.setPadding(ui.dp(8),0,ui.dp(16),0);t.setSingleLine(true);t.setEllipsize(TextUtils.TruncateAt.END);return t;}});return v;}
    private Button small(String value,Runnable action){Button v=new Button(getContext());v.setText(value);v.setTextSize(12);v.setAllCaps(false);v.setMinWidth(0);v.setMinimumWidth(0);v.setMinHeight(ui.dp(44));v.setMinimumHeight(ui.dp(44));v.setPadding(ui.dp(8),ui.dp(3),ui.dp(8),ui.dp(3));v.setTextColor(ui.accent);v.setStateListAnimator(null);ui.clickable(v,0,8,0);v.setOnClickListener(x->{if(!busy)action.run();});return v;}
    private void section(String title,String detail){TextView v=ui.label(title,12,ui.muted,false);v.setPadding(ui.dp(2),ui.dp(14),0,ui.dp(8));addView(v);}
    private void fixedRow(LinearLayout parent,String title,String symbol){LinearLayout line=row();line.setPadding(ui.dp(14),0,ui.dp(14),0);line.addView(mark(symbol,20),new LayoutParams(ui.dp(22),ui.dp(46)));TextView label=ui.label(title,14,ui.ink,false);LayoutParams lp=new LayoutParams(0,-2,1);lp.leftMargin=ui.dp(10);line.addView(label,lp);TextView lock=mark("lock",16);lock.setContentDescription(title+"，固定功能，不能移除");line.addView(lock,new LayoutParams(ui.dp(20),ui.dp(46)));parent.addView(line);}
    private TextView mark(String name,int size){return mark(name,name,size);}
    private TextView mark(String name,String fallback,int size){TextView t=ui.label("",size,ui.accent,false);t.setGravity(Gravity.CENTER);android.text.SpannableString label=new android.text.SpannableString(" ");label.setSpan(new android.text.style.ImageSpan(new com.osfans.trime.keyboard.MenuIconDrawable(name,fallback,ui.accent,ui.dp(size)),android.text.style.DynamicDrawableSpan.ALIGN_CENTER),0,1,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);t.setText(label);return t;}
    private Drawable glyph(String name,int size){return new com.osfans.trime.keyboard.MenuIconDrawable(name,ui.accent,ui.dp(size));}
    void update(List<MenuButtonConfig.Item> nextItems){items=nextItems;selected=items.isEmpty()?0:Math.max(1,Math.min(selected,items.size()));renderChoices();}
    private void renderChoices(){
        grid.removeAllViews();catalog.removeAllViews();count.setText("菜单项目 "+items.size());
        for(int start=0;start<items.size();start+=4){LinearLayout line=row();LayoutParams lineLp=new LayoutParams(-1,-2);lineLp.bottomMargin=ui.dp(10);grid.addView(line,lineLp);
            for(int c=0;c<4;c++){final int index=start+c+1;LayoutParams cellLp=new LayoutParams(0,ui.dp(82),1);if(c<3)cellLp.rightMargin=ui.dp(10);
                if(index>items.size()){line.addView(new View(getContext()),cellLp);continue;}
                MenuButtonConfig.Item item=items.get(index-1);FrameLayout cell=new FrameLayout(getContext());line.addView(cell,cellLp);
                LinearLayout face=column();face.setGravity(Gravity.CENTER);face.setPadding(ui.dp(2),ui.dp(10),ui.dp(2),ui.dp(5));ui.clickable(face,index==selected?ui.soft:ui.surface,12,index==selected?ui.accent:0);
                face.setContentDescription("选择菜单按钮："+item.label);face.setFocusable(true);face.setOnClickListener(v->{if(!busy){if(index!=selected&&!allowStructureEdit())return;selected=index;renderChoices();}});
                TextView picture=mark(item.defaultIcon?"initial:"+item.label:item.icon,item.label,22);host.bindImage(picture,item.icon,ui.accent,ui.dp(22));face.addView(picture,new LayoutParams(-1,ui.dp(26)));
                TextView caption=ui.label(item.label,11,ui.ink,false);caption.setSingleLine(true);caption.setEllipsize(TextUtils.TruncateAt.END);caption.setGravity(Gravity.CENTER);LayoutParams cap=new LayoutParams(-1,-2);cap.topMargin=ui.dp(5);face.addView(caption,cap);
                FrameLayout.LayoutParams faceLp=new FrameLayout.LayoutParams(-1,-1);faceLp.topMargin=ui.dp(5);faceLp.rightMargin=ui.dp(3);cell.addView(face,faceLp);
                if (item.kind.equals("schema_switch")) continue;
                Button remove=small("−",()->{if(!allowStructureEdit())return;if(host.remove(index)){selected=index<selected?selected-1:Math.min(selected,items.size()-1);}});remove.setTextSize(20);remove.setContentDescription("移除"+item.label);ui.clickable(remove,ui.surface,18,ui.outline);FrameLayout.LayoutParams deleteLp=new FrameLayout.LayoutParams(ui.dp(32),ui.dp(32),Gravity.TOP|Gravity.RIGHT);cell.addView(remove,deleteLp);
            }
        }
        boolean has=selected>0;selectedName.setText(has?items.get(selected-1).label:"尚未添加按钮");previous.setEnabled(has&&selected>1);next.setEnabled(has&&selected<items.size());edit.setEnabled(has&&!items.get(selected-1).kind.equals("schema_switch"));
        Set<String> ids=new HashSet<>();for(MenuButtonConfig.Item item:items)if(!item.catalogId.isEmpty())ids.add(item.catalogId);
        List<MenuButtonConfig.Choice> available=new ArrayList<>();for(MenuButtonConfig.Choice item:MenuButtonConfig.CATALOG)if(!ids.contains(item.id))available.add(item);
        for(int start=0;start<available.size();start+=3){LinearLayout line=row();LayoutParams lineLp=new LayoutParams(-1,-2);lineLp.bottomMargin=ui.dp(8);catalog.addView(line,lineLp);
            for(int c=0;c<3;c++){int index=start+c;LayoutParams lp=new LayoutParams(0,ui.dp(44),1);if(c<2)lp.rightMargin=ui.dp(8);if(index>=available.size()){line.addView(new View(getContext()),lp);continue;}
                MenuButtonConfig.Choice item=available.get(index);Button b=small("＋ "+item.label,()->{if(!allowStructureEdit())return;if(host.add(item.id))selected=items.size()+1;});b.setContentDescription("添加功能："+item.label);ui.clickable(b,ui.surface,10,ui.outline);line.addView(b,lp);
            }
        }
    }
    private boolean allowStructureEdit(){if(hasDraft()){Toast.makeText(getContext(),"请先保存或取消正在编辑的按钮",Toast.LENGTH_SHORT).show();return false;}if(isFormOpen())collapse();return true;}
    private void move(int step){if(!allowStructureEdit())return;int to=selected+step;if(to<1||to>items.size())return;if(host.move(selected,to))selected=to;}
    private void toggleForm(){if(isFormOpen()){if(hasDraft()){Toast.makeText(getContext(),"请先保存或取消正在编辑的按钮",Toast.LENGTH_SHORT).show();return;}collapse();}else beginNew();}
    private void updateAction(int position){
        String action=actionKinds[position];boolean target=MenuButtonConfig.targeted(action);
        String[] labels={"文本内容","快捷键","脚本名称","按键事件","原有动作"};
        contentLabel.setText(target?"目标"+MenuButtonConfig.targetTitle(action):labels[position]);
        content.setHint(target?"输入或选择"+MenuButtonConfig.targetTitle(action)+" ID":position==1?"例如：Control+z":position==2?"例如：date.lua":position==3?"选择预设或直接输入事件":"例如：周末愉快！");
        content.setSingleLine(position!=0);content.setVisibility(position==4?GONE:VISIBLE);eventPicker.setVisibility(position==3||target?VISIBLE:GONE);contentLabel.setVisibility(position==4?GONE:VISIBLE);
        eventPicker.setText(target?"选择"+MenuButtonConfig.targetTitle(action):"选择预设按键");
    }
    private String selectedIcon(){return iconName;}
    private void chooseIcon(){
        final int session=formSession;
        host.chooseImage(iconName,editingIndex,name.getText().toString().trim(),actionKinds[kind.getSelectedItemPosition()],content.getText().toString(),value->{if(session==formSession&&!busy&&isFormOpen())setIcon(value);});
    }
    private void matchEvent(){
        if(filling||busy||!isFormOpen())return;
        int action=kind.getSelectedItemPosition();updateAction(action);
        String payload=content.getText().toString();
        if(action==4||payload.trim().isEmpty()){setNameLocked(false,"");return;}
        MenuButtonConfig.Presentation match=host.describeAction(actionKinds[action],payload);
        boolean stateToggle=host.isStateToggle(actionKinds[action],payload);
        if(stateToggle){
            setNameLocked(true,match.label);name.setError(null);suggestedName=match.label;
            if(selectedIcon().equals(MenuButtonConfig.DEFAULT_ICON))suggestedIcon=match.icon;
            return;
        }
        setNameLocked(false,"");
        boolean fillName=name.getText().toString().trim().isEmpty()||name.getText().toString().equals(suggestedName);
        String image=selectedIcon();boolean fillIcon=!image.equals(MenuButtonConfig.DEFAULT_ICON)&&(image.trim().isEmpty()||image.equals(suggestedIcon));
        filling=true;
        if(fillName){name.setText(match.label);name.setError(null);}
        if(fillIcon)setIcon(match.icon);
        suggestedName=match.label;suggestedIcon=match.icon;filling=false;
    }
    private void setNameLocked(boolean locked,String displayName){
        name.setEnabled(!locked);name.setFocusable(!locked);name.setFocusableInTouchMode(!locked);name.setCursorVisible(!locked);
        name.setHint(locked?"开关状态名称自动更新":NAME_HINT);
        if(locked&&!displayName.isEmpty())name.setText(displayName);
    }
    private void setIcon(String image){iconName=image==null||image.isEmpty()?MenuButtonConfig.DEFAULT_ICON:image;icon.setText(iconName.equals(MenuButtonConfig.DEFAULT_ICON)?"默认":iconName);}
    private void beginNew(){filling=true;formSession++;suggestedName="";suggestedIcon=MenuButtonConfig.DEFAULT_ICON;editingIndex=-1;formHeading.setText("自定义按钮");name.setText("");setNameLocked(false,"");setIcon(MenuButtonConfig.DEFAULT_ICON);kind.setSelection(3);content.setText("");submit.setText("添加到菜单");form.setVisibility(VISIBLE);formToggle.setText("收起");updateAction(3);filling=false;initialForm=formValue();form.post(()->form.requestRectangleOnScreen(new Rect(0,0,form.getWidth(),form.getHeight()),false));}
    private void editSelected(){if(selected<1||!allowStructureEdit())return;MenuButtonConfig.Item item=items.get(selected-1);filling=true;formSession++;MenuButtonConfig.Presentation match=host.describeAction(item.kind,item.payload);suggestedName=match.label;suggestedIcon=match.icon;editingIndex=selected;formHeading.setText("编辑按钮");name.setText(item.stateToggle?item.label:item.configuredLabel);setIcon(item.defaultIcon||item.configuredIcon.isEmpty()?MenuButtonConfig.DEFAULT_ICON:item.configuredIcon);int action=Arrays.asList(actionKinds).indexOf(item.kind);kind.setSelection(action<0?4:action);content.setText(item.payload);submit.setText("保存按钮");form.setVisibility(VISIBLE);formToggle.setText("收起");updateAction(action<0?4:action);setNameLocked(item.stateToggle,item.label);filling=false;initialForm=formValue();form.post(()->form.requestRectangleOnScreen(new Rect(0,0,form.getWidth(),form.getHeight()),false));}
    private void applyForm(){String payload=content.getText().toString();String action=actionKinds[kind.getSelectedItemPosition()];String label=host.isStateToggle(action,payload)?"":name.getText().toString().trim();String image=selectedIcon();
        if(!action.equals("keep")&&payload.trim().isEmpty()){content.setError("请输入执行内容");return;}
        if(action.equals("script")&&!payload.trim().endsWith(".lua")){content.setError("脚本名称必须以 .lua 结尾");return;}
        int index=editingIndex<0?items.size()+1:editingIndex;
        if(editingIndex>0){MenuButtonConfig.Item old=items.get(editingIndex-1);if(old.kind.equals(action)&&old.payload.equals(payload))action="keep";}
        if(host.apply(index,editingIndex<0,label,image,action,payload))selected=index;
    }
    private String formValue(){return name.getText()+"\u0000"+iconName+"\u0000"+kind.getSelectedItemPosition()+"\u0000"+content.getText();}
    boolean hasDraft(){return form.getVisibility()==VISIBLE&&!formValue().equals(initialForm);}
    boolean isFormOpen(){return form.getVisibility()==VISIBLE;}
    void collapse(){formSession++;formToggle.setText("展开");form.setVisibility(GONE);formHeading.setText("自定义按钮");editingIndex=-1;clearFocus();InputMethodManager imm=(InputMethodManager)getContext().getSystemService(Context.INPUT_METHOD_SERVICE);if(imm!=null)imm.hideSoftInputFromWindow(getWindowToken(),0);}
    void setBusy(boolean value){busy=value;setAlpha(value?.65f:1f);}
    android.os.Bundle saveUiState(){android.os.Bundle b=new android.os.Bundle();b.putInt("version",3);b.putInt("selected",selected);b.putInt("index",editingIndex);if(isFormOpen() && editingIndex>0 && editingIndex<=items.size())b.putInt("sourceIndex",items.get(editingIndex-1).sourceIndex);b.putBoolean("form",isFormOpen());b.putString("name",name.getText().toString());b.putString("content",content.getText().toString());b.putString("iconName",iconName);b.putInt("kind",kind.getSelectedItemPosition());b.putString("initial",initialForm);b.putString("suggestedName",suggestedName);b.putString("suggestedIcon",suggestedIcon);return b;}
    void restoreUiState(android.os.Bundle b){
        if(b==null)return;selected=Math.max(1,Math.min(items.size(),b.getInt("selected",1)));renderChoices();if(!b.getBoolean("form"))return;
        editingIndex=b.getInt("index",-1);
        if (editingIndex > 0) {
            // Old drafts stored the raw menu.keys index, before the grid included schema switches.
            int sourceIndex = b.getInt("sourceIndex", editingIndex);
            editingIndex = -1;
            for (int i = 0; i < items.size(); i++) {
                if (items.get(i).sourceIndex == sourceIndex) { editingIndex = i + 1; break; }
            }
            if (editingIndex < 0) return;
            selected = editingIndex;
            renderChoices();
        }
        filling=true;formSession++;suggestedName=b.getString("suggestedName","");suggestedIcon=b.getString("suggestedIcon","");name.setText(b.getString("name",""));content.setText(b.getString("content",""));
        int version=b.getInt("version",1);String image=b.getString("iconName",MenuButtonConfig.DEFAULT_ICON);
        if(version<3){String[] legacy={MenuButtonConfig.DEFAULT_ICON,"常用语","日期","收藏","快捷键"};int position=b.getInt("icon")+(version==1?1:0);if(position<legacy.length)image=legacy[Math.max(0,position)];}
        setIcon(image);int action=Math.max(0,Math.min(actionKinds.length-1,b.getInt("kind")));kind.setSelection(action);updateAction(action);
        initialForm=version<3?(b.getString("initial","").equals(name.getText()+"\u0000"+b.getInt("icon")+"\u0000"+b.getString("iconName","")+"\u0000"+b.getInt("kind")+"\u0000"+content.getText())?formValue():""):b.getString("initial","");
        String payload=content.getText().toString();boolean stateToggle=host.isStateToggle(actionKinds[action],payload);
        formHeading.setText(editingIndex<0?"自定义按钮":"编辑按钮");submit.setText(editingIndex<0?"添加到菜单":"保存按钮");form.setVisibility(VISIBLE);formToggle.setText("收起");
        if(stateToggle)setNameLocked(true,host.describeAction(actionKinds[action],payload).label);else setNameLocked(false,"");filling=false;
    }

}
