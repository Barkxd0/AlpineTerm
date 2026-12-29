package dev.aiwolfie.alpineterm;

import android.app.Activity;
import android.content.Intent;
import android.graphics.*;
import android.net.*;
import android.os.Bundle;
import android.view.*;
import android.widget.Toast;
import java.io.*;
import java.nio.*;
import java.util.concurrent.*;

/** Presents Linux frames. No game code or drawing commands cross this boundary. */
public final class DisplayActivity extends Activity {
    private final LocalSocket socket=new LocalSocket();
    private final ArrayBlockingQueue<byte[]> inputs=new ArrayBlockingQueue<>(128);
    private volatile boolean stopped;
    private Thread writer;
    private Screen screen;
    private static final String PREFIX="alpine.display.",AUDIO="alpine.audio.";
    private volatile GameAudio audio;
    private boolean fullscreen;

    static void title(Activity owner,String title){
        if(title==null||!(title.startsWith(PREFIX)||title.startsWith(AUDIO)))return;
        String id=title.substring(title.lastIndexOf('.')+1);
        if(id.matches("[0-9a-f]{16}"))
            owner.startActivity(new Intent(owner,DisplayActivity.class).putExtra("id",id).putExtra("audio",title.startsWith(AUDIO)));
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        String id=getIntent().getStringExtra("id");
        if(id==null||!id.matches("[0-9a-f]{16}")){finish();return;}
        screen=new Screen();
        setContentView(screen);
        fullscreen=getPreferences(MODE_PRIVATE).getBoolean("immersive",true);
        applyFullscreen();
        if(getIntent().getBooleanExtra("audio",false)){
            audio=new GameAudio(new File(getFilesDir(),"tmp/alp-"+id+".pcm").getAbsolutePath());
        }
        new Thread(()->connect(id),"Linux frames").start();
    }
    private void applyFullscreen(){
        getWindow().getDecorView().setSystemUiVisibility(fullscreen?
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|View.SYSTEM_UI_FLAG_FULLSCREEN|
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION:View.SYSTEM_UI_FLAG_VISIBLE);
    }
    private void toggleFullscreen(){
        fullscreen=!fullscreen;
        getPreferences(MODE_PRIVATE).edit().putBoolean("immersive",fullscreen).apply();
        applyFullscreen();
    }
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(focused)applyFullscreen();
    }
    @Override protected void onResume(){super.onResume();if(audio!=null)audio.visible(true);}
    @Override protected void onPause(){if(audio!=null)audio.visible(false);screen.cancelGesture();super.onPause();}
    private void connect(String id){
        boolean presented=false;
        try{
            String path=new File(getFilesDir(),"tmp/alp-"+id).getAbsolutePath();
            socket.connect(new LocalSocketAddress(path,LocalSocketAddress.Namespace.FILESYSTEM));
            if(socket.getPeerCredentials().getUid()!=android.os.Process.myUid())throw new IOException("Invalid display owner");
            if(audio!=null)new Thread(audio,"Linux audio").start();
            DataInputStream in=new DataInputStream(socket.getInputStream());
            int w=Integer.reverseBytes(in.readInt()),h=Integer.reverseBytes(in.readInt());
            boolean rects=w<0;
            if(rects)w=-w;
            if(w<1||h<1||w>2048||h>2048||w*h>2500000)throw new IOException("Invalid display size");
            writer=new Thread(this::writeInput,"Linux input");
            writer.start();
            Bitmap frame=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
            frame.setHasAlpha(false);
            ByteBuffer bytes=ByteBuffer.allocate(4*w*h).order(ByteOrder.LITTLE_ENDIAN);
            int[] colors=rects?new int[w*h]:null;
            IntBuffer words=bytes.asIntBuffer();
            while(!stopped){
                int x=0,y=0,rw=w,rh=h;
                if(rects){
                    in.readFully(bytes.array(),0,16);
                    x=words.get(0);y=words.get(1);rw=words.get(2);rh=words.get(3);
                    if(x<0||y<0||rw<1||rh<1||rw>w-x||rh>h-y)
                        throw new IOException("Invalid display rectangle");
                }
                int count=rw*rh;
                in.readFully(bytes.array(),0,count*4);
                if(rects){
                    words.rewind();words.get(colors,0,count);
                    for(int i=0;i<count;i++)colors[i]|=0xff000000;
                }
                synchronized(screen){
                    if(rects)frame.setPixels(colors,0,rw,x,y,rw,rh);
                    else{bytes.rewind();frame.copyPixelsFromBuffer(bytes);}
                    screen.frame=frame;
                }
                presented=true;
                screen.postInvalidateOnAnimation();
            }
        }catch(EOFException done){
            // Linux closed its display.
        }catch(IOException ex){
            // A game may exit on button-down with the release still queued.
            // Unix sockets then report a reset in place of EOF.
            if(!stopped&&presented)android.util.Log.d("AlpineDisplay","Display closed",ex);
            else if(!stopped)runOnUiThread(()->Toast.makeText(this,ex.getMessage(),Toast.LENGTH_SHORT).show());
        }finally{
            closeDisplay();
            runOnUiThread(this::finish);
        }
    }
    private void writeInput(){
        try{
            OutputStream out=socket.getOutputStream();
            while(!stopped)out.write(inputs.take());
        }catch(InterruptedException|IOException ignored){closeDisplay();}
    }
    private void closeDisplay(){
        stopped=true;
        if(audio!=null)audio.stop();
        if(writer!=null)writer.interrupt();
        try{socket.shutdownInput();}catch(IOException ignored){}
        try{socket.shutdownOutput();}catch(IOException ignored){}
        try{socket.close();}catch(IOException ignored){}
    }
    @Override protected void onDestroy(){closeDisplay();super.onDestroy();}
    private void send(int kind,int x,int y){
        if(stopped||kind==2&&inputs.remainingCapacity()<16)return;
        if(!inputs.offer(ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(kind).putInt(x).putInt(y).array()))finish();
    }
    @Override public boolean dispatchKeyEvent(KeyEvent e){
        int k=e.getKeyCode();
        if(k==KeyEvent.KEYCODE_F11){
            if(e.getAction()==KeyEvent.ACTION_DOWN&&e.getRepeatCount()==0)toggleFullscreen();
            return true;
        }
        if(k==KeyEvent.KEYCODE_BACK||k==KeyEvent.KEYCODE_VOLUME_UP||k==KeyEvent.KEYCODE_VOLUME_DOWN)
            return super.dispatchKeyEvent(e);
        send(e.getAction()==KeyEvent.ACTION_DOWN?4:5,k,e.getUnicodeChar());
        return true;
    }
    private final class Screen extends View {
        final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
        final RectF dst=new RectF();
        Bitmap frame;
        Screen(){super(DisplayActivity.this);setContentDescription("Alpine Linux display");}
        @Override protected synchronized void onDraw(Canvas c){
            c.drawColor(0xff0b1c1b);
            if(frame==null)return;
            float w=frame.getWidth(),h=frame.getHeight();
            float scale=Math.min(getWidth()/w,getHeight()/h);
            float x=(getWidth()-w*scale)/2,y=(getHeight()-h*scale)/2;
            dst.set(x,y,x+w*scale,y+h*scale);
            c.drawBitmap(frame,null,dst,paint);
        }
        final int slop=ViewConfiguration.get(getContext()).getScaledTouchSlop();
        float downX,downY,wheelY;
        int x,y,initialX,initialY,buttons;
        boolean pending,drag,right,multi,scrolled;
        final Runnable hold=()->{
            if(!pending)return;
            pending=false;right=true;
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            send(6,initialX,initialY);
        };
        private boolean locate(MotionEvent e){
            if(frame==null||dst.isEmpty())return false;
            x=Math.min(frame.getWidth()-1,Math.max(0,(int)((e.getX()-dst.left)*frame.getWidth()/dst.width())));
            y=Math.min(frame.getHeight()-1,Math.max(0,(int)((e.getY()-dst.top)*frame.getHeight()/dst.height())));
            return true;
        }
        private void mouseButtons(int next){
            int diff=buttons^next;
            for(int bit=1;bit<=4;bit<<=1)if((diff&bit)!=0){
                int code=bit==1?1:bit==2?6:10;
                send((next&bit)!=0?code:bit==1?3:code+1,x,y);
            }
            buttons=next;
        }
        void cancelGesture(){
            removeCallbacks(hold);
            if(drag)send(3,x,y);
            if(right)send(7,x,y);
            mouseButtons(0);
            pending=right=drag=multi=scrolled=false;
        }
        @Override public synchronized boolean onGenericMotionEvent(MotionEvent e){
            if(!e.isFromSource(InputDevice.SOURCE_CLASS_POINTER)||!locate(e))return super.onGenericMotionEvent(e);
            if(!dst.contains(e.getX(),e.getY())&&buttons==0)return true;
            if(e.getActionMasked()==MotionEvent.ACTION_SCROLL){
                float v=e.getAxisValue(MotionEvent.AXIS_VSCROLL);
                for(int i=0;i<Math.min(12,Math.ceil(Math.abs(v)));i++)send(v>0?8:9,x,y);
            }else{
                mouseButtons(e.getButtonState());
                send(2,x,y);
            }
            return true;
        }
        @Override public synchronized boolean onTouchEvent(MotionEvent e){
            if(!locate(e))return true;
            int a=e.getActionMasked();
            if(a==MotionEvent.ACTION_CANCEL){cancelGesture();return true;}
            if(a==MotionEvent.ACTION_DOWN&&!dst.contains(e.getX(),e.getY()))return false;
            if(e.isFromSource(InputDevice.SOURCE_MOUSE)){
                mouseButtons(e.getButtonState());
                if(a==MotionEvent.ACTION_MOVE)send(2,x,y);
                return true;
            }
            if(a==MotionEvent.ACTION_DOWN){
                cancelGesture();
                downX=e.getX();downY=e.getY();initialX=x;initialY=y;
                pending=true;postDelayed(hold,ViewConfiguration.getLongPressTimeout());
            }else if(a==MotionEvent.ACTION_POINTER_DOWN){
                cancelGesture();multi=true;wheelY=e.getY();
            }else if(multi){
                if(a==MotionEvent.ACTION_MOVE&&e.getPointerCount()==2){
                    float step=26*getResources().getDisplayMetrics().density;
                    float delta=e.getY()-wheelY;
                    while(Math.abs(delta)>=step){
                        send(delta>0?8:9,initialX,initialY);
                        wheelY+=Math.copySign(step,delta);
                        delta=e.getY()-wheelY;scrolled=true;
                    }
                }else if(a==MotionEvent.ACTION_UP){
                    if(!scrolled&&e.getEventTime()-e.getDownTime()<450)toggleFullscreen();
                    cancelGesture();
                }
            }else if(a==MotionEvent.ACTION_MOVE){
                if(pending&&Math.hypot(e.getX()-downX,e.getY()-downY)>slop){
                    removeCallbacks(hold);pending=false;drag=true;send(1,initialX,initialY);
                }
                if(drag||right)send(2,x,y);
            }else if(a==MotionEvent.ACTION_UP){
                if(pending){send(1,initialX,initialY);send(3,x,y);}
                cancelGesture();
            }
            return true;
        }
    }
}
