package dev.aiwolfie.alpineterm;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import org.json.*;

public final class ChatActivity extends Activity {
    static final int ATTACH = 827;
    private static final int VOICE_PERMISSION = 874;
    private VoicePanel voice;
    private boolean voiceRequested, conversationRequested;
    private InlineDictation dictation;
    static void open(Activity a, String key) {
        a.startActivityForResult(new Intent(a, ChatActivity.class).putExtra("chat", key), ATTACH);
    }

    private ChatTheme.Colors palette;
    private ThemePicker picker;
    private VScreenFab vscreenFab;
    private int colorMode;
    private int accent, edge;
    private int BG = AlpineUi.BG;
    private int SURFACE = AlpineUi.SURFACE;
    private int PANEL = 0xff111826;
    private int INK = AlpineUi.INK;
    private int DIM = AlpineUi.MUTED;
    private int MINT = AlpineUi.TEAL;
    private static final int CODE_PREVIEW_CHARS = 720;
    private static final int CODE_PREVIEW_LINES = 14;
    private static final int VERY_LONG_CHARS = 2000;
    private static final int VERY_LONG_LINES = 32;

    private SharedPreferences prefs;
    private String id, dir, session, agent, model, variant, aiTitle;
    private JSONArray messages;
    private boolean historyDirty;
    private final LinkedHashMap<String, String> attachments = new LinkedHashMap<>();
    private final IdentityHashMap<JSONArray, LinearLayout> cardViews = new IdentityHashMap<>();
    private final IdentityHashMap<JSONArray, Boolean> cardOpenStates = new IdentityHashMap<>();
    private final IdentityHashMap<JSONArray, String> cardJson = new IdentityHashMap<>();
    private final IdentityHashMap<View, android.animation.ValueAnimator> slideAnims = new IdentityHashMap<>();
    private final ArrayList<View> promptAnchors = new ArrayList<>();
    private final ArrayList<String> promptLabels = new ArrayList<>();
    private JSONArray catalogModels = new JSONArray();
    private String defaultModelId = "";
    private String opencodeVersion = "";
    private boolean ocInstalled;
    private boolean ocReady;
    private boolean ocInstalling;
    private boolean userStoppedOpenCode;
    private boolean visionOnlyFilter;

    private LinearLayout history, chips;
    private ScrollView scroll;
    private TextView heading, project, mode, thinkBtn, promptBtn, modelBtn, progress, statusPill;
    private LinearLayout dock;
    private View welcomeScene, welcomeHint;
    private TextView installDetails;
    private TextView installHeading, installStepTitle, installPctView, installLogBox, installBtnView;
    private LinearLayout installCardView;
    private ProgressBar installBarView;
    private FrameLayout sendBtn;
    private ImageView sendIcon;
    private EditText input;
    private File home, camera;
    private ChatTurn runner;
    private final ChatTurn.Listener events=this::receiveTurn;
    private boolean booting;
    private int bootGeneration;
    private boolean modelsLoading, modelRetryPending, openPickerWhenReady;
    private int modelRetries;
    private OpenCodeBridge.SessionEndpoint modelEndpoint;
    private final Runnable retryModels=this::requestModels;
    private int attempts;
    private final Runnable retryBoot=()->{ if(this.visible && !ocReady && runner==null) bootOpenCode(); };
    private boolean importing;
    private long turnStart, lastUpdate;
    private String phase, turnResult = "";
    private boolean incomplete, failed, stopping;
    private boolean hasReport, hasTool, interrupted;
    private boolean unreadOutput;

    private void markOutput(boolean unread) {
        if(unreadOutput==unread) return;
        unreadOutput=unread;
        jump.setColorFilter(unread ? palette.onAccent : INK);
        jump.setBackground(AlpineUi.ripple(this,
                AlpineUi.shape(this,unread?accent:PANEL,unread?0:edge,24),24));
        String label=unread ? "New output · Jump to latest message" : "Jump to latest message";
        jump.setContentDescription(label);
        jump.setTooltipText(label);
    }

    private boolean canContinue() {
        return incomplete || ((failed || interrupted) && (hasReport || hasTool));
    }

    private void rememberReport(String value) {
        if(value.trim().isEmpty()) return;
        hasReport=true;
        incomplete=ReplyState.openFence(value);
    }
    private boolean drawingHistory;
    private TextView usage;
    private ImageButton jump;
    private LiveReply liveReply;
    private TurnWave wave;

    private final java.util.concurrent.ExecutorService thumbnails =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private volatile int page;

    private boolean follow = true, visible, light, haptics, loading;
    private int fontDelta, gap, widthMode, tokenEstimate, firstRow;
    private boolean touching;
    private TextView earlier;
    private final Set<String> imagePaths = new HashSet<>();
    private final Runnable draftSave = () -> {
        if (id == null || input == null || loading) return;
        SharedPreferences.Editor edit=prefs.edit();
        writeDraft(edit);
        edit.apply();
    };
    private boolean frameQueued, snapTail=true, jumpShown, userMotion;
    private long lastFrame, lastPreview;
    private String pendingPreview;
    private final Runnable paintPending=()->{
        String next=pendingPreview;
        pendingPreview=null;
        if(next!=null && visible && runner!=null && !stopping) {
            lastPreview=android.os.SystemClock.uptimeMillis();
            stream(next);
        }
    };

    private void previewReply(String value) {
        boolean away=!follow && (liveReply==null || liveReply.body.getTop()>scroll.getScrollY()+scroll.getHeight());
        long delay=ChatTail.previewDelay(away,android.os.SystemClock.uptimeMillis()-lastPreview);
        boolean queued=pendingPreview!=null;
        pendingPreview=value;
        if(!queued)scroll.postOnAnimationDelayed(paintPending,delay);
    }

    private int tailEnd() { return Math.max(0,history.getHeight()-scroll.getHeight()); }

    private void updateJump() {
        if(follow) markOutput(false);
        boolean show=ChatTail.showJump(messages!=null && messages.length()>0,follow,
                tailEnd()-scroll.getScrollY(),dp(2));
        if(show==jumpShown) return;
        jumpShown=show;
        ImageButton icon=jump;
        icon.animate().cancel();
        icon.setEnabled(show);
        if(show) {
            icon.setAlpha(0f);
            icon.setScaleX(.86f);
            icon.setScaleY(.86f);
            icon.setVisibility(View.VISIBLE);
        }
        float size=show?1f:.86f;
        icon.animate().alpha(show?1f:0f).scaleX(size).scaleY(size).setDuration(show?160:100)
                .withEndAction(()->{if(!show && !jumpShown) icon.setVisibility(View.GONE);}).start();
    }

    private void cancelTail() {
        scroll.removeCallbacks(followBottom);
        frameQueued=false;
        lastFrame=0;
    }

    private final Runnable followBottom = new Runnable() {
        @Override public void run() {
            frameQueued=false;
            if(!visible || isDestroyed()) return;
            if(!follow && !touching && selectionMode==null && !history.isLayoutRequested()
                    && tailEnd()==0) follow=true;
            if(messages==null || messages.length()==0 || !follow || touching || selectionMode!=null) {
                lastFrame=0;
                updateJump();
                return;
            }
            if(pendingPreview!=null) {
                scroll.removeCallbacks(paintPending);
                paintPending.run();
            }
            long now=android.os.SystemClock.uptimeMillis();
            int end=tailEnd(), y=scroll.getScrollY();
            boolean snap=snapTail || !android.animation.ValueAnimator.areAnimatorsEnabled();
            int next=ChatTail.next(y,end,lastFrame==0?16:now-lastFrame,snap);
            if(scroll.getHeight()>0 && !history.isLayoutRequested()) snapTail=false;
            lastFrame=next==end?0:now;
            if(next!=y) scroll.scrollTo(0,next);
            updateJump();
            if(next!=end) below();
        }
    };

    private void below() {
        if(frameQueued || !visible || isDestroyed()) return;
        frameQueued=true;
        scroll.postOnAnimation(followBottom);
    }

    private void holdForExpansion() {
        follow=false;
        cancelTail();
        // Measure the expanded content before deciding if a jump control is needed.
        ScrollView owner=scroll;
        int generation=page;
        owner.post(()->{
            if(scroll!=owner || generation!=page || follow || touching) return;
            if(tailEnd()-owner.getScrollY()<=dp(2) && !history.isLayoutRequested()) follow=true;
            below();
        });
    }

    private void jumpToLatest() {
        if(selectionMode!=null) selectionMode.finish();
        scroll.fling(0);
        follow=true;
        snapTail=false;
        updateJump();
        below();
    }

