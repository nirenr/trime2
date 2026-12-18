/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.cloud;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

/** Deterministic races: cancellation alone does not protect against callbacks already queued. */
public final class CloudInputRegression {
    private static int checks;
    private static void check(boolean condition, String message) { checks++; if (!condition) throw new AssertionError(message); }
    private static final class Clock implements CloudInputController.Scheduler {
        long time;
        final List<Job> jobs = new ArrayList<>();
        static final class Job { Runnable work; long at; boolean cancelled; Job(Runnable work,long at){this.work=work;this.at=at;} }
        public CloudInputController.Cancel later(Runnable work,long delay) { Job job=new Job(work,time+delay);jobs.add(job);return ()->job.cancelled=true; }
        public long now(){return time;}
        void advance(long amount){time+=amount;for(Job job:new ArrayList<>(jobs))if(job.at<=time){jobs.remove(job);if(!job.cancelled)job.work.run();}}
    }
    private static final class Requests implements CloudInputController.Lookup {
        final List<String> queries=new ArrayList<>();
        final List<Consumer<List<String>>> callbacks=new ArrayList<>();
        int cancelled;
        public CloudInputController.Cancel request(String query,Consumer<List<String>> result){queries.add(query);callbacks.add(result);return ()->cancelled++;}
        void reply(int index,String... words){callbacks.get(index).accept(Arrays.asList(words));}
    }
    public static void main(String[] args){
        List<String> local=Arrays.asList("本地词","相同词");
        List<String> cloud=CloudCandidateFilter.visible(Arrays.asList("本地词","普通云词","相同词","共享云词","普通云词","后排云词"),local,8);
        List<String> aiWords=CloudCandidateFilter.visible(Arrays.asList("本地词","共享云词","AI新词","相同词","AI新词","  补充词  ",null,""),local,8);
        check(cloud.equals(Arrays.asList("普通云词","共享云词","后排云词")),"ordinary cloud excludes local duplicates and preserves order");
        check(aiWords.equals(Arrays.asList("共享云词","AI新词","补充词")),"AI excludes local duplicates, blank results and repeated words");
        List<String> visibleCloud=CloudCandidateFilter.visible(cloud,Collections.emptyList(),2);
        check(CloudCandidateFilter.visible(aiWords,visibleCloud,2).equals(Arrays.asList("AI新词","补充词")),"AI skips visible cloud duplicates before applying the display limit");
        check(CloudCandidateFilter.visible(Arrays.asList("后排云词"),visibleCloud,2).equals(Collections.singletonList("后排云词")),"hidden cloud overflow does not suppress an AI result");
        check(CloudCandidateFilter.visible(aiWords,Collections.emptyList(),2).equals(Arrays.asList("共享云词","AI新词")),"clearing ordinary cloud restores the original AI result");
        check(CloudCandidateFilter.visible(Arrays.asList("词"," 詞 ","词","詞"),Collections.emptyList(),8).equals(Arrays.asList("词","詞")),"deduplication keeps distinct simplified and traditional text");
        check(CloudCandidateFilter.visible(Arrays.asList("词"),Collections.emptyList(),0).isEmpty(),"zero display limit is empty");
        check(CloudInputController.normalize("Nǐ hǎo‸").equals("ni'hao"),"tone marks and caret normalized");
        check(CloudInputController.normalize("nü lv").equals("nv'lv"),"umlaut uses v");
        check(CloudInputController.normalize("xi’an").equals("xi'an"),"syllable boundary is preserved for xi'an");
        check(CloudInputController.normalize("  ni  hao  ").equals("ni'hao"),"separator runs and edge spaces normalized");
        for(String invalid:new String[]{"", "a", "`nihao", "你好", "ni42", "ni/hao", "ni\nhao"})
            check(CloudInputController.normalize(invalid).isEmpty(),"unsupported input rejected: "+invalid);
        Clock clock=new Clock();Requests network=new Requests();List<List<String>> shown=new ArrayList<>();
        CloudInputController control=new CloudInputController(clock,network,words->shown.add(new ArrayList<>(words)));
        control.update("schema/a","ni",true);clock.advance(200);control.update("schema/b","nihao",true);clock.advance(399);
        check(network.queries.isEmpty(),"rapid edits debounce all earlier requests");clock.advance(1);
        check(network.queries.equals(Collections.singletonList("nihao")),"only final spelling requested");
        control.update("schema/c","nihaoma",true);network.reply(0,"你好");check(shown.get(shown.size()-1).isEmpty(),"old queued result cannot populate a changed input");
        clock.advance(400);network.reply(1,"你好吗","你好吗","","  您好吗  ");
        check(shown.get(shown.size()-1).equals(Arrays.asList("你好吗","您好吗")),"responses deduplicated and trimmed");
        control.reset();control.update("schema/c","nihaoma",true);check(network.queries.size()==2,"same spelling after commit uses bounded cache");
        check(shown.get(shown.size()-1).size()==2,"cache does not prevent repeated identical input");
        control.update("group2/schema/c","nihaoma",true);check(shown.get(shown.size()-1).size()==2,"cached words can be used for a new exact context");
        control.update("group2/schema/c","nihaoma",false);check(shown.get(shown.size()-1).isEmpty(),"disabled or private editor clears candidates");
        clock.advance(300_001);control.update("schema/c","nihaoma",true);clock.advance(400);
        check(network.queries.size()==3,"expired cache refreshes");
        control.reset();network.reply(2,"迟到结果");check(shown.get(shown.size()-1).isEmpty(),"clear or hide invalidates in-flight results");
        control.update("schema/x","ceshi",true);clock.advance(400);network.reply(3);
        control.reset();control.update("schema/x","ceshi",true);clock.advance(400);
        check(network.queries.size()==5,"temporary failure is not cached");
        control.dispose();network.reply(4,"旧服务结果");check(shown.get(shown.size()-1).isEmpty(),"service disposal ignores late callback");
        check(network.cancelled>=3,"changes cancel active network requests");
        Clock aiClock=new Clock();Requests aiNetwork=new Requests();List<List<String>> aiShown=new ArrayList<>();
        CloudInputController ai=new CloudInputController(aiClock,aiNetwork,words->aiShown.add(new ArrayList<>(words)),
                value->value==null?"":value,800);
        String payload="{\"raw_input\":\"1234\",\"backend\":\"vivo\"}";
        ai.update("four-corner/1234",payload,true);aiClock.advance(799);
        check(aiNetwork.queries.isEmpty(),"AI debounce is independent of the spelling debounce");aiClock.advance(1);
        check(aiNetwork.queries.equals(Collections.singletonList(payload)),"AI accepts numerical and non-pinyin scheme payloads unchanged");
        aiNetwork.reply(0,"字");
        String configured="{\"raw_input\":\"1234\",\"backend\":\"configured\"}";
        ai.update("four-corner/1234",configured,true);aiClock.advance(800);
        check(aiNetwork.queries.size()==2,"changing the AI provider bypasses old cache");
        control.reset();aiNetwork.reply(1,"新字");
        check(aiShown.get(aiShown.size()-1).equals(Collections.singletonList("新字")),"spelling cancellation does not cancel AI input");
        ai.dispose();
        System.out.println("PASS "+checks+" cloud input debounce, normalization, cache and stale-response checks");
    }
}
