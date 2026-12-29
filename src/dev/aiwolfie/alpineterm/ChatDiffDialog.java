package dev.aiwolfie.alpineterm;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.style.ForegroundColorSpan;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

final class ChatDiffDialog {
    static void changes(Activity host,String before,String after) {
        String diff=ChatChanges.diff(before,after);
        if(diff.isEmpty()) { Toast.makeText(host,"No changes",Toast.LENGTH_SHORT).show(); return; }
        if(diff.length()>60000) diff=diff.substring(0,60000)+"\n… preview truncated";
        SpannableStringBuilder body=new SpannableStringBuilder(diff);
        int pos=0;
        for(String line:diff.split("\n")) {
            if(line.startsWith("+ ") || line.startsWith("- "))
                body.setSpan(new ForegroundColorSpan(line.startsWith("+ ")?AlpineUi.GREEN:AlpineUi.ERR),pos,pos+line.length(),33);
            pos+=line.length()+1;
        }
        TextView view=AlpineUi.label(host,"",13,AlpineUi.INK);
        view.setTypeface(Typeface.MONOSPACE);
        view.setTextIsSelectable(true);
        view.setText(body);
        int pad=AlpineUi.dp(host,14);
        view.setPadding(pad,pad,pad,pad);
        ScrollView scroll=new ScrollView(host);
        scroll.addView(view);
        new AlertDialog.Builder(host).setTitle("Changes").setView(scroll).setPositiveButton("Close",null).show();
    }
}
