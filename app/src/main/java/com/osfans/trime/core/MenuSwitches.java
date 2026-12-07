package com.osfans.trime.core;

import java.util.List;
import java.util.function.Predicate;
import java.util.function.BiConsumer;

/** Reads live options. Schema reset values are initialization hints, never current state. */
public final class MenuSwitches {
    private MenuSwitches() {}
    public static boolean visible(RimeSchema.Switch item){
        return !item.getStates().isEmpty()&&(!item.getName().isEmpty()||!item.getOptions().isEmpty());
    }
    public static int index(RimeSchema.Switch item,Predicate<String> read){
        List<String> options=item.getOptions();
        if(options.isEmpty())return read.test(item.getName())?1:0;
        for(int i=0;i<options.size();i++)if(read.test(options.get(i)))return i;
        return 0;
    }
    public static String label(RimeSchema.Switch item,Predicate<String> read){
        return labelAt(item,index(item,read));
    }
    private static String labelAt(RimeSchema.Switch item,int index){
        List<String> states=item.getStates();
        if(index<states.size()&&states.get(index)!=null)return states.get(index);
        return index<item.getOptions().size()?item.getOptions().get(index):item.getName();
    }
    public static String nextLabel(RimeSchema.Switch item,Predicate<String> read){
        int count=item.getOptions().isEmpty()?2:item.getOptions().size();
        if(count<2)return "";
        String current=label(item,read),next=labelAt(item,(index(item,read)+1)%count);
        return current.equals(next)?"":next;
    }
    public static void toggle(RimeSchema.Switch item,Predicate<String> read,BiConsumer<String,Boolean> write){
        List<String> options=item.getOptions();
        if(options.isEmpty()){if(!item.getName().isEmpty())write.accept(item.getName(),!read.test(item.getName()));return;}
        int next=(index(item,read)+1)%options.size();
        for(int i=0;i<options.size();i++)if(i!=next)write.accept(options.get(i),false);
        write.accept(options.get(next),true);
    }
}
