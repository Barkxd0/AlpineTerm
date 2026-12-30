package dev.aiwolfie.alpineterm;

import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.*;
import android.speech.tts.*;
import android.view.*;
import android.widget.*;
import java.util.*;

final class VoicePanel {
    private final ChatActivity host;
    private final Dialog dialog;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final TextView status, transcript, action, edit;
    private final ProgressBar level;
    private final Switch handsFree;
    private SpeechRecognizer mic;
    private TextToSpeech speaker;
    private String words="", pending;
    private boolean closed, ready, speaking, waiting;
    private ChatTurn turn;
    private int dp(int n){return AlpineUi.dp(host,n);}

    VoicePanel(ChatActivity host, ChatTheme.Colors c) {
        this.host=host;
        dialog=new Dialog(host);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout body=new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(18),dp(12),dp(18),dp(14));
        body.setBackground(AlpineUi.shape(host,c.sheet,c.rowBorder,22));
        LinearLayout top=new LinearLayout(host);
        top.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon=new ImageView(host);
        icon.setImageResource(R.drawable.chat_mic);
        icon.setColorFilter(c.accent);
        top.addView(icon,dp(24),dp(24));
        status=AlpineUi.label(host,"Voice chat",15,c.ink);
        PhoneUi.bold(status);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setPadding(dp(10),0,0,0);
        top.addView(status,new LinearLayout.LayoutParams(0,-2,1));
        ImageButton close=new ImageButton(host);
        close.setImageResource(R.drawable.close);
        close.setColorFilter(c.muted);
        close.setContentDescription("Close voice chat");
        close.setBackgroundColor(Color.TRANSPARENT);
        close.setOnClickListener(v->close());
        top.addView(close,dp(48),dp(48));
        body.addView(top);
        level=new ProgressBar(host,null,android.R.attr.progressBarStyleHorizontal);
        level.setProgressTintList(android.content.res.ColorStateList.valueOf(c.accent));
        body.addView(level,-1,dp(6));
        transcript=AlpineUi.label(host,"",14,c.ink);
        transcript.setPadding(0,dp(10),0,dp(8));
        transcript.setMaxLines(4);
        transcript.setEllipsize(android.text.TextUtils.TruncateAt.END);
        body.addView(transcript,-1,-2);
        handsFree=new Switch(host);
        handsFree.setText("Auto-send and listen after replies");
        handsFree.setTextColor(c.muted);
        PhoneUi.size(handsFree,13);
        handsFree.setSwitchPadding(dp(10));
        handsFree.setMinHeight(dp(48));
        AlpineUi.styleSwitch(handsFree);
        body.addView(handsFree,-1,-2);
        LinearLayout buttons=new LinearLayout(host);
        edit=AlpineUi.label(host,"Edit in chat",13,c.accent);
        edit.setGravity(Gravity.CENTER);
        edit.setOnClickListener(v->{ close(); host.voiceDraft(words); });
        action=AlpineUi.label(host,"Listen",14,c.onAccent);
        action.setGravity(Gravity.CENTER);
        action.setBackground(AlpineUi.ripple(host,AlpineUi.shape(host,c.accent,0,16),16));
        buttons.addView(edit,new LinearLayout.LayoutParams(0,dp(48),1));
        buttons.addView(action,new LinearLayout.LayoutParams(0,dp(48),1));
        body.addView(buttons);
        ScrollView scroll=new ScrollView(host);
        scroll.addView(body,-1,-2);
        dialog.setContentView(scroll);
        dialog.setOnDismissListener(d->close());
        dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        dialog.show();
        resize();
        try {
            speaker=new TextToSpeech(host.getApplicationContext(),result->ui.post(()->initSpeech(result)));
        } catch(RuntimeException unavailable){speaker=null;}
        listen();
    }

    void resize(){
        if(closed)return;
        int width=host.getResources().getConfiguration().screenWidthDp;
        dialog.getWindow().setLayout(dp(Math.min(360,Math.max(220,width-32))),-2);
    }

    private void state(String title,String text,String button,Runnable click){
        status.setText(title);
        transcript.setText(text);
        action.setText(button);
        action.setOnClickListener(v->click.run());
        edit.setVisibility(!words.isEmpty() && !waiting && !speaking && mic==null ? View.VISIBLE:View.GONE);
    }

    private void releaseMic(){
        SpeechRecognizer old=mic;
        mic=null;
        level.setProgress(0);
        if(old!=null){old.cancel();old.destroy();}
    }

    private void retry(String message){
        releaseMic();
        state("Voice chat",message,"Listen again",this::listen);
    }

    private void listen(){
        if(closed || waiting || speaking || mic!=null || !dialog.isShowing())return;
        words="";
        state("Listening…","Speak now. Replies will be read aloud.","Finish",()->{
            if(mic!=null)mic.stopListening();
        });
        try {
            mic=SpeechRecognizer.createSpeechRecognizer(host);
            final SpeechRecognizer source=mic;
            mic.setRecognitionListener(new RecognitionListener(){
                private boolean active(){return !closed && mic==source && dialog.isShowing();}
                private String first(Bundle data){
                    ArrayList<String> list=data==null?null:data.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    return list==null || list.isEmpty() || list.get(0)==null ? "" : list.get(0).trim();
                }
                public void onReadyForSpeech(Bundle b){}
                public void onBeginningOfSpeech(){}
                public void onBufferReceived(byte[] b){}
                public void onEvent(int e,Bundle b){}
                public void onRmsChanged(float rms){if(active())level.setProgress(Math.round((rms+2)*8));}
                public void onEndOfSpeech(){if(active())status.setText("Transcribing…");}
                public void onPartialResults(Bundle b){
                    if(active() && !first(b).isEmpty())transcript.setText(first(b));
                }
                public void onError(int e){
                    if(!active())return;
                    String error;
                    switch(e){
                        case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: error="Allow microphone access in Android settings.";break;
                        case SpeechRecognizer.ERROR_NO_MATCH:
                        case SpeechRecognizer.ERROR_SPEECH_TIMEOUT: error="No speech detected.";break;
                        case SpeechRecognizer.ERROR_NETWORK:
                        case SpeechRecognizer.ERROR_NETWORK_TIMEOUT: error="Check your network connection.";break;
                        default: error="Speech recognition unavailable. Check Android voice input settings.";
                    }
                    retry(error);
                }
                public void onResults(Bundle b){
                    if(!active())return;
                    words=first(b);
                    releaseMic();
                    if(words.isEmpty()){retry("No speech detected.");return;}
                    state("Review message",words,"Send",VoicePanel.this::submit);
                    if(handsFree.isChecked())submit();
                }
            });
            Intent intent=new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true);
            mic.startListening(intent);
        } catch(RuntimeException e){retry("Could not start the microphone.");}
    }

    private void submit(){
        if(closed || waiting || words.isEmpty())return;
        turn=host.voiceSend(words);
        if(turn==null){close();return;}
        waiting=true;
        state("Waiting for reply",words,"Close voice chat",this::close);
    }

    void finished(ChatTurn task,String reply){
        if(closed || turn!=task)return;
        turn=null;
        waiting=false;
        words="";
        if(reply.isEmpty()){retry("No spoken reply. Check the chat for details.");return;}
        pending=reply;
        if(ready) speak();
        else if(speaker==null) retry("Speech output unavailable. Your reply is in chat.");
        else {
            state("Preparing audio…",reply,"Close",this::close);
            ui.postDelayed(()->{if(!closed && !ready && pending!=null){
                pending=null;retry("Speech output timed out. Your reply is in chat.");
            }},5000);
        }
    }

    private void initSpeech(int result){
        if(closed || speaker==null)return;
        if(result!=TextToSpeech.SUCCESS || speaker.setLanguage(Locale.getDefault())<0){
            speaker.shutdown();speaker=null;
            if(pending!=null){pending=null;retry("Install an Android voice for your language.");}
            return;
        }
        ready=true;
        speaker.setOnUtteranceProgressListener(new UtteranceProgressListener(){
            public void onStart(String id){}
            public void onDone(String id){ui.post(()->endSpeech(id,true));}
            public void onError(String id){ui.post(()->endSpeech(id,false));}
        });
        if(pending!=null)speak();
    }

    private int utterance;
    private void speak(){
        String reply=pending;
        pending=null;
        speaking=true;
        String id=Integer.toString(++utterance);
        state("Speaking",reply,"Stop audio",()->{
            handsFree.setChecked(false);
            speaker.stop();endSpeech(id,true);
        });
        int limit=TextToSpeech.getMaxSpeechInputLength();
        String audio=reply.length()>limit ? reply.substring(0,limit-48)+"… Read the rest in chat." : reply;
        if(speaker.speak(audio,TextToSpeech.QUEUE_FLUSH,null,id)==TextToSpeech.ERROR)endSpeech(id,false);
    }
    private void endSpeech(String id,boolean ok){
        if(closed || !speaking || !Integer.toString(utterance).equals(id))return;
        speaking=false;
        if(!ok){retry("Unable to play audio. Your reply is in chat.");return;}
        state("Voice chat",transcript.getText().toString(),"Listen",this::listen);
        if(handsFree.isChecked())ui.postDelayed(()->{if(handsFree.isChecked())listen();},500);
    }

    void close(){
        if(closed)return;
        closed=true;
        ui.removeCallbacksAndMessages(null);
        releaseMic();
        if(speaker!=null){speaker.stop();speaker.shutdown();}
        dialog.dismiss();
    }
}
