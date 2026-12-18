/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.cloud;

import com.osfans.trime.core.RimeProto;
import com.osfans.trime.core.CandidateItem;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.HashSet;
import java.util.Set;

/** A single dispatcher read keeps schema, raw input, selection and local candidates consistent. */
public final class CloudInputSnapshot {
    public final String key, preedit, raw, schema, schemaName, preview;
    public final boolean eligible;
    public final Set<String> local = new HashSet<>();
    public final List<Choice> choices;
    public static final class Choice {
        public final int index;
        public final String text, comment;
        Choice(int index, String text, String comment) { this.index=index; this.text=text; this.comment=comment; }
    }
    public CloudInputSnapshot(String group, String schema, RimeProto.Context context, boolean ascii) {
        this(group, schema, schema, context, ascii, null);
    }
    public CloudInputSnapshot(String group, String schema, String schemaName, RimeProto.Context context,
            boolean ascii, CandidateItem[] extraCandidates) {
        RimeProto.Context.Composition c = context.getComposition();
        this.schema = schema; this.schemaName = schemaName == null ? schema : schemaName;
        raw = context.getInput() == null ? "" : context.getInput();
        preedit = c.getPreedit() == null ? "" : c.getPreedit();
        preview = c.getCommitTextPreview() == null ? "" : c.getCommitTextPreview();
        key = group + "\n" + schema + "\n" + raw + "\n" + c.getSelStart() + ":" + c.getSelEnd() + ":" + c.getCursorPos() + "\n" + preedit;
        eligible = !ascii && !schema.startsWith(".") && c.getLength() > 0 && c.getSelStart() == 0
                && context.getCaretPos() == raw.length() && raw.length() <= 128;
        RimeProto.Candidate[] candidates = context.getMenu().getCandidates();
        if (candidates != null) for (RimeProto.Candidate candidate : candidates) local.add(candidate.getText());
        List<Choice> available = new ArrayList<>();
        if (extraCandidates != null) {
            for (int i=0; i<Math.min(24, extraCandidates.length); i++) {
                CandidateItem item=extraCandidates[i];
                if (item != null && validText(item.getText())) available.add(new Choice(i,item.getText(),item.getComment()));
            }
        } else if (candidates != null) {
            int base=context.getMenu().getPageNumber()*context.getMenu().getPageSize();
            for (int i=0; i<Math.min(24,candidates.length); i++) {
                RimeProto.Candidate item=candidates[i];
                if (item != null && validText(item.getText())) available.add(new Choice(base+i,item.getText(),item.getComment()));
            }
        }
        choices = Collections.unmodifiableList(available);
    }
    private static boolean validText(String text) { return text != null && !text.isEmpty() && text.length() <= 128; }
}
