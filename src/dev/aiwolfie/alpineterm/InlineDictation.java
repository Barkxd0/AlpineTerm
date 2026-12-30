package dev.aiwolfie.alpineterm;

import android.content.Intent;
import android.os.Bundle;
import android.speech.*;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;

/** Only the current recognizer may revise its own draft suffix. */
final class InlineDictation {
    private final EditText editor;
    private final LinearLayout bar;
    private final TextView label;
    private final ImageButton pause;
    private SpeechRecognizer mic;
    private boolean paused, finishing, writing;
    private String base;
    private final Runnable next=this::listen;
    private final Runnable timeout=this::complete;

    InlineDictation(EditText editor, ChatTheme.Colors c) {
        this.editor=editor;
        bar=new LinearLayout(editor.getContext());
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(AlpineUi.shape(editor.getContext(),c.selectedRow,c.border,12));
        bar.setPadding(dp(10),0,0,0);
        bar.setVisibility(View.GONE);
        TextView dot=AlpineUi.label(editor.getContext(),"●",12,c.light?0xffad2143:0xffff778b);
        bar.addView(dot,dp(18),-2);
        label=AlpineUi.label(editor.getContext(),"",12,c.ink);
        label.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        bar.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        pause=control(R.drawable.chat_pause,c.ink,"Pause dictation");
        pause.setOnClickListener(v->{
            if(paused){paused=false;listen();}
            else finish(true);
        });
        control(R.drawable.chat_stop,c.light?0xffad2143:0xffff778b,"Stop dictation")
                .setOnClickListener(v->finish(false));
    }
    private int dp(int n){return AlpineUi.dp(editor.getContext(),n);}
    private ImageButton control(int icon,int tint,String name){
        ImageButton b=new ImageButton(editor.getContext());
        b.setImageResource(icon);
        b.setColorFilter(tint);
        b.setContentDescription(name);
        b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        b.setPadding(dp(10),dp(10),dp(10),dp(10));
        b.setBackground(AlpineUi.ripple(editor.getContext(),AlpineUi.shape(editor.getContext(),0,0,20),20));
        bar.addView(b,dp(44),dp(44));
        return b;
    }
    View view(){return bar;}
    boolean active(){return bar.getVisibility()==View.VISIBLE;}
    void edited(){if(active() && !writing)close();}
    void toggle(){
        if(active()){finish(false);return;}
        bar.setVisibility(View.VISIBLE);
        listen();
    }
    private void release(){
        bar.removeCallbacks(next);
        bar.removeCallbacks(timeout);
        SpeechRecognizer old=mic;
        mic=null;
        if(old!=null){old.cancel();old.destroy();}
    }
    void close(){
        release();
        base=null;
        paused=finishing=false;
        bar.setVisibility(View.GONE);
    }
    private void finish(boolean hold){
        bar.removeCallbacks(next);
        paused=hold;
        if(mic==null || finishing){complete();return;}
        finishing=true;
        pause.setEnabled(false);
        label.setText("Finishing…");
        bar.postDelayed(timeout,1600);
        try{mic.stopListening();}catch(RuntimeException unavailable){complete();}
    }
    private void complete(){
        release();
        finishing=false;
        if(!paused){close();return;}
        label.setText("Paused");
        pause.setEnabled(true);
        pause.setImageResource(R.drawable.chat_play);
        pause.setContentDescription("Resume dictation");
    }
    static String merge(String draft,String words){
        if(words.isEmpty())return draft;
        return draft+(draft.isEmpty() || Character.isWhitespace(draft.charAt(draft.length()-1))?"":" ")+words;
    }
    private boolean update(Bundle data){
        ArrayList<String> choices=data==null?null:data.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if(choices==null || choices.isEmpty() || choices.get(0)==null)return false;
        String words=choices.get(0).trim();
        if(words.isEmpty())return false;
        String result=merge(base,words);
        writing=true;
        try{
            if(!result.contentEquals(editor.getText()))
                editor.getText().replace(base.length(),editor.length(),result.substring(base.length()));
            editor.setSelection(editor.length());
        }finally{writing=false;}
        return true;
    }
    private void listen(){
        if(!active() || paused || finishing || mic!=null)return;
        base=editor.getText().toString();
        label.setText("Listening… Speak now");
        pause.setEnabled(true);
        pause.setImageResource(R.drawable.chat_pause);
        pause.setContentDescription("Pause dictation");
        try{
            final SpeechRecognizer source=SpeechRecognizer.createSpeechRecognizer(editor.getContext());
            mic=source;
            source.setRecognitionListener(new RecognitionListener(){
                public void onReadyForSpeech(Bundle b){}
                public void onBeginningOfSpeech(){}
                public void onBufferReceived(byte[] b){}
                public void onEvent(int type,Bundle b){}
                public void onRmsChanged(float rms){}
                public void onEndOfSpeech(){}
                public void onPartialResults(Bundle b){if(mic==source)update(b);}
                public void onResults(Bundle b){
                    if(mic!=source)return;
                    boolean received=update(b);
                    if(finishing || !received){complete();return;}
                    release();
                    bar.postDelayed(next,400);
                }
                public void onError(int error){
                    if(mic!=source)return;
                    if(finishing){complete();return;}
                    close();
                    if(error!=SpeechRecognizer.ERROR_NO_MATCH && error!=SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                        Toast.makeText(editor.getContext(),"Voice input stopped. Check Android speech settings.",Toast.LENGTH_SHORT).show();
                }
            });
            source.startListening(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true));
        }catch(RuntimeException unavailable){
            close();
            Toast.makeText(editor.getContext(),"Could not start voice input",Toast.LENGTH_SHORT).show();
        }
    }
}