    private void pulse(View v) {
        if (haptics) v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    private final class LiveReply implements ReplyBlocks.Sink {
        final ReplyBlocks cursor = new ReplyBlocks();
        final LinearLayout body = box(true);
        String raw = "";
        TextView prose, preview;
        LinearLayout card;

        LiveReply() {
            body.setPadding(dp(8), dp(4), dp(8), dp(6));
            history.addView(body, -1, -2);
            if(!getSystemService(android.os.PowerManager.class).isPowerSaveMode()){
                body.setAlpha(.6f);body.setTranslationY(dp(4));
                body.animate().alpha(1).translationY(0).setDuration(160).start();
            }
        }

        @Override public void prose(String value) {
            removeProse();
            addReplyProse(body, value);
        }

        @Override public void code(String language, String value) {
            removeProse();
            if (card != null) body.removeView(card);
            card = null;
            preview = null;
            addReplyCodeBlock(body, language, value);
        }

        void removeProse() {
            if (prose != null) body.removeView(prose);
            prose = null;
        }

        void update(String value) {
            raw = value;
            cursor.consume(raw, this);
            if (cursor.inCode()) {
                removeProse();
                if (card == null) {
                    card = codeFrame(body, cursor.language(),
                            () -> cursor.code(raw));
                    preview = text("", 12 + fontDelta, 0xffcbe0f5);
                    preview.setTypeface(Typeface.MONOSPACE);
                    if (PhoneUi.phone(ChatActivity.this)) preview.setMaxLines(CODE_PREVIEW_LINES);
                    else preview.setLines(CODE_PREVIEW_LINES);
                    preview.setPadding(0, dp(4), 0, 0);
                    preview.setEllipsize(TextUtils.TruncateAt.END);
                    card.addView(preview, -1, -2);
                    below();
                }
                String sample = cursor.preview(raw, CODE_PREVIEW_CHARS + 1);
                String shown = makePreview(sample, CODE_PREVIEW_CHARS, CODE_PREVIEW_LINES);
                if (shown.length() < sample.trim().length()) shown += "…";
                if (!shown.contentEquals(preview.getText())) preview.setText(ChatFormat.code(shown,light));
            } else {
                String tail = cursor.prose(raw);
                if (tail.isEmpty()) { removeProse(); return; }
                if (prose == null) {
                    prose = text("",(PhoneUi.phone(ChatActivity.this)?12:14)+fontDelta,INK);
                    prose.setLineSpacing(dp(Math.max(0,gap-1)),1);
                    body.addView(prose,-1,-2);
                    below();
                }
                String shown = tail.trim();
                if (!shown.equals(prose.getTag())) {
                    prose.setTag(shown);
                    prose.setText(ChatFormat.prose(shown, light));
                }
            }
        }
    }

    private void stream(String text) {
        if(liveReply!=null && text.equals(liveReply.raw))return;
        if (liveReply != null && !text.startsWith(liveReply.raw)) clearStream();
        if (liveReply == null) { closeWork(""); liveReply = new LiveReply(); }
        liveReply.update(text);
    }

    private void clearStream() {
        if(scroll!=null) scroll.removeCallbacks(paintPending);
        pendingPreview=null;
        if (liveReply != null) history.removeView(liveReply.body);
        liveReply = null;
    }

    private ChatTimeline<JSONArray> timeline=new ChatTimeline<>();
    private final IdentityHashMap<ChatTimeline.Block<JSONArray>,WorkCard> workCards=new IdentityHashMap<>();

    private final class WorkCard {
        final ChatTimeline.Block<JSONArray> block;
        final LinearLayout bar=box(false), body=box(true);
        final TextView mark=text("",15,accent), title=text("",PhoneUi.phone(ChatActivity.this)?12:13,INK);
        final TextView preview=text("",PhoneUi.phone(ChatActivity.this)?11:12,DIM);
        final ImageView arrow=new ImageView(ChatActivity.this);
        final TextView files=text("",11,MINT);
        final Map<JSONArray,String> edits=new LinkedHashMap<>();
        final RunIndex index=new RunIndex();
        final TextView filter=text("Filter",11,accent);
        RunIndex.Filter selected=RunIndex.Filter.ALL;
        boolean expanded;
        void select(RunIndex.Filter choice){
            selected=choice;
            for(int i=0;i<body.getChildCount();i++)
                body.getChildAt(i).setVisibility(index.matches(i,choice)?View.VISIBLE:View.GONE);
            if(!expanded)bar.performClick();else refresh();
        }
        void chooseFilter(){
            LinearLayout list=box(true);
            Dialog d=panel(false,"Activity log",list);
            String[] names={"All steps","Failures","File edits","Commands"};
            for(RunIndex.Filter choice:RunIndex.Filter.values()){
                int count=index.count(choice);
                if(count>0)row(list,d,names[choice.ordinal()]+ "   ·   "+count,
                        choice==selected?"Current filter":"Show matching steps",()->select(choice));
            }
            d.show();
        }
        WorkCard(ChatTimeline.Block<JSONArray> block) {
            this.block=block;
            bar.setGravity(Gravity.CENTER_VERTICAL);
            bar.setPadding(dp(6),dp(8),dp(8),dp(8));
            bar.setMinimumHeight(dp(48));
            bar.setBackground(AlpineUi.ripple(ChatActivity.this,AlpineUi.shape(ChatActivity.this,
                    (SURFACE&0xffffff)|0xe9000000,0,8),8));
            View rail=new View(ChatActivity.this);
            rail.setBackgroundColor(accent);
            bar.addView(rail,dp(2),-1);
            mark.setGravity(Gravity.CENTER);
            bar.addView(mark,dp(24),-2);
            LinearLayout labels=box(true);
            labels.setPadding(dp(6),0,dp(6),0);
            PhoneUi.bold(title);
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            preview.setSingleLine();
            preview.setEllipsize(TextUtils.TruncateAt.END);
            preview.setPadding(0,dp(3),0,0);
            labels.addView(title,-1,-2);
            labels.addView(preview,-1,-2);
            files.setMaxLines(2);files.setEllipsize(TextUtils.TruncateAt.END);files.setVisibility(View.GONE);
            labels.addView(files,-1,-2);
            bar.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
            arrow.setImageResource(R.drawable.vs_down);
            arrow.setColorFilter(DIM);
            arrow.setRotation(-90);
            filter.setGravity(Gravity.CENTER);
            filter.setPadding(dp(6),0,dp(6),0);
            filter.setOnClickListener(v->chooseFilter());
            filter.setBackground(AlpineUi.ripple(ChatActivity.this,AlpineUi.shape(ChatActivity.this,PANEL,edge,7),7));
            bar.addView(filter,-2,dp(38));
            bar.addView(arrow,dp(22),dp(18));
            bar.setOnClickListener(v->{
                pulse(v);
                expanded=!expanded;
                if(expanded) holdForExpansion();
                if(!expanded) body.removeCallbacks(fill);
                slidePanel(body, expanded, () -> {
                    body.removeCallbacks(fill);
                    fill.run();
                });
                arrow.animate().rotation(expanded?0:-90).setDuration(140).start();
                refresh();
            });
            body.setVisibility(View.GONE);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
            lp.setMargins(0,dp(6),0,dp(6));
            history.addView(bar,lp);
            history.addView(body,-1,-2);
        }
        // Build long expanded groups in small batches so a tap cannot stall the feed.
        final Runnable fill=new Runnable() {
            @Override public void run() {
                if(!expanded || isDestroyed() || workCards.get(block)!=WorkCard.this) return;
                int limit=Math.min(block.steps.size(),body.getChildCount()+8);
                while(body.getChildCount()<limit) render(body.getChildCount());
                if(body.getChildCount()<block.steps.size()) body.postOnAnimation(this);
            }
        };
        void render(int i) {
            ChatTimeline.Step<JSONArray> step=block.steps.get(i);
            LinearLayout card=step.thought?thoughtCard(step.row):toolCard(step.row,
                    !block.closed && runner!=null);
            card.setVisibility(index.matches(i,selected)?View.VISIBLE:View.GONE);
            View existing=i<body.getChildCount()?body.getChildAt(i):null;
            if(existing!=card) {
                if(existing!=null) body.removeViewAt(i);
                body.addView(card,i,new LinearLayout.LayoutParams(-1,-2));
            }
        }
        void refresh() {
            boolean live=runner!=null && !block.closed && timeline.tail()==block;
            // Single finished actions already have their own disclosure and need no second toggle.
            if(edits.isEmpty() && !live && block.steps.size()==1 && block.result.isEmpty() && block.running==0) {
                android.animation.ValueAnimator runningAnim = slideAnims.remove(body);
                if(runningAnim!=null) runningAnim.cancel();
                if(body.getChildCount()==0) render(0);
                bar.setVisibility(View.GONE);
                body.setAlpha(1f);
                if(body.getLayoutParams()!=null) body.getLayoutParams().height=ViewGroup.LayoutParams.WRAP_CONTENT;
                body.setVisibility(View.VISIBLE);
                return;
            }
            bar.setVisibility(View.VISIBLE);
            if(!slideAnims.containsKey(body)) body.setVisibility(expanded?View.VISIBLE:View.GONE);
            int unresolved=live?0:block.running;
            if(index.count(selected)==0 && selected!=RunIndex.Filter.ALL){
                selected=RunIndex.Filter.ALL;
                for(int i=0;i<body.getChildCount();i++)body.getChildAt(i).setVisibility(View.VISIBLE);
            }
            filter.setVisibility(block.tools>0?View.VISIBLE:View.GONE);
            filter.setText(selected==RunIndex.Filter.ALL?"Filter":selected==RunIndex.Filter.COMMANDS?"Shell":selected==RunIndex.Filter.EDITS?"Edits":"Failed");
            filter.setContentDescription("Filter activity log, "+selected);
            String counts=index.summary();
            if(live && block.running>0)counts+="  ·  "+block.running+" running";
            if(block.failed>0)counts+="  ·  "+block.failed+" failed";
            if(unresolved>0) counts+=" · "+unresolved+" unconfirmed";
            String label=block.heading(live,System.currentTimeMillis()).replace("Worked ","Run ").replace("Working","Running")+"   /   "+counts;
            boolean warning=block.failed>0 || unresolved>0 || block.result.equals("Interrupted");
            String glyph=live?"●":warning?"!":block.result.equals("Stopped")?"■":"✓";
            if(!glyph.contentEquals(mark.getText())) mark.setText(glyph);
            mark.setTextColor(live?accent:warning?AlpineUi.ERR:light?0xff006336:AlpineUi.GREEN);
            if(!label.contentEquals(title.getText())) {
                android.text.SpannableStringBuilder line=new android.text.SpannableStringBuilder(label);
                if(live && block.running>0) tintCount(line,block.running+" running",accent);
                if(block.failed>0) tintCount(line,block.failed+" failed",light?0xffab2030:AlpineUi.ERR);
                title.setText(line);
            }
            int focus=index.focus(live);
            String detail=focus<0?block.preview():block.steps.get(focus).preview;
            boolean failure=focus>=0 && block.steps.get(focus).failed;
            if(failure)detail="Failed · "+detail;
            preview.setTextColor(failure?(light?0xffab2030:AlpineUi.ERR):DIM);
            preview.setTypeface(Typeface.MONOSPACE);
            if(!detail.contentEquals(preview.getText())) preview.setText(detail);
            preview.setVisibility(detail.isEmpty()?View.GONE:View.VISIBLE);
            bar.setContentDescription(label+" "+detail+(expanded?", collapse":", expand"));
        }
    }

    private void refreshTail() {
        WorkCard card=workCards.get(timeline.tail());
        if(card!=null) card.refresh();
    }

    private void closeWork(String result) {
        WorkCard card=workCards.get(timeline.boundary(result));
        if(card==null) return;
        if(card.block.running>0) {
            for(int i=0;i<card.body.getChildCount();i++)
                if(card.block.steps.get(i).running) card.render(i);
        }
        card.refresh();
    }

    private void drawStep(JSONArray row) {
        boolean thought="thought".equals(row.optString(0));
        JSONObject data;
        try {data=new JSONObject(row.optString(1));}
        catch(JSONException ignored) {return;}
        if(thought && data.optString("text").trim().isEmpty()) return;
        String status=data.optString("status","");
        boolean running="running".equals(status)||"streaming".equals(status);
        boolean error="error".equals(status)||"failed".equals(status)||data.optInt("exit",0)!=0;
        String name=data.optString("name","tool");
        String arg=toolArgument(data.optJSONObject("input"));
        String summary=thought?"":ReplyState.stepLabel(cleanToolName(name),running)+(arg.isEmpty()?"":" · "+arg);
        ChatTimeline.Slot<JSONArray> slot=timeline.accept(new ChatTimeline.Step<>(row,thought,summary,running,error,
                data.optLong("startMs",0),data.optLong("durationMs",0)));
        WorkCard card=workCards.get(slot.block);
        if(card==null) {
            card=new WorkCard(slot.block);
            workCards.put(slot.block,card);
        }
        RunIndex.Kind kind=RunIndex.kind(cleanToolName(name),thought);
        card.index.record(slot.index,kind,running,error);
        JSONObject params=data.optJSONObject("input");
        if(kind==RunIndex.Kind.EDIT && params!=null && (params.has("newString") || params.has("new_string") || params.has("content") || params.has("patchText"))){
            String path=params.optString("filePath",params.optString("path",params.optString("file_path","")));
            if(path.isEmpty()&&params.has("patchText"))path="Patch";
            if(!path.isEmpty()){
                String change=(error?"Failed ":running?"Editing ":"Edited ")+path;
                card.edits.put(row,change);
                card.files.setText(change+(card.edits.size()>1?"  ·  "+card.edits.size()+" edit attempts":""));
                card.files.setVisibility(View.VISIBLE);

            }
        }
        if(slot.index<card.body.getChildCount() || (card.expanded && slot.index==card.body.getChildCount())) card.render(slot.index);
        if(!drawingHistory) card.refresh();
        below();
    }

    private int pageStart(int end) {
        return ChatTimeline.pageStart(end,40,i->{
            JSONArray row=messages.optJSONArray(i);
            String kind=row==null?"":row.optString(0);
            return "tool_card".equals(kind)||"thought".equals(kind);
        });
    }

    private void tintCount(android.text.SpannableStringBuilder line,String part,int color) {
        int start=line.toString().lastIndexOf(part);
        if(start>=0) line.setSpan(new android.text.style.ForegroundColorSpan(color),start,start+part.length(),33);
    }

    private TextView replyAction(String title,Runnable fn) {
        TextView action=button(title,title,DIM,fn);
        action.setBackground(AlpineUi.ripple(this,AlpineUi.shape(this,Color.TRANSPARENT,0,10),10));
        PhoneUi.size(action,12);
        return action;
    }

    private int modelLimit(){
        JSONObject info=findModelInfo(model);
        JSONObject limit=info==null?null:info.optJSONObject("limit");
        int max=limit==null?0:limit.optInt("context");
        if(max==0 && info!=null)max=info.optInt("contextWindow",info.optInt("context"));
        return max;
    }
    private int contextEstimate(){
        int base=prefs.getInt(id+"compressed",0);
        if(base>tokenEstimate)base=0;
        return Math.max(0,tokenEstimate-base)+(runner==null?0:ChatChanges.estimate(runner.partial));
    }
    private void updateUsage() {
        if (usage==null || input==null || messages==null) return;
        int approx=contextEstimate()+ChatChanges.estimate(input.getText().toString());
        int max=modelLimit();
        String label=max>0?"≈"+Math.round(100.0*approx/max)+"% context":
            "≈"+String.format(Locale.US,"%,d",approx)+" tokens";
        if(runner!=null) {
            long elapsed=android.os.SystemClock.elapsedRealtime()-runner.started;
            int estimate=runner.completedEstimate+ChatChanges.estimate(runner.partial);
            if(estimate>0 && elapsed>=1000)label+=" · "+Math.round(1000.0*estimate/elapsed)+" t/s";
        }
        usage.setTextColor(max>0 && approx>=max*.85?(light?0xff854500:AlpineUi.AMBER):DIM);
        boolean warnNet="Offline".equals(network) || "Limited".equals(network);
        usage.setVisibility(emptyPhoneChat() && approx==0 && !warnNet
                ? View.GONE : View.VISIBLE);
        usage.setText(warnNet ? (approx==0 && runner==null ? network : network+" · "+label) : label);
        usage.setContentDescription("Health & Performance. "+usage.getText());
    }

    private static final int DEFAULT_MARGIN=0; // Narrow
    private void appearance() {
        if(busy()) return;
        LinearLayout layout=box(true);
        layout.setPadding(dp(16),dp(12),dp(16),dp(6));
        LinearLayout preview=box(true);
        preview.setBackground(AlpineUi.shape(this,palette.sheet,palette.rowBorder,16));
        TextView prompt=AlpineUi.label(this,"How did the build go?",14,INK);
        prompt.setBackground(AlpineUi.shape(this,palette.bubble,0,14));
        prompt.setPadding(dp(10),dp(6),dp(10),dp(6));
        LinearLayout.LayoutParams end=new LinearLayout.LayoutParams(-2,-2);
        end.gravity=Gravity.END;
        preview.addView(prompt,end);
        TextView answer=AlpineUi.label(this,"The build passed.\nYour APK is ready to install.",14,INK);
        answer.setPadding(0,dp(8),0,0);
        preview.addView(answer,-1,-2);
        layout.addView(preview,-1,-2);
        LinearLayout fields=box(true);
        String[] keys={"chatWidth","chatSize","chatGap"};
        int[] initial={DEFAULT_MARGIN,1,1};
        String[] titles={"Side margins","Text size","Line spacing"};
        String[][] choices={{"Narrow","Standard","Wide"},{"Small","Default","Large","Larger"},{"Compact","Standard","Relaxed"}};
        Spinner[] menus=new Spinner[keys.length];
        for(int i=0;i<keys.length;i++) {
            TextView caption=AlpineUi.label(this,titles[i],13,AlpineUi.MUTED);
            caption.setPadding(dp(4),dp(10),0,0);
            fields.addView(caption);
            menus[i]=new Spinner(this);
            menus[i].setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,choices[i]));
            menus[i].setSelection(Math.max(0,Math.min(choices[i].length-1,prefs.getInt(keys[i],initial[i]))));
            menus[i].setId(View.generateViewId());
            caption.setLabelFor(menus[i].getId());
            menus[i].setMinimumHeight(dp(48));
            fields.addView(menus[i],-1,-2);
        }
        CheckBox taps=new CheckBox(this);
        taps.setText("Haptic feedback");
        taps.setChecked(haptics);
        taps.setMinHeight(dp(48));
        fields.addView(taps,-1,-2);
        Runnable refresh=()->{
            int inset=new int[]{6,12,24}[Math.max(0,menus[0].getSelectedItemPosition())];
            preview.setPadding(dp(inset),dp(12),dp(inset),dp(12));
            int size=(PhoneUi.phone(this)?12:14)+2*(menus[1].getSelectedItemPosition()-1);
            for(TextView sample:new TextView[]{prompt,answer}){
                PhoneUi.size(sample,size);
                sample.setLineSpacing(dp(2*menus[2].getSelectedItemPosition()),1);
            }
        };
        for(Spinner menu:menus)menu.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            public void onNothingSelected(android.widget.AdapterView<?> parent){}
            public void onItemSelected(android.widget.AdapterView<?> parent,View view,int position,long id){refresh.run();}
        });
        refresh.run();
        TextView defaults=AlpineUi.secondaryButton(this,"Reset appearance",AlpineUi.ICE);
        defaults.setMinHeight(dp(48));
        defaults.setOnClickListener(v->{for(int i=0;i<menus.length;i++)menus[i].setSelection(initial[i]);taps.setChecked(true);refresh.run();});
        fields.addView(defaults,-1,-2);
        layout.addView(fields,-1,-2);
        ScrollView content=new ScrollView(this);
        content.addView(layout);
        new AlertDialog.Builder(this).setTitle("Chat appearance").setView(content)
                .setNegativeButton("Cancel",null).setPositiveButton("Apply",(d,index)->{
                    SharedPreferences.Editor edit=prefs.edit();
                    for(int i=0;i<keys.length;i++) edit.putInt(keys[i],menus[i].getSelectedItemPosition());
                    edit.putBoolean("taps",taps.isChecked()).apply();
                    save();
                    getIntent().putExtra("chat",id).removeExtra("pre_files");
                    recreate();
                }).show();

    }

    private void table(LinearLayout parent,String[] lines,int start,int end) {
        HorizontalScrollView holder=new HorizontalScrollView(this);
        TableLayout grid=new TableLayout(this);
        for(int i=start;i<end;i++) {
            if(i==start+1) continue;
            TableRow row=new TableRow(this);
            row.setBackgroundColor(i==start?PANEL:BG);
            for(String value:ChatHistory.cells(lines[i])) {
                TextView cell=text("",12,INK);
                cell.setText(ChatFormat.prose(value.trim(),light));
                cell.setMaxWidth(dp(260));
                cell.setPadding(dp(8),dp(5),dp(8),dp(5));
                cell.setTextIsSelectable(true);
                if(i==start) PhoneUi.bold(cell);
                row.addView(cell);
            }
            grid.addView(row);
        }
        holder.addView(grid,-2,-2);
        parent.addView(holder,-1,-2);
    }

    private void imageLinks(LinearLayout parent,String raw) {
        java.util.regex.Matcher m=java.util.regex.Pattern.compile(
                "(?i)(?:/(?:root|tmp|shared|mnt/android-projects|mnt/output)/|\\./)[^\\s`<>()\\[\\]]+?\\.(?:png|jpe?g|webp|gif)\\b").matcher(raw);
        while(m.find() && imagePaths.size()<16) {
            String path=m.group().startsWith("./")?dir+"/"+m.group().substring(2):m.group();
            if(!imagePaths.add(path)) continue;
            PreviewImage img=new PreviewImage(path,240,()->imagePaths.remove(path));
            parent.addView(img,-2,-2);
        }
    }

    private final Set<PreviewImage> previews=Collections.newSetFromMap(new WeakHashMap<>());
    private final class PreviewImage extends ImageView {
        final int owner=page,target;
        final String path;
        final Runnable missing;
        boolean pending;
        PreviewImage(String path,int target,Runnable missing) {
            super(ChatActivity.this);
            this.path=path;
            this.target=target;
            this.missing=missing;
            setMinimumWidth(dp(48));
            setMinimumHeight(dp(48));
            setAdjustViewBounds(true);
            setMaxHeight(dp(220));
            setMaxWidth(dp(320));
            setContentDescription("Preview "+path);
            setOnClickListener(v->showImageViewer(path));
            previews.add(this);
        }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if(pending || getDrawable()!=null || owner!=page || thumbnails.isShutdown()) return;
            pending=true;
            thumbnails.execute(()->{
                if(owner!=page) return;
                Bitmap bitmap=decodePreviewBitmap(path,target);
                runOnUiThread(()->{
                    pending=false;
                    if(isDestroyed() || owner!=page || !isAttachedToWindow()) return;
                    if(bitmap==null) { setVisibility(GONE); missing.run(); return; }
                    setImageBitmap(bitmap);
                    below();
                });
            });
        }
    }

    private final Runnable turnClock = new Runnable() {
        @Override public void run() {
            if (runner == null || isDestroyed() || !visible) return;
            updateClock();
            refreshTail();
            updateUsage();
            progress.postDelayed(this, 1000);
        }
    };

    private void updateClock() {
        long now = android.os.SystemClock.elapsedRealtime();
        long quiet = (now - (runner==null?lastUpdate:runner.lastEvent)) / 1000;
        if(runner!=null) checkHealth(now,quiet);
        if(quiet<30) disconnected=false;
        if(disconnected && !stopping) {
            progress.setTextColor(AlpineUi.ERR);
            progress.setText("Service unreachable · "+quiet+"s quiet");
            return;
        }
        progress.setTextColor(quiet >= 15 ? (light?0xff905000:AlpineUi.AMBER) : INK);
        progress.setText(ReplyState.activity(phase, (now - turnStart) / 1000, quiet));
    }

    private void activity(String next) {
        if (stopping) return;
        lastUpdate = android.os.SystemClock.elapsedRealtime();
        if (!next.equals(phase)) {
            phase = next;
            if(visible) updateClock();
        }
    }

    private boolean emptyPhoneChat() {
        return PhoneUi.phone(this) && messages!=null && messages.length()==0 && runner==null;
    }

    private void fitWelcome(int height) {
        if(!emptyPhoneChat() || height<=0 || welcomeScene==null) return;
        boolean shortScreen=height<dp(390);
        welcomeScene.setVisibility(shortScreen?View.GONE:View.VISIBLE);
        if(welcomeHint!=null) welcomeHint.setVisibility(shortScreen?View.GONE:View.VISIBLE);
    }

    private boolean phoneSetup() {
        return PhoneUi.phone(this) && !ocInstalled && messages!=null && messages.length()==0
                && runner==null && !importing;
    }

    private void showTurnStatus() {
        if(phoneSetup()) {
            // The setup card already shows installation progress and errors.
            wave.setVisibility(View.GONE);
            progress.setVisibility(View.GONE);
            return;
        }
        boolean active = runner != null || importing || ocInstalling;
        wave.setVisibility(active ? View.VISIBLE : View.GONE);
        boolean idle = !active && ocReady && !failed && !canContinue() && turnResult.isEmpty();
        progress.setVisibility(idle ? View.GONE : View.VISIBLE);
        if (idle) {
            progress.setText("");
            progress.setClickable(false);
            return;
        }
        if (runner != null) return;
        if (importing || ocInstalling) {
            progress.setTextColor(light ? 0xff075e93 : AlpineUi.ICE);
            return;
        }
        progress.setTextColor(failed ? AlpineUi.ERR : incomplete ? AlpineUi.AMBER : DIM);
        if (light && (failed || incomplete)) progress.setTextColor(failed?0xffa81a29:0xff915100);
        if (canContinue()) {
            progress.setText(incomplete ? "Code cut off · Tap to continue" :
                    interrupted ? "Stopped · Tap to continue" : "Interrupted · Tap to continue");
        }
        else if (failed) {
            String reason="Turn interrupted";
            for(int i=messages.length()-1;i>=0;i--) {
                JSONArray row=messages.optJSONArray(i);
                if(row==null) continue;
                if("user".equals(row.optString(0))) break;
                if("error".equals(row.optString(0))) { reason=row.optString(1,reason); break; }
            }
            progress.setText(ReplyState.freeLimit(reason)?"Usage limit reached":reason.length()>84?reason.substring(0,84)+"…":reason);
        }
        else if (!turnResult.isEmpty()) progress.setText(turnResult);
        else progress.setText(statusPill.getText().toString().trim());
        progress.setClickable(canContinue());
    }

    private void draftContinuation() {
        if (!canContinue() || busy()) return;
        if (input.length() != 0 || !attachments.isEmpty()) {
            toast("Save or clear your current draft and attachments first.");
            return;
        }
        input.setText(ReplyState.continuation(incomplete,hasTool));
        input.setSelection(input.length());
        input.requestFocus();
    }

    private int dp(float n) { return AlpineUi.dp(this, n); }
    private LinearLayout box(boolean vertical) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }
    private TextView text(String s, int size, int color) {
        if (color==AlpineUi.ICE || color==AlpineUi.CYAN) color=accent;
        if (color==AlpineUi.DIM) color=DIM;
        if (light && (color==0xffb8cbe0 || color==0xffcbe0f5)) color=INK;
        return PhoneUi.regular(AlpineUi.label(this, s, size, color));
    }
    private TextView button(String s, String desc, int color, Runnable fn) {
        TextView t = text(s, 14, color);
        t.setGravity(Gravity.CENTER);
        t.setMinimumHeight(dp(40));
        t.setMinimumWidth(dp(40));
        t.setPadding(dp(10), 0, dp(10), 0);
        t.setSingleLine();
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setContentDescription(desc);
        t.setTooltipText(desc);
        t.setBackground(AlpineUi.ripple(this, AlpineUi.shape(this, PANEL, edge, 20), 20));
        t.setOnClickListener(v -> { pulse(v); fn.run(); });
        return t;
    }
    private void icon(TextView view, int resource, int tint) {
        android.graphics.drawable.Drawable image = getDrawable(resource).mutate();
        image.setTint(tint);
        view.setText("");
        view.setPadding(dp(11), dp(11), dp(11), dp(11));
        view.setCompoundDrawablesWithIntrinsicBounds(image, null, null, null);
        view.setBackground(AlpineUi.ripple(this, AlpineUi.shape(this, Color.TRANSPARENT, 0, 22), 22));
    }
    private ImageView copyIconButton(String desc, View.OnClickListener onClick) {
        ImageView btn = new ImageView(this);
        btn.setImageResource(R.drawable.ui_copy);
        btn.setColorFilter(accent);
        btn.setContentDescription(desc);
        btn.setTooltipText(desc);
        btn.setPadding(dp(7), dp(7), dp(7), dp(7));
        btn.setBackground(AlpineUi.ripple(this, AlpineUi.shape(this, PANEL, edge, 10), 10));
        btn.setOnClickListener(onClick);
        return btn;
    }
    private LinearLayout.LayoutParams flex() { return new LinearLayout.LayoutParams(0, -2, 1); }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
    private boolean busy() {
        if (runner == null && !importing && !ocInstalling) return false;
        toast("Finish or stop the current operation first.");
        return true;
    }
    private void copyToClipboard(String label, String textValue) {
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        if (cm == null) return;
        try { cm.setPrimaryClip(ClipData.newPlainText(label, textValue == null ? "" : textValue)); }
        catch(RuntimeException tooLarge) { toast("Could not copy this much text. Select a smaller section."); return; }
        toast("Copied " + label);
    }

    private void updateFullscreen() {
        boolean hideNavigation = getResources().getConfiguration().smallestScreenWidthDp >= 600
                && !isInMultiWindowMode();
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController bars = getWindow().getInsetsController();
            if (bars == null) return;
            if (hideNavigation) {
                bars.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                bars.show(WindowInsets.Type.statusBars());
                bars.hide(WindowInsets.Type.navigationBars());
            } else {
                bars.show(WindowInsets.Type.systemBars());
            }
        } else {
            int flags = View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;
            if (light) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            if (hideNavigation) flags |= View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION;
            getWindow().getDecorView().setSystemUiVisibility(flags);
        }
    }

    private final SelectionTap selectionTap = new SelectionTap();
    private ActionMode selectionMode, modeAtDown;
    private TextView selectedAtDown;

    @Override public void onActionModeStarted(ActionMode mode) {
        super.onActionModeStarted(mode);
        if (getCurrentFocus() instanceof TextView) selectionMode = mode;
    }

    @Override public void onActionModeFinished(ActionMode mode) {
        if (selectionMode == mode) { selectionMode = null; below(); }
        super.onActionModeFinished(mode);
    }

    private float swipeX,swipeY;
    private boolean swipeEnabled;
    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        float x = event.getRawX(), y = event.getRawY();
        if (action == MotionEvent.ACTION_DOWN) {
            swipeX=x; swipeY=y;
            touchedMessage=hitMessage(x,y);
            swipeEnabled=selectionMode==null;
            View focus = getCurrentFocus();
            selectedAtDown = focus instanceof TextView ? (TextView) focus : null;
            modeAtDown = selectionMode;
            selectionTap.begin(selectedAtDown != null && selectedAtDown.hasSelection(),
                    x, y, ViewConfiguration.get(this).getScaledTouchSlop());
        } else if (action == MotionEvent.ACTION_MOVE) {
            selectionTap.move(x, y);
        } else if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN) {
            swipeEnabled=false;
            selectionTap.cancel();
            selectedAtDown = null;
            modeAtDown = null;
        }
        float density=getResources().getDisplayMetrics().density;
        if(action==MotionEvent.ACTION_UP && swipeEnabled && selectionMode==null && touchedMessage!=null
                && event.getEventTime()-event.getDownTime()<600
                && Conversation.swipe(swipeX/density,(x-swipeX)/density,(y-swipeY)/density)){
            MotionEvent cancel=MotionEvent.obtain(event);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            super.dispatchTouchEvent(cancel);
            cancel.recycle();
            selectionTap.cancel();
            if(positionOf(touchedMessage)>=0)quoteMessage(touchedMessage);
            touchedMessage=null;
            return true;
        }
        if(action==MotionEvent.ACTION_UP && swipeEnabled && selectionMode==null &&
                ChatHealth.swipe(drawer!=null,swipeX/density,(x-swipeX)/density,(y-swipeY)/density)) {
            MotionEvent cancel=MotionEvent.obtain(event);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            super.dispatchTouchEvent(cancel);
            cancel.recycle();
            selectionTap.cancel();
            if(drawer==null) sessions(); else drawer.dismiss();
            return true;
        }
        boolean dismiss = action == MotionEvent.ACTION_UP && selectionTap.end(x, y,
                event.getEventTime() - event.getDownTime(), ViewConfiguration.getLongPressTimeout());
        boolean handled = super.dispatchTouchEvent(event);
        if (action == MotionEvent.ACTION_UP) {
            TextView old = selectedAtDown;
            if (dismiss && old != null && (selectionMode == null || selectionMode == modeAtDown)) {
                if (modeAtDown != null && selectionMode == modeAtDown) modeAtDown.finish();
                if (old.hasSelection() && old.getText() instanceof android.text.Spannable) {
                    android.text.Selection.setSelection((android.text.Spannable) old.getText(),
                            old.getSelectionEnd());
                }
            }
            selectedAtDown = null;
            modeAtDown = null;
        }
        return handled;
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) updateFullscreen();
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration config) {
        super.onConfigurationChanged(config);
        if(voice!=null)voice.resize();
        if(folderPicker!=null && folderPicker.isShowing())folderPicker.resize();
        if(palette!=null && colorMode==ChatTheme.AUTO && light!=ChatTheme.isLight(colorMode,night())) {
            applyTheme(palette.theme,colorMode);
            if(picker!=null) picker.paint();
        }
        updateFullscreen();
        getWindow().getDecorView().requestLayout();
    }

    private void reveal(View view) {
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) return;
        view.animate().cancel();
        view.setAlpha(.82f);
        view.setTranslationY(dp(5));
        view.animate().alpha(1f).translationY(0f).setDuration(160)
                .setInterpolator(new android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f))
                .start();
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        bootStart=android.os.SystemClock.elapsedRealtime();
        SessionService.idleStopped=false;
        // Overlap service startup with theme, saved history and view construction.
        java.util.concurrent.Future<OpenCodeBridge.SessionEndpoint> startup =
                SessionService.turn==null && !OpenCodeBridge.isInstalling()
                        ? OpenCodeBridge.beginUiBoot(this) : null;
        prefs = getSharedPreferences("chat", MODE_PRIVATE);
        int old=prefs.getInt("chatTheme",0);
        ChatTheme theme=ChatTheme.read(prefs.getString("scene",old==1?"AMOLED":"RIDGE"));
        int chosen=prefs.getInt("sceneMode",old==2?ChatTheme.LIGHT:ChatTheme.DARK);
        // Restore the previous dark Aurora look once. Later theme selections always win.
        if(!prefs.getBoolean("auroraRestore38",false)) {
            SharedPreferences.Editor upgrade=prefs.edit().putBoolean("auroraRestore38",true);
            if(theme==ChatTheme.SEA && !ChatTheme.isLight(chosen,night())) {
                theme=ChatTheme.AURORA;
                upgrade.putString("scene",theme.name());
            }
            upgrade.apply();
        }
        widthMode=prefs.getInt("chatWidth",DEFAULT_MARGIN);
        gap=1+2*prefs.getInt("chatGap",1);
        fontDelta=2*(prefs.getInt("chatSize",1)-1);
        haptics=prefs.getBoolean("taps",true);
        home = new File(getFilesDir(), "rootfs/root");
        try {
            JSONObject cached=new JSONObject(prefs.getString("cachedCatalog","{}"));
            if(cached.optJSONArray("models")!=null) {
                catalogModels=cached.optJSONArray("models");
                defaultModelId=cached.optString("default","");
            }
        } catch(JSONException ignored) { prefs.edit().remove("cachedCatalog").apply(); }
        LinearLayout root=buildChat(theme,chosen);
        String key = state==null ? getIntent().getStringExtra("chat") : state.getString("chat");
        runner=SessionService.turn;
        if(runner!=null) {
            key=runner.key;
            runner.attach(events);
            turnStart=runner.started;
            lastUpdate=android.os.SystemClock.elapsedRealtime();
            phase=runner.phase;
        }
        load(key == null ? prefs.getString("last", "") : key, "/root");
        if(runner!=null) {
            failed=runner.failed;
            stopping=runner.stopped;
            if(!runner.partial.isEmpty()) stream(runner.partial);
        }
        ArrayList<String> preFiles = getIntent().getStringArrayListExtra("pre_files");
        if (state==null && preFiles != null) {
            for (String p : preFiles) {
                if (p != null && !p.isEmpty()) addFile(p, new File(p).getName());
            }
        }
        if (state != null && state.containsKey("camera")) {
            camera = new File(home, state.getString("camera"));
        }
        bootOpenCode(startup);
        maintainStorage();
        ProjectStorage.ensureOnStartup(this);
        if (state == null) reveal(root);
    }

    private boolean night() {
        return (getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    private void themes() {
        getSystemService(android.view.inputmethod.InputMethodManager.class)
                .hideSoftInputFromWindow(input.getWindowToken(),0);
        picker=new ThemePicker(this,palette.theme,colorMode,this::applyTheme);
        picker.show();
    }

    private void applyTheme(ChatTheme theme,int chosen) {
        String draft=input.getText().toString();
        int start=input.getSelectionStart(), end=input.getSelectionEnd();
        int y=scroll.getScrollY();
        boolean pinned=follow;
        CharSequence status=statusPill.getText(), operation=progress.getText();
        String partial=pendingPreview!=null?pendingPreview:liveReply==null?null:liveReply.raw;
        progress.removeCallbacks(turnClock);
        cancelTail();
        scroll.removeCallbacks(paintPending);
        pendingPreview=null;
        snapTail=pinned;
        input.removeCallbacks(draftSave);
        page++;
        imagePaths.clear();
        promptAnchors.clear();
        promptLabels.clear();
        cardViews.clear();
        timeline.clear();
        workCards.clear();
        liveReply=null;
        loading=true;
        buildChat(theme,chosen);
        input.setText(draft);
        if(start>=0 && end>=0) input.setSelection(start,end);
        loading=false;
        input.postDelayed(draftSave,350);
        statusPill.setText(status);
        statusPill.setTextColor(ocReady?(light?0xff006336:AlpineUi.GREEN):accent);
        progress.setText(operation);
        follow=pinned;
        refreshChips();
        if(messages.length()==0) renderWelcomeOrSetup();
        else {
            history.setGravity(Gravity.TOP);
            drawPage(firstRow);
        }
        if(partial!=null) stream(partial);
        labels();
        if(ocInstalling && OpenCodeBridge.isInstalling()) OpenCodeBridge.attachInstallListener(installEvents);
        if(runner!=null) turnClock.run();
        if(!pinned && !emptyPhoneChat()) {
            ScrollView current=scroll;
            current.post(()->{if(current==scroll){current.scrollTo(0,y); updateJump();}});
        }
        prefs.edit().putString("scene",theme.name()).putInt("sceneMode",chosen).apply();
    }

    private LinearLayout buildChat(ChatTheme theme,int chosen) {
        colorMode=chosen;
        light=ChatTheme.isLight(chosen,night());
        palette=new ChatTheme.Colors(theme,light);
        BG=palette.sky;
        SURFACE=palette.surface;
        PANEL=palette.panel;
        INK=palette.ink;
        DIM=palette.muted;
        MINT=light?0xff006653:AlpineUi.TEAL;
        accent=palette.accent;
        edge=palette.border;
        View decor=getWindow().getDecorView();
        int flags=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        decor.setSystemUiVisibility((decor.getSystemUiVisibility() & ~flags)|(light?flags:0));
        Window window = getWindow();
        WindowManager.LayoutParams layout = window.getAttributes();
        layout.layoutInDisplayCutoutMode = android.os.Build.VERSION.SDK_INT >= 30
                ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        window.setAttributes(layout);
        if (android.os.Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false);
        if (android.os.Build.VERSION.SDK_INT >= 29) window.setStatusBarContrastEnforced(false);
        window.setStatusBarColor(Color.TRANSPARENT);
        // Keep the scene behind the header even during the entrance animation.
        scene=new ChatScene(palette,false);
        window.setBackgroundDrawable(scene);
        if(visible) restartMotion();
        updateFullscreen();
        getWindow().setNavigationBarColor(palette.horizon);
        LinearLayout root = new LinearLayout(this) {
            private final Rect safe = new Rect();

            @Override public WindowInsets onApplyWindowInsets(WindowInsets insets) {
                if (android.os.Build.VERSION.SDK_INT >= 30) {
                    android.graphics.Insets visible = insets.getInsets(WindowInsets.Type.systemBars()
                            | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                    safe.set(visible.left, visible.top, visible.right, visible.bottom);
                } else {
                    // Older windows retain adjustResize and fit the navigation bar themselves.
                    DisplayCutout cutout = insets.getDisplayCutout();
                    safe.set(0, insets.getSystemWindowInsetTop(), 0, 0);
                    if (cutout != null) {
                        safe.left = cutout.getSafeInsetLeft();
                        safe.right = cutout.getSafeInsetRight();
                        safe.top = Math.max(safe.top, cutout.getSafeInsetTop());
                        safe.bottom = cutout.getSafeInsetBottom();
                    }
                }
                requestLayout();
                return insets;
            }

            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int width = MeasureSpec.getSize(widthSpec);
                float scale = widthMode==0 ? 0.5f : widthMode==2 ? 2f : 1f;
                int gutter = width >= dp(600) ? Math.min(dp(33.75f*scale), Math.round(width * 0.028125f*scale)) : dp(12*scale);
                setPadding(gutter + safe.left, safe.top, gutter + safe.right, dp(10) + safe.bottom);
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        root.setOrientation(LinearLayout.VERTICAL);


        int pillFill = palette.code;
        int pillStroke = edge;

        // Header bar
        LinearLayout bar = box(false);
        bar.setBackgroundColor(Color.TRANSPARENT);
        bar.setBaselineAligned(false);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(8), dp(5), dp(10), dp(5));
        root.addView(bar, -1, -2);

        // iconBox takes dp. Only the outer layout parameters take pixels.
        boolean tablet=!PhoneUi.phone(this);
        if(!tablet) bar.setPadding(0,dp(4),0,dp(4));
        FrameLayout menu = iconBox(R.drawable.chat_menu, INK, "Sessions", 38, tablet ? 30 : 24, Color.TRANSPARENT, 0, this::sessions);
        bar.addView(menu, dp(38), dp(38));

        heading = text("New chat", tablet ? 16 : 14, INK);
        PhoneUi.bold(heading);
        heading.setSingleLine();
        heading.setEllipsize(TextUtils.TruncateAt.END);
        heading.setPadding(dp(6), dp(3), dp(tablet?8:4), dp(3));
        heading.setBackground(AlpineUi.ripple(this, AlpineUi.shape(this, Color.TRANSPARENT, 0, 14), 14));
        heading.setOnClickListener(v -> sessions());
        LinearLayout titles = box(true);
        titles.addView(heading, -1, -2);
        statusPill = text("  Checking…", tablet ? 11 : 10, DIM);
        statusPill.setSingleLine();
        statusPill.setEllipsize(TextUtils.TruncateAt.END);
        statusPill.setPadding(dp(3), 0, dp(6), dp(2));
        statusPill.setTooltipText("Refresh OpenCode");
        statusPill.setOnClickListener(v -> { userStoppedOpenCode = false; attempts=0; bootOpenCode(); });
        titles.addView(statusPill, -1, -2);
        bar.addView(titles, flex());

        project = text("", tablet ? 12 : 11, accent);
        if (tablet) PhoneUi.bold(project);
        project.setGravity(Gravity.CENTER);
        project.setSingleLine();
        project.setEllipsize(TextUtils.TruncateAt.END);
        project.setMaxWidth(dp(tablet?146:78));
        project.setPadding(dp(tablet?10:8), dp(tablet?4:2), dp(tablet?10:8), dp(tablet?4:2));
        project.setContentDescription("Choose project folder");
        project.setTooltipText("Choose project folder");
        project.setBackground(AlpineUi.ripple(this, AlpineUi.shape(this, pillFill, pillStroke, tablet?14:12), tablet?14:12));
        project.setOnClickListener(v -> roots(true));
        bar.addView(project, new LinearLayout.LayoutParams(-2, dp(tablet?28:24)));

        bar.addView(iconBox(R.drawable.chat_folder,accent,"Workspace",40,20,Color.TRANSPARENT,0,()->workspace(0)),dp(40),dp(40));
        FrameLayout add = iconBox(R.drawable.chat_new, INK, "New chat", 38, tablet ? 29 : 24, Color.TRANSPARENT, 0, () -> switchChat("", dir));
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(dp(38), dp(38));
        nlp.leftMargin = dp(6);
        bar.addView(add, nlp);

        root.addView(AlpineUi.hairline(this, 0));

        // Transcript
        scroll = new ScrollView(this) {
            @Override public boolean dispatchTouchEvent(MotionEvent event) {
                int action=event.getActionMasked();
                if(action==MotionEvent.ACTION_DOWN) {
                    touching=true;
                    cancelTail();
                }
                userMotion=action==MotionEvent.ACTION_MOVE;
                boolean handled=super.dispatchTouchEvent(event);
                userMotion=false;
                if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL) {
                    touching=false;
                    below();
                }
                return handled;
            }
            @Override public boolean onGenericMotionEvent(MotionEvent e) {
                userMotion=true;
                try { return super.onGenericMotionEvent(e); }
                finally { userMotion=false; }
            }
            @Override public boolean performAccessibilityAction(int action,Bundle arguments) {
                if(action==android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) {
                    follow=false;
                    cancelTail();
                }
                return super.performAccessibilityAction(action,arguments);
            }
        };
        scroll.setFillViewport(true);
        history = box(true);
        history.setPadding(dp(tablet?6:2), dp(8), dp(tablet?6:2), dp(8));
        scroll.addView(history);
        history.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if(v==history && b-t!=ob-ot) {
                if(!follow && !touching && b-t<ob-ot && tailEnd()-scroll.getScrollY()<=dp(2))
                    follow=true;
                below();
            }
        });
        scroll.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if(v==scroll && b-t!=ob-ot) {
                fitWelcome(b-t);
                below();
            }
        });
        FrameLayout feed=new FrameLayout(this);
        feed.addView(scroll,-1,-1);
        jump=new ImageButton(this);
        jumpShown=false;
        unreadOutput=false;
        jump.setContentDescription("Jump to latest message");
        jump.setTooltipText("Jump to latest message");
        jump.setImageResource(R.drawable.ui_jump_latest);
        jump.setColorFilter(INK);
        jump.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int jumpInset=dp(tablet?12:15);
        jump.setPadding(jumpInset,jumpInset,jumpInset,jumpInset);
        jump.setBackground(AlpineUi.ripple(this,AlpineUi.shape(this,PANEL,edge,24),24));
        jump.setElevation(dp(4));
        jump.setOnClickListener(v->{pulse(v);jumpToLatest();});
        jump.setVisibility(View.GONE);
        FrameLayout.LayoutParams jp=new FrameLayout.LayoutParams(dp(48),dp(48),Gravity.BOTTOM|Gravity.END);
        jp.setMargins(0,0,dp(10),dp(10));
        feed.addView(jump,jp);
        scroll.setOnScrollChangeListener((v,x,y,oldX,oldY)->{
            if(v!=scroll) return;
            scheduleWindow();
            boolean wasFollowing=follow;
            follow=ChatTail.following(follow,userMotion,y-oldY,tailEnd()-y,dp(2));
            if(!wasFollowing && follow) below();
            updateJump();
        });
        sideIndex=new ConversationIndex(null);
        indexPane=sideIndex.container;
        indexPane.setFocusableInTouchMode(true);
        LinearLayout transcript=new LinearLayout(this){
            @Override protected void onMeasure(int w,int h){
                boolean split=MeasureSpec.getSize(w)>=dp(800) && option("index");
                int visibility=split?VISIBLE:GONE;
                if(indexPane.getVisibility()!=visibility){
                    indexPane.setVisibility(visibility);
                    if(split)sideIndex.filter();
                }
                super.onMeasure(w,h);
            }
        };
        transcript.setBaselineAligned(false);
        LinearLayout.LayoutParams rail=new LinearLayout.LayoutParams(dp(248),-1);
        rail.setMargins(0,dp(8),dp(12),dp(8));
        transcript.addView(indexPane,rail);
        transcript.addView(feed,new LinearLayout.LayoutParams(0,-1,1));
        root.addView(transcript,new LinearLayout.LayoutParams(-1,0,1));

        dock=box(true);
        root.addView(dock,-1,-2);
        progress = text("", tablet?13:11, INK);
        progress.setPadding(dp(8), dp(4), dp(8), dp(4));
        progress.setMaxLines(2);
        progress.setEllipsize(TextUtils.TruncateAt.END);
        progress.setOnClickListener(v -> draftContinuation());
        LinearLayout stateRow=box(false);
        stateRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        wave = new TurnWave(this, light);
        stateRow.addView(wave,dp(20),dp(18));
        stateRow.addView(progress,flex());
        usage=text("",tablet?11:10,DIM);
        usage.setPadding(dp(4),dp(3),dp(4),dp(3));
        usage.setMaxWidth(dp(tablet?180:138));
        usage.setSingleLine();
        usage.setEllipsize(TextUtils.TruncateAt.END);
        usage.setOnClickListener(v->health());
        stateRow.addView(usage);
        dock.addView(stateRow,-1,-2);

        HorizontalScrollView strip = new HorizontalScrollView(this);
        strip.setHorizontalScrollBarEnabled(false);
        chips = box(false);
        chips.setPadding(dp(2), 0, dp(2), dp(4));
        strip.addView(chips, -2, -2);
        dock.addView(strip, -1, -2);

        // Controls strip above composer
        LinearLayout composer = box(true);
        int editorFill=ChatTheme.mix(SURFACE,PANEL,.22f);
        GradientDrawable compNormal = AlpineUi.shape(this, editorFill, edge, 20);
        GradientDrawable compFocus = AlpineUi.shape(this, editorFill, accent, 20);
        composer.setBackground(compNormal);
        composer.setPadding(dp(8), dp(4), dp(8), dp(8));
        LinearLayout options = box(false);

        mode = button("", "Change agent", accent, () -> {
            if (!busy()) { agent = agent.equals("build") ? "plan" : "build"; save(); labels(); }
        });
        PhoneUi.size(mode,11);
        PhoneUi.bold(mode);
        mode.setMinimumHeight(dp(28));
        mode.setPadding(dp(10), 0, dp(10), 0);
        options.addView(mode);
        approvalChip=button("Approvals","OpenCode approvals",accent,this::approvals);
        PhoneUi.size(approvalChip,tablet?11:10.5f);
        PhoneUi.bold(approvalChip);
        approvalChip.setMinimumHeight(dp(28));
        approvalChip.setPadding(dp(9),0,dp(9),0);
        LinearLayout.LayoutParams approvalBounds=new LinearLayout.LayoutParams(-2,-2);
        approvalBounds.leftMargin=dp(5);
        options.addView(approvalChip,approvalBounds);

        thinkBtn = button("", "Thinking level", INK, this::chooseVariant);
        PhoneUi.size(thinkBtn,11);
        PhoneUi.bold(thinkBtn);
        thinkBtn.setMinimumHeight(dp(28));
        thinkBtn.setPadding(dp(9), 0, dp(9), 0);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
        tlp.leftMargin = dp(5);
        thinkBtn.setVisibility(View.GONE);
        options.addView(thinkBtn, tlp);

        promptBtn = button("Prompts", "Jump to sent prompts", INK, this::jumpToPrompt);
        PhoneUi.size(promptBtn,11);
        PhoneUi.bold(promptBtn);
        promptBtn.setMinimumHeight(dp(28));
        promptBtn.setPadding(dp(9), 0, dp(9), 0);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-2, -2);
        plp.leftMargin = dp(5);
        promptBtn.setVisibility(View.GONE);
        options.addView(promptBtn, plp);

        styleChip(thinkBtn,ChatTheme.Chip.REASON,R.drawable.chip_reason);
        styleChip(promptBtn,ChatTheme.Chip.PROMPTS,R.drawable.chip_prompts);
        options.setBaselineAligned(false);
        options.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        if(!tablet) {
            for(TextView chip:new TextView[]{mode,approvalChip,thinkBtn,promptBtn}) {
                PhoneUi.size(chip,10);
                PhoneUi.regular(chip);
                chip.setMinimumHeight(dp(36));
                chip.setPadding(dp(5),0,dp(5),0);
            }
        }
        if(dictation!=null)dictation.close();
        input = PhoneUi.regular(new EditText(this));
        dictation=new InlineDictation(input,palette);
        composer.addView(dictation.view(),-1,-2);
        input.setBackground(null);
        input.setPadding(dp(5), dp(4), dp(5), dp(3));
        input.setHint("Ask Alpine…");
        input.setHintTextColor(DIM);
        input.setTextColor(INK);
        input.setHighlightColor((accent & 0xffffff) | 0x55000000);
        if(light && android.os.Build.VERSION.SDK_INT>=29) input.setTextCursorDrawable(R.drawable.chat_cursor);
        PhoneUi.size(input,(tablet?14:12.5f)+fontDelta);
        input.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence v,int a,int b,int c){}
            public void onTextChanged(CharSequence v,int a,int b,int c){}
            public void afterTextChanged(android.text.Editable text){
                dictation.edited();
                if(loading || id==null) return;
                input.removeCallbacks(draftSave);
                input.postDelayed(draftSave,350);
                updateUsage();
            }
        });
        input.setMinimumHeight(dp(tablet?38:34));
        input.setMaxLines(6);
        input.setOnFocusChangeListener((v, hasFocus) -> composer.setBackground(hasFocus ? compFocus : compNormal));
        LinearLayout line=box(false);
        TextView shortcut=button(">_","Local commands",accent,this::localCommands);
        shortcut.setTypeface(getResources().getFont(R.font.terminal_mono),Typeface.BOLD);
        if(!tablet) PhoneUi.size(shortcut,12);
        shortcut.setGravity(Gravity.CENTER);
        shortcut.setPadding(0,0,0,0);
        shortcut.setBackgroundColor(Color.TRANSPARENT);
        line.addView(shortcut,dp(38),dp(42));
        line.addView(input,flex());
        composer.addView(line,-1,-2);

        LinearLayout actions = box(false);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.setBaselineAligned(false);
        actions.setPadding(0, dp(2), 0, 0);
        composer.addView(actions, -1, -2);

        FrameLayout plus = iconBox(R.drawable.plus, accent, "Add to chat", 32, 17,
                pillFill, pillStroke, this::attach);
        actions.addView(plus, dp(32), dp(32));

        // Match compact dark model pill surface, border, height, and curve with the + button.
        FrameLayout modelSlot=new FrameLayout(this);
        modelBtn = button("", "Choose model", INK, this::chooseModel);
        PhoneUi.size(modelBtn,tablet ? 11 : 10.5f);
        PhoneUi.bold(modelBtn);
        modelBtn.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        modelBtn.setPadding(dp(10), 0, dp(7), 0);
        if(!tablet) PhoneUi.regular(modelBtn);
        android.graphics.drawable.Drawable arrow=getDrawable(R.drawable.vs_down).mutate();
        arrow.setTint(accent);
        arrow.setBounds(0,0,dp(tablet?12:10),dp(tablet?12:10));
        modelBtn.setCompoundDrawablesRelative(null,null,arrow,null);
        modelBtn.setCompoundDrawablePadding(dp(4));
        modelBtn.setBackground(AlpineUi.ripple(this,
                AlpineUi.shape(this, pillFill, pillStroke, 16), 16));
        modelSlot.addView(modelBtn,new FrameLayout.LayoutParams(-2,dp(32),Gravity.START|Gravity.CENTER_VERTICAL));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, dp(32), 1);
        mlp.setMargins(dp(6), 0, dp(6), 0);
        actions.addView(modelSlot, mlp);
        FrameLayout micButton=iconBox(R.drawable.chat_mic,accent,"Dictate message",44,22,0,0,()->openVoice(false));
        micButton.setTooltipText("Tap to dictate · Hold for voice chat");
        micButton.setOnLongClickListener(v->{openVoice(true);return true;});
        actions.addView(micButton,dp(44),dp(44));

        sendBtn = new FrameLayout(this);
        sendBtn.setClickable(true);
        sendBtn.setFocusable(true);
        sendBtn.setOnClickListener(v -> { pulse(v); send(); });
        sendBtn.setTooltipText("Hold to queue text in Workspace");
        sendBtn.setOnLongClickListener(v->{
            String draft=input.getText().toString().trim();
            if(draft.length()>24000){toast("Queue up to 24,000 characters");return true;}
            if(!attachments.isEmpty()){toast("Workspace drafts support text only");return true;}
            if(!draft.isEmpty())ProjectBrain.get(this).sql("INSERT INTO jobs(project,prompt,model,state) VALUES(?,?,?,'Draft')",dir,draft,model);
            workspace(0);return true;
        });
        sendIcon = new ImageView(this);
        sendIcon.setImageResource(R.drawable.chat_send);
        sendIcon.setColorFilter(Color.WHITE);
        int sendSize=dp(tablet?16:14);
        FrameLayout.LayoutParams silp = new FrameLayout.LayoutParams(sendSize,sendSize,Gravity.CENTER);
        sendBtn.addView(sendIcon, silp);
        actions.addView(sendBtn, dp(40), dp(40));
        // Keep the actions pinned above the editor as it grows.
        LinearLayout toolbar=box(false);
        toolbar.setBaselineAligned(false);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(dp(2),0,dp(8),dp(3));
        HorizontalScrollView tools=tablet?new HorizontalScrollView(this):new PhoneStrip(
                mode,approvalChip,thinkBtn,promptBtn);
        tools.setHorizontalScrollBarEnabled(false);
        tools.addView(options,-2,-2);
        toolbar.addView(tools,flex());
        findAction=iconBox(R.drawable.ui_search,INK,"Search chat",40,20,0,0,this::searchChat);
        toolbar.addView(findAction,dp(40),dp(40));
        toolbar.addView(iconBox(R.drawable.terminal_status,INK,"Terminal",40,20,0,0,this::terminal),dp(40),dp(40));
        terminalAction=(FrameLayout)toolbar.getChildAt(toolbar.getChildCount()-1);
        toolbar.addView(iconBox(R.drawable.chat_settings,INK,"Settings",40,20,0,0,this::settings),dp(40),dp(40));
        approvalCard=box(true);
        approvalCard.setPadding(dp(12),dp(8),dp(12),0);
        approvalCard.setBackground(AlpineUi.shape(this,palette.sheet,accent,14));
        dock.addView(approvalCard,-1,-2);
        showApproval();
        dock.addView(toolbar,-1,-2);
        dock.addView(composer,-1,-2);

        if(android.os.Build.VERSION.SDK_INT>=30) animateKeyboard(root);
        if (vscreenFab != null) vscreenFab.onPause();
        setContentView(root);
        vscreenFab = VScreenFab.attach(this);
        if (visible) vscreenFab.onResume();
        root.requestApplyInsets();

        return root;
    }

    @android.annotation.TargetApi(30)
    private void animateKeyboard(View root) {
        root.setWindowInsetsAnimationCallback(new WindowInsetsAnimation.Callback(
                WindowInsetsAnimation.Callback.DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
            @Override public WindowInsets onProgress(WindowInsets insets,List<WindowInsetsAnimation> running) {
                for(WindowInsetsAnimation animation:running) {
                    if((animation.getTypeMask() & WindowInsets.Type.ime())!=0) {
                        root.onApplyWindowInsets(insets);
                        if (drawer != null) drawer.pane.dispatchApplyWindowInsets(insets);
                        break;
                    }
                }
                return insets;
            }
            @Override public void onEnd(WindowInsetsAnimation animation) {
                if((animation.getTypeMask()&WindowInsets.Type.ime())!=0) {
                    root.requestApplyInsets();
                    below();
                    if (drawer != null) drawer.pane.requestApplyInsets();
                }
            }
        });
    }

    private String modelSummary() {
        int count=catalogModels.length();
        if(count==0) return modelsLoading || modelRetryPending ? "Loading models…" : "Models unavailable";
        return count+(count==1 ? " model" : " models");
    }

    private void requestModels() {
        if(!ocReady || modelsLoading || isDestroyed() || isFinishing()) return;
        statusPill.removeCallbacks(retryModels);
        modelRetryPending=false;
        final int generation=bootGeneration;
        modelsLoading=true;
        labels();
        if(messages.length()==0 && welcomeHint instanceof TextView) ((TextView)welcomeHint).setText(welcomeDescription());
        OpenCodeBridge.get(getApplicationContext()).discoverModels(modelEndpoint,catalog ->
            runOnUiThread(() -> {
                if(isDestroyed() || isFinishing() || generation!=bootGeneration) return;
                modelsLoading=false;
                if(!ocReady) return;
                JSONArray fresh=catalog==null ? null : catalog.optJSONArray("models");
                boolean hasList=fresh!=null && fresh.length()>0;
                String selected=catalog==null ? "" : catalog.optString("default","");
                if(hasList) {
                    catalogModels=fresh;
                    if(!selected.isEmpty()) defaultModelId=selected;
                    else if(findModelInfo(defaultModelId)==null) defaultModelId="";
                    if(model.isEmpty() && !defaultModelId.isEmpty()) {
                        JailbreakManager.get(getApplicationContext()).syncModelFromUiAsync(defaultModelId);
                    }
                    Map<String,Object> cache=new HashMap<>();
                    cache.put("models",fresh);
                    cache.put("default",defaultModelId);
                    prefs.edit().putString("cachedCatalog",new JSONObject(cache).toString())
                        .putLong("catalogMs",Math.max(0,android.os.SystemClock.elapsedRealtime()-bootStart-prefs.getLong("serviceMs",0))).apply();
                }
                int delay=ModelDiscovery.retryDelay(modelRetries,hasList,!selected.isEmpty());
                if(delay>=0 && visible) {
                    modelRetryPending=true;
                    modelRetries++;
                    statusPill.postDelayed(retryModels,delay);
                }
                labels();
                if(messages.length()==0 && runner==null && welcomeHint instanceof TextView)
                    ((TextView)welcomeHint).setText(welcomeDescription());
                if(openPickerWhenReady && (hasList || delay<0)) {
                    openPickerWhenReady=false;
                    if(visible && runner==null && !importing) chooseModel();
                }
            }));
    }

    private String welcomeDescription() {
        if(!ocReady) return "Starting OpenCode · "+dir;
        String version=opencodeVersion.isEmpty() ? "" : " v"+opencodeVersion;
        return (PhoneUi.phone(this) ? "" : "OpenCode"+version+" · ")+dir+" · "+modelSummary();
    }

    /** Auto-detects OpenCode installation, boots the service, and loads live models + thinking levels. */
    private void bootOpenCode() { bootOpenCode(null); }

    private void bootOpenCode(java.util.concurrent.Future<OpenCodeBridge.SessionEndpoint> startup) {
        if (OpenCodeBridge.isInstalling()) {
            ocInstalling = true;
            ocInstalled = false;
            ocReady = false;
            booting = false;
            statusPill.setText("  Installing…");
            statusPill.setTextColor(accent);
            if (messages.length() == 0) renderWelcomeOrSetup();
            OpenCodeBridge.attachInstallListener(installEvents);
            labels();
            return;
        }
        if (ocInstalling || booting) return;
        if(runner!=null) {
            ocInstalled=ocReady=true;
            statusPill.setText("  ● Connected");
            if(catalogModels.length()==0 || defaultModelId.isEmpty()) requestModels();
            labels();
            return;
        }
        ocInstalled = OpenCodePatch.guestBinary(this) != null;
        if (!ocInstalled) {
            ocReady = false;
            statusPill.setText("  Not installed");
            statusPill.setTextColor(AlpineUi.AMBER);
            if (messages.length() == 0) renderWelcomeOrSetup();
            labels();
            return;
        }
        ocReady = false;
        statusPill.setText("  Starting…");
        showTurnStatus();
        statusPill.setTextColor(light?0xff075e93:AlpineUi.ICE);
        if (messages.length() == 0) renderWelcomeOrSetup();
        booting=true;
        modelsLoading=false;
        if(startup==null) bootStart=android.os.SystemClock.elapsedRealtime();
        prefs.edit().remove("serviceMs").remove("catalogMs").apply();
        final int generation=++bootGeneration;
        statusPill.removeCallbacks(retryModels);
        modelRetryPending=false;
        modelRetries=0;
        statusPill.removeCallbacks(retryBoot);
        OpenCodeBridge.prepareUiAsync(this, startup, new OpenCodeBridge.BootCallback() {
            @Override public void onMissingBinary() {
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing() || generation!=bootGeneration) return;
                    booting=false;
                    ocInstalled = false;
                    ocReady = false;
                    statusPill.setText("  Not installed");
                    statusPill.setTextColor(AlpineUi.AMBER);
                    if (messages.length() == 0) renderWelcomeOrSetup();
                    labels();
                });
            }
            @Override public void onProgress(String status) {
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing() || generation!=bootGeneration) return;
                    statusPill.setText("  " + status);
                    showTurnStatus();
                    statusPill.setTextColor(light?0xff075e93:AlpineUi.ICE);
                });
            }
            @Override public void onConnected(OpenCodeBridge.SessionEndpoint endpoint) {
                runOnUiThread(()->{
                    if(isDestroyed() || isFinishing() || generation!=bootGeneration) return;
                    booting=false;
                    prefs.edit().putLong("serviceMs",android.os.SystemClock.elapsedRealtime()-bootStart).apply();
                    ocInstalled=ocReady=true;
                    modelEndpoint=endpoint;
                    opencodeVersion=endpoint.version;
                    requestModels();
                    attempts=0;
                    statusPill.setText(endpoint.version.isEmpty()?"  ● Connected":"  ● v"+endpoint.version);
                    statusPill.setTextColor(light?0xff006336:AlpineUi.GREEN);
                    if(runner==null) SessionService.setOpenCodeUi(ChatActivity.this,true,"OpenCode connected");
                    if(messages.length()==0 && runner==null) renderWelcomeOrSetup();
                    labels();
                    if(linked() && runner==null && !importing) syncSession(id,session,dir,endpoint,true);
                });
            }
            @Override public void onError(String message) {
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing() || generation!=bootGeneration) return;
                    booting=false;
                    ocReady = false;
                    openPickerWhenReady=false;
                    statusPill.setText("  Retry ↻");
                    statusPill.setTextColor(AlpineUi.ERR);
                    if(attempts<3 && visible && runner==null) {
                        statusPill.setText("  Reconnecting · "+(attempts+1)+"/3");
                        statusPill.postDelayed(retryBoot,1500L<<attempts++);
                    } else toast("OpenCode boot: " + message);
                    if (messages.length() == 0) renderWelcomeOrSetup();
                    labels();
                });
            }
        });
    }

    /** Derives session header from AI-generated title first, falling back cleanly until generated. */
    private String title() {
        if (aiTitle != null && !aiTitle.trim().isEmpty()) return aiTitle.trim();
        if (messages == null || messages.length() == 0) return "New chat";
        for (int i = 0; i < messages.length(); i++) {
            JSONArray item = messages.optJSONArray(i);
            if (item != null && "reply".equals(item.optString(0))) {
                String clean = cleanHeadline(item.optString(1));
                if (!clean.isEmpty()) return clean;
            }
        }
        for (int i = 0; i < messages.length(); i++) {
            JSONArray item = messages.optJSONArray(i);
            if (item != null && "user".equals(item.optString(0))) {
                String clean = cleanHeadline(item.optString(1));
                if (!clean.isEmpty()) return clean;
            }
        }
        return "Chat";
    }

    private FrameLayout iconBox(int resId, int tint, String desc, int boxDp, int iconDp, int fill, int stroke, Runnable fn) {
        FrameLayout frame = new FrameLayout(this);
        frame.setClickable(true);
        frame.setFocusable(true);
        frame.setContentDescription(desc);
        frame.setTooltipText(desc);
        int r = boxDp / 2;
        frame.setBackground(AlpineUi.ripple(this, AlpineUi.shape(this, fill, stroke, r), r));
        frame.setOnClickListener(v -> { pulse(v); fn.run(); });
        ImageView iv = new ImageView(this);
        iv.setImageResource(resId);
        iv.setColorFilter(tint);
        // Shrink only the artwork. Keep the full frame for touch and accessibility.
        if(PhoneUi.phone(this)) iconDp=Math.round(iconDp*.82f);
        int iconPx = dp(Math.min(iconDp, boxDp));
        frame.addView(iv, new FrameLayout.LayoutParams(iconPx, iconPx, Gravity.CENTER));
        return frame;
    }

    private void slidePanel(ViewGroup target, boolean open, Runnable onOpenMeasure) {
        android.animation.ValueAnimator prev = slideAnims.remove(target);
        if (prev != null) prev.cancel();
        if (open && onOpenMeasure != null) onOpenMeasure.run();
        ViewGroup.LayoutParams lp = target.getLayoutParams();
        if (!android.animation.ValueAnimator.areAnimatorsEnabled() || lp == null) {
            target.setVisibility(open ? View.VISIBLE : View.GONE);
            if (lp != null) { lp.height = ViewGroup.LayoutParams.WRAP_CONTENT; target.setLayoutParams(lp); }
            target.setAlpha(1f);
            return;
        }
        View parent = target.getParent() instanceof View ? (View) target.getParent() : null;
        int availW = parent != null ? parent.getWidth() - parent.getPaddingLeft() - parent.getPaddingRight() : 0;
        if (lp instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) lp;
            availW -= mlp.leftMargin + mlp.rightMargin;
        }
        if (availW <= 0) {
            target.setVisibility(open ? View.VISIBLE : View.GONE);
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            target.setLayoutParams(lp);
            target.setAlpha(1f);
            return;
        }
        int startH = target.getVisibility() == View.VISIBLE ? target.getHeight() : 0;
        int endH;
        if (open) {
            target.measure(
                    View.MeasureSpec.makeMeasureSpec(availW, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            endH = target.getMeasuredHeight();
            if (startH == endH) {
                target.setVisibility(View.VISIBLE);
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                target.setAlpha(1f);
                target.requestLayout();
                return;
            }
            lp.height = startH;
            target.setAlpha(startH > 0 ? target.getAlpha() : 0f);
            target.setVisibility(View.VISIBLE);
        } else {
            if (target.getVisibility() != View.VISIBLE || startH <= 0) {
                target.setVisibility(View.GONE);
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                target.setAlpha(1f);
                return;
            }
            endH = 0;
        }
        if (parent instanceof ViewGroup) ((ViewGroup) parent).setClipChildren(true);
        target.setClipChildren(true);
        android.animation.ValueAnimator anim = android.animation.ValueAnimator.ofInt(startH, endH);
        anim.setDuration(open ? 170 : 140);
        anim.setInterpolator(new android.view.animation.PathInterpolator(.18f, .82f, .22f, 1f));
        anim.addUpdateListener(a -> {
            lp.height = (Integer) a.getAnimatedValue();
            float f = a.getAnimatedFraction();
            target.setAlpha(open ? Math.min(1f, f * 1.15f) : Math.max(0f, 1f - f * 1.15f));
            target.requestLayout();
        });
        anim.addListener(new android.animation.AnimatorListenerAdapter() {
            boolean cancelled;
            @Override public void onAnimationCancel(android.animation.Animator a) { cancelled = true; }
            @Override public void onAnimationEnd(android.animation.Animator a) {
                if (slideAnims.get(target) == anim) slideAnims.remove(target);
                if (cancelled) return;
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                target.setAlpha(1f);
                if (!open) target.setVisibility(View.GONE);
                target.requestLayout();
            }
        });
        slideAnims.put(target, anim);
        anim.start();
    }

    private static void animateExpand(ViewGroup target) {
        animateExpand(target, true);
    }

    private static void animateExpand(ViewGroup target, boolean fadeIn) {
        try {
            android.transition.TransitionManager.endTransitions(target);
            if (!fadeIn) {
                android.transition.ChangeBounds cb = new android.transition.ChangeBounds();
                cb.setDuration(140);
                android.transition.TransitionManager.beginDelayedTransition(target, cb);
                return;
            }
            android.transition.TransitionSet tr = new android.transition.TransitionSet();
            tr.setOrdering(android.transition.TransitionSet.ORDERING_TOGETHER);
            tr.addTransition(new android.transition.ChangeBounds().setDuration(160));
            tr.addTransition(new android.transition.Fade(android.transition.Fade.IN).setDuration(150));
            android.transition.TransitionManager.beginDelayedTransition(target, tr);
        } catch (Exception ignored) {}
    }

    private void animateSheetIn(View target, boolean fromLeft) {
        if (fromLeft) {
            target.setTranslationX(-dp(46));
        } else {
            target.setTranslationY(dp(26));
        }
        target.setAlpha(0f);
        target.animate()
                .translationX(0f)
                .translationY(0f)
                .alpha(1f)
                .setDuration(220)
                .setInterpolator(new android.view.animation.PathInterpolator(.18f,.82f,.22f,1f))
                .start();
    }

    private static String cleanHeadline(String raw) {
        if (raw == null) return "";
        String s = raw.replaceAll("[#*`>_~]", " ").replaceAll("\\s+", " ").trim();
        if (s.isEmpty()) return "";
        int dot = s.indexOf(". ");
        if (dot > 8 && dot < 48) s = s.substring(0, dot);
        if (s.length() > 44) {
            int sp = s.lastIndexOf(' ', 44);
            s = s.substring(0, sp > 20 ? sp : 44) + "…";
        }
        return s;
    }

    private JSONObject findModelInfo(String targetId) {
        String lookup = (targetId == null || targetId.isEmpty()) ? defaultModelId : targetId;
        if (lookup == null || lookup.isEmpty() || catalogModels == null) return null;
        for (int i = 0; i < catalogModels.length(); i++) {
            JSONObject m = catalogModels.optJSONObject(i);
            if (m == null) continue;
            if (lookup.equals(m.optString("fullId")) || lookup.equals(m.optString("id"))) {
                return m;
            }
        }
        return null;
    }

    private List<String> availableVariants() {
        List<String> out = new ArrayList<>();
        JSONObject info = findModelInfo(model);
        if (info == null) return out;
        JSONArray arr = info.optJSONArray("variants");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                String v = arr.optString(i, "").trim();
                if (!v.isEmpty()) out.add(v);
            }
        }
        return out;
    }

    private void labels() {
        findAction.setVisibility(option("search")?View.VISIBLE:View.GONE);
        terminalAction.setVisibility(option("terminal")?View.VISIBLE:View.GONE);
        heading.setText(title());
        heading.setTooltipText(heading.getText());
        project.setText((dir.equals("/") ? "/" : new File(dir).getName()) + " ▾");
        project.setContentDescription("Project " + dir);
        approvalLabel();
        boolean building="build".equals(agent);
        mode.setText(building?"Build":"Plan");
        mode.setContentDescription(building?"Build mode, switch to Plan":"Plan mode, switch to Build");
        styleChip(mode,building?ChatTheme.Chip.BUILD:ChatTheme.Chip.PLAN,
                building?R.drawable.chip_build:R.drawable.chip_plan);

        JSONObject info = findModelInfo(model);
        String modelLabel;
        if (!model.isEmpty()) {
            modelLabel = info != null ? info.optString("name", model) : model.substring(model.lastIndexOf('/') + 1);
        } else if (info != null) {
            modelLabel = info.optString("name", defaultModelId);
        } else {
            modelLabel = modelsLoading || modelRetryPending ? "Loading…" : ocReady ? (catalogModels.length()==0 ? "Retry models" : "Default") : (ocInstalled ? "Starting…" : "Setup");
        }
        modelBtn.setText(modelLabel);
        modelBtn.setContentDescription("Choose model, current model "+modelLabel);
        modelBtn.setTooltipText(modelLabel);

        List<String> vars = availableVariants();
        if (vars.isEmpty()) {
            thinkBtn.setVisibility(View.GONE);
            if (info!=null && ocReady && !variant.isEmpty()) { variant = ""; save(); }
        } else {
            if (ocReady && !variant.isEmpty() && !vars.contains(variant)) { variant = ""; save(); }
            String disp = variant.isEmpty() ? "Auto" : (Character.toUpperCase(variant.charAt(0)) + variant.substring(1));
            thinkBtn.setText((PhoneUi.phone(this)?"":"Reasoning · ") + disp);
            thinkBtn.setContentDescription("Thinking level, "+disp);
            thinkBtn.setTooltipText("Thinking level · "+disp);
            thinkBtn.setVisibility(option("thinking")?View.VISIBLE:View.GONE);
        }

        if (promptAnchors.isEmpty() && firstRow==0) {
            promptBtn.setVisibility(View.GONE);
        } else {
            String prompts=firstRow>0?"Prompts ▾":"Prompt (" + promptAnchors.size() + ") ▾";
            promptBtn.setText(PhoneUi.phone(this)?"Prompts":prompts);
            promptBtn.setTooltipText(prompts);
            promptBtn.setVisibility(option("prompts")?View.VISIBLE:View.GONE);
        }

        // Keep drafts and pending file shares accessible even before installation.
        boolean setup=phoneSetup() && input.length()==0 && attachments.isEmpty();
        dock.setVisibility(setup?View.GONE:View.VISIBLE);
        if(PhoneUi.phone(this)) statusPill.setVisibility(setup && ocInstalling?View.GONE:View.VISIBLE);
        showTurnStatus();
        updateUsage();
        if (runner == null) {
            sendIcon.setImageResource(R.drawable.chat_send);
            sendIcon.setColorFilter(palette.onAccent);
            sendBtn.setBackground(AlpineUi.ripple(this, AlpineUi.shape(this,accent,0,20),20));
            sendBtn.setContentDescription("Send");
        } else {
            sendIcon.setImageResource(R.drawable.vs_stop);
            sendIcon.setColorFilter(Color.WHITE);
            GradientDrawable stopGrad = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    new int[]{0xffef4444, 0xffb91c1c});
            stopGrad.setCornerRadius(dp(16));
            stopGrad.setStroke(Math.max(1, dp(1)), 0xfffca5a5);
            sendBtn.setBackground(AlpineUi.ripple(this, stopGrad, 16));
            sendBtn.setContentDescription("Stop");
        }
        sendBtn.setTooltipText(sendBtn.getContentDescription()+" · Hold to queue text");
    }

    private void writeDraft(SharedPreferences.Editor edit) {
        String text=input.getText().toString();
        String files=new JSONObject(attachments).toString();
        if (text.trim().isEmpty() && attachments.isEmpty()) {
            edit.remove(id+"draftAt");
        } else if (!prefs.contains(id+"draftAt") || !text.equals(prefs.getString(id+"draft",""))
                || !files.equals(prefs.getString(id+"files","{}"))) {
            edit.putLong(id+"draftAt",System.currentTimeMillis());
        }
        edit.putString(id+"draft",text).putString(id+"files",files).putString(id+"dir",dir);
    }

    private void save() {
        SharedPreferences.Editor edit=prefs.edit();
        if(historyDirty) {
            ChatStore.write(edit,id,messages);
            historyDirty=false;
        }
        writeDraft(edit);
        edit.putString("last", id).putString(id + "session", session)
                .putString(id + "model", model).putString(id + "variant", variant).putString(id + "agent", agent)
                .putString(id + "ai_title", aiTitle == null ? "" : aiTitle)
                .apply();
    }

    private void switchChat(String key, String folder) {
        if (busy()) return;
        save();
        ChatStore.stash(id,prefs.getString(id+"messages",null),messages);
        load(key, folder);
        reveal(history);
    }

    private void load(String key, String folder) {
        closeVoice();
        input.removeCallbacks(draftSave);
        long began=android.os.SystemClock.elapsedRealtime();
        loading=true;
        clearStream();
        cancelTail();
        snapTail=true;
        follow=true;
        updateJump();
        timeline.clear();
        workCards.clear();
        tokenEstimate=0;
        firstRow=0; earlier=null; touching=false;
        page++;
        imagePaths.clear();
        id = key.isEmpty() ? UUID.randomUUID().toString() : key;
        if(key.isEmpty())prefs.edit().putString(id+"approvals",
                prefs.getString("defaultApprovals","CONFIG")).apply();
        showApproval();
        dir = prefs.getString(id + "dir", folder);
        session = prefs.getString(id + "session", "");
        model = prefs.getString(id + "model", "");
        variant = prefs.getString(id + "variant", "");
        agent = prefs.getString(id + "agent", "build");
        aiTitle = prefs.getString(id + "ai_title", "");
        input.setText(prefs.getString(id + "draft", ""));
        input.setSelection(input.length());
        loading=false;
        attachments.clear();
        for (android.animation.ValueAnimator anim : slideAnims.values()) anim.cancel();
        slideAnims.clear();
        cardViews.clear();
        cardOpenStates.clear();
        cardJson.clear();
        promptAnchors.clear();
        promptLabels.clear();
        messages=null;
        try {
            historyDirty=false;
            try { messages=ChatStore.read(prefs,id); }
            catch(JSONException damaged) {
                prefs.edit().putString(id+"damaged",prefs.getString(id+"messages","")).apply();
                messages=new JSONArray(prefs.getString(id+"backup","[]"));
                toast(messages.length()>0?"Restored recent messages from backup":"Unreadable chat saved for recovery");
            }
            if(prefs.contains(id+"recovered")) {
                JSONArray recovered=ChatStore.withPrefix(prefs,id,new JSONArray(prefs.getString(id+"recovered","[]")));
                SharedPreferences.Editor restore=prefs.edit().remove(id+"recovered");
                if(!olderHistory(messages,recovered)) {
                    messages=recovered;
                    ChatStore.write(restore,id,messages);
                }
                restore.apply();
            }
            if(ReplyFooter.repair(messages)) historyDirty=true;
            if(runner==null && prefs.getBoolean(id+"unfinished",false)) {
                String partial=prefs.getString(id+"partial","");
                JSONArray last=messages.optJSONArray(messages.length()-1);
                if(!partial.isEmpty() && (last==null || !partial.equals(last.optString(1))))
                    messages.put(new JSONArray().put("reply").put(partial));
                messages.put(new JSONArray().put("error").put("Chat was interrupted. Restoring saved history. Check the session before retrying."));
                SharedPreferences.Editor edit=prefs.edit().putString(id+"result","Interrupted").remove(id+"partial").remove(id+"unfinished");
                ChatStore.write(edit,id,messages);
                edit.apply();
            }
        } catch(JSONException invalid) {
            if(messages==null) messages=new JSONArray();
            toast("Could not read recovery data");
        }
        try {
            JSONObject files = new JSONObject(prefs.getString(id + "files", "{}"));
            for (Iterator<String> it = files.keys(); it.hasNext(); ) {
                String path = it.next();
                attachments.put(path, files.getString(path));
            }
        } catch (JSONException e) {
            toast("Some attachments could not be restored");
        }
        failed = incomplete = stopping = false;
        hasReport=hasTool=interrupted=false;
        turnResult = "";
        for (int i = messages.length() - 1; i >= 0; i--) {
            JSONArray row = messages.optJSONArray(i);
            if (row == null) continue;
            String role = row.optString(0);
            if ("user".equals(role)) break;
            if ("error".equals(role)) { failed = true; continue; }
            if ("tool_card".equals(role)) hasTool=true;
            if ("tool".equals(role) && "Stopped".equals(row.optString(1))) interrupted=true;
            if ("reply".equals(role) && !hasReport) rememberReport(row.optString(1));
        }
        refreshChips();
        history.removeAllViews();
        if (messages.length() == 0) {
            renderWelcomeOrSetup();
        } else {
            history.setGravity(Gravity.TOP);
            for (int i=0;i<messages.length();i++) {
                JSONArray row=messages.optJSONArray(i);
                if(row!=null) tokenEstimate+=ChatChanges.estimate(row.optString(1));
            }
            drawPage(pageStart(messages.length()));
        }
        labels();
        save();
        sideIndex.mode=Conversation.Filter.ALL;
        sideIndex.query.setText("");
        sideIndex.filter();
        historyMs=android.os.SystemClock.elapsedRealtime()-began;
    }

    private void drawPage(int first) {
        firstRow=first;
        earlier=button("Load earlier messages","Load earlier messages",accent,this::prependPage);
        earlier.setVisibility(first==0?View.GONE:View.VISIBLE);
        history.addView(earlier,-1,-2);
        drawSavedRows(first,messages.length());
        refreshTail();
        below();
    }

    private void drawSavedRows(int first,int end) {
        drawingHistory=true;
        try {
            for(int i=first;i<end;i++) draw(messages.optJSONArray(i));
        } finally {
            drawingHistory=false;
        }
    }

    private void prependPage() {
        if(firstRow==0) return;
        follow=false;
        cancelTail();
        below();
        int count=history.getChildCount(), prompts=promptAnchors.size();
        View anchor=history.getChildAt(1);
        int offset=anchor==null?0:anchor.getTop()-scroll.getScrollY();
        ChatTimeline<JSONArray> tail=timeline;
        timeline=new ChatTimeline<>();
        int start=pageStart(firstRow);
        drawSavedRows(start,firstRow);
        firstRow=start;
        closeWork("");
        timeline=tail;
        // Move just the new views before the current page without rebuilding the live reply.
        int added=history.getChildCount()-count;
        for(int i=0;i<added;i++) {
            View child=history.getChildAt(history.getChildCount()-1);
            history.removeView(child);
            history.addView(child,1);
        }
        Collections.rotate(promptAnchors,-prompts);
        Collections.rotate(promptLabels,-prompts);
        earlier.setVisibility(firstRow==0?View.GONE:View.VISIBLE);
        labels();
        if(anchor!=null) anchor.addOnLayoutChangeListener(new View.OnLayoutChangeListener(){
            @Override public void onLayoutChange(View view,int l,int t,int r,int b,int ol,int ot,int or,int ob) {
                view.removeOnLayoutChangeListener(this);
                if(view.getParent()==history) scroll.scrollTo(0,t-offset);
            }
        });
    }

    private void renderWelcomeOrSetup() {
        history.removeAllViews();
        history.setGravity(Gravity.CENTER);
        boolean phone=PhoneUi.phone(this);
        follow=true;
        cancelTail();
        updateJump();
        if(phone) scroll.scrollTo(0,0);
        welcomeHint=null;
        ImageView scene=new ImageView(this);
        scene.setImageResource(R.drawable.chat_summit);
        scene.setScaleType(ImageView.ScaleType.FIT_CENTER);
        scene.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        welcomeScene=scene;
        history.addView(scene, -1, dp(phone?94:128));
        fitWelcome(scroll.getHeight());

        if (!ocInstalled) {
            boolean activeInstall = ocInstalling || OpenCodeBridge.isInstalling();
            ocInstalling = activeInstall;
            String setupTitle=phone ? "Set up OpenCode" : "OpenCode is not installed";
            TextView headingSetup = text(activeInstall ? "Installing OpenCode" : setupTitle, phone?18:20, INK);
            PhoneUi.bold(headingSetup);
            headingSetup.setGravity(Gravity.CENTER);
            headingSetup.setPadding(0, dp(10), 0, dp(14));
            history.addView(headingSetup);

            LinearLayout installCard = box(true);
            installCard.setBackground(AlpineUi.shape(this, PANEL, edge, 16));
            installCard.setPadding(dp(14), dp(12), dp(14), dp(12));
            installCard.setVisibility(activeInstall ? View.VISIBLE : View.GONE);
            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(-1, -2);
            int inset=dp(phone?10:16);
            cardLp.setMargins(inset,0,inset,dp(14));

            LinearLayout cardTop = box(false);
            cardTop.setGravity(Gravity.CENTER_VERTICAL);
            TextView stepTitle = text("Preparing Alpine…", 13, INK);
            PhoneUi.bold(stepTitle);
            if(phone) stepTitle.setMaxLines(2);
            else stepTitle.setSingleLine(true);
            stepTitle.setEllipsize(TextUtils.TruncateAt.END);
            cardTop.addView(stepTitle, flex());
            TextView pctView = text("", 12, accent);
            if(phone) {
                PhoneUi.bold(pctView);
                pctView.setPadding(dp(8),0,0,0);
            } else pctView.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            cardTop.addView(pctView);
            installCard.addView(cardTop, -1, -2);

            ProgressBar installBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            installBar.setIndeterminate(true);
            installBar.setMax(100);
            installBar.setProgressTintList(android.content.res.ColorStateList.valueOf(accent));
            installBar.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(accent));
            installBar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(edge));
            LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(-1, dp(6));
            barLp.setMargins(0, dp(10), 0, dp(10));
            installCard.addView(installBar, barLp);

            TextView logBox = text("", 11, DIM);
            logBox.setTypeface(Typeface.MONOSPACE);
            logBox.setMaxLines(4);
            logBox.setEllipsize(TextUtils.TruncateAt.START);
            logBox.setPadding(dp(10), dp(8), dp(10), dp(8));
            logBox.setBackground(AlpineUi.shape(this, palette.code, edge, 10));
            logBox.setVisibility(View.GONE);
            if(phone) {
                TextView details=button("Show details","Installation details",accent,()->{});
                details.setBackground(AlpineUi.ripple(this,AlpineUi.shape(this,0,0,12),12));
                PhoneUi.size(details,12);
                details.setVisibility(View.GONE);
                details.setOnClickListener(v->{
                    boolean open=logBox.getVisibility()!=View.VISIBLE;
                    logBox.setVisibility(open?View.VISIBLE:View.GONE);
                    details.setText(open?"Hide details":"Show details");
                });
                installDetails=details;
                installCard.addView(details,-1,-2);
            }
            installCard.addView(logBox, -1, -2);
            history.addView(installCard, cardLp);

            // Bound the stack on landscape phones and let each label use its full width.
            LinearLayout setupRow = phone ? new LinearLayout(this) {
                @Override protected void onMeasure(int widthSpec,int heightSpec) {
                    int width=Math.min(MeasureSpec.getSize(widthSpec),dp(340));
                    super.onMeasure(MeasureSpec.makeMeasureSpec(width,MeasureSpec.EXACTLY),heightSpec);
                }
            } : box(false);
            if(phone) {
                setupRow.setOrientation(LinearLayout.VERTICAL);
                setupRow.setPadding(dp(10),dp(4),dp(10),0);
            }
            setupRow.setGravity(Gravity.CENTER);
            String installLabel=phone ? "Install & start" : "Install & Start OpenCode";
            TextView installBtn = AlpineUi.label(this, activeInstall ? "Installing…" : installLabel, 14, Color.WHITE);
            PhoneUi.bold(installBtn);
            installBtn.setPadding(dp(18), dp(11), dp(18), dp(11));
            installBtn.setBackground(AlpineUi.ripple(this, AlpineUi.primaryGradient(this, 20), 20));
            if(phone && activeInstall) installBtn.setVisibility(View.GONE);
            installBtn.setEnabled(!activeInstall);
            installBtn.setAlpha(activeInstall ? 0.6f : 1f);
            installBtn.setOnClickListener(v -> runUiInstaller());
            if(phone) {
                installBtn.setGravity(Gravity.CENTER);
                installBtn.setMinHeight(dp(50));
            }
            setupRow.addView(installBtn,phone?-1:-2,-2);

            TextView termBtn = AlpineUi.label(this, "Open Terminal", 14, INK);
            termBtn.setPadding(dp(16), dp(11), dp(16), dp(11));
            termBtn.setBackground(AlpineUi.ripple(this, AlpineUi.shape(this, PANEL, edge, 20), 20));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
            if(phone) {
                PhoneUi.regular(termBtn);
                termBtn.setMinHeight(dp(48));
                termBtn.setGravity(Gravity.CENTER);
                tlp.width=LinearLayout.LayoutParams.MATCH_PARENT;
                tlp.topMargin=dp(10);
            } else tlp.leftMargin=dp(10);
            termBtn.setOnClickListener(v -> finish());
            setupRow.addView(termBtn, tlp);
            history.addView(setupRow,phone?-1:-2,-2);
            if(phone) {
                TextView settings=button("Settings","Open settings",DIM,this::settings);
                settings.setBackground(AlpineUi.ripple(this,AlpineUi.shape(this,0,0,16),16));
                PhoneUi.size(settings,13);
                settings.setMinimumHeight(dp(48));
                history.addView(settings,-2,-2);
            }

            installHeading = headingSetup;
            installCardView = installCard;
            installStepTitle = stepTitle;
            installPctView = pctView;
            installBarView = installBar;
            installLogBox = logBox;
            installBtnView = installBtn;
            return;
        }
        installDetails = null;
        installHeading = null;
        installCardView = null;
        installStepTitle = null;
        installPctView = null;
        installBarView = null;
        installLogBox = null;
        installBtnView = null;

        TextView welcome = text("What would you like to work on?", phone?18:24, INK);
        PhoneUi.bold(welcome);
        welcome.setGravity(Gravity.CENTER);
        welcome.setPadding(0, dp(8), 0, 0);
        history.addView(welcome);
        String hintStr=booting?"Connecting to OpenCode…":welcomeDescription();
        TextView hint = text(hintStr, 13, DIM);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, dp(8), 0, 0);
        welcomeHint=hint;
        if(phone) {
            PhoneUi.size(hint,12);
            fitWelcome(scroll.getHeight());
        }
        history.addView(hint);

        LinearLayout starters = box(phone);
        starters.setBaselineAligned(false);
        starters.setGravity(Gravity.CENTER);
        starters.setPadding(0, dp(phone?8:20), 0, dp(6));
        addStarter(starters, "Explore project", R.drawable.ui_search, accent, "Map the codebase",
                "Explain how this project is organized and where to start.");
        addStarter(starters, "Fix a bug", R.drawable.ui_refresh, light?0xff8c481b:0xffffb678, "Trace an issue",
                "Help me debug this issue: ");
        addStarter(starters, "Plan a feature", R.drawable.chat_doc, light?0xff315e98:0xff9dcaff, "Outline next steps",
                "Outline an implementation plan for ");
        if(phone) {
            history.addView(starters,-1,-2);
            return;
        }
        history.addView(starters,new LinearLayout.LayoutParams(-2,-2));
    }

    private void addStarter(LinearLayout parent, String label, int iconId, int tint, String detail, String draft) {
        boolean phone=PhoneUi.phone(this);
        LinearLayout item=box(!phone);
        item.setBaselineAligned(false);
        item.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        item.setPadding(dp(12),dp(phone?8:14),dp(12),dp(phone?8:14));
        item.setMinimumHeight(dp(48));
        item.setContentDescription(label+", "+detail);
        item.setFocusable(true);
        item.setBackground(AlpineUi.ripple(this,AlpineUi.shape(this,SURFACE,
                ChatTheme.mix(SURFACE,tint,.23f),16),16));
        ImageView glyph=new ImageView(this);
        glyph.setImageResource(iconId);
        glyph.setColorFilter(tint);
        glyph.setPadding(dp(7),dp(7),dp(7),dp(7));
        glyph.setBackground(AlpineUi.shape(this,ChatTheme.mix(SURFACE,tint,.12f),0,11));
        item.addView(glyph,dp(32),dp(32));
        TextView title=text(label,phone?12:13,INK);
        PhoneUi.bold(title);
        title.setPadding(dp(phone?12:0),dp(phone?0:12),0,0);
        if(phone) {
            LinearLayout copy=box(true);
            copy.addView(title);
            TextView caption=text(detail,11,DIM);
            caption.setPadding(dp(12),dp(2),0,0);
            copy.addView(caption);
            item.addView(copy,flex());
            ImageView arrow=new ImageView(this);
            arrow.setImageResource(R.drawable.ui_chevron);
            arrow.setColorFilter(DIM);
            item.addView(arrow,dp(16),dp(16));
        } else {
            item.addView(title,-1,-2);
            TextView sub=text(detail,11,DIM);
            sub.setPadding(0,dp(4),0,0);
            item.addView(sub,-1,-2);
        }
        item.setOnClickListener(v -> {
            pulse(item);
            int start = Math.max(0, input.getSelectionStart());
            int end = Math.max(start, input.getSelectionEnd());
            input.requestFocus();
            input.getText().replace(start, end, draft);
            input.setSelection(start + draft.length());
            input.post(() -> getSystemService(android.view.inputmethod.InputMethodManager.class)
                    .showSoftInput(input, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT));
        });
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(phone?-1:dp(158),-2);
        lp.setMargins(dp(5),dp(3),dp(5),dp(3));
        parent.addView(item, lp);
    }

    private final OpenCodeBridge.InstallCallback installEvents = new OpenCodeBridge.InstallCallback() {
        @Override public void onState(String step, int pct, List<String> recentLines) {
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                ocInstalling = true;
                if (installHeading != null) installHeading.setText("Installing OpenCode");
                if (installCardView != null) installCardView.setVisibility(View.VISIBLE);
                if (installStepTitle != null) {
                    installStepTitle.setTextColor(INK);
                    installStepTitle.setText(step);
                }
                if (installBarView != null) {
                    if (pct >= 0) {
                        installBarView.setIndeterminate(false);
                        installBarView.setProgress(pct);
                    } else {
                        installBarView.setIndeterminate(true);
                    }
                }
                if (installPctView != null) {
                    installPctView.setText(pct >= 0 ? (pct + "%") : "");
                }
                if (installLogBox != null && recentLines != null && !recentLines.isEmpty()) {
                    if(installDetails!=null) installDetails.setVisibility(View.VISIBLE);
                    else installLogBox.setVisibility(View.VISIBLE);
                    installLogBox.setText(String.join("\n", recentLines));
                }
                if (installBtnView != null) {
                    if(PhoneUi.phone(ChatActivity.this)) installBtnView.setVisibility(View.GONE);
                    installBtnView.setText("Installing…");
                    installBtnView.setEnabled(false);
                    installBtnView.setAlpha(0.6f);
                }
                progress.setText(pct >= 0 && step.startsWith("Downloading") ? (step + " " + pct + "%") : step);
                labels();
            });
        }

        @Override public void onDone(boolean ok, String message) {
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                ocInstalling = false;
                progress.setText("");
                if (ok) {
                    if (installBarView != null) {
                        installBarView.setIndeterminate(false);
                        installBarView.setProgress(100);
                    }
                    if (installPctView != null) installPctView.setText("100%");
                    if (installStepTitle != null) installStepTitle.setText("OpenCode ready");
                    toast("OpenCode ready!");
                    bootOpenCode();
                } else {
                    if(PhoneUi.phone(ChatActivity.this)) statusPill.setText("  Setup failed");
                    if (installHeading != null) installHeading.setText("OpenCode install failed");
                    if (installStepTitle != null) {
                        installStepTitle.setTextColor(AlpineUi.ERR);
                        installStepTitle.setText("Install failed");
                    }
                    if (installBarView != null) installBarView.setIndeterminate(false);
                    if (installBtnView != null) {
                        installBtnView.setVisibility(View.VISIBLE);
                        installBtnView.setText("Retry Install");
                        installBtnView.setEnabled(true);
                        installBtnView.setAlpha(1f);
                    }
                    if (installLogBox != null && message != null && !message.isEmpty()) {
                        installLogBox.setVisibility(View.VISIBLE);
                        if(installDetails!=null) installDetails.setVisibility(View.GONE);
                        installLogBox.setText(message);
                    }
                    toast("Install failed: " + message);
                    labels();
                }
            });
        }
    };

    private void runUiInstaller() {
        if (ocInstalling || OpenCodeBridge.isInstalling()) {
            OpenCodeBridge.attachInstallListener(installEvents);
            return;
        }
        ocInstalling = true;
        statusPill.setText("  Installing…");
        statusPill.setTextColor(accent);
        if (installHeading != null) installHeading.setText("Installing OpenCode");
        if (installCardView != null) installCardView.setVisibility(View.VISIBLE);
        if (installStepTitle != null) {
            installStepTitle.setTextColor(INK);
            installStepTitle.setText("Preparing Alpine…");
        }
        if (installPctView != null) installPctView.setText("");
        if (installBarView != null) installBarView.setIndeterminate(true);
        if(installDetails!=null) {
            installDetails.setVisibility(View.GONE);
            installDetails.setText("Show details");
        }
        if (installLogBox != null) {
            installLogBox.setVisibility(View.GONE);
            installLogBox.setText("");
        }
        if (installBtnView != null) {
            if(PhoneUi.phone(this)) installBtnView.setVisibility(View.GONE);
            installBtnView.setText("Installing…");
            installBtnView.setEnabled(false);
            installBtnView.setAlpha(0.6f);
        }
        progress.setText("Installing OpenCode…");
        labels();
        OpenCodeBridge.installOpenCodeAsync(this, installEvents);
    }

    private final class VirtualReply extends LinearLayout {
        final String raw;
        int expansions;
        VirtualReply(String raw){super(ChatActivity.this);this.raw=raw;setOrientation(VERTICAL);}
        void inflateBody(){setMinimumHeight(0);renderReplyBody(this,raw);}
        void update(int top,int min,int max){
            if(getHeight()==0)return;
            if(top>max || top+getHeight()<min){
                if(getChildCount()>0 && !hasFocus() && expansions==0){
                    setMinimumHeight(getHeight());removeAllViews();
                }
            }else if(getChildCount()==0)inflateBody();
        }
    }
    private boolean pendingWindow;
    private void scheduleWindow(){
        if(pendingWindow || history==null)return;
        pendingWindow=true;
        scroll.postOnAnimation(()->{
            pendingWindow=false;
            if(isDestroyed()||history==null||scroll==null||selectionMode!=null)return;
            if(history.isLayoutRequested() && visible){history.post(this::scheduleWindow);return;}
            int y=scroll.getScrollY(),h=scroll.getHeight();
            if(h==0)return;
            for(int i=0;i<history.getChildCount();i++){
                View wrap=history.getChildAt(i);
                if(wrap instanceof LinearLayout){
                    View child=((LinearLayout)wrap).getChildAt(0);
                    if(!(child instanceof VirtualReply))child=((LinearLayout)wrap).getChildAt(1);
                    if(child instanceof VirtualReply)((VirtualReply)child).update(wrap.getTop(),y-h,y+2*h);
                }
            }
        });
    }
    private void addReplyFooter(LinearLayout parent,JSONArray item) {
        String modelId=item.optString(3,"");
        if(modelId.isEmpty()) return;
        JSONObject info=findModelInfo(modelId);
        String name=info==null ? modelId.substring(modelId.lastIndexOf('/')+1) : info.optString("name",modelId);
        TextView footer=text(name,11,DIM);
        footer.setPadding(dp(4),dp(4),dp(4),0);
        footer.setTooltipText(modelId);
        parent.addView(footer);
    }

    private void draw(JSONArray item) {
        if (item == null) return;
        String role = item.optString(0);
        String value = item.optString(1);
        if ("tool_card".equals(role) || "thought".equals(role)) {
            drawStep(item);
            return;
        }
        closeWork("error".equals(role)?"Interrupted":"");
        if ("user".equals(role)) {
            drawUserTurn(value, item.optJSONArray(2),item);
            history.getChildAt(history.getChildCount()-1).setTag(item);
            return;
        }
        if (role.equals("reply")) {
            View last = history.getChildCount() > 0 ? history.getChildAt(history.getChildCount() - 1) : null;
            boolean continueReply = last != null && last.getTag() instanceof JSONArray
                    && "reply".equals(((JSONArray) last.getTag()).optString(0));
            boolean phone=PhoneUi.phone(this);
            LinearLayout boxWrap = box(true);
            boxWrap.setTag(item);
            boxWrap.setOnLongClickListener(v->{messageActions(item);return true;});
            boxWrap.setPadding(dp(phone?0:4), dp(continueReply?0:5), dp(phone?0:4), dp(continueReply?2:5));
            VirtualReply content=new VirtualReply(value);
            boxWrap.addView(content,-1,-2);
            content.inflateBody();
            scheduleWindow();
            imageLinks(boxWrap,value);
            addReplyFooter(boxWrap,item);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.setMargins(0, dp(continueReply?0:2), 0, dp(4));
            history.addView(boxWrap, lp);
            below();
            return;
        }
        String display = role.equals("error") && ReplyState.freeLimit(value)
                ? ReplyState.LIMIT_MESSAGE : value;
        TextView t = text(display, role.equals("tool") ? (PhoneUi.phone(this)?11:12) : (PhoneUi.phone(this)?12:13),
                role.equals("error") ? 0xffff9898 : role.equals("tool") ? MINT : INK);
        t.setTextIsSelectable(true);
        t.setLineSpacing(dp(Math.max(0,gap-1)), 1);
        t.setPadding(dp(10), dp(8), dp(10), dp(8));
        if (role.equals("error")){
            t.setTextColor(light?0xff8f2333:0xffffb6bb);
            t.setBackground(AlpineUi.shape(this,light?0xffffecef:0xff301e24,light?0xffffcbd1:0xff55303a,14));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(4), 0, dp(4));
        history.addView(t, lp);
        if("error".equals(role) && value.startsWith("Chat was interrupted")){
            TextView retry=button("Recover reply","Recover interrupted reply",accent,()->{
                if(busy() || positionOf(item)<0)return;
                for(int i=positionOf(item)+1;i<messages.length();i++){
                    JSONArray next=messages.optJSONArray(i);
                    if(next!=null && Conversation.message(next.optString(0))){toast("A newer message exists.");return;}
                }
                LinearLayout list=box(true);
                Dialog dialog=panel(false,"Interrupted reply",list);
                if(linked())row(list,dialog,"Check saved session","Look for a finished reply without resending",this::recoverReply);
                row(list,dialog,"Prepare continuation","Review the message before sending",()->{
                    if(input.length()>0 || !attachments.isEmpty()){toast("Finish your current draft first.");return;}
                    compose(ReplyState.continuation(incomplete,hasTool));
                });
                dialog.show();
            });
            history.addView(retry,-1,dp(48));
        }
        below();
    }

    /** Renders user text plus inline image previews / attachment tags in chat history. */
    private void drawUserTurn(String value, JSONArray attPaths,JSONArray item) {
        LinearLayout wrap = box(true);
        wrap.setGravity(Gravity.RIGHT);

        if (attPaths != null && attPaths.length() > 0) {
            LinearLayout mediaRow = box(false);
            mediaRow.setGravity(Gravity.RIGHT);
            mediaRow.setPadding(0, 0, 0, dp(6));
            for (int i = 0; i < attPaths.length(); i++) {
                String path = attPaths.optString(i, "");
                if (path.isEmpty()) continue;
                TextView chip=text("↳ "+new File(path).getName(),12,AlpineUi.ICE);
                chip.setPadding(dp(10),dp(5),dp(10),dp(5));
                chip.setBackground(AlpineUi.shape(this,PANEL,edge,12));
                FrameLayout frame=new FrameLayout(this);
                frame.addView(chip,-2,-2);
                if(path.toLowerCase(Locale.ROOT).matches(".*[.](png|jpe?g|gif|webp|bmp|heic|avif)")) {
                    chip.setVisibility(View.GONE);
                    PreviewImage iv=new PreviewImage(path,dp(210),()->chip.setVisibility(View.VISIBLE));
                    iv.setMaxWidth(dp(200));
                    iv.setMaxHeight(dp(200));
                    frame.addView(iv,-2,-2);
                }
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);
                lp.leftMargin=dp(6);
                mediaRow.addView(frame,lp);
            }
            wrap.addView(mediaRow, -2, -2);
        }

        if (value != null && !value.trim().isEmpty()) {
            boolean phone = PhoneUi.phone(this);
            TextView t = new TextView(this) {
                @Override protected void onMeasure(int widthSpec,int heightSpec) {
                    if(MeasureSpec.getMode(widthSpec)==MeasureSpec.AT_MOST) {
                        int limit=BubbleWidth.limit(MeasureSpec.getSize(widthSpec),phone,dp(560));
                        widthSpec=MeasureSpec.makeMeasureSpec(limit,MeasureSpec.AT_MOST);
                    }
                    super.onMeasure(widthSpec,heightSpec);
                }
            };
            PhoneUi.regular(t);
            PhoneUi.size(t,(phone?12:14)+fontDelta);
            t.setTextColor(INK);
            t.setText(value);
            t.setTextIsSelectable(true);
            t.setLineSpacing(dp(Math.max(0,gap-1)), 1);
            t.setPadding(dp(phone?10:11), dp(phone?5:7), dp(phone?10:11), dp(phone?5:7));
            GradientDrawable bubble=AlpineUi.shape(this,palette.bubble,0,16);
            float radius=dp(16), tail=dp(5);
            bubble.setCornerRadii(new float[]{radius,radius,radius,radius,tail,tail,radius,radius});
            t.setOnLongClickListener(v->{messageActions(item);return true;});
            t.setBackground(bubble);
            wrap.addView(t, -2, -2);
        }

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.gravity = Gravity.RIGHT;
        lp.setMargins(0, dp(4), 0, dp(4));
        history.addView(wrap, lp);

        String pLabel = value != null && !value.trim().isEmpty()
                ? value.trim().replace('\n', ' ')
                : "[Image attachment]";
        if (pLabel.length() > 64) pLabel = pLabel.substring(0, 64) + "…";
        if (attPaths != null && attPaths.length() > 0 && value != null && !value.trim().isEmpty()) {
            pLabel += "  [+" + attPaths.length() + "]";
        }
        promptAnchors.add(wrap);
        promptLabels.add(pLabel);
        below();
    }

    /** Renders normal reply prose without copy icons, while giving fenced code blocks their own copy icon + Show more/less. */
    private void renderReplyBody(LinearLayout parent, String raw) {
        if (raw == null) return;
        ReplyBlocks.render(raw, new ReplyBlocks.Sink() {
            @Override public void prose(String text) { addReplyProse(parent, text); }
            @Override public void code(String lang, String text) { addReplyCodeBlock(parent, lang, text); }
        });
    }

    private void addReplyProse(LinearLayout parent, String prose) {
        String[] lines=prose.split("\n");
        int start=0;
        for(int i=0;i+1<lines.length;i++) {
            if(!ChatHistory.tableHeader(lines[i],lines[i+1])) continue;
            if(i>start) paragraph(parent,String.join("\n",Arrays.copyOfRange(lines,start,i)));
            int end=i+2;
            while(end<lines.length && lines[end].contains("|")) end++;
            table(parent,lines,i,end);
            start=end;
            i=end-1;
        }
        if(start<lines.length) paragraph(parent,String.join("\n",Arrays.copyOfRange(lines,start,lines.length)));
    }

    private void paragraph(LinearLayout parent, String prose) {
        String normalized = prose == null ? "" : prose.trim();
        if (normalized.isEmpty()) return;
        TextView t = text("", (PhoneUi.phone(this) ? 12 : 14) + fontDelta, INK);
        t.setTextIsSelectable(true);
        if (parent instanceof VirtualReply && parent.getParent() instanceof View) {
            Object tag = ((View) parent.getParent()).getTag();
            if (tag instanceof JSONArray) t.setOnLongClickListener(v -> { messageActions((JSONArray) tag); return true; });
        }
        t.setLineSpacing(dp(Math.max(0, gap - 1)), 1);
        t.setPadding(dp(4), dp(1), dp(4), dp(3));
        t.setText(ChatFormat.prose(normalized, light));
        parent.addView(t, -1, -2);
    }

    private void viewCode(String language,String source) {

        Dialog dialog=new Dialog(this,android.R.style.Theme_Material_NoActionBar);
        LinearLayout panel=box(true);
        panel.setBackgroundColor(palette.code);
        panel.setPadding(dp(12),dp(6),dp(12),dp(8));
        LinearLayout top=box(false);
        String[] lines=source.split("\n",-1);
        TextView title=text((language.isEmpty()?"Code":language)+" · "+lines.length+" lines",15,INK);
        title.setSingleLine();
        title.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(title,flex());
        top.addView(iconBox(R.drawable.ui_copy,accent,"Copy all code",44,20,0,0,
                ()->copyToClipboard("code",source)),dp(44),dp(44));
        top.addView(iconBox(R.drawable.close,INK,"Close code viewer",44,20,0,0,dialog::dismiss),dp(44),dp(44));
        panel.addView(top,-1,dp(48));
        panel.addView(AlpineUi.hairline(this,0));
        ListView listing=new ListView(this);
        float[] zoom={13+fontDelta};
        listing.setDivider(null);
        listing.setFastScrollEnabled(lines.length>100);
        // Measure the widest line once. Create syntax spans only for visible lines.
        TextView sample=text("",13+fontDelta,INK);
        sample.setTypeface(Typeface.MONOSPACE);
        sample.setTextSize(zoom[0]);
        int width=0;
        for(String line:lines) width=Math.max(width,(int)Math.ceil(sample.getPaint().measureText(line.replace("\t","    "))));
        int gutter=(int)sample.getPaint().measureText(Integer.toString(lines.length))+dp(25);
        final int originalWidth=width+gutter+dp(28);
        final float initialSize=zoom[0];
        ScaleGestureDetector pinch=new ScaleGestureDetector(this,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScale(ScaleGestureDetector detector) {
                float next=Math.max(9,Math.min(28,zoom[0]*detector.getScaleFactor()));
                if(Math.abs(next-zoom[0])<0.18f) return false;
                zoom[0]=next;
                listing.getLayoutParams().width=(int)(originalWidth*next/initialSize)+dp(16);
                listing.requestLayout();
                ((BaseAdapter)listing.getAdapter()).notifyDataSetChanged();
                return true;
            }
        });
        pinch.setQuickScaleEnabled(false);
        HorizontalScrollView horizontal=new HorizontalScrollView(this) {
            boolean scaling;
            @Override public boolean dispatchTouchEvent(MotionEvent event) {
                pinch.onTouchEvent(event);
                if(event.getActionMasked()==MotionEvent.ACTION_DOWN) scaling=false;
                if(event.getPointerCount()>1 && !scaling) {
                    scaling=true;
                    MotionEvent cancel=MotionEvent.obtain(event);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel);
                    cancel.recycle();
                }
                return scaling || super.dispatchTouchEvent(event);
            }
        };
        horizontal.setFillViewport(true);
        listing.setAdapter(new BaseAdapter(){
            public int getCount(){return lines.length;}
            public String getItem(int position){return lines[position];}
            public long getItemId(int position){return position;}
            public View getView(int position,View recycled,ViewGroup parent) {
                LinearLayout row=(LinearLayout)recycled;
                if(row==null) {
                    row=box(false);
                    TextView number=text("",12+fontDelta,DIM);
                    number.setTypeface(Typeface.MONOSPACE);
                    number.setGravity(Gravity.END);
                    number.setPadding(0,0,dp(14),0);
                    row.addView(number,gutter,-2);
                    TextView code=text("",13+fontDelta,INK);
                    code.setTypeface(Typeface.MONOSPACE);
                    code.setPadding(0,dp(2),0,dp(2));
                    code.setTextIsSelectable(true);
                    row.addView(code,flex());
                }
                TextView number=(TextView)row.getChildAt(0);
                number.setTextSize(zoom[0]-1);
                number.getLayoutParams().width=(int)((gutter-dp(25))*zoom[0]/initialSize)+dp(25);
                ((TextView)row.getChildAt(1)).setTextSize(zoom[0]);
                number.setText(Integer.toString(position+1));
                ((TextView)row.getChildAt(1)).setText(ChatFormat.code(lines[position].replace("\t","    "),light));
                return row;
            }
        });
        horizontal.addView(listing,width+gutter+dp(28),-1);
        panel.addView(horizontal,new LinearLayout.LayoutParams(-1,0,1));
        dialog.setContentView(panel);
        dialog.getWindow().setStatusBarColor(palette.code);
        dialog.getWindow().setNavigationBarColor(palette.code);
        dialog.show();
        animateSheetIn(panel,false);
    }

    private LinearLayout codeFrame(LinearLayout parent, String lang, java.util.function.Supplier<String> content) {
        LinearLayout codeWrap = box(true);
        codeWrap.setBackground(AlpineUi.shape(this, palette.code, edge, 12));
        codeWrap.setPadding(dp(10), dp(8), dp(10), dp(8));

        LinearLayout top = box(false);
        top.setBaselineAligned(false);
        TextView language=text(lang.isEmpty()?"CODE":lang.toUpperCase(Locale.ROOT),10,DIM);
        language.setSingleLine();
        language.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(language,flex());
        if(!CodeWindow.command(lang).isEmpty())
            top.addView(iconBox(R.drawable.chat_play,accent,"Review and run code",40,20,0,0,
                ()->CodeWindow.show(this,dir,lang,content.get(),palette)),dp(40),dp(40));
        top.addView(iconBox(R.drawable.chat_fullscreen,accent,"View fullscreen code",40,20,0,0,
            ()->viewCode(lang,content.get())),dp(40),dp(40));
        top.addView(iconBox(R.drawable.ui_copy,accent,"Copy code",40,20,0,0,
            ()->copyToClipboard("code",content.get())),dp(40),dp(40));
        codeWrap.addView(top, -1, -2);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(6), 0, dp(6));
        parent.addView(codeWrap, lp);
        return codeWrap;
    }

    private void addReplyCodeBlock(LinearLayout parent, String lang, String code) {
        LinearLayout codeWrap = codeFrame(parent, lang, () -> code);
        TextView tv = text("", 11, 0xffcbe0f5);
        tv.setTextIsSelectable(true);
        tv.setPadding(0, dp(3), 0, 0);
        bindExpandableText(codeWrap, tv, lang.isEmpty() ? "Code" : lang.toUpperCase(Locale.ROOT),
                code, code, CODE_PREVIEW_CHARS, CODE_PREVIEW_LINES, true);

    }

    private void jumpToPrompt() {
        if (promptAnchors.isEmpty() && firstRow==0) {
            toast("No prompts in this session yet");
            return;
        }
        LinearLayout list = box(true);
        Dialog d = panel(false, "Jump to prompt", list);
        if(firstRow>0) row(list,d,"Load earlier messages","Show previous prompts",()->{
            prependPage();
            scroll.post(()->scroll.smoothScrollTo(0,0));
        });
        for (int i = 0; i < promptAnchors.size(); i++) {
            final View anchor = promptAnchors.get(i);
            final String title = "#" + (i + 1) + "  " + promptLabels.get(i);
            row(list, d, title, "Tap to scroll to this prompt", () -> scroll.post(() -> {
                int y = Math.max(0, anchor.getTop() - dp(12));
                follow=false;
                scroll.smoothScrollTo(0, y);
                anchor.setBackground(AlpineUi.shape(this, 0x330ea5e9, AlpineUi.CYAN, 16));
                anchor.postDelayed(() -> anchor.setBackground(null), 900);
            }));
        }
        d.show();
    }

    private Bitmap decodePreviewBitmap(String guestPath, int targetPx) {
        try {
            File f = OpenCodeBridge.resolveGuestFile(this, guestPath);
            if (f == null || !f.isFile()) return null;
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
            int sample = 1;
            while ((bounds.outWidth / sample) > targetPx * 2 || (bounds.outHeight / sample) > targetPx * 2) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            return BitmapFactory.decodeFile(f.getAbsolutePath(), opts);
        } catch (Exception e) {
            return null;
        }
    }

    private void showImageViewer(String guestPath) {
        Bitmap full = decodePreviewBitmap(guestPath, 1400);
        if (full == null) { toast("Cannot open " + guestPath); return; }
        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout wrap = box(true);
        wrap.setBackground(AlpineUi.shape(this, SURFACE, edge, 16));
        wrap.setPadding(dp(12), dp(12), dp(12), dp(12));
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(full);
        iv.setAdjustViewBounds(true);
        wrap.addView(iv, -1, dp(420));
        TextView cap = text(guestPath, 12, DIM);
        cap.setPadding(dp(4), dp(8), dp(4), dp(4));
        wrap.addView(cap);
        d.setContentView(wrap);
        d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        d.getWindow().setLayout(Math.min(dp(560), getWindow().getDecorView().getWidth() - dp(32)), -2);
        d.show();
    }

    private void bindExpandableText(
            LinearLayout container,
            TextView tv,
            String fullText,
            int maxChars,
            int maxLines,
            boolean monospace) {
        bindExpandableText(container, tv, monospace ? "Output" : "Details", fullText, fullText,
                maxChars, maxLines, monospace, false);
    }

    private void bindExpandableText(
            LinearLayout container,
            TextView tv,
            String panelTitle,
            String fullText,
            String panelFullText,
            int maxChars,
            int maxLines,
            boolean monospace) {
        bindExpandableText(container, tv, panelTitle, fullText, panelFullText,
                maxChars, maxLines, monospace, false);
    }

    private void bindExpandableText(
            LinearLayout container,
            TextView tv,
            String panelTitle,
            String fullText,
            String panelFullText,
            int maxChars,
            int maxLines,
            boolean monospace,
            boolean tailPreview) {
        if(fontDelta!=0) tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,tv.getTextSize()+dp(fontDelta));
        if (monospace) tv.setTypeface(Typeface.MONOSPACE);
        String normalized = fullText == null ? "" : fullText.trim();
        String panelSource = (panelFullText != null && !panelFullText.trim().isEmpty()) ? panelFullText.trim() : normalized;
        String preview = tailPreview
                ? makeTailPreview(normalized, maxChars, maxLines)
                : makePreview(normalized, maxChars, maxLines);
        int inlineLines = countLines(normalized);
        int previewLines = countLines(preview);
        int hiddenInlineLines = Math.max(0, inlineLines - previewLines);
        int remainingChars = Math.max(0, normalized.length() - preview.length());
        boolean trimmedByLimit = preview.length() < normalized.length();
        boolean meaningfullyLong = trimmedByLimit && (remainingChars >= 80 || hiddenInlineLines > 2);
        java.util.function.Function<String,CharSequence> format = raw ->
                monospace ? ChatFormat.code(raw,light) : ChatFormat.prose(raw,light);
        String collapsedText = tailPreview ? ("…\n" + preview) : (preview + "…");
        tv.setText(format.apply(meaningfullyLong ? collapsedText : normalized));
        container.addView(tv, -1, -2);
        boolean capped = panelSource.length() > 6000 && panelSource.length() > normalized.length();
        if (!meaningfullyLong && !capped) return;

        int panelLines = countLines(panelSource);
        boolean veryLong = panelLines > VERY_LONG_LINES
                || panelSource.length() > VERY_LONG_CHARS
                || capped;
        boolean phone = PhoneUi.phone(this);
        boolean allowInlineExpand = meaningfullyLong && inlineLines <= 120 && normalized.length() <= 6000
                && !(phone && veryLong);

        LinearLayout footer = box(false);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-1, -2);
        flp.topMargin = dp(8);

        if (allowInlineExpand) {
            final boolean[] expanded = {false};
            String moreText = hiddenInlineLines > 1
                    ? ("Show all " + inlineLines + " lines (" + hiddenInlineLines + (tailPreview ? " earlier) ▾" : " more) ▾"))
                    : "Show more ▾";
            if (phone) moreText = "Show more";
            final String collapsedLabel = moreText;
            TextView toggle = text(collapsedLabel, 12, AlpineUi.CYAN);
            PhoneUi.bold(toggle);
            toggle.setPadding(dp(2), dp(4), dp(8), dp(4));
            if (phone) {
                toggle.setMinimumHeight(dp(36));
                toggle.setGravity(Gravity.CENTER_VERTICAL);
                toggle.setTextColor(new android.content.res.ColorStateList(
                        new int[][]{{android.R.attr.state_pressed}, {}}, new int[]{DIM, accent}));
            } else toggle.setBackground(AlpineUi.ripple(this, AlpineUi.shape(this, Color.TRANSPARENT, 0, 8), 8));
            toggle.setOnClickListener(v -> {
                boolean opening = !expanded[0];
                if(follow && opening) holdForExpansion();
                animateExpand(container, false);
                expanded[0] = opening;
                for(View current=container;current!=null;current=current.getParent() instanceof View?(View)current.getParent():null){
                    if(current instanceof VirtualReply){
                        ((VirtualReply)current).expansions+=opening?1:-1;
                        break;
                    }
                }
                tv.setText(format.apply(opening ? normalized : collapsedText));
                toggle.setText(opening ? (phone ? "Show less" : "Show less ▴") : collapsedLabel);
            });
            footer.addView(toggle, veryLong ? flex() : new LinearLayout.LayoutParams(-2, -2));
        } else if (veryLong) {
            TextView countInfo = text(phone ? (panelLines + (panelLines == 1 ? " line" : " lines")) : "Showing " + previewLines + " of " + panelLines + " lines", 11, DIM);
            footer.addView(countInfo, flex());
        }

        if (veryLong) {
            TextView openPanel = text("Open full output", 12, AlpineUi.CYAN);
            PhoneUi.bold(openPanel);
            openPanel.setPadding(dp(8), dp(4), dp(2), dp(4));
            if (phone) {
                openPanel.setMinimumHeight(dp(40));
                openPanel.setGravity(Gravity.CENTER_VERTICAL);
            }
            openPanel.setBackground(AlpineUi.ripple(this, AlpineUi.shape(this, Color.TRANSPARENT, 0, 8), 8));
            openPanel.setOnClickListener(v -> showFullOutputPanel(panelTitle, panelSource, monospace));
            footer.addView(openPanel, -2, -2);
        }
        container.addView(footer, flp);
    }

    private static int countLines(String s) {
        if (s == null || s.isEmpty()) return 0;
        int lines = 1;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == '\n') lines++;
        }
        return lines;
    }

    private void showFullOutputPanel(String titleText, String source, boolean monospace) {
        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawableResource(android.R.color.transparent);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.55f);
        }

        // Size against the dialog's actual viewport, including after multi-window resize.
        FrameLayout host = new FrameLayout(this) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int width = MeasureSpec.getSize(widthSpec);
                int height = MeasureSpec.getSize(heightSpec);
                ViewGroup.LayoutParams card = getChildAt(0).getLayoutParams();
                card.width = Math.min(dp(720), width - 2 * Math.min(dp(12), width / 24));
                card.height = height - 2 * Math.min(dp(40), height / 24);
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        host.setOnClickListener(v -> d.dismiss());
        host.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout panel = box(true);
        panel.setGravity(Gravity.TOP);
        panel.setClickable(true);
        panel.setBackground(AlpineUi.shape(this, SURFACE, edge, 18));
        panel.setPadding(dp(12), dp(10), dp(12), dp(10));
        host.addView(panel, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));

        String[] rawLines = (source == null ? "" : source).split("\n", -1);
        int totalLines = rawLines.length;
        final boolean[] wrapEnabled = {true};

        LinearLayout header = box(false);
        header.setBaselineAligned(false);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout hdrText = new LinearLayout(this);
        hdrText.setOrientation(LinearLayout.VERTICAL);
        TextView title = text(titleText == null || titleText.isEmpty() ? "Output" : titleText, 15, AlpineUi.ICE);
        PhoneUi.bold(title);
        title.setSingleLine();
        title.setEllipsize(TextUtils.TruncateAt.END);
        hdrText.addView(title, new LinearLayout.LayoutParams(-1, -2));
        TextView sub = text(totalLines + (totalLines == 1 ? " line" : " lines"), 11, DIM);
        sub.setPadding(0, dp(2), 0, 0);
        hdrText.addView(sub, new LinearLayout.LayoutParams(-1, -2));
        header.addView(hdrText, flex());

        TextView wrapBtn = text("Wrap on", 12, AlpineUi.ICE);
        PhoneUi.bold(wrapBtn);
        wrapBtn.setMinimumHeight(dp(48));
        wrapBtn.setGravity(Gravity.CENTER);
        wrapBtn.setPadding(dp(12), dp(6), dp(12), dp(6));
        wrapBtn.setBackground(AlpineUi.ripple(this, AlpineUi.shape(this,
                ChatTheme.mix(palette.code, accent, .12f),
                ChatTheme.mix(edge, accent, .45f), 10), 10));
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(-2, -2);
        wlp.leftMargin = dp(8);
        header.addView(wrapBtn, wlp);
        panel.addView(header, -1, -2);

        LinearLayout bottom = box(false);
        bottom.setBaselineAligned(false);
        bottom.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout copyBtn = box(false);
        copyBtn.setGravity(Gravity.CENTER);
        copyBtn.setMinimumHeight(dp(48));
        copyBtn.setContentDescription("Copy full output");
        copyBtn.setPadding(dp(14), dp(10), dp(14), dp(10));
        copyBtn.setBackground(AlpineUi.ripple(this, AlpineUi.shape(this, palette.row, edge, 12), 12));
        ImageView copyIc = new ImageView(this);
        copyIc.setImageResource(R.drawable.ui_copy);
        copyIc.setColorFilter(INK);
        copyBtn.addView(copyIc, dp(16), dp(16));
        TextView copyLbl = text("Copy", 13, INK);
        PhoneUi.bold(copyLbl);
        copyLbl.setPadding(dp(8), 0, 0, 0);
        copyBtn.addView(copyLbl);
        copyBtn.setOnClickListener(v -> copyToClipboard("output", source));
        bottom.addView(copyBtn, -2, -2);

        // A plain wrap-content View consumes the footer's full height budget,
        // leaving no height for the weighted output list.
        bottom.addView(new Space(this), new LinearLayout.LayoutParams(0, 0, 1));

        TextView closeBtn = text("Close", 13, palette.onAccent);
        PhoneUi.bold(closeBtn);
        closeBtn.setMinimumHeight(dp(48));
        closeBtn.setGravity(Gravity.CENTER);
        closeBtn.setPadding(dp(20), dp(10), dp(20), dp(10));
        closeBtn.setBackground(AlpineUi.ripple(this, AlpineUi.shape(this, accent, 0, 12), 12));
        closeBtn.setOnClickListener(v -> d.dismiss());
        bottom.addView(closeBtn, -2, -2);

        FrameLayout codeFrame = new FrameLayout(this);
        codeFrame.setBackground(AlpineUi.shape(this, palette.code, edge, 12));
        codeFrame.setPadding(dp(12), dp(10), dp(12), dp(10));

        // Measure long lines only when the reader asks for horizontal scrolling.
        class OutputList extends ListView {
            int naturalWidth;
            OutputList() { super(ChatActivity.this); }
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                if (!wrapEnabled[0] && MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED) {
                    if (naturalWidth == 0) {
                        TextView probe = text("", 12 + fontDelta, INK);
                        if (monospace) probe.setTypeface(Typeface.MONOSPACE);
                        for (String line : rawLines) {
                            float pixels = probe.getPaint().measureText(line.replace("\t", "    "));
                            naturalWidth = Math.max(naturalWidth, (int) Math.ceil(pixels));
                        }
                        naturalWidth += dp(24);
                    }
                    widthSpec = MeasureSpec.makeMeasureSpec(naturalWidth, MeasureSpec.EXACTLY);
                }
                super.onMeasure(widthSpec, heightSpec);
            }
        }
        ListView listing = new OutputList();
        listing.setDivider(null);
        listing.setDividerHeight(0);
        listing.setFastScrollEnabled(totalLines > 80);
        listing.setCacheColorHint(Color.TRANSPARENT);
        listing.setSelector(android.R.color.transparent);
        listing.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return rawLines.length; }
            @Override public String getItem(int pos) { return rawLines[pos]; }
            @Override public long getItemId(int pos) { return pos; }
            @Override public View getView(int pos, View recycled, ViewGroup parent) {
                TextView row = recycled instanceof TextView ? (TextView) recycled : text("", 12 + fontDelta, INK);
                if (recycled == null) {
                    if (monospace) row.setTypeface(Typeface.MONOSPACE);
                    row.setLineSpacing(dp(2), 1f);
                    row.setPadding(0, dp(1), 0, dp(1));
                    row.setTextIsSelectable(true);
                }
                String line = rawLines[pos].replace("\t", "    ");
                if (monospace && line.length() <= 2000) {
                    row.setText(ChatFormat.code(line, light));
                } else if (!monospace && line.length() <= 2000) {
                    row.setText(ChatFormat.prose(line, light));
                } else {
                    row.setText(line);
                }
                return row;
            }
        });

        HorizontalScrollView horiz = new HorizontalScrollView(this);
        horiz.setFillViewport(true);

        Runnable rebuildViewer = () -> {
            codeFrame.removeAllViews();
            horiz.removeAllViews();
            if (listing.getParent() instanceof ViewGroup) ((ViewGroup) listing.getParent()).removeView(listing);
            if (wrapEnabled[0]) {
                codeFrame.addView(listing, new FrameLayout.LayoutParams(-1, -1));
            } else {
                horiz.addView(listing, new FrameLayout.LayoutParams(-2, -1));
                codeFrame.addView(horiz, new FrameLayout.LayoutParams(-1, -1));
            }
        };
        rebuildViewer.run();

        wrapBtn.setOnClickListener(v -> {
            int first = listing.getFirstVisiblePosition();
            int top = listing.getChildCount() == 0 ? 0 : listing.getChildAt(0).getTop();
            wrapEnabled[0] = !wrapEnabled[0];
            wrapBtn.setText(wrapEnabled[0] ? "Wrap on" : "Wrap off");
            rebuildViewer.run();
            listing.setSelectionFromTop(first, wrapEnabled[0] ? top : 0);
        });

        LinearLayout.LayoutParams area = new LinearLayout.LayoutParams(-1, 0, 1);
        area.setMargins(0, dp(8), 0, dp(8));
        panel.addView(codeFrame, area);
        panel.addView(bottom, -1, -2);

        d.setContentView(host);
        d.show();
        if (w != null) w.setLayout(-1, -1);
    }

    private static String makePreview(String full, int maxChars, int maxLines) {
        if (full == null) return "";
        int end = Math.min(full.length(), maxChars);
        int lines = 1;
        for (int i = 0; i < end; i++) {
            if (full.charAt(i) == '\n' && ++lines > maxLines) {
                end = i;
                break;
            }
        }
        return full.substring(0, end).trim();
    }

    private static String makeTailPreview(String full, int maxChars, int maxLines) {
        if (full == null || full.isEmpty()) return "";
        int floor = Math.max(0, full.length() - maxChars);
        int lines = 1;
        int start = floor;
        for (int i = full.length() - 1; i >= floor; i--) {
            if (full.charAt(i) == '\n') {
                if (++lines > maxLines) {
                    start = i + 1;
                    break;
                }
            }
        }
        if (start > 0 && start == floor) {
            int nextNl = full.indexOf('\n', start);
            if (nextNl >= 0 && nextNl < full.length() - 1) start = nextNl + 1;
        }
        return full.substring(start).trim();
    }

    private LinearLayout thoughtCard(JSONArray row) {
        String rawJson = row.optString(1);
        LinearLayout cached = cardViews.get(row);
        if (cached != null && rawJson.equals(cardJson.get(row))) return cached;
        JSONObject r;
        try { r = new JSONObject(rawJson); }
        catch (Exception e) { return cached != null ? cached : box(true); }
        String content = r.optString("text", "").trim();
        long dur = r.optLong("durationMs", 0);
        String label = dur > 0
                ? String.format(Locale.US, "Thought for %.1fs", dur / 1000.0)
                : "Thought";

        LinearLayout card = cached;
        boolean expanded = Boolean.TRUE.equals(cardOpenStates.get(row));
        if (card != null) {
            for (int i = 0; i < card.getChildCount(); i++) {
                android.animation.ValueAnimator a = slideAnims.remove(card.getChildAt(i));
                if (a != null) a.cancel();
            }
            card.removeAllViews();
        } else {
            card = box(true);
            card.setBackground(AlpineUi.ripple(this, AlpineUi.shape(this, Color.TRANSPARENT, 0, 8), 8));
            card.setPadding(dp(6), dp(4), dp(6), dp(4));
            cardViews.put(row, card);
        }
        cardJson.put(row, rawJson);

        boolean phone = PhoneUi.phone(this);
        LinearLayout header = box(false);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView chev = text(expanded ? "▾ " : "▸ ", phone ? 10 : 11, DIM);
        header.addView(chev);
        header.setMinimumHeight(dp(phone?34:32));
        TextView bulb = text("✦ ", phone ? 10 : 11, AlpineUi.ICE);
        header.addView(bulb);
        String snippet = content.replaceAll("\\s+", " ").trim();
        if (snippet.length() > 72) snippet = snippet.substring(0, 72) + "…";
        TextView title = text(label + " · " + snippet, phone ? 11 : 12, DIM);
        title.setSingleLine();
        title.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(title, flex());
        card.addView(header, -1, -2);

        // Expandable thought pane without any copy button
        LinearLayout bodyWrap = box(true);
        if(!phone) bodyWrap.setBackground(AlpineUi.shape(this, palette.code, edge, 10));
        int inset=dp(phone?2:10);
        bodyWrap.setPadding(inset,dp(phone?2:8),inset,dp(phone?2:8));
        bodyWrap.setVisibility(expanded ? View.VISIBLE : View.GONE);

        TextView bodyText = text("", phone ? 11 : 12, phone?INK:0xffb8cbe0);
        bodyText.setTextIsSelectable(true);
        bodyText.setPadding(0, dp(2), 0, 0);
        bindExpandableText(bodyWrap, bodyText, label, content, content, CODE_PREVIEW_CHARS, CODE_PREVIEW_LINES, false);

        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.topMargin = dp(6);
        blp.leftMargin = dp(12);
        card.addView(bodyWrap, blp);

        header.setOnClickListener(v -> {
            boolean open = Boolean.TRUE.equals(cardOpenStates.get(row));
            boolean next = !open;
            cardOpenStates.put(row, next);
            if (next) holdForExpansion();
            chev.setText(next ? "▾ " : "▸ ");
            slidePanel(bodyWrap, next, null);
        });

        return card;
    }

    private static String cleanToolName(String name) {
        return name.startsWith("alpine-bridge_") ? name.substring(14)
                : name.startsWith("analyzer_") && !"analyzer_dump".equals(name) && !"analyzer_binary".equals(name)
                && !"analyzer_debug_app".equals(name) ? name.substring(9) : name;
    }

    private LinearLayout toolCard(JSONArray row,boolean live) {
        String rawJson = row.optString(1);
        String cacheKey = rawJson + "|" + live;
        LinearLayout cached = cardViews.get(row);
        if (cached != null && cacheKey.equals(cardJson.get(row))) return cached;
        JSONObject c;
        try { c = new JSONObject(rawJson); }
        catch (Exception e) { return cached != null ? cached : box(true); }
        String name = c.optString("name", "tool");
        String status = c.optString("status", "ok");
        JSONObject inputObj = c.optJSONObject("input");
        String outputStr = c.optString("output", "");
        long dur = c.optLong("durationMs", 0);
        boolean hasExit = c.has("exit");
        int exit = c.optInt("exit", 0);

        boolean running="running".equals(status) || "streaming".equals(status);
        boolean error="error".equals(status) || "failed".equals(status) || (hasExit && exit!=0);
        String cleanTool=cleanToolName(name);
        String action=ReplyState.stepLabel(cleanTool,running);
        if(error) action="Failed · "+action;
        String detail=toolArgument(inputObj);
        boolean expanded = Boolean.TRUE.equals(cardOpenStates.get(row));
        String detailText = formatToolDetail(name, inputObj, outputStr);
        LinearLayout card = cached;
        if(card!=null) {
            for (int i = 0; i < card.getChildCount(); i++) {
                android.animation.ValueAnimator a = slideAnims.remove(card.getChildAt(i));
                if (a != null) a.cancel();
            }
            card.removeAllViews();
        } else {
            card=box(true);
            card.setBackground(AlpineUi.ripple(this,AlpineUi.shape(this,Color.TRANSPARENT,0,8),8));
            card.setPadding(dp(6),dp(4),dp(6),dp(4));
            cardViews.put(row,card);
        }
        cardJson.put(row, cacheKey);
        boolean phone = PhoneUi.phone(this);
        LinearLayout header = box(false);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView chev = text("▸ ", phone ? 10 : 11, DIM);
        header.addView(chev);
        String glyph = (cleanTool.contains("shell") || "bash".equals(cleanTool)) ? ">_ "
                : (cleanTool.contains("read") || cleanTool.contains("apk") || cleanTool.contains("analyzer")) ? "≡ "
                : (cleanTool.contains("grep") || cleanTool.contains("search")) ? "⌕ " : "⚙ ";
        int glyphTint = ("error".equals(status) || "failed".equals(status) || (hasExit && exit!=0))
                ? AlpineUi.ERR : (light ? 0xff006336 : AlpineUi.GREEN);
        TextView mark = text(glyph, phone ? 10 : 11, glyphTint);
        mark.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        header.addView(mark);
        TextView title = text("", phone ? 12 : 13, error?AlpineUi.ERR:INK);
        android.text.SpannableStringBuilder caption=new android.text.SpannableStringBuilder(action);
        caption.setSpan(new android.text.style.StyleSpan(Typeface.BOLD),0,action.length(),33);
        if(!detail.isEmpty()) {
            caption.append("  ").append(detail);
            caption.setSpan(new android.text.style.TypefaceSpan("monospace"),action.length(),caption.length(),33);
            caption.setSpan(new android.text.style.ForegroundColorSpan(DIM),action.length(),caption.length(),33);
        }
        title.setText(caption);
        title.setSingleLine();
        title.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(title, flex());

        if (dur > 0) {
            String durStr = dur >= 1000 ? String.format(Locale.US, "%.1fs", dur / 1000.0) : (dur + "ms");
            TextView durView = text(durStr, phone ? 10 : 11, DIM);
            durView.setPadding(dp(6), 0, dp(6), 0);
            header.addView(durView);
        }

        int badgeBg, badgeFg;
        String badgeText;
        if ("running".equals(status) || "streaming".equals(status)) {
            badgeBg = light?PANEL:0xff162940; badgeFg = AlpineUi.ICE; badgeText = live?"running":"unconfirmed";
        } else if (error) {
            badgeBg = 0xff351920; badgeFg = AlpineUi.ERR;
            badgeText = hasExit && exit!=0 ? ("exit " + exit) : "error";
        } else {
            badgeBg = 0xff112e24; badgeFg = AlpineUi.GREEN;
            badgeText = hasExit ? ("exit " + exit) : "done";
        }
        TextView badge = text(badgeText, 10, badgeFg);
        PhoneUi.bold(badge);
        badge.setPadding(dp(6), dp(1), dp(6), dp(1));
        badge.setBackground(AlpineUi.shape(this, badgeBg, 0, 6));
        if(running || error || hasExit) header.addView(badge);
        header.setMinimumHeight(dp(phone?34:32));
        card.addView(header, -1, -2);


        // Expandable code + output pane: copy icon on the right appears ONLY when expanded!
        LinearLayout codeWrap = box(true);
        codeWrap.setBackground(AlpineUi.shape(this, palette.code, edge, 10));
        codeWrap.setPadding(dp(10), dp(8), dp(10), dp(8));
        codeWrap.setVisibility(expanded?View.VISIBLE:View.GONE);
        if(expanded) chev.setText("▾ ");

        LinearLayout codeBar = box(false);
        codeBar.addView(text(name.toUpperCase(Locale.ROOT), 10, AlpineUi.DIM), flex());
        codeBar.addView(copyIconButton("Copy " + name, v -> copyToClipboard(name, detailText)), dp(28), dp(28));
        codeWrap.addView(codeBar, -1, -2);

        TextView codeText = text("", 12, 0xffcbe0f5);
        codeText.setTypeface(Typeface.MONOSPACE);
        codeText.setTextIsSelectable(true);
        codeText.setPadding(0, dp(4), 0, 0);
        String cappedFull = error && detailText.length() > 6000
                ? detailText.substring(detailText.length() - 6000)
                : (detailText.length() > 6000 ? detailText.substring(0, 6000) : detailText);
        String panelLabel = detail.isEmpty() ? action : (action + " · " + detail);
        // Defer rich text and syntax spans until this command is opened.
        Runnable renderOutput=()->{
            if(codeText.getParent()==null)
                bindExpandableText(codeWrap, codeText, panelLabel,
                        phone ? ReplyBlocks.compactToolPreview(cappedFull) : cappedFull, detailText,
                        phone ? 480 : CODE_PREVIEW_CHARS, phone ? 10 : CODE_PREVIEW_LINES, true, error);
        };
        if(expanded) renderOutput.run();

        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.topMargin = dp(8);
        card.addView(codeWrap, blp);
        if(inputObj!=null) {
            if(inputObj.has("oldString") && inputObj.has("newString"))
                codeWrap.addView(replyAction("View changes",()->ChatDiffDialog.changes(this,inputObj.optString("oldString"),inputObj.optString("newString"))));
            if(inputObj.has("old_string") && inputObj.has("new_string"))
                codeWrap.addView(replyAction("View changes",()->ChatDiffDialog.changes(this,inputObj.optString("old_string"),inputObj.optString("new_string"))));
        }

        header.setOnClickListener(v -> {
            renderOutput.run();
            if (detailText.isEmpty() && codeWrap.getChildCount()<=2) return;
            boolean open = Boolean.TRUE.equals(cardOpenStates.get(row));
            boolean next = !open;
            cardOpenStates.put(row, next);
            if(next) holdForExpansion();
            chev.setText(next ? "▾ " : "▸ ");
            slidePanel(codeWrap, next, null);
        });
        if(!running && !error) {
            String path=inputObj==null?"":inputObj.optString("filePath",inputObj.optString("path",""));
            imageLinks(codeWrap,path+" "+outputStr);
        }
        return card;
    }

    private static String toolArgument(JSONObject input) {
        if(input==null) return "";
        for(String key:new String[]{"command","filePath","path","apk_path","package_name","pattern","project","url","raw"}) {
            String value=input.optString(key,"").trim();
            if(value.isEmpty()) continue;
            if(value.length()>120) value=value.substring(0,120)+"…";
            return value.replaceAll("\\s+"," ");
        }
        return "";
    }

    private static String formatToolDetail(String name, JSONObject input, String output) {
        StringBuilder sb = new StringBuilder();
        if (input != null && input.length() > 0) {
            if (input.has("command")) {
                sb.append("$ ").append(input.optString("command"));
            } else if (input.has("code")) {
                sb.append(input.optString("code"));
            } else {
                try { sb.append(input.toString(2)); }
                catch (Exception e) { sb.append(input.toString()); }
            }
        }
        if (output != null && !output.trim().isEmpty()) {
            if (sb.length() > 0) sb.append("\n\n");
            sb.append(output.trim());
        }
        return sb.toString();
    }

    private void appendOrUpdate(String role, String value, JSONArray extra) {
        if (messages.length() == 0) {
            history.removeAllViews();
            history.setGravity(Gravity.TOP);
        }
        if ("reply".equals(role) && messages.length() > 0) {
            JSONArray prev = messages.optJSONArray(messages.length() - 1);
            if (prev != null && "reply".equals(prev.optString(0))
                    && value != null && value.trim().equals(prev.optString(1).trim())) {
                return;
            }
        }
        if ("tool_card".equals(role)) {
            try {
                JSONArray prev=ChatStore.toolRow(messages,value);
                if(prev!=null) {
                    tokenEstimate+=ChatChanges.estimate(value)-ChatChanges.estimate(prev.optString(1));
                    updateUsage();
                    prev.put(1,value);
                    historyDirty=true;
                    draw(prev);
                    save();
                    return;
                }
            } catch (Exception ignored) {}
        }
        JSONArray item = new JSONArray().put(role).put(value);
        if (extra != null && extra.length() > 0) item.put(extra);
        messages.put(item);
        historyDirty=true;
        tokenEstimate+=ChatChanges.estimate(value);
        updateUsage();
        draw(item);
        if(Conversation.message(role) && indexPane.getVisibility()==View.VISIBLE)sideIndex.filter();
        String newTitle = title();
        heading.setText(newTitle);
        prefs.edit().putLong(id + "time", System.currentTimeMillis()).putString(id + "title", newTitle).apply();
        save();
    }

    private void localCommands(){
        LinearLayout list=box(true);
        Dialog d=panel(false,"Project shortcuts",list);
        row(list,d,"Runs","Manage queued prompts and local models",()->workspace(0));
        row(list,d,"Tasks","Open the project checklist",()->workspace(1));
        row(list,d,"Memory","Search offline or set project instructions",()->workspace(2));
        row(list,d,"Tool history","Search this session’s commands and output",()->workspace(3));
        row(list,d,"Floating shell","Open a command window in "+dir,()->workspace(4));
        row(list,d,"Project folder","Choose a different directory",()->roots(true));
        d.show();
    }

    private void openVoice(boolean conversation) {
        if(!conversation && dictation.active()){dictation.toggle();return;}
        if(conversation && busy()) return;
        conversationRequested=conversation;
        if (!android.speech.SpeechRecognizer.isRecognitionAvailable(this)) {
            toast("Enable a speech recognition service in Android settings.");
            return;
        }
        String permission=android.Manifest.permission.RECORD_AUDIO;
        if(checkSelfPermission(permission)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{permission},VOICE_PERMISSION);
            return;
        }
        closeVoice();
        getSystemService(android.view.inputmethod.InputMethodManager.class)
                .hideSoftInputFromWindow(input.getWindowToken(),0);
        if(conversation)voice=new VoicePanel(this,palette);
        else dictation.toggle();
    }

    private void closeVoice(){
        if(dictation!=null)dictation.close();
        if(voice!=null)voice.close();
        voice=null;
    }

    void voiceDraft(String words){
        if(input.length()>0) input.append(" ");
        input.append(words);
        input.setSelection(input.length());
        input.requestFocus();
    }

    ChatTurn voiceSend(String words){
        if(!visible || runner!=null || input.length()!=0 || !attachments.isEmpty()){
            voiceDraft(words);
            toast("Review your draft before sending.");
            return null;
        }
        voiceDraft(words);
        send();
        return runner;
    }

    private String spokenReply(){
        for(int i=messages.length()-1;i>=0;i--){
            JSONArray row=messages.optJSONArray(i);
            if(row==null)continue;
            String role=row.optString(0);
            if("user".equals(role)||"error".equals(role))break;
            if("reply".equals(role))return row.optString(1,"").trim();
        }
        return "";
    }

    private void send() {
        if(dictation!=null)dictation.close();
        if (runner != null) {
            activity("Stopping");
            stopping = true;
            runner.stop();
            return;
        }
        if (importing || ocInstalling) { toast(ocInstalling?"Installing OpenCode…":"Waiting for import to finish…"); return; }
        if (SessionService.turn!=null) { toast("Another chat is still running."); return; }
        if (SessionService.stoppingIdle()) { toast("Service restarting · draft saved"); draftSave.run(); return; }
        if (!ocInstalled && OpenCodePatch.guestBinary(this) == null) {
            toast("Install OpenCode first above.");
            return;
        }
        String prompt = input.getText().toString().trim();
        if (prompt.isEmpty() && attachments.isEmpty()) {
            input.requestFocus();
            toast("Add a message or attachment first.");
            return;
        }
        if (prompt.length() > 24000) {
            toast("Attach long messages as a file.");
            return;
        }
        String effectivePrompt = prompt.isEmpty() ? "Please inspect the attached image/file." : prompt;
        LinkedHashMap<String, String> pending = new LinkedHashMap<>(attachments);
        List<String> files = new ArrayList<>(pending.keySet());
        input.setText("");
        attachments.clear();
        refreshChips();
        userStoppedOpenCode = false;
        jumpToLatest();
        appendOrUpdate("user", effectivePrompt, files.isEmpty() ? null : new JSONArray(files));

        String sendModel = model;
        if (!variant.isEmpty()) {
            String baseModel = !sendModel.isEmpty() ? sendModel : defaultModelId;
            if (!baseModel.isEmpty()) {
                int hash = baseModel.indexOf('#');
                if (hash > 0) baseModel = baseModel.substring(0, hash);
                sendModel = baseModel + "#" + variant;
            }
        }
        final String modelArg = sendModel;

        ChatTurn task = new ChatTurn(this,id,prompt,pending);
        int draftTokens=ChatChanges.estimate(effectivePrompt);
        if(linked() && Conversation.compact(option("compression"),modelLimit(),contextEstimate()-draftTokens,draftTokens))
            task.compressAt=Math.max(0,tokenEstimate-draftTokens);
        task.responseModel=(modelArg.isEmpty()?defaultModelId:modelArg).split("#",2)[0];
        runner = task;
        task.attach(events);
        incomplete = failed = stopping = false;
        hasReport=hasTool=interrupted=false;
        turnResult = "";
        phase = "Thinking";
        progress.setClickable(false);
        turnStart = lastUpdate = android.os.SystemClock.elapsedRealtime();
        turnClock.run();
        labels();
        task.start(dir,session,agent,modelArg);
    }

    private void receiveTurn(ChatTurn task,String kind,String value) {
        String prompt=task.prompt;
        LinkedHashMap<String,String> pending=task.pending;
        if (isDestroyed() || runner != task) return;
        if("contextStatus".equals(kind)){toast(value);updateUsage();return;}
        if("permissions".equals(kind)){
            if(!value.isEmpty())toast(value);
            showApproval();
            return;
        }
        if (kind.equals("recovered")) {
            if(!task.partial.isEmpty()) appendOrUpdate("reply",task.partial,null);
            try {
                clearStream();
                JSONArray rows=ChatStore.withPrefix(prefs,id,new JSONArray(value));
                if(rows.length()>0 && !stopping && !olderHistory(messages,rows)) {
                    save();
                    SharedPreferences.Editor recovered=prefs.edit();
                    ChatStore.write(recovered,id,rows);
                    recovered.apply();
                    boolean reading=!follow;
                    int position=scroll.getScrollY();
                    load(id,dir);
                    if(reading) {
                        follow=false;
                        int restoredPage=page;
                        scroll.post(()->{
                            if(restoredPage==page && !touching && !follow) {
                                scroll.scrollTo(0,position);
                                updateJump();
                            }
                        });
                    }
                    activity("Recovered history");
                } else if(!stopping) {
                    failed=true;
                    appendOrUpdate("error","Recovered history is older than this conversation.",null);
                }
            } catch(JSONException e) { failed=true; toast("Could not refresh history"); }
            return;
        }
        if(!follow && ("stream".equals(kind) || "reply".equals(kind) || "tool_card".equals(kind)
                || "error".equals(kind))) markOutput(true);
        if(kind.equals("thought") && task.partial.isEmpty()) clearStream();
        if(kind.equals("stream")) closeWork("");
        if (kind.equals("stream") && !visible) return;
        if (kind.equals("stream")) {
            if (!stopping) { previewReply(value); activity("Writing"); }
            return;
        }
        if ((kind.equals("done") || kind.equals("error")) && !task.partial.isEmpty()) {
            rememberReport(task.partial);
            appendOrUpdate("reply",task.partial,null);
        }
        if (kind.equals("reply") || kind.equals("done") || kind.equals("error")) clearStream();
        if (kind.equals("activity")) {
            activity(value);
            return;
        }
        if (kind.equals("session")) {
            activity("Thinking");
            session = value;
            prefs.edit().putBoolean(id + "linked", true).putString("oc:" + value, id).apply();
            save();
        } else if (kind.equals("title")) {
            if (prefs.getBoolean(id+"manualTitle",false) || value.trim().isEmpty()) return;
            aiTitle = value;
            prefs.edit().putString(id+"title",value).apply();
            save();
            labels();
        } else if (kind.equals("done")) {
            runner = null;
            showApproval();
            interrupted=task.stopped || !value.isEmpty();
            task.failed=task.failed || failed;
            if(voice!=null)voice.finished(task,!task.failed && !interrupted && !incomplete
                    ? spokenReply() : "");
            if(!task.failed && !task.stopped && value.isEmpty()) {
                try {
                    JSONArray answer=ReplyFooter.finish(messages,task.responseModel);
                    if(answer!=null) {
                        historyDirty=true;
                        save();
                        for(int i=history.getChildCount()-1;i>=0;i--) {
                            View row=history.getChildAt(i);
                            if(row.getTag()==answer && row instanceof LinearLayout) {
                                addReplyFooter((LinearLayout)row,answer);
                                below();
                                break;
                            }
                        }
                    }
                } catch(JSONException invalid) { toast("Could not save reply model"); }
            }
            if(drawer!=null) progress.post(()->{ if(drawer!=null) drawer.refresh(); });
            progress.removeCallbacks(turnClock);
            long seconds = (android.os.SystemClock.elapsedRealtime() - turnStart) / 1000;
            String duration=ReplyState.elapsed(seconds);
            turnResult=(value.isEmpty()?"Finished":"Stopped")+" · "+duration;
            closeWork(!value.isEmpty()?"Stopped":task.failed?"Interrupted":"");
            if (!value.isEmpty()) appendOrUpdate("tool", value, null);
            if(!visible && !stopping) notifyTurn();
            labels();
            if (!failed && !incomplete && value.isEmpty() && (aiTitle == null || aiTitle.isEmpty()) && !session.isEmpty()) {
                final String sidSnapshot = session;
                final String chatIdSnapshot = id;
                new Thread(() -> {
                    String gen = OpenCodeBridge.get(getApplicationContext()).generateAiTitle(sidSnapshot);
                    if (!gen.isEmpty()) {
                        runOnUiThread(() -> {
                            if (!isDestroyed() && chatIdSnapshot.equals(id) && TextUtils.isEmpty(aiTitle)) {
                                aiTitle = gen;
                                save();
                                labels();
                                prefs.edit().putString(id + "title", gen).apply();
                            }
                        });
                    }
                }, "oc-ai-title").start();
            }
        } else {
            if (kind.equals("reply")) {
                rememberReport(value);
                activity("Received text");
            } else if (kind.equals("tool_card")) {
                hasTool=true;
                try {
                    JSONObject tool=new JSONObject(value);
                    String status=tool.optString("status","running");
                    activity("running".equals(status) || "streaming".equals(status)
                            ? "Running "+tool.optString("name","tool") : "Thinking");
                } catch(JSONException ignored) { activity("Tool activity"); }
            }
            else if (kind.equals("thought")) activity("Thinking");
            else if (kind.equals("error")) failed = true;
            if (kind.equals("error") && ReplyState.restorePrompt(input.length()!=0,!attachments.isEmpty(),hasReport || hasTool)) {
                input.setText(prompt);
                input.setSelection(input.length());
                attachments.putAll(pending);
                refreshChips();
            }
            appendOrUpdate(kind, value, null);
            if ("reply".equals(kind)) labels();
        }
    }

    private void recoverReply(){
        String key=id,sid=session;
        bridge("Checking saved reply…",service->{
            JSONArray fresh=ChatStore.withPrefix(prefs,key,service.snapshot(null,sid).rows);
            JSONArray tail=fresh.optJSONArray(fresh.length()-1);
            return ()->{
                if(!key.equals(id)||!sid.equals(session)||runner!=null)return;
                if(tail==null||!"reply".equals(tail.optString(0))||olderHistory(messages,fresh)){
                    toast("No newer reply yet. Your partial reply is saved.");
                    return;
                }
                save();
                SharedPreferences.Editor edit=prefs.edit().putString(key+"result","Recovered");
                ChatStore.write(edit,key,fresh);
                edit.apply();
                load(key,dir);
                toast("Saved reply restored");
            };
        });
    }

    private boolean linked() { return !session.isEmpty() && prefs.getBoolean(id + "linked", true); }

    private interface BridgeWork { Runnable run(OpenCodeBridge b) throws Exception; }
    private void bridge(String label, BridgeWork work) {
        if (busy()) return;
        importing = true;
        progress.setText(label);
        labels();
        new Thread(() -> {
            try {
                Runnable apply = work.run(OpenCodeBridge.get(getApplicationContext()));
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    importing = false;
                    labels();
                    apply.run();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    importing = false;
                    labels();
                    toast("OpenCode · " + e.getMessage());
                });
            }
        }, "oc-bridge").start();
    }

    private void terminal() {
        if (busy()) return;
        save();
        setResult(RESULT_OK, new Intent().putExtra("chat", id).putExtra("dir", dir));
        finish();
    }

    private boolean olderHistory(JSONArray local,JSONArray remote) {
        int[] turns={0,0};
        String[] users={"",""};
        StringBuilder[] replies={new StringBuilder(),new StringBuilder()};
        for(int side=0;side<2;side++) {
            JSONArray rows=side==0?local:remote;
            for(int i=0;i<rows.length();i++) {
                JSONArray row=rows.optJSONArray(i);
                if(row==null) continue;
                if("user".equals(row.optString(0))) {
                    users[side]=row.optString(1);
                    turns[side]++;
                    replies[side].setLength(0);
                } else if("reply".equals(row.optString(0))) replies[side].append(row.optString(1));
            }
        }
        return ChatHistory.stale(turns[0],turns[1],users[0],users[1],replies[0].toString(),replies[1].toString());
    }

    private JSONArray readHistory(String key) {
        try { return new JSONArray(prefs.getString(key+"messages","[]")); }
        catch(JSONException invalid) { return new JSONArray(); }
    }

    private void syncSession(String key, String sid, String folder) {
        syncSession(key,sid,folder,null,false);
    }

    private void syncSession(String key,String sid,String folder,OpenCodeBridge.SessionEndpoint endpoint,boolean background) {
        BridgeWork sync=b -> {
            OpenCodeBridge.Snapshot snapshot=b.snapshot(endpoint,sid);
            JSONArray rows=ChatStore.withPrefix(prefs,key,snapshot.rows);
            String encoded=rows.toString();
            JSONObject info=snapshot.info;
            return () -> {
                if(background && (rows.length()==0 || encoded.equals(prefs.getString(key+"messages","[]"))
                        || olderHistory(messages,rows))) return;
                save();
                SharedPreferences.Editor edit = prefs.edit().putString(key + "session", sid)
                        .putBoolean(key + "linked", true).putString("oc:" + sid, key).putString(key + "dir", folder);
                if (info != null) {
                    String serverTitle = info.optString("title", "").trim();
                    if (!prefs.getBoolean(key+"manualTitle",false) && !serverTitle.isEmpty() && !"New session".equals(serverTitle)
                            && !"Session".equals(serverTitle) && !"Alpine Chat".equals(serverTitle)) {
                        edit.putString(key + "ai_title", serverTitle);
                    }
                    JSONObject m = info.optJSONObject("model");
                    if (!background && m != null && !m.optString("id", "").isEmpty()) {
                        String fid = m.optString("providerID", "opencode") + "/" + m.optString("id");
                        edit.putString(key + "model", fid);
                        String var = m.optString("variant", "");
                        if (!var.isEmpty()) edit.putString(key + "variant", var);
                    }
                }
                JSONArray local=key.equals(id)?messages:readHistory(key);
                if (rows.length()>0 && (background || !olderHistory(local,rows))) {
                    ChatStore.write(edit,key,rows,encoded);
                    ChatStore.stash(key,encoded,rows);
                    JSONArray tail=rows.optJSONArray(rows.length()-1);
                    if(tail!=null && "error".equals(tail.optString(0))) edit.putString(key+"result","Failed");
                    else if(tail!=null && "reply".equals(tail.optString(0))
                            && "Interrupted".equals(prefs.getString(key+"result",""))) edit.putString(key+"result","Recovered");
                }
                edit.apply();
                load(key, folder);
                String t = title();
                long updated = prefs.getLong(key + "time", 0);
                for (SessionIndex.Entry e : remoteSessions)
                    if (sid.equals(e.sid)) updated = Math.max(updated, e.time);
                prefs.edit().putLong(key + "time", updated).putString(key + "title", t).apply();
            };
        };
        if(!background) {
            bridge("Syncing terminal history…",sync);
            return;
        }
        // Refresh cached chat without locking the composer or replacing a newer turn.
        int originalPage=page, generation=bootGeneration;
        long started=turnStart;
        new Thread(()->{
            try {
                Runnable apply=sync.run(OpenCodeBridge.get(getApplicationContext()));
                runOnUiThread(()->{
                    if(isDestroyed() || isFinishing() || page!=originalPage || generation!=bootGeneration
                            || runner!=null || importing || started!=turnStart || !key.equals(id)
                            || !sid.equals(session) || !follow || touching || selectionMode!=null
                            || input.hasFocus()) return;
                    apply.run();
                });
            } catch(Exception e) {
                android.util.Log.w("AlpineTerm","Keeping local chat after history refresh failed",e);
            }
        },"chat-history-refresh").start();
    }

    private long bootStart, lastProbe, historyMs;
    private boolean checking, disconnected, watchingNetwork;
    private String network="Checking network";
    private final android.net.ConnectivityManager.NetworkCallback connectivity =
            new android.net.ConnectivityManager.NetworkCallback() {
        @Override public void onCapabilitiesChanged(android.net.Network n,android.net.NetworkCapabilities c) {
            runOnUiThread(ChatActivity.this::refreshNetwork);
        }
        @Override public void onLost(android.net.Network n) { runOnUiThread(ChatActivity.this::refreshNetwork); }
    };

    private void refreshNetwork() {
        if(!visible || isDestroyed()) return;
        android.net.ConnectivityManager cm=getSystemService(android.net.ConnectivityManager.class);
        android.net.NetworkCapabilities caps=cm.getNetworkCapabilities(cm.getActiveNetwork());
        network=caps==null?"Offline":!caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                ?"Limited":caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)?"Wi-Fi":
                caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)?"Mobile":"Online";
        updateUsage();
    }

    private void checkHealth(long now,long quiet) {
        if(quiet<30 || checking || now-lastProbe<30000 || stopping) return;
        lastProbe=now;
        checking=true;
        ChatTurn task=runner;
        long observed=task.lastEvent;
        new Thread(()->{
            boolean ok=OpenCodeBridge.isStoredEndpointHealthy(getApplicationContext());
            runOnUiThread(()->{
                checking=false;
                if(runner==task && task.lastEvent==observed) disconnected=!ok;
            });
        },"chat-watchdog").start();
    }

    private void maintainStorage() {
        Context app=getApplicationContext();
        new Thread(()->{
            ProjectStorage.output(app);
            File files=app.getFilesDir();
            ChatHealth.clean(new File(files,"tmp"),System.currentTimeMillis());
            if(ChatHealth.low(files.getUsableSpace())) runOnUiThread(()->{
                if(!isDestroyed()) toast("Low storage · less than 256 MB free for Alpine");
            });
        },"chat-storage").start();
    }

    private String timing(String key) {
        long value=prefs.getLong(key,-1);
        return value<0?"pending":value+" ms";
    }

    private void health() {
        LinearLayout list=box(true);
        Dialog d=panel(false,"Health & Performance",list);
        TextView service=text(ocInstalling?"Installing":booting?"Starting":!ocInstalled?"Not installed":"Checking local service…",15,accent);
        service.setPadding(dp(10),dp(8),dp(10),dp(12));
        list.addView(service);
        if(ocInstalled && !booting && !ocInstalling) new Thread(()->{
            boolean ok=OpenCodeBridge.isStoredEndpointHealthy(getApplicationContext());
            runOnUiThread(()->{
                if(!isDestroyed() && d.isShowing()) service.setText(ok?"●  Local service reachable":"Local service unreachable");
            });
        },"chat-service-check").start();
        Runtime rt=Runtime.getRuntime();
        long mb=1024*1024, free=getFilesDir().getUsableSpace();
        String stats="Network   "+network+"\nHistory load   "+historyMs+" ms\nService ready   "+timing("serviceMs")
                +"\nModel discovery   "+timing("catalogMs")
                +"\nApp heap   "+(rt.totalMemory()-rt.freeMemory())/mb+" / "+rt.maxMemory()/mb+" MB"
                +"\nAlpine storage   "+free/mb+" MB free"+(ChatHealth.low(free)?" · Low":"");
        long in=prefs.getLong(id+"usedIn",-1), out=prefs.getLong(id+"usedOut",-1);
        stats+="\nEstimated context   "+contextEstimate()+(modelLimit()>0?" / "+modelLimit():"")+" tokens";
        stats+="\nAuto compression   "+(option("compression")?(modelLimit()>0?"At 85% before sending":"Waiting for model limit"):"Off");
        if(in>=0 || out>=0) stats+="\nReported this turn   "+(in>=0?in:"–")+" in · "+(out>=0?out:"–")+" out";
        TextView info=text(stats,14,INK);
        info.setLineSpacing(dp(6),1);
        info.setPadding(dp(10),0,dp(10),dp(16));
        list.addView(info);
        int minutes=prefs.getInt("idleMinutes",0);
        row(list,d,"Idle shutdown · "+(minutes==0?"Off":minutes+" minutes"),
                "Stop the local chat service when unused in the background",()->{
            int[] options={0,15,30,60};
            new AlertDialog.Builder(this).setTitle("Idle shutdown")
                .setItems(new String[]{"Off","15 minutes","30 minutes","60 minutes"},(dialog,i)->{
                    prefs.edit().putInt("idleMinutes",options[i]).apply();
                    SessionService.scheduleIdle(this);
                    health();
                }).show();
        });
        row(list,d,"Refresh diagnostics","Check local service and storage again",this::health);
        d.show();
    }

    private LinearLayout settingsGroup(LinearLayout list,String title) {
        TextView heading=text(title,12,DIM);
        PhoneUi.bold(heading);
        heading.setAccessibilityHeading(true);
        heading.setPadding(dp(6),dp(12),dp(6),dp(6));
        list.addView(heading,-1,-2);
        LinearLayout group=box(true);
        group.setBackground(AlpineUi.shape(this,palette.row,palette.rowBorder,15));
        list.addView(group,-1,-2);
        return group;
    }

    private void settingsRow(LinearLayout list,Dialog d,int iconRes,String title,Runnable action) {
        if(list.getChildCount()>0) {
            View divider=new View(this);
            divider.setBackgroundColor(palette.rowBorder);
            LinearLayout.LayoutParams line=new LinearLayout.LayoutParams(-1,Math.max(1,dp(1)));
            line.setMargins(dp(46),0,dp(12),0);
            list.addView(divider,line);
        }
        LinearLayout r=box(false);
        r.setBaselineAligned(false);
        r.setFocusable(true);
        r.setMinimumHeight(dp(48));
        r.setPadding(dp(14),dp(8),dp(12),dp(8));
        r.setBackground(AlpineUi.ripple(this,AlpineUi.shape(this,0,0,14),14));
        ImageView ic=new ImageView(this);
        ic.setImageResource(iconRes);
        if(iconRes!=R.drawable.peaks) ic.setColorFilter(accent);
        ic.setScaleType(ImageView.ScaleType.FIT_CENTER);
        r.addView(ic,dp(20),dp(20));
        TextView tv=text(title,PhoneUi.phone(this)?14:15,INK);
        tv.setPadding(dp(12),0,dp(8),0);
        r.addView(tv,flex());
        if(iconRes!=R.drawable.ui_refresh) {
            ImageView chev=new ImageView(this);
            chev.setImageResource(R.drawable.ui_chevron);
            chev.setColorFilter(DIM);
            r.addView(chev,dp(15),dp(15));
        }
        r.setOnClickListener(v -> {
            pulse(v);
            d.dismiss();
            action.run();
        });
        list.addView(r, -1, -2);
    }

    private void workspace(int tab){
        if(tab==4){CodeWindow.show(this,dir,"","",palette);return;}
        if(tab==5){McpServersActivity.open(this);return;}
        save();
        startActivityForResult(new Intent(this,WorkspaceActivity.class).putExtra("dir",dir)
            .putExtra("model",model).putExtra("key",id).putExtra("tab",tab),5741);
    }
    private FrameLayout findAction,terminalAction;
    private LinearLayout indexPane;
    private JSONArray touchedMessage;

    private final String[] toolKeys={"search","terminal","thinking","prompts","index","compression"};
    private final String[] toolNames={"Search chat","Terminal","Thinking level","Prompts","Conversation panel on wide screens","Compress context at 85%"};
    private boolean option(String name){return prefs.getBoolean("chatOption."+name,true);}
    private void toolbarOptions(){
        boolean[] checked=new boolean[toolKeys.length];
        for(int i=0;i<checked.length;i++)checked[i]=option(toolKeys[i]);
        new AlertDialog.Builder(this).setTitle("Chat controls")
            .setMultiChoiceItems(toolNames,checked,(d,i,on)->checked[i]=on)
            .setNegativeButton("Cancel",null).setPositiveButton("Apply",(d,i)->{
                SharedPreferences.Editor edit=prefs.edit();
                for(int j=0;j<checked.length;j++)edit.putBoolean("chatOption."+toolKeys[j],checked[j]);
                edit.apply();
                labels();
                indexPane.getParent().requestLayout();
            }).show();
    }

    private JSONArray hitMessage(float x,float y){
        if(scroll==null||drawer!=null||selectionMode!=null)return null;
        Rect bounds=new Rect();
        if(!scroll.getGlobalVisibleRect(bounds)||!bounds.contains((int)x,(int)y))return null;
        for(int i=history.getChildCount()-1;i>=0;i--){
            View row=history.getChildAt(i);
            if(!(row.getTag() instanceof JSONArray)||!row.getGlobalVisibleRect(bounds)
                    ||!bounds.contains((int)x,(int)y))continue;
            JSONArray item=(JSONArray)row.getTag();
            if(Conversation.message(item.optString(0)) && !overScroller(row,(int)x,(int)y))return item;
        }
        return null;
    }
    private boolean overScroller(View view,int x,int y){
        if(!(view instanceof ViewGroup))return false;
        if(view instanceof HorizontalScrollView)return true;
        ViewGroup group=(ViewGroup)view;
        Rect rect=new Rect();
        for(int i=0;i<group.getChildCount();i++){
            View v=group.getChildAt(i);
            if(v.getGlobalVisibleRect(rect)&&rect.contains(x,y)&&overScroller(v,x,y))return true;
        }
        return false;
    }
    private void compose(String text){
        if(dictation!=null)dictation.close();
        input.setText(text);
        input.setSelection(text.length());
        input.requestFocus();
        input.post(()->getSystemService(android.view.inputmethod.InputMethodManager.class)
                .showSoftInput(input,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT));
        draftSave.run();
    }
    private void quoteMessage(JSONArray item){
        String quote=Conversation.quote(item.optString(1));
        if(quote.length()+input.length()>24000){toast("Shorten your draft before quoting.");return;}
        compose(quote+input.getText());
    }
    private int positionOf(JSONArray item){
        for(int i=messages.length()-1;i>=0;i--)if(messages.optJSONArray(i)==item)return i;
        return -1;
    }
    // Final user and reply rows are immutable. Reuse their fingerprints across searches
    // without keeping an old conversation alive after a chat switch.
    private final Map<JSONArray,String> fingerprints=new WeakHashMap<>();
    private String fingerprint(JSONArray item){
        return fingerprints.computeIfAbsent(item,row->Conversation.fingerprint(row.optString(0),row.optString(1)));
    }
    private Set<String> savedKeys(){
        return prefs.getStringSet(id+"bookmarks",Collections.emptySet());
    }
    private String bookmarkKey(JSONArray target){
        int pos=positionOf(target);
        if(pos<0)return null;
        String role=target.optString(0),body=target.optString(1);
        int occurrence=0;
        for(int i=0;i<pos;i++){
            JSONArray earlier=messages.optJSONArray(i);
            if(earlier!=null && role.equals(earlier.optString(0)) && body.equals(earlier.optString(1)))occurrence++;
        }
        return fingerprint(target)+"."+occurrence;
    }
    private void toggleBookmark(JSONArray target){
        String key=bookmarkKey(target);
        if(key==null){toast("This message changed. Select it again.");return;}
        Set<String> saved=new HashSet<>(savedKeys());
        boolean adding=!saved.remove(key);
        if(adding)saved.add(key);
        prefs.edit().putStringSet(id+"bookmarks",saved).apply();
        if(sideIndex!=null && indexPane.getVisibility()==View.VISIBLE)sideIndex.filter();
        toast(adding?"Saved in Search chat → Saved":"Bookmark removed");
    }
    private void messageActions(JSONArray item){
        String text=item.optString(1);
        LinearLayout list=box(true);
        Dialog d=panel(false,"user".equals(item.optString(0))?"Your message":"Reply",list);
        row(list,d,"Reply","Quote in your draft",()->quoteMessage(item));
        boolean saved=savedKeys().contains(bookmarkKey(item));
        row(list,d,saved?"Remove bookmark":"Bookmark message",
                saved?"Keep the message in this chat":"Find it under Saved in this chat",()->toggleBookmark(item));
        if("user".equals(item.optString(0)))
            row(list,d,"Edit and resend","Edit in a new branch, then tap Send",()->branch(item,true));
        row(list,d,"Branch from here","Keep this history and start a separate session",()->branch(item,false));
        row(list,d,"Copy message","Copy the full text",()->copyToClipboard("message",text));
        row(list,d,"Select text","Open selectable text",()->{
            TextView value=AlpineUi.label(this,text,14,AlpineUi.INK);
            value.setTextIsSelectable(true);
            value.setPadding(dp(18),dp(12),dp(18),dp(12));
            ScrollView holder=new ScrollView(this);holder.addView(value);
            new AlertDialog.Builder(this).setView(holder).setPositiveButton("Close",null).show();
        });
        d.show();
    }
    private void branch(JSONArray item,boolean editPrompt){
        if(busy())return;
        int pos=positionOf(item);
        if(pos<0){toast("Conversation changed. Select the message again.");return;}
        String key=UUID.randomUUID().toString();
        JSONArray prefix=new JSONArray();
        for(int i=0;i<pos+(editPrompt?0:1);i++)prefix.put(messages.optJSONArray(i));
        String name="Branch · "+title();
        if(name.length()>80)name=name.substring(0,80);
        SharedPreferences.Editor edit=prefs.edit().putString(key+"dir",dir)
            .putString(key+"model",model).putString(key+"variant",variant).putString(key+"agent",agent)
            .putString(key+"approvals",prefs.getString(id+"approvals","CONFIG"))
            .putString(key+"title",name).putString(key+"ai_title",name).putBoolean(key+"manualTitle",true)
            .putLong(key+"time",System.currentTimeMillis()).putInt(key+"prefix",prefix.length());
        ChatStore.write(edit,key,prefix);
        edit.apply();
        switchChat(key,dir);
        if(editPrompt){
            JSONArray files=item.optJSONArray(2);
            if(files!=null)for(int i=0;i<files.length();i++){
                String path=files.optString(i,"");
                if(!path.isEmpty())attachments.put(path,new File(path).getName());
            }
            refreshChips();
            compose(item.optString(1));
        }
        toast("New branch · Recent text carries over. Check attachments before sending.");
    }

    private void jumpToMessage(JSONArray target){
        int pos=positionOf(target);
        if(pos<0)return;
        follow=false;
        cancelTail();
        if(firstRow>pos){
            prependPage();
            int generation=page;
            scroll.postOnAnimation(()->{if(page==generation&&!touching&&!follow)jumpToMessage(target);});
            return;
        }
        for(int i=0;i<history.getChildCount();i++){
            View row=history.getChildAt(i);
            if(row.getTag()!=target)continue;
            row.post(()->{
                if(row.getParent()!=history)return;
                follow=false;cancelTail();
                scroll.scrollTo(0,Math.max(0,row.getTop()-dp(12)));
                scheduleWindow();updateJump();
                if(android.animation.ValueAnimator.areAnimatorsEnabled()){
                    row.setAlpha(.62f);
                    row.animate().alpha(1f).setDuration(220).start();
                }
            });
            return;
        }
    }
    private ConversationIndex sideIndex;
    private void searchChat(){
        if(indexPane.getVisibility()==View.VISIBLE){
            sideIndex.query.requestFocus();
            getSystemService(android.view.inputmethod.InputMethodManager.class).showSoftInput(sideIndex.query,0);
            return;
        }
        Dialog dialog=new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        ConversationIndex index=new ConversationIndex(dialog);
        dialog.setContentView(index.container);
        Window window=dialog.getWindow();
        window.setBackgroundDrawableResource(android.R.color.transparent);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.show();
        android.util.DisplayMetrics dm=getResources().getDisplayMetrics();
        window.setLayout(Math.min(dp(510),dm.widthPixels-dp(24)),Math.min(dp(610),(int)(dm.heightPixels*.82)));
        index.query.requestFocus();
    }
    private final class ConversationIndex extends BaseAdapter {
        final LinearLayout container=box(true);
        final EditText query=new EditText(ChatActivity.this);
        final TextView count=text("",12,DIM);
        final List<JSONArray> hits=new ArrayList<>();
        final List<String> snippets=new ArrayList<>();
        final List<Boolean> marked=new ArrayList<>();
        final List<TextView> filters=new ArrayList<>();
        final TextView copy=text("Copy",12,accent);
        Conversation.Filter mode=Conversation.Filter.ALL;
        final ListView rows=new ListView(ChatActivity.this);
        final Runnable refresh=this::filter;
        final Dialog dialog;
        ConversationIndex(Dialog owner){
            dialog=owner;
            container.setGravity(Gravity.TOP);
            container.setBackground(AlpineUi.shape(ChatActivity.this,palette.sheet,edge,16));
            container.setPadding(dp(10),dp(8),dp(10),dp(8));
            LinearLayout bar=box(false);
            TextView title=AlpineUi.label(ChatActivity.this,"Conversation",15,INK);
            PhoneUi.bold(title);
            bar.addView(title,flex());
            if(dialog!=null)bar.addView(iconBox(R.drawable.close,DIM,"Close search",40,20,0,0,dialog::dismiss),dp(40),dp(40));
            container.addView(bar,-1,-2);
            query.setHint("Search messages");
            query.setTextColor(INK);query.setHintTextColor(DIM);
            query.setSingleLine();PhoneUi.size(query,14);
            query.setMinHeight(dp(48));
            query.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
            query.setOnEditorActionListener((v,a,e)->{getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(v.getWindowToken(),0);return true;});
            container.addView(query,-1,-2);
            HorizontalScrollView strip=new HorizontalScrollView(ChatActivity.this);
            strip.setHorizontalScrollBarEnabled(false);
            strip.setFillViewport(true);
            LinearLayout choices=box(false);
            for(Conversation.Filter choice:Conversation.Filter.values()){
                TextView chip=text(choice.label,12,INK);
                chip.setGravity(Gravity.CENTER);
                chip.setMinimumHeight(dp(40));
                chip.setPadding(dp(9),0,dp(9),0);
                chip.setOnClickListener(v->{mode=choice;filter();rows.setSelection(0);});
                filters.add(chip);
                choices.addView(chip,new LinearLayout.LayoutParams(-2,-2,1));
            }
            strip.addView(choices,-2,-2);
            container.addView(strip,-1,-2);
            LinearLayout summary=box(false);
            count.setPadding(dp(6),dp(6),dp(4),dp(6));
            summary.addView(count,flex());
            copy.setPadding(dp(8),0,dp(8),0);
            copy.setGravity(Gravity.CENTER);
            copy.setMinimumHeight(dp(40));
            copy.setContentDescription("Copy matching messages as Markdown");
            copy.setOnClickListener(v->copyResults());
            summary.addView(copy,-2,-2);
            container.addView(summary,-1,-2);
            rows.setDividerHeight(0);rows.setAdapter(this);
            rows.setOnItemClickListener((v,r,i,k)->{if(dialog!=null)dialog.dismiss();jumpToMessage(hits.get(i));});
            rows.setOnItemLongClickListener((v,r,i,k)->{if(dialog!=null)dialog.dismiss();messageActions(hits.get(i));return true;});
            container.addView(rows,new LinearLayout.LayoutParams(-1,0,1));
            query.addTextChangedListener(new android.text.TextWatcher(){
                public void beforeTextChanged(CharSequence s,int a,int b,int c){}
                public void onTextChanged(CharSequence s,int a,int b,int c){}
                public void afterTextChanged(android.text.Editable s){query.removeCallbacks(refresh);query.postDelayed(refresh,150);}
            });
            filter();
        }
        void copyResults(){
            query.removeCallbacks(refresh);
            filter();
            if(hits.isEmpty())return;
            StringBuilder out=new StringBuilder();
            for(int i=hits.size()-1;i>=0;i--){
                JSONArray item=hits.get(i);
                if(!Conversation.appendMarkdown(out,item.optString(0),item.optString(1))){
                    toast("Too much to copy. Narrow your search first.");return;
                }
            }
            new AlertDialog.Builder(ChatActivity.this)
                    .setTitle("Copy "+hits.size()+(hits.size()==1?" message?":" messages?"))
                    .setMessage("Copies the full matching messages as Markdown, oldest first. Check for private details before sharing.")
                    .setNegativeButton("Cancel",null)
                    .setPositiveButton("Copy",(d,i)->copyToClipboard("Markdown",out.toString())).show();
        }
        void filter(){
            String q=query.getText().toString().trim();
            for(int i=0;i<filters.size();i++){
                TextView chip=filters.get(i);
                boolean active=i==mode.ordinal();
                chip.setSelected(active);
                chip.setTextColor(active?palette.onAccent:DIM);
                chip.setBackground(AlpineUi.shape(ChatActivity.this,active?accent:Color.TRANSPARENT,0,12));
            }
            hits.clear();snippets.clear();marked.clear();
            Set<String> saved=savedKeys();
            Map<String,Integer> occurrences=new HashMap<>();
            if(messages!=null)for(int i=0;i<messages.length();i++){
                JSONArray item=messages.optJSONArray(i);
                if(item==null||!Conversation.message(item.optString(0)))continue;
                String body=item.optString(1);
                boolean pinned=!saved.isEmpty() && saved.contains(Conversation.bookmark(
                        fingerprint(item),occurrences));
                if(!mode.accepts(body,pinned))continue;
                String preview=Conversation.snippet(body,q);
                if(preview!=null){hits.add(item);snippets.add(preview);marked.add(pinned);}
            }
            Collections.reverse(hits);Collections.reverse(snippets);Collections.reverse(marked);
            copy.setVisibility(hits.isEmpty()?View.GONE:View.VISIBLE);
            String empty=!q.isEmpty()?"No matches":mode==Conversation.Filter.SAVED?
                    "Long-press a message and choose Bookmark message.":mode==Conversation.Filter.ALL?
                    "Your messages will appear here":mode==Conversation.Filter.CODE?"No code blocks yet":"No links yet";
            count.setText(hits.isEmpty()?empty:hits.size()+(hits.size()==1?" message":" messages"));
            notifyDataSetChanged();
        }
        public int getCount(){return hits.size();}
        public Object getItem(int i){return hits.get(i);}
        public long getItemId(int i){return i;}
        public View getView(int i,View recycled,ViewGroup parent){
            TextView line=recycled instanceof TextView?(TextView)recycled:AlpineUi.label(ChatActivity.this,"",13,INK);
            line.setMaxLines(3);line.setEllipsize(TextUtils.TruncateAt.END);
            line.setPadding(dp(8),dp(10),dp(8),dp(10));
            boolean user="user".equals(hits.get(i).optString(0));
            line.setTextColor(user?accent:INK);
            line.setText((marked.get(i)?"★  ":"")+(user?"You":"Assistant")+"\n"+snippets.get(i));
            return line;
        }
    }

    private void settings() {
        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout panel=box(true);
        panel.setGravity(Gravity.TOP);
        panel.setBackground(AlpineUi.shape(this,palette.sheet,palette.rowBorder,22));
        panel.setPadding(dp(12),dp(6),dp(12),dp(12));
        LinearLayout header=box(false);
        header.setBaselineAligned(false);
        TextView title=text("Chat settings",17,INK);
        title.setPadding(dp(6),0,0,0);
        PhoneUi.bold(title);
        title.setAccessibilityHeading(true);
        header.addView(title,flex());
        header.addView(iconBox(R.drawable.close,DIM,"Close settings",44,20,0,0,d::dismiss),dp(44),dp(44));
        panel.addView(header,-1,-2);

        LinearLayout sheet=box(true);
        sheet.setGravity(Gravity.TOP);
        LinearLayout shortcuts=settingsGroup(sheet,"Shortcuts");
        settingsRow(shortcuts,d,R.drawable.ui_search,"Search chat",this::searchChat);
        settingsRow(shortcuts,d,R.drawable.chat_folder,"Workspace",()->workspace(0));
        settingsRow(shortcuts,d,R.drawable.terminal_status,"Return to terminal",this::terminal);
        settingsRow(shortcuts,d,R.drawable.chat_web,"OpenCode Web UI",()->OpenCodeWebActivity.open(this));

        LinearLayout look=settingsGroup(sheet,"Appearance");
        settingsRow(look,d,R.drawable.chat_palette,"Themes",this::themes);
        settingsRow(look,d,R.drawable.pref_layout,"Chat controls",this::toolbarOptions);
        settingsRow(look,d,R.drawable.chat_type,"Text size & spacing",this::appearance);

        LinearLayout system=settingsGroup(sheet,"App & service");
        settingsRow(system,d,R.drawable.peaks,"Alpine settings",()->SettingsActivity.open(this));
        settingsRow(system,d,R.drawable.chat_settings,"OpenCode settings",()->OpenCodePatchActivity.open(this));
        settingsRow(system,d,R.drawable.chat_health,"Health & performance",this::health);
        settingsRow(system,d,R.drawable.ui_refresh,"Reload models & service",this::bootOpenCode);

        ScrollView scrollArea=new ScrollView(this);
        scrollArea.addView(sheet,-1,-2);
        panel.addView(scrollArea,new LinearLayout.LayoutParams(-1,-2,1));
        d.setContentView(panel);
        reveal(panel);
        Window w=d.getWindow();
        w.setBackgroundDrawableResource(android.R.color.transparent);
        w.setDimAmount(.52f);
        w.setGravity(Gravity.CENTER);
        d.show();
        int available=getWindow().getDecorView().getWidth();
        if(available<=0)available=getResources().getDisplayMetrics().widthPixels;
        w.setLayout(Math.min(dp(384),available-dp(24)),WindowManager.LayoutParams.WRAP_CONTENT);
    }

    private TextView approvalChip;
    private LinearLayout approvalCard;

    private Approvals approvalMode(){
        return Approvals.read(prefs.getString(id+"approvals","CONFIG"));
    }

    private final class PhoneStrip extends HorizontalScrollView {
        private final TextView[] chips;
        private final android.graphics.drawable.Drawable[] glyphs;
        private final int[] widths;
        PhoneStrip(TextView... chips){
            super(ChatActivity.this);
            this.chips=chips;
            glyphs=new android.graphics.drawable.Drawable[chips.length];
            widths=new int[chips.length];
        }
        @Override protected void onMeasure(int widthSpec,int heightSpec){
            int available=MeasureSpec.getSize(widthSpec);
            for(int i=0;i<chips.length;i++){
                TextView chip=chips[i];
                widths[i]=chip.getVisibility()==GONE?-1:
                        (int)Math.ceil(android.text.Layout.getDesiredWidth(chip.getText(),chip.getPaint()));
            }
            PhoneType.Strip style=PhoneType.Strip.fit(available,widths,getResources().getDisplayMetrics().density);
            int pad=dp(style.padding);
            boolean first=true;
            for(int i=0;i<chips.length;i++){
                if(widths[i]<0)continue;
                TextView chip=chips[i];
                android.graphics.drawable.Drawable current=chip.getCompoundDrawablesRelative()[0];
                if(current!=null)glyphs[i]=current;
                android.graphics.drawable.Drawable wanted=style.icon(i)?glyphs[i]:null;
                if(current!=wanted)chip.setCompoundDrawablesRelative(wanted,null,null,null);
                int gap=wanted==null?0:dp(style.gap);
                if(chip.getCompoundDrawablePadding()!=gap)chip.setCompoundDrawablePadding(gap);
                if(chip.getPaddingLeft()!=pad)chip.setPadding(pad,0,pad,0);
                LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)chip.getLayoutParams();
                int margin=first?0:dp(style.margin);
                if(lp.leftMargin!=margin){lp.leftMargin=margin;chip.requestLayout();}
                first=false;
            }
            super.onMeasure(widthSpec,heightSpec);
        }
    }

    private void styleChip(TextView view,ChatTheme.Chip kind,int iconId){
        if(view.getTag()==kind)return;
        view.setTag(kind);
        int tint=kind.ink(light);
        android.graphics.drawable.Drawable glyph=getDrawable(iconId).mutate();
        glyph.setTint(tint);
        int size=dp(PhoneUi.phone(this)?13:15);
        glyph.setBounds(0,0,size,size);
        view.setCompoundDrawablesRelative(glyph,null,null,null);
        view.setCompoundDrawablePadding(dp(4));
        view.setTextColor(tint);
        view.setMinimumHeight(dp(PhoneUi.phone(this)?36:34));
        view.setBackground(AlpineUi.ripple(this,AlpineUi.shape(this,
                kind.fill(light),kind.outline(light),13),13));
    }

    private ChatTheme.Chip approvalColor(Approvals value){
        return value==Approvals.ALLOW?ChatTheme.Chip.ALLOW:
                value==Approvals.ASK?ChatTheme.Chip.ASK:ChatTheme.Chip.RULES;
    }
    private int approvalIcon(Approvals value){
        return value==Approvals.ASK?R.drawable.approval_hand:
                value==Approvals.ALLOW?R.drawable.approval_warning:R.drawable.chat_settings;
    }
    private void approvalLabel(){
        Approvals current=approvalMode();
        approvalChip.setText(current==Approvals.CONFIG?"Approvals":current.title);
        approvalChip.setContentDescription("Approvals, "+current.title);
        styleChip(approvalChip,approvalColor(current),approvalIcon(current));
    }

    private void approvals(){
        if(busy())return;
        LinearLayout list=box(true);
        Dialog dialog=panel(false,"Approvals",list,false,true);
        Approvals current=approvalMode();
        for(Approvals choice:Approvals.values()){
            boolean selected=current==choice;
            int tint=approvalColor(choice).ink(light);
            LinearLayout option=box(false);
            option.setGravity(Gravity.CENTER_VERTICAL);
            option.setPadding(dp(12),dp(11),dp(12),dp(11));
            option.setFocusable(true);
            option.setSelected(selected);
            option.setBackground(AlpineUi.ripple(this,AlpineUi.shape(this,
                selected?ChatTheme.mix(palette.row,tint,.10f):palette.row,
                selected?tint:palette.rowBorder,14),14));
            ImageView icon=new ImageView(this);
            icon.setImageResource(approvalIcon(choice));
            icon.setColorFilter(tint);
            option.addView(icon,dp(22),dp(22));
            LinearLayout copy=box(true);
            copy.setPadding(dp(12),0,dp(6),0);
            TextView title=text(choice.title,14,INK);
            PhoneUi.bold(title);
            copy.addView(title);
            TextView note=text(choice.detail,12,DIM);
            note.setPadding(0,dp(3),0,0);
            copy.addView(note);
            option.addView(copy,flex());
            if(selected)option.addView(text("✓",18,tint));
            Runnable apply=()->{
                if(busy())return;
                prefs.edit().putString(id+"approvals",choice.name())
                        .putString("defaultApprovals",choice.name()).apply();
                approvalLabel();
                dialog.dismiss();
            };
            option.setOnClickListener(v->{
                if(choice==Approvals.ALLOW && !selected){
                    new AlertDialog.Builder(this).setTitle("Allow all tools?")
                        .setMessage("OpenCode can run commands, change files and access the web without asking in this chat and new chats.")
                        .setNegativeButton("Cancel",null).setPositiveButton("Allow all",(d,i)->apply.run()).show();
                }else apply.run();
            });
            LinearLayout.LayoutParams bounds=new LinearLayout.LayoutParams(-1,-2);
            bounds.bottomMargin=dp(8);
            list.addView(option,bounds);
        }
        list.addView(text("Applies from the next message in this chat and to new chats. Requests appear above the message box.",12,DIM));
        dialog.show();
    }

    private void showApproval(){
        approvalCard.removeAllViews();
        ChatTurn task=runner;
        if(task==null || task.permissions.isEmpty()){
            approvalCard.setVisibility(View.GONE);
            return;
        }
        JSONObject request=task.permissions.values().iterator().next();
        boolean pending=task.replying.contains(request.optString("id"));
        approvalCard.setVisibility(View.VISIBLE);
        String count=task.permissions.size()>1?" ("+task.permissions.size()+" pending)":"";
        TextView title=text("Allow "+request.optString("action","tool")+ "?" +count,14,INK);
        PhoneUi.bold(title);
        approvalCard.addView(title);
        JSONArray resources=request.optJSONArray("resources");
        StringBuilder detail=new StringBuilder();
        if(resources!=null)for(int i=0;i<resources.length();i++){
            if(i>0)detail.append('\n');
            detail.append(resources.optString(i));
        }
        if(detail.length()==0)detail.append(request.optString("message",""));
        ScrollView scrollDetail=new ScrollView(this);
        TextView content=text(detail.toString(),12,DIM);
        content.setTypeface(getResources().getFont(R.font.terminal_mono));
        content.setTextIsSelectable(true);
        scrollDetail.addView(content);
        approvalCard.addView(scrollDetail,-1,dp(52));
        LinearLayout buttons=box(false);
        for(boolean allow:new boolean[]{false,true}){
            String label=allow?"Allow once":"Reject";
            TextView action=button(label,label,allow?accent:INK,()->{
                task.respond(request,allow);
                showApproval();
            });
            action.setEnabled(!pending);
            action.setGravity(Gravity.CENTER);
            action.setMinHeight(dp(44));
            buttons.addView(action,flex());
        }
        approvalCard.addView(buttons,-1,-2);
    }

    private void chooseVariant() {
        if (busy()) return;
        List<String> vars = availableVariants();
        if (vars.isEmpty()) return;
        LinearLayout list = box(true);
        Dialog d = panel(false, "Reasoning", list);
        int tint=ChatTheme.Chip.REASON.ink(light);
        List<String> levels=new ArrayList<>();
        levels.add("");
        levels.addAll(vars);
        for(String v:levels){
            boolean selected=v.equals(variant);
            String title=v.isEmpty()?"Auto":Character.toUpperCase(v.charAt(0))+v.substring(1);
            String hint;
            switch(v.toLowerCase(Locale.ROOT)){
                case "": hint="Let the model choose.";break;
                case "low": hint="Quick answers for simpler questions.";break;
                case "medium": hint="Balance speed and depth.";break;
                case "high": hint="Spend more time on complex tasks.";break;
                default: hint="Use this model’s "+v+" setting.";
            }
            row(list,d,title,hint,()->{variant=v;save();labels();},
                    selected?ChatTheme.mix(palette.row,tint,.09f):palette.row,selected?tint:palette.rowBorder);
            LinearLayout option=(LinearLayout)list.getChildAt(list.getChildCount()-1);
            option.setSelected(selected);
            TextView label=(TextView)option.getChildAt(0);
            label.setTextColor(tint);
            label.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.chip_reason,0,0,0);
            label.setCompoundDrawablePadding(dp(8));
            label.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(tint));
            if(selected)label.setText("✓  "+title);
        }
        d.show();
    }

    /** Mode / Model choosing bottom sheet modeled after reference screenshot: handle, refresh, All|Vision toggle, glowing Active card. */
    private void chooseModel() {
        if (busy()) return;
        if (catalogModels == null || catalogModels.length() == 0) {
            if (modelsLoading || modelRetryPending || booting) {
                if(modelRetryPending) requestModels();
                openPickerWhenReady=true;
                toast("Loading models…");
                return;
            }
            if(ocReady) {
                new AlertDialog.Builder(this).setTitle("Models unavailable")
                    .setMessage("Retry the model list or enter a provider and model manually.")
                    .setPositiveButton("Retry",(dialog,which)->{
                        modelRetries=0;
                        openPickerWhenReady=true;
                        requestModels();
                    })
                    .setNeutralButton("Custom model",(dialog,which)->chooseCustomModel())
                    .setNegativeButton("Cancel",null).show();
                return;
            }
            if (ocInstalled && !ocReady) {
                openPickerWhenReady=true;
                userStoppedOpenCode=false;
                toast("Starting OpenCode to fetch models…");
                bootOpenCode();
                return;
            }
            chooseCustomModel();
            return;
        }

        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout sheet = box(true);
        sheet.setGravity(Gravity.TOP);
        GradientDrawable sheetBg = new GradientDrawable();
        sheetBg.setColor(palette.sheet);
        sheetBg.setCornerRadii(new float[]{dp(22), dp(22), dp(22), dp(22), 0, 0, 0, 0});
        sheetBg.setStroke(Math.max(1, dp(1)), edge);
        sheet.setBackground(sheetBg);
        sheet.setPadding(dp(16), dp(10), dp(16), dp(14));

        // Top drag handle pill
        View handle = new View(this);
        handle.setBackground(AlpineUi.shape(this, edge, 0, 3));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(40), dp(4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = dp(12);
        sheet.addView(handle, hlp);

        // Header: logo + Select model / subtitle + Refresh
        LinearLayout hdr = box(false);
        ImageView badge = new ImageView(this);
        badge.setImageResource(R.drawable.peaks);
        badge.setPadding(dp(6), dp(6), dp(6), dp(6));
        badge.setBackground(AlpineUi.shape(this, palette.row, palette.rowBorder, 18));
        hdr.addView(badge, dp(36), dp(36));

        LinearLayout hdrTxt = box(true);
        hdrTxt.setPadding(dp(10), 0, dp(8), 0);
        TextView hdrTitle = text("Select model", 18, INK);
        PhoneUi.bold(hdrTitle);
        hdrTxt.addView(hdrTitle);
        TextView hdrSub = text("OpenCode · " + catalogModels.length() + " models", 12, AlpineUi.CYAN);
        hdrTxt.addView(hdrSub);
        hdr.addView(hdrTxt, flex());

        ImageView refreshBtn = new ImageView(this);
        refreshBtn.setImageResource(R.drawable.ui_refresh);
        refreshBtn.setColorFilter(accent);
        refreshBtn.setPadding(dp(8), dp(8), dp(8), dp(8));
        refreshBtn.setBackground(AlpineUi.ripple(this, AlpineUi.shape(this, Color.TRANSPARENT, 0, 18), 18));
        refreshBtn.setContentDescription("Reload models");
        hdr.addView(refreshBtn, dp(36), dp(36));
        sheet.addView(hdr, -1, -2);

        // Filter row + segmented pill (All | Vision) matching screenshot header card
        LinearLayout filterRow = box(false);
        filterRow.setPadding(0, dp(14), 0, dp(10));
        LinearLayout filterTxt = box(true);
        TextView fTitle = text("Model catalog", 14, INK);
        PhoneUi.bold(fTitle);
        filterTxt.addView(fTitle);
        filterTxt.addView(text("Filter all or image-capable models", 12, DIM));
        filterRow.addView(filterTxt, flex());

        LinearLayout seg = box(false);
        seg.setBackground(AlpineUi.shape(this, palette.row, palette.rowBorder, 12));
        seg.setPadding(dp(3), dp(3), dp(3), dp(3));
        TextView segAll = text("All", 12, INK);
        PhoneUi.bold(segAll);
        segAll.setPadding(dp(12), dp(6), dp(12), dp(6));
        TextView segVis = text("Vision", 12, INK);
        PhoneUi.bold(segVis);
        segVis.setPadding(dp(12), dp(6), dp(12), dp(6));
        seg.addView(segAll);
        seg.addView(segVis);
        filterRow.addView(seg, -2, -2);
        sheet.addView(filterRow, -1, -2);

        // Section eyebrow row
        LinearLayout secRow = box(false);
        secRow.setPadding(dp(2), dp(4), dp(2), dp(8));
        TextView secLeft = text("●  OPENCODE MODELS", 11, AlpineUi.ICE);
        PhoneUi.bold(secLeft);
        secRow.addView(secLeft, flex());
        TextView secCount = text("", 11, DIM);
        secRow.addView(secCount);
        sheet.addView(secRow, -1, -2);

        ScrollView sc = new ScrollView(this);
        LinearLayout cards = box(true);
        sc.addView(cards);
        sheet.addView(sc, new LinearLayout.LayoutParams(-1, 0, 1));

        String effectiveActive = !model.isEmpty() ? model : defaultModelId;
        Runnable populate = () -> {
            segAll.setBackground(visionOnlyFilter ? null : AlpineUi.shape(this, accent, 0, 9));
            segAll.setTextColor(visionOnlyFilter ? DIM : palette.onAccent);
            segVis.setBackground(visionOnlyFilter ? AlpineUi.shape(this, accent, 0, 9) : null);
            segVis.setTextColor(visionOnlyFilter ? palette.onAccent : DIM);

            cards.removeAllViews();
            int shown = 0;
            for (int i = 0; i < catalogModels.length(); i++) {
                JSONObject m = catalogModels.optJSONObject(i);
                if (m == null) continue;
                boolean hasImg = m.optBoolean("image", false);
                if (visionOnlyFilter && !hasImg) continue;
                shown++;

                String fullId = m.optString("fullId");
                String name = m.optString("name", fullId);
                boolean isActive = fullId.equals(effectiveActive);

                JSONArray vars = m.optJSONArray("variants");
                String subLine;
                if (vars != null && vars.length() > 0) {
                    StringBuilder vsb = new StringBuilder("Thinking levels: ");
                    for (int k = 0; k < vars.length(); k++) {
                        if (k > 0) vsb.append(" · ");
                        String v = vars.optString(k, "");
                        if (!v.isEmpty()) vsb.append(Character.toUpperCase(v.charAt(0))).append(v.substring(1));
                    }
                    subLine = vsb.toString();
                } else {
                    subLine = hasImg ? "Image & text model · No reasoning levels" : "Fast text & tools · Standard";
                }

                LinearLayout card = box(false);
                card.setPadding(dp(14), dp(12), dp(14), dp(12));
                GradientDrawable fill=AlpineUi.shape(this, isActive ? palette.selectedRow : palette.row,
                        isActive ? accent : palette.rowBorder,14);
                if(isActive) fill.setStroke(dp(1.6f),accent);
                card.setBackground(AlpineUi.ripple(this,fill,14));

                LinearLayout cardTxt = box(true);
                TextView cTitle = text(name, 15, INK);
                PhoneUi.bold(cTitle);
                cardTxt.addView(cTitle);
                TextView cSub = text(subLine, 12, DIM);
                cSub.setPadding(0, dp(3), 0, 0);
                cardTxt.addView(cSub);
                card.addView(cardTxt, flex());

                if (isActive) {
                    TextView pill = text("✓ Active", 11, accent);
                    PhoneUi.bold(pill);
                    pill.setPadding(dp(10), dp(4), dp(10), dp(4));
                    pill.setBackground(AlpineUi.shape(this, palette.sheet, accent, 10));
                    card.addView(pill);
                }

                card.setOnClickListener(v -> {
                    model = fullId;
                    variant = "";
                    save();
                    labels();
                    JailbreakManager.get(getApplicationContext()).syncModelFromUiAsync(fullId);
                    d.dismiss();
                });
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
                clp.bottomMargin = dp(8);
                cards.addView(card, clp);
            }
            secCount.setText(shown + (shown == 1 ? " model" : " models"));

            // Bottom subtle Custom option
            TextView custom = text("Custom provider/model…", 12, AlpineUi.ICE);
            custom.setGravity(Gravity.CENTER);
            custom.setPadding(dp(12), dp(10), dp(12), dp(10));
            custom.setBackground(AlpineUi.ripple(this, AlpineUi.shape(this, palette.row, palette.rowBorder, 12), 12));
            custom.setOnClickListener(v -> { d.dismiss(); chooseCustomModel(); });
            cards.addView(custom, -1, -2);
        };

        segAll.setOnClickListener(v -> { visionOnlyFilter = false; populate.run(); });
        segVis.setOnClickListener(v -> { visionOnlyFilter = true; populate.run(); });
        refreshBtn.setOnClickListener(v -> {
            d.dismiss();
            modelRetries=0;
            openPickerWhenReady=true;
            if(ocReady) requestModels(); else { userStoppedOpenCode=false; bootOpenCode(); }
            toast("Refreshing OpenCode models…");
        });
        populate.run();

        d.setContentView(sheet);
        Window w = d.getWindow();
        w.setBackgroundDrawableResource(android.R.color.transparent);
        w.setGravity(Gravity.BOTTOM);
        w.setDimAmount(.22f);
        int maxH = Math.round(getWindow().getDecorView().getHeight() * 0.72f);
        w.setLayout(Math.min(dp(580), getWindow().getDecorView().getWidth()), maxH);
        d.show();
        animateSheetIn(sheet, false);
    }

    private void chooseCustomModel() {
        EditText field = new EditText(this);
        field.setSingleLine();
        field.setHint("provider/model");
        field.setText(model);
        new AlertDialog.Builder(this).setTitle("OpenCode model").setView(field)
                .setNeutralButton("Default", (d, i) -> {
                    model = "";
                    variant = "";
                    save();
                    labels();
                    JailbreakManager.get(getApplicationContext()).syncModelFromUiAsync(defaultModelId);
                })
                .setNegativeButton("Cancel", null).setPositiveButton("Use model", (d, i) -> {
                    String value = field.getText().toString().trim();
                    if (!value.matches("[^\\s/]+/\\S+")) { toast("Use provider/model from opencode models"); return; }
                    model = value;
                    variant = "";
                    save();
                    labels();
                    JailbreakManager.get(getApplicationContext()).syncModelFromUiAsync(value);
                }).show();
    }

    private Dialog panel(boolean side, String title, LinearLayout list) {
        return panel(side, title, list, false);
    }

    private Dialog panel(boolean side, String title, LinearLayout list, boolean centered) {
        return panel(side,title,list,centered,false);
    }

    private Dialog panel(boolean side, String title, LinearLayout list, boolean centered, boolean attachment) {
        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout pane = box(true);
        pane.setGravity(Gravity.TOP);
        pane.setBackground(AlpineUi.shape(this, attachment ? palette.sheet : SURFACE, edge, 18));
        pane.setPadding(dp(14), dp(20), dp(14), dp(14));
        TextView h = text(title, 20, INK);
        PhoneUi.bold(h);
        if (centered) {
            h.setMaxLines(2);
            h.setEllipsize(TextUtils.TruncateAt.END);
        }
        h.setPadding(dp(6), 0, 0, dp(14));
        pane.addView(h);
        ScrollView sc = new ScrollView(this);
        sc.addView(list);
        pane.addView(sc, new LinearLayout.LayoutParams(-1, side ? 0 : -2, side ? 1 : 0));
        if (side) pane.addView(button("⚙    Settings", "Settings", INK, () -> { d.dismiss(); settings(); }), -1, -2);
        d.setContentView(pane);
        Window w = d.getWindow();
        w.setBackgroundDrawableResource(android.R.color.transparent);
        if (attachment) w.setDimAmount(.22f);
        if (centered) {
            w.setGravity(Gravity.CENTER);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
            View host = getWindow().getDecorView();
            Runnable fit = () -> {
                int width = Math.min(dp(420), Math.max(1, host.getWidth() - dp(32)));
                if (w.getAttributes().width != width) w.setLayout(width, -2);
            };
            fit.run();
            View.OnLayoutChangeListener resize = (v, l, t, r, b, ol, ot, or, ob) -> fit.run();
            d.setOnShowListener(dialog -> {
                host.addOnLayoutChangeListener(resize);
                animateSheetIn(pane,false);
            });
            d.setOnDismissListener(dialog -> host.removeOnLayoutChangeListener(resize));
            return d;
        }
        w.setGravity(side ? Gravity.START : Gravity.BOTTOM);
        w.setLayout(Math.min(dp(side ? 380 : 600), getWindow().getDecorView().getWidth() - (side ? dp(40) : 0)), side ? -1 : -2);
        if(side) {
            WindowManager.LayoutParams params=w.getAttributes();
            params.x=dp(10);
            w.setAttributes(params);
            pane.setElevation(dp(6));
        }
        d.setOnShowListener(dlg -> animateSheetIn(pane, side));
        return d;
    }

    private void row(LinearLayout list, Dialog dialog, String title, String detail, Runnable fn) {
        row(list,dialog,title,detail,fn,PANEL,edge);
    }

    private void row(LinearLayout list, Dialog dialog, String title, String detail, Runnable fn, int fill, int stroke) {
        LinearLayout l = box(true);
        l.setBackground(AlpineUi.ripple(this, AlpineUi.shape(this, fill, stroke, 14), 14));
        l.setPadding(dp(14), dp(11), dp(14), dp(11));
        TextView t = text(title, 15, INK);
        PhoneUi.bold(t);
        t.setSingleLine();
        t.setEllipsize(TextUtils.TruncateAt.END);
        l.addView(t);
        l.addView(text(detail, 12, DIM));
        l.setFocusable(true);
        l.setOnClickListener(v -> { dialog.dismiss(); fn.run(); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(7);
        list.addView(l, lp);
    }

    private final List<SessionIndex.Entry> remoteSessions = new ArrayList<>();
    private final Set<String> deleting = new HashSet<>();
    private SessionDrawer drawer;
    private int sessionRequest;

    private static long sessionMillis(Object value) {
        if(value==null || value==JSONObject.NULL) return 0;
        String s=value.toString();
        try {
            long stamp=Long.parseLong(s);
            return stamp>0 && stamp<10000000000L ? stamp*1000L : stamp;
        } catch(NumberFormatException ignored) {
            try { return java.time.Instant.parse(s).toEpochMilli(); }
            catch(java.time.DateTimeException invalid) { return 0; }
        }
    }

    private void receiveSessions(JSONArray rows) {
        if(rows==null) return;
        remoteSessions.clear();
        for(int i=0;i<rows.length();i++) {
            JSONObject row=rows.optJSONObject(i);
            if(row==null) continue;
            String sid=row.optString("id","");
            if(!sid.startsWith("ses_") || deleting.contains(sid)) continue;
            JSONObject time=row.optJSONObject("time");
            long stamp=0;
            for(String field:new String[]{"updated","updatedAt","timeUpdated","created","createdAt","timeCreated"}) {
                if(time!=null) stamp=sessionMillis(time.opt(field));
                if(stamp<=0) stamp=sessionMillis(row.opt(field));
                if(stamp>0) break;
            }
            String title=row.optString("title","Session");
            if("Alpine Chat".equals(title)) title="New chat";
            remoteSessions.add(new SessionIndex.Entry("",sid,title,row.optString("directory","/root"),stamp,false,false));
        }
        if(drawer!=null) drawer.refresh();
    }

    private void sessions() {
        if(drawer!=null) return;
        draftSave.run();
        drawer=new SessionDrawer();
        drawer.show();
        if(!ocInstalled) return;
        int request=++sessionRequest;
        new Thread(()->{
            try {
                JSONArray rows=OpenCodeBridge.get(getApplicationContext()).sessions(true);
                runOnUiThread(()->{
                    if(!isDestroyed() && request==sessionRequest) receiveSessions(rows);
                });
            } catch(Exception ignored) {
                runOnUiThread(()->{
                    if(!isDestroyed() && drawer!=null && request==sessionRequest)
                        drawer.empty.setText("No saved chats. OpenCode history unavailable.");
                });
            }
        },"chat-session-list").start();
    }

    private final class SessionDrawer extends BaseAdapter {
        final ViewGroup container=(ViewGroup)findViewById(android.R.id.content);
        final LinearLayout pane=box(true), searchBar=box(false);
        final FrameLayout backdrop=new FrameLayout(ChatActivity.this) {
            @Override protected void onMeasure(int widthSpec,int heightSpec) {
                // Reserve the outside tap area on every pass, including split-screen resize.
                int available=MeasureSpec.getSize(widthSpec);
                pane.getLayoutParams().width=DrawerSize.width(available,dp(660));
                super.onMeasure(widthSpec,heightSpec);
            }
        };
        final ListView list=new ListView(ChatActivity.this);
        final TextView empty=text("No sessions yet",14,DIM);
        final EditText search=new EditText(ChatActivity.this);
        final List<Object> rows=new ArrayList<>();
        boolean pinsOnly, dismissed;
        long now;

        void dismiss() {
            if (dismissed) return;
            dismissed = true;
            android.view.inputmethod.InputMethodManager ime=getSystemService(android.view.inputmethod.InputMethodManager.class);
            if (ime != null) ime.hideSoftInputFromWindow(pane.getWindowToken(), 0);
            if (container != null) {
                container.removeView(backdrop);
            }
            if (drawer == this) drawer = null;
        }

        private void toggleSearch() {
            boolean open=searchBar.getVisibility()!=View.VISIBLE;
            animateExpand(pane);
            android.view.inputmethod.InputMethodManager ime=getSystemService(android.view.inputmethod.InputMethodManager.class);
            if(open) {
                searchBar.setVisibility(View.VISIBLE);
                search.requestFocus();
                search.post(()->{
                    if(search.isShown()) ime.showSoftInput(search,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
                });
            } else {
                ime.hideSoftInputFromWindow(search.getWindowToken(),0);
                pane.requestFocus();
                searchBar.setVisibility(View.GONE);
                search.setText("");
            }
        }

        void show() {
            if (container == null) {
                if (drawer == this) drawer = null;
                return;
            }
            pane.setGravity(Gravity.TOP);
            pane.setPadding(dp(12),dp(8),dp(12),dp(8));
            pane.setBackground(new ChatScene(palette,false));
            pane.setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View view,Outline outline) {
                    int radius=dp(16);
                    outline.setRoundRect(-radius,0,view.getWidth(),view.getHeight()+radius,radius);
                }
            });
            pane.setClipToOutline(true);
            pane.setFocusableInTouchMode(true);
            pane.setClickable(true);
            pane.setOnApplyWindowInsetsListener((v, insets) -> {
                int left = 0, top = 0, bottom = 0;
                if (android.os.Build.VERSION.SDK_INT >= 30) {
                    android.graphics.Insets visible = insets.getInsets(WindowInsets.Type.systemBars()
                            | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                    left = visible.left;
                    top = visible.top;
                    bottom = visible.bottom;
                } else {
                    top = insets.getSystemWindowInsetTop();
                    bottom = insets.getSystemWindowInsetBottom();
                }
                v.setPadding(dp(12) + left, dp(8) + top, dp(12), dp(8) + bottom);
                return insets;
            });
            LinearLayout header=box(false);
            TextView title=text("Sessions",PhoneUi.phone(ChatActivity.this)?16:19,INK);
            PhoneUi.bold(title);
            title.setPadding(dp(8),0,0,0);
            title.setSingleLine();
            title.setEllipsize(TextUtils.TruncateAt.END);
            header.addView(title,flex());
            header.addView(iconBox(R.drawable.ui_power,AlpineUi.ERR,"Stop OpenCode",44,21,0,0,()->{
                userStoppedOpenCode = true;
                bootGeneration++;
                statusPill.removeCallbacks(retryModels);
                modelRetryPending=false;
                openPickerWhenReady=false;
                modelsLoading=false;
                booting=false;
                if (runner != null) {
                    runner.stop();
                    runner = null;
                }
                dismiss();
                ocReady = false;
                statusPill.removeCallbacks(retryBoot);
                statusPill.setText("  Stopping…");
                statusPill.setTextColor(DIM);
                labels();
                OpenCodeBridge.stopServiceAsync(ChatActivity.this, () -> runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    ocReady = false;
                    statusPill.setText("  Stopped");
                    statusPill.setTextColor(DIM);
                    toast("OpenCode stopped");
                    labels();
                }));
            }),dp(44),dp(44));
            header.addView(iconBox(R.drawable.session_new,INK,"New chat",44,22,0,0,()->{
                if(busy()) return;
                dismiss();
                switchChat("",dir);
            }),dp(44),dp(44));
            header.addView(iconBox(R.drawable.ui_search,INK,"Search sessions",44,21,0,0,this::toggleSearch),dp(44),dp(44));
            pane.addView(header,-1,-2);

            searchBar.setBackground(AlpineUi.shape(ChatActivity.this,PANEL,edge,14));
            searchBar.setPadding(dp(12),0,0,0);
            ImageView lens=new ImageView(ChatActivity.this);
            lens.setImageResource(R.drawable.ui_search);
            lens.setColorFilter(DIM);
            searchBar.addView(lens,dp(18),dp(18));
            search.setBackground(null);
            search.setSingleLine();
            search.setHint("Search chats");
            search.setHintTextColor(DIM);
            search.setTextColor(INK);
            PhoneUi.regular(search);
            PhoneUi.size(search,14);
            search.setPadding(dp(9),dp(6),dp(4),dp(6));
            search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
            searchBar.addView(search,new LinearLayout.LayoutParams(0,dp(44),1));
            searchBar.addView(iconBox(R.drawable.close,DIM,"Close search",44,19,0,0,this::toggleSearch),dp(44),dp(44));
            searchBar.setVisibility(View.GONE);
            pane.addView(searchBar,-1,-2);
            search.addTextChangedListener(new android.text.TextWatcher(){
                public void beforeTextChanged(CharSequence s,int a,int b,int c){}
                public void onTextChanged(CharSequence s,int a,int b,int c){}
                public void afterTextChanged(android.text.Editable e){refresh(); list.setSelection(0);}
            });

            FrameLayout content=new FrameLayout(ChatActivity.this);
            list.setDivider(null);
            list.setSelector(new android.graphics.drawable.ColorDrawable((accent&0xffffff)|0x33000000));
            list.setAdapter(this);
            list.setVerticalScrollBarEnabled(false);
            empty.setGravity(Gravity.CENTER);
            content.addView(list,-1,-1);
            content.addView(empty,-1,-1);
            list.setEmptyView(empty);
            pane.addView(content,new LinearLayout.LayoutParams(-1,0,1));
            list.setOnItemClickListener((parent,v,index,rowId)->{
                if(!isEnabled(index)) return;
                SessionIndex.Entry e=(SessionIndex.Entry)getItem(index);
                if(busy()) return;
                dismiss();
                if(!e.local) syncSession(e.key,e.sid,e.folder);
                else {
                    switchChat(e.key,e.folder);
                    if(linked() && ocReady) syncSession(id,session,dir,null,true);
                }
            });
            list.setOnItemLongClickListener((parent,v,index,rowId)->{
                Object item=getItem(index);
                if(!(item instanceof SessionIndex.Entry)) return true;
                SessionIndex.Entry e=(SessionIndex.Entry)item;
                showSessionActions(this::dismiss,e.key,e.sid,e.title,this::refresh);
                return true;
            });
            pane.addView(AlpineUi.hairline(ChatActivity.this,0));
            LinearLayout footer=box(false);
            footer.addView(iconBox(R.drawable.chat_settings,DIM,"Settings",44,20,0,0,()->{
                dismiss(); settings();
            }),dp(44),dp(44));
            footer.addView(iconBox(R.drawable.chat_palette,DIM,"Themes",44,21,0,0,()->{
                dismiss(); themes();
            }),dp(44),dp(44));
            int shortcut=getSharedPreferences("workspace",0).getInt("shortcut",0);
            int[] icons={R.drawable.chat_folder,R.drawable.chat_doc,R.drawable.chat_range,R.drawable.phone_prompts,R.drawable.chat_settings,R.drawable.store};
            footer.addView(iconBox(icons[shortcut],accent,"Workspace shortcut",44,21,0,0,()->{
                dismiss(); workspace(shortcut);
            }),dp(44),dp(44));
            footer.addView(new Space(ChatActivity.this),new LinearLayout.LayoutParams(0,0,1));
            pane.addView(footer,-1,dp(52));
            pane.setElevation(dp(8));
            backdrop.setElevation(dp(16));
            backdrop.setClickable(true);
            backdrop.setBackgroundColor(0x59000000);
            backdrop.setOnClickListener(v -> dismiss());
            backdrop.addView(pane, new FrameLayout.LayoutParams(0, -1, Gravity.LEFT));
            container.addView(backdrop, new FrameLayout.LayoutParams(-1, -1));
            backdrop.requestApplyInsets();
            pane.requestFocus();
            refresh();
            animateSheetIn(pane,true);
        }
        void refresh() {
            rows.clear();
            now=System.currentTimeMillis();
            java.time.ZoneId zone=java.time.ZoneId.systemDefault();
            String last="";
            String query=search.getText().toString();
            for(SessionIndex.Entry e:SessionIndex.entries(prefs.getAll(),remoteSessions,id,query,pinsOnly)) {
                String section=SessionIndex.section(e,now,zone);
                if(!section.equals(last)) rows.add(section);
                last=section;
                rows.add(e);
            }
            empty.setText(!query.trim().isEmpty()?"No matching chats":pinsOnly?"No pinned chats":"No sessions yet");
            notifyDataSetChanged();
        }
        @Override public int getCount(){return rows.size();}
        @Override public Object getItem(int position){return rows.get(position);}
        @Override public long getItemId(int position){return position;}
        @Override public boolean areAllItemsEnabled(){return false;}
        @Override public boolean isEnabled(int position){return getItem(position) instanceof SessionIndex.Entry;}
        @Override public int getViewTypeCount(){return 2;}
        @Override public int getItemViewType(int position){return isEnabled(position)?1:0;}
        @Override public View getView(int position,View recycled,ViewGroup parent) {
            if(!isEnabled(position)) {
                TextView label=recycled==null?text("",12,DIM):(TextView)recycled;
                label.setText((String)getItem(position));
                PhoneUi.bold(label);
                label.setPadding(dp(12),dp(14),dp(8),dp(8));
                label.setAccessibilityHeading(true);
                return label;
            }
            SessionIndex.Entry e=(SessionIndex.Entry)getItem(position);
            LinearLayout row=(LinearLayout)recycled;
            if(row==null) {
                row=box(false);
                row.setPadding(dp(12),dp(8),dp(12),dp(8));
                row.setMinimumHeight(dp(48));
                row.addView(new ImageView(ChatActivity.this),dp(18),dp(18));
                TextView name=text("",14,INK);
                if(PhoneUi.phone(ChatActivity.this)) PhoneUi.bold(name);
                name.setSingleLine();
                name.setEllipsize(TextUtils.TruncateAt.END);
                name.setPadding(dp(12),0,dp(8),0);
                LinearLayout labels=box(true);
                labels.addView(name,-1,-2);
                TextView excerpt=text("",12,DIM);
                excerpt.setSingleLine();
                excerpt.setEllipsize(TextUtils.TruncateAt.END);
                excerpt.setPadding(dp(12),dp(2),dp(8),0);
                labels.addView(excerpt,-1,-2);
                row.addView(labels,flex());
                row.addView(text("",12,DIM));
            }
            boolean active=id.equals(e.key);
            row.setBackground(active?AlpineUi.shape(ChatActivity.this,palette.bubble,
                    light?accent:AlpineUi.BORDER_FROST,14):AlpineUi.ripple(ChatActivity.this,
                    AlpineUi.shape(ChatActivity.this,0,0,14),14));
            ImageView icon=(ImageView)row.getChildAt(0);
            icon.setImageResource(R.drawable.session_chat);
            icon.setColorFilter(active?accent:DIM);
            LinearLayout labels=(LinearLayout)row.getChildAt(1);
            ((TextView)labels.getChildAt(0)).setText(e.title);
            TextView excerpt=(TextView)labels.getChildAt(1);
            String snippet=prefs.getString(e.key+"preview","");
            String draft=prefs.getString(e.key+"draft","").trim();
            if(!draft.isEmpty()) snippet="Draft · "+draft.substring(0,Math.min(80,draft.length())).replace('\n',' ');
            else if(!"{}".equals(prefs.getString(e.key+"files","{}"))) snippet="Draft · Attachment";
            excerpt.setText(snippet);
            excerpt.setVisibility(snippet.isEmpty() || snippet.equals(e.title)?View.GONE:View.VISIBLE);
            TextView state=(TextView)row.getChildAt(2);
            String result=prefs.getString(e.key+"result","");
            if("Running".equals(result) && (SessionService.turn==null || !e.key.equals(SessionService.turn.key)))
                result="Interrupted";
            int color=DIM;
            if("Running".equals(result)) color=accent;
            if("Completed".equals(result)||"Recovered".equals(result)) color=light?0xff006336:AlpineUi.GREEN;
            if("Failed".equals(result)||"Interrupted".equals(result)) color=light?0xffaa2530:AlpineUi.ERR;
            state.setTextColor(color);
            String age=SessionIndex.age(e.time,now);
            if(PhoneUi.phone(ChatActivity.this)) {
                PhoneUi.size(state,11);
                state.setSingleLine();
                state.setMaxWidth(dp(66));
                state.setEllipsize(TextUtils.TruncateAt.END);
                String marker=result.isEmpty()?"":"Failed".equals(result)||"Interrupted".equals(result)?"!  ":
                        "Stopped".equals(result)?"■  ":"●  ";
                state.setText(marker+age);
                state.setContentDescription(result+" "+age);
                state.setTooltipText(result.isEmpty()?age:result+" · "+age);
                return row;
            }
            state.setText(result.isEmpty()?age:result+(age.isEmpty()?"":" · "+age));
            state.setMaxWidth(dp(136));
            state.setMaxLines(2);
            return row;
        }
    }

    private void showSessionActions(Runnable dismissDrawer, String chatKey, String sid, String currentTitle, Runnable refreshList) {
        boolean pinned = prefs.getBoolean(chatKey + "pinned", false);
        LinearLayout actionsList = box(true);
        Dialog d = panel(false, currentTitle, actionsList, true);
        row(actionsList, d, pinned ? "Unpin from top" : "Pin to top",
                pinned ? "Return session to chronological order" : "Keep session at the top of Sessions",
                () -> {
                    prefs.edit().putBoolean(chatKey + "pinned", !pinned).apply();
                    refreshList.run();
                });
        row(actionsList, d, "Rename session",
                "Change session title locally and on OpenCode",
                () -> renameSessionDialog(chatKey, sid, currentTitle, refreshList));
        row(actionsList, d, "Delete session",
                "Remove this chat history and delete from OpenCode",
                () -> deleteSessionDialog(dismissDrawer, chatKey, sid, currentTitle, refreshList));
        d.show();
    }

    private void renameSessionDialog(String chatKey, String sid, String currentTitle, Runnable refreshList) {
        EditText field = new EditText(this);
        field.setSingleLine();
        field.setText(currentTitle);
        field.setSelection(field.getText().length());
        field.setHint("Session name");
        new AlertDialog.Builder(this)
                .setTitle("Rename session")
                .setView(field)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (dlg, which) -> {
                    String next = field.getText().toString().trim();
                    if (next.isEmpty()) return;
                    prefs.edit().putString(chatKey + "ai_title", next).putString(chatKey + "title", next)
                            .putBoolean(chatKey+"manualTitle",true).apply();
                    if (id.equals(chatKey)) {
                        aiTitle = next;
                        heading.setText(next);
                        heading.setTooltipText(next);
                    }
                    if (!sid.isEmpty()) {
                        new Thread(() -> OpenCodeBridge.get(getApplicationContext()).rename(sid, next),
                                "oc-sess-rename").start();
                    }
                    refreshList.run();
                })
                .show();
    }

    private void deleteSessionDialog(Runnable dismissDrawer, String chatKey, String sid, String currentTitle, Runnable refreshList) {
        new AlertDialog.Builder(this)
                .setTitle("Delete \"" + currentTitle + "\"?")
                .setMessage("This removes the saved conversation and deletes it from OpenCode.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (dlg, which) -> {
                    if (importing || (id.equals(chatKey) && runner != null)) {
                        toast("Finish the current operation before deleting.");
                        return;
                    }
                    SharedPreferences.Editor ed = prefs.edit();
                    String[] suffixes = {"dir", "session", "model", "variant", "agent", "ai_title",
                            "title", "manualTitle", "draft", "draftAt", "files", "messages", "time", "linked", "pinned","bookmarks","partial","unfinished","result","recovered","usedIn","usedOut","preview","backup","damaged","prefix","compressed","approvals"};
                    ChatStore.forget(chatKey);
                    for (String s : suffixes) ed.remove(chatKey + s);
                    if (!sid.isEmpty()) ed.remove("oc:" + sid);
                    ed.apply();

                    if (!sid.isEmpty()) {
                        deleting.add(sid);
                        remoteSessions.removeIf(e -> sid.equals(e.sid));
                        new Thread(() -> {
                            if (!OpenCodeBridge.get(getApplicationContext()).deleteSession(sid)) {
                                runOnUiThread(() -> {
                                    deleting.remove(sid);
                                    if (!isDestroyed()) toast("OpenCode deletion failed. Reopen Sessions to refresh.");
                                });
                            }
                        }, "oc-sess-del").start();
                    }

                    if (id.equals(chatKey)) {
                        if (dismissDrawer != null) dismissDrawer.run();
                        String fallbackKey = "";
                        long bestTime = -1;
                        for (String key : prefs.getAll().keySet()) {
                            if (key.endsWith("time")) {
                                String k = key.substring(0, key.length() - 4);
                                long t = prefs.getLong(key, 0);
                                if (t > bestTime) { bestTime = t; fallbackKey = k; }
                            }
                        }
                        load(fallbackKey, dir);
                        toast("Session deleted");
                    } else {
                        refreshList.run();
                        toast("Session deleted");
                    }
                })
                .show();
    }

    private ChatFolderPicker folderPicker;

    private void roots(boolean folder) {
        if (busy()) return;
        folderPicker=new ChatFolderPicker(this,palette,home,dir,folder,(path,name)->{
            if(folder)switchChat("",path);
            else addFile(path,name);
        });
        folderPicker.show();
    }

    private void attach() {
        if (busy()) return;
        LinearLayout list = box(true);
        Dialog d = panel(false, "Add to chat", list, false, true);
        row(list, d, "Camera photo", "Take a photo for a vision model", this::capture, palette.row, palette.rowBorder);
        row(list, d, "Photo / image", "Choose image(s) · resized to 2048 px", () -> pick(true), palette.row, palette.rowBorder);
        row(list, d, "Document / file", "Copy file(s) into Alpine · up to 16 MB", () -> pick(false), palette.row, palette.rowBorder);
        row(list, d, "From files", "Use an existing Alpine or project file", () -> roots(false), palette.row, palette.rowBorder);
        d.show();
    }

    private void capture() {
        try {
            camera = File.createTempFile("camera-", ".jpg", home);
            Uri uri = DocumentsContract.buildDocumentUri(AlpineDocuments.AUTHORITY, "home:" + camera.getName());
            Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            intent.setClipData(ClipData.newRawUri("Photo", uri));
            startActivityForResult(intent, 3);
        } catch (Exception e) {
            if (camera != null) camera.delete();
            toast("Camera unavailable");
        }
    }

    private void pick(boolean photo) {
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(photo ? "image/*" : "*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), photo ? 1 : 2);
        } catch (ActivityNotFoundException e) { toast("No document picker installed"); }
    }

    private void addFile(String path, String name) {
        attachments.put(path, name);
        refreshChips();
        save();
    }

    private void refreshChips() {
        chips.removeAllViews();
        for (String path : attachments.keySet()) {
            String name = attachments.get(path);
            TextView chip = button(name + "   ×", "Remove " + name, AlpineUi.ICE, () -> {
                attachments.remove(path); refreshChips(); save();
            });
            PhoneUi.size(chip,12);
            chip.setMinimumHeight(dp(32));
            chip.setMaxWidth(dp(220));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, dp(32));
            clp.rightMargin = dp(6);
            chips.addView(chip, clp);
        }
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if(code==5741 && result==RESULT_OK && data!=null && data.getBooleanExtra("digest",false)){
            if(busy()){Toast.makeText(this,"Wait for the current reply to finish",1).show();return;}
            String digest=ProjectBrain.digest(messages);
            switchChat("",dir);
            input.setText(digest+"\n\n");input.setSelection(input.length());return;
        }
        File shot = code == 3 ? camera : null;
        camera = null;
        if (result != RESULT_OK) { if (shot != null) shot.delete(); return; }
        List<Uri> uris = new ArrayList<>();
        if (shot != null) {
            uris.add(Uri.fromFile(shot));
        } else if (data != null) {
            ClipData cd = data.getClipData();
            if (cd != null && cd.getItemCount() > 0) {
                for (int i = 0; i < cd.getItemCount(); i++) {
                    Uri u = cd.getItemAt(i).getUri();
                    if (u != null) uris.add(u);
                }
            } else if (data.getData() != null) {
                uris.add(data.getData());
            }
        }
        if (uris.isEmpty()) { toast("No file returned"); return; }
        importing = true;
        progress.setText("Preparing attachment…");
        labels();
        new Thread(() -> {
            try {
                for (int i = 0; i < uris.size(); i++) {
                    importSingleUri(code, uris.get(i), i == 0 ? shot : null);
                }
            } finally {
                if (shot != null) shot.delete();
                runOnUiThread(() -> { importing = false; labels(); });
            }
        }, "chat-import").start();
    }

    private void importSingleUri(int code, Uri uri, File shot) {
        File out = null;
        try {
            String name = "photo.jpg";
            if (code == 2) {
                name = "attachment";
                try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                    if (c != null && c.moveToFirst()) name = c.getString(0);
                }
            }
            String display = name;
            String suffix = name.replaceAll("[^a-zA-Z0-9._-]", "_");
            out = File.createTempFile("chat-", "-" + suffix.substring(Math.max(0, suffix.length() - 90)), home);
            try (OutputStream stream = new FileOutputStream(out)) {
                if (code == 2) {
                    try (InputStream source = getContentResolver().openInputStream(uri)) {
                        byte[] buf = new byte[32768];
                        int n, total = 0;
                        while ((n = source.read(buf)) != -1) {
                            if ((total += n) > 16777216) throw new IOException("File exceeds 16 MB");
                            stream.write(buf, 0, n);
                        }
                    }
                } else {
                    ImageDecoder.Source source = shot != null ? ImageDecoder.createSource(shot)
                            : ImageDecoder.createSource(getContentResolver(), uri);
                    Bitmap bmp = ImageDecoder.decodeBitmap(source, (decoder, info, src) -> {
                        int w = info.getSize().getWidth(), h = info.getSize().getHeight();
                        float ratio = Math.min(1f, 2048f / Math.max(w, h));
                        decoder.setTargetSize(Math.max(1, Math.round(w * ratio)), Math.max(1, Math.round(h * ratio)));
                        decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                    });
                    if (!bmp.compress(Bitmap.CompressFormat.JPEG, 90, stream)) {
                        throw new IOException("Image conversion failed");
                    }
                }
            }
            String path = "/root/" + out.getName();
            runOnUiThread(() -> addFile(path, display));
        } catch (Exception e) {
            if (out != null) out.delete();
            runOnUiThread(() -> toast("Import failed · " + e.getMessage()));
        }
    }

    @Override protected void onSaveInstanceState(Bundle b) {
        draftSave.run();
        b.putString("chat",id);
        super.onSaveInstanceState(b);
        if (camera != null) b.putString("camera", camera.getName());
    }
    private void notifyTurn() {
        NotificationManager manager=getSystemService(NotificationManager.class);
        if(!manager.areNotificationsEnabled()) return;
        try {
            manager.createNotificationChannel(new NotificationChannel("chat_results","Chat results",NotificationManager.IMPORTANCE_DEFAULT));
            Intent intent=new Intent(this,ChatActivity.class).putExtra("chat",id)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            PendingIntent open=PendingIntent.getActivity(this,id.hashCode(),intent,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            manager.notify("chat",id.hashCode(),new Notification.Builder(this,"chat_results")
                    .setSmallIcon(R.drawable.terminal_status).setContentTitle("OpenCode")
                    .setContentText(failed?"Turn failed":incomplete?"Check incomplete reply":"Response ready")
                    .setAutoCancel(true).setContentIntent(open).build());
        } catch(SecurityException ignored) {}
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String requested=intent.getStringExtra("chat");
        if(requested!=null && !requested.equals(id) && prefs.contains(requested+"messages") && !busy()) {
            switchChat(requested,dir);
        }
    }
    private ChatScene scene;
    private final android.os.Handler motionHandler=new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable motion=new Runnable(){
        public void run(){
            if(!visible || scene==null || !android.animation.ValueAnimator.areAnimatorsEnabled())return;
            boolean saver=getSystemService(android.os.PowerManager.class).isPowerSaveMode();
            if(!saver)scene.advance();
            motionHandler.postDelayed(this,saver?15000:100);
        }
    };
    private void restartMotion(){
        motionHandler.removeCallbacks(motion);
        if(getSharedPreferences("workspace",0).getBoolean("motion",false)) motion.run();
    }
    @Override protected void onResume() {
        super.onResume();
        AppUpdates.check(this,false);
        visible=SessionService.chatVisible=true;
        if(voiceRequested){voiceRequested=false;openVoice(conversationRequested);}
        restartMotion();
        SessionService.scheduleIdle(this);
        if(SessionService.idleStopped) { ocReady=false; SessionService.idleStopped=false; }
        try {
            getSystemService(android.net.ConnectivityManager.class).registerDefaultNetworkCallback(connectivity);
            watchingNetwork=true;
            refreshNetwork();
        } catch(RuntimeException unavailable) { network="Unknown"; }
        prefs.edit().putBoolean("resumeChat",true).apply();
        if (OpenCodeBridge.isInstalling()) {
            bootOpenCode();
        } else if (ocInstalling) {
            ocInstalling = false;
            attempts = 0;
            bootOpenCode();
        } else if(runner!=null) {
            if(!runner.partial.isEmpty()) stream(runner.partial);
            progress.removeCallbacks(turnClock);
            turnClock.run();
        } else if(!ocReady && ocInstalled && !booting && !userStoppedOpenCode) {
            attempts=0;
            bootOpenCode();
        }
        if(ocReady && !modelsLoading && (catalogModels.length()==0 || defaultModelId.isEmpty())) {
            modelRetries=0;
            requestModels();
        }
        below();
        if (vscreenFab != null) vscreenFab.onResume();
    }
    @Override protected void onPause() {
        closeVoice();
        if (vscreenFab != null) vscreenFab.onPause();
        visible=SessionService.chatVisible=false;
        openPickerWhenReady=false;
        statusPill.removeCallbacks(retryModels);
        modelRetryPending=false;
        motionHandler.removeCallbacks(motion);
        cancelTail();
        scroll.removeCallbacks(paintPending);
        pendingPreview=null;
        if(watchingNetwork) {
            getSystemService(android.net.ConnectivityManager.class).unregisterNetworkCallback(connectivity);
            watchingNetwork=false;
        }
        SessionService.scheduleIdle(this);
        progress.removeCallbacks(turnClock);
        statusPill.removeCallbacks(retryBoot);
        if(runner!=null) runner.checkpoint();
        save();
        super.onPause();
    }
    @Override public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        super.onRequestPermissionsResult(code, names, results);
        if(code==VOICE_PERMISSION){
            if(results.length==0 || results[0]!=android.content.pm.PackageManager.PERMISSION_GRANTED)
                toast("Microphone access is required for voice chat.");
            else if(visible)openVoice(conversationRequested);
            else voiceRequested=true;
            return;
        }
        ProjectStorage.result(this, code, null);
    }
    @Override public void onBackPressed() {
        if (drawer != null) { drawer.dismiss(); return; }
        if (runner!=null) { moveTaskToBack(true); return; }
        if (OpenCodeBridge.isInstalling()) { finish(); return; }
        if (!busy()) finish();
    }
    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if(level>=TRIM_MEMORY_RUNNING_LOW) {
            ChatStore.release();
            OpenCodeBridge.trimHistory();
            scheduleWindow();
            for(PreviewImage image:previews)
                if(!visible || !image.getLocalVisibleRect(new Rect())) image.setImageDrawable(null);
        }
    }

    @Override protected void onDestroy() {
        if(folderPicker!=null)folderPicker.dismiss();
        page++;
        thumbnails.shutdownNow();
        OpenCodeBridge.detachInstallListener(installEvents);
        if(input!=null) input.removeCallbacks(draftSave);
        if(scroll!=null) {cancelTail(); scroll.removeCallbacks(paintPending);}
        if (progress != null) progress.removeCallbacks(turnClock);
        if (drawer!=null) drawer.dismiss();
        if (picker!=null) picker.dismiss();
        statusPill.removeCallbacks(retryBoot);
        if (runner != null) runner.detach(events);
        if (isFinishing() && SessionService.turn==null && !OpenCodeBridge.isInstalling()) {
            prefs.edit().putBoolean("resumeChat",false).apply();
            SessionService.setOpenCodeUi(this,false,null);
        }
        super.onDestroy();
    }
}
