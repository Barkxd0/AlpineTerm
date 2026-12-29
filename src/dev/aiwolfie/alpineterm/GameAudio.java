package dev.aiwolfie.alpineterm;

import android.media.*;
import android.net.*;
import android.util.Log;
import java.io.*;

/** Receives interleaved S16_LE stereo. Blocking writes pace the ALSA output. */
final class GameAudio implements Runnable {
    private final String path;
    private volatile boolean closed, visible=true;
    private volatile LocalSocket connection;
    private AudioTrack track;

    GameAudio(String path){this.path=path;}

    synchronized void visible(boolean value){
        visible=value;
        if(track!=null)track.setVolume(value?1f:0f);
    }

    void stop(){
        closed=true;
        LocalSocket s=connection;
        if(s!=null){
            try{s.shutdownInput();}catch(IOException ignored){}
            try{s.close();}catch(IOException ignored){}
        }
    }

    private synchronized void startPlayback(){
        int channels=AudioFormat.CHANNEL_OUT_STEREO;
        int format=AudioFormat.ENCODING_PCM_16BIT;
        int size=AudioTrack.getMinBufferSize(48000,channels,format);
        track=new AudioTrack.Builder()
            .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .setAudioFormat(new AudioFormat.Builder().setEncoding(format)
                    .setSampleRate(48000).setChannelMask(channels).build())
            .setBufferSizeInBytes(Math.max(size,7680))
            .setTransferMode(AudioTrack.MODE_STREAM).build();
        track.setVolume(visible?1f:0f);
        track.play();
    }

    private synchronized void release(){
        if(track!=null){
            Log.i("AlpineAudio","Played frames: "+track.getPlaybackHeadPosition());
            track.release();track=null;
        }
    }

    @Override public void run(){
        LocalSocketAddress addr=new LocalSocketAddress(path,LocalSocketAddress.Namespace.FILESYSTEM);
        for(int attempt=0;attempt<100&&!closed;attempt++){
            boolean connected=false;
            try(LocalSocket s=new LocalSocket()){
                connection=s;
                if(closed)return;
                s.connect(addr);
                connected=true;
                if(s.getPeerCredentials().getUid()!=android.os.Process.myUid())return;
                InputStream in=s.getInputStream();
                byte[] block=new byte[3840];
                int remaining=0;
                boolean silent=false;
                while(!closed){
                    int n=in.read(block,remaining,block.length-remaining);
                    if(n<0)break;
                    int total=remaining+n,aligned=total&~3;
                    try{
                        if(!silent&&track==null)startPlayback();
                        for(int off=0;!silent&&off<aligned;){
                            int wrote=track.write(block,off,aligned-off,AudioTrack.WRITE_BLOCKING);
                            if(wrote<=0)throw new IllegalStateException("AudioTrack error "+wrote);
                            off+=wrote;
                        }
                    }catch(RuntimeException ex){
                        Log.w("AlpineAudio","Silent fallback",ex);silent=true;release();
                    }
                    if(silent)android.os.SystemClock.sleep(aligned/192);
                    remaining=total-aligned;
                    System.arraycopy(block,aligned,block,0,remaining);
                }
                return;
            }catch(IOException ex){
                if(connected||closed)return;
                android.os.SystemClock.sleep(10);
            }finally{release();}
        }
    }
}
