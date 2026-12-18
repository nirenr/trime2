/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.cloud;

import com.osfans.trime.core.CandidateItem;
import com.osfans.trime.core.RimeProto;
import java.util.Arrays;
import java.util.Collections;
import org.json.JSONObject;

/** Run with the Android JSON implementation, together with network and UI instrumentation. */
public final class AiCloudProtocolRegression {
    private static int checks;
    private static void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
    public static CloudInputSnapshot sample(){
        return new CloudInputSnapshot("group","four_corner","四角号码",
                new RimeProto.Context(new RimeProto.Context.Composition(4,4,0,4,"1234","测试"),
                        new RimeProto.Context.Menu(),"1234",4),false,
                new CandidateItem[]{new CandidateItem("测试","说明"),new CandidateItem("字词","")});
    }
    public static int run()throws Exception{
        checks=0;CloudInputSnapshot snapshot=sample();
        check(snapshot.eligible,"numeric scheme is eligible for AI input");
        String payload=AiCloudRequest.payload(snapshot,"builtin");
        JSONObject data=new JSONObject(AiCloudRequest.prompt(payload));
        check(!data.has("backend"),"provider cache identity is excluded from sent prompt");
        check(data.getString("raw_input").equals("1234")&&data.getString("schema_name").equals("四角号码"),"scheme and code retained");
        check(data.getJSONArray("local_candidates").length()==2,"local candidates and IDs included");
        check(!data.has("history")&&!data.has("context"),"no chat history or surrounding editor text");
        check(AiCloudRequest.parse("{\"candidates\":[{\"id\":1},{\"text\":\"补充词\"},{\"id\":0}]}",payload)
                .equals(Arrays.asList("字词","补充词","测试")),"local IDs and generated candidates preserve model order");
        check(AiCloudRequest.parse("{\"candidates\":[{\"id\":99,\"text\":\"错误\"},{\"id\":0.5},{\"text\":1234}]}",payload).isEmpty(),"invalid IDs cannot turn into arbitrary text");
        check(AiCloudRequest.parse("```json\n{\"candidates\":[{\"id\":0},{\"id\":0}]}\n```",payload).equals(Collections.singletonList("测试")),"code fenced JSON and duplicates handled");
        check(AiCloudRequest.parse("{\"candidates\":[{\"id\":0},{\"text\":\" 测试 \"},{\"text\":\"新词\"}]}",payload)
                .equals(Arrays.asList("测试","新词")),"local ID and generated text deduplicate to the same word");
        check(AiCloudRequest.parse("{\"candidates\":[\"1234\",\"\",\"第一行\\n第二行\\n第三行\"]}",payload).isEmpty(),"code echo and multiline explanations rejected");
        check(AiCloudRequest.parse("{\"candidates\":[]}",payload).isEmpty(),"empty answer is valid");
        try{AiCloudRequest.parse("这是聊天回答",payload);throw new AssertionError("prose became a candidate");}catch(org.json.JSONException expected){checks++;}
        try{AiCloudRequest.parse("{\"candidates\":[",payload);throw new AssertionError("incomplete answer accepted");}catch(org.json.JSONException expected){checks++;}
        String answer="{\"candidates\":[{\"id\":0}]}";
        org.json.JSONArray parts=new org.json.JSONArray().put(new JSONObject().put("text",answer));
        String blue=new JSONObject().put("code",0).put("data",new JSONObject().put("content",parts.toString())).toString();
        check(AiCloudInput.extract(blue,true).equals(answer),"BlueLM serialized text-part array is unwrapped");
        blue=new JSONObject().put("code",0).put("data",new JSONObject().put("content",parts)).toString();
        check(AiCloudInput.extract(blue,true).equals(answer),"BlueLM array content remains supported");
        blue=new JSONObject().put("code",0).put("data",new JSONObject().put("content",answer)).toString();
        check(AiCloudInput.extract(blue,true).equals(answer),"BlueLM plain text content remains supported");
        return checks;
    }

    /** Run on the main thread after initializing the theme. No network or input-method data needed. */
    public static int viewChecks(android.content.Context context, android.view.Window window) {
        int before=checks;
        org.luaj.LuaTable style=new org.luaj.LuaTable();style.set("cloud_max_entries",2);
        String[] clicked={""};
        CloudCandidateView view=new CloudCandidateView(context,new com.osfans.trime.theme.Style(style),window,
                (ai,key,word)->clicked[0]=ai+":"+key+":"+word);
        try {
            view.setAiCandidates("input",Arrays.asList("共享词","AI词","补充词"));
            view.setCandidates("input",Arrays.asList("普通词","共享词"));
            String finalText=view.getText().toString();
            check(finalText.equals("☁ 普通词  ·  共享词\nAI · AI词  ·  补充词"),"late ordinary response deduplicates already-visible AI results and fills the limit");
            android.text.Spanned text=(android.text.Spanned)view.getText();
            android.text.style.ClickableSpan[] spans=text.getSpans(0,text.length(),android.text.style.ClickableSpan.class);
            check(spans.length==4,"deduplicated text has exactly one clickable span per word");
            spans[1].onClick(view);check(clicked[0].equals("false:input:共享词"),"shared word keeps the ordinary-cloud selection path");
            spans[2].onClick(view);check(clicked[0].equals("true:input:AI词"),"AI click after deduplication retains its input key and word");
            view.setCandidates("",Collections.emptyList());
            check(view.getText().toString().equals("AI · 共享词  ·  AI词"),"clearing ordinary results restores AI words hidden by deduplication");
            view.setAiCandidates("",Collections.emptyList());
            view.setCandidates("input",Arrays.asList("普通词","共享词"));
            view.setAiCandidates("input",Arrays.asList("共享词","AI词","补充词"));
            check(view.getText().toString().equals(finalText),"both provider arrival orders produce identical displayed candidates");
            view.setAiCandidates("input",Arrays.asList("共享词","共享词"));
            check(view.getText().toString().equals("☁ 普通词  ·  共享词"),"all-duplicate AI results leave no empty label or row");
            view.setCandidates("input",Arrays.asList("普通词","其他词","隐藏词"));
            view.setAiCandidates("input",Arrays.asList("隐藏词"));
            check(view.getText().toString().endsWith("AI · 隐藏词"),"cloud words beyond the visible limit do not hide AI words");
            view.setCandidates("",Collections.emptyList());view.setAiCandidates("",Collections.emptyList());
            check(view.getText().length()==0&&view.getVisibility()==android.view.View.INVISIBLE,"clearing both sources hides the view");
        } finally { view.disposeBackgroundBlur(); }
        return checks-before;
    }
}
