package dev.aiwolfie.alpineterm;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.function.IntPredicate;

/** Project ordered transcript rows into adjacent work runs separated by reports. */
final class ChatTimeline<T> {
    static final class Step<T> {
        final T row;
        final boolean thought;
        final String preview;
        final boolean running,failed;
        final long start,end;
        Step(T row,boolean thought,String preview,boolean running,boolean failed,long start,long duration) {
            this.row=row;
            this.thought=thought;
            this.preview=preview;
            this.running=running;
            this.failed=failed;
            this.start=start;
            this.end=start>0 && duration>0 ? start+duration : 0;
        }
    }
    static final class Block<T> {
        final List<Step<T>> steps=new ArrayList<>();
        int tools,thoughts,running,failed;
        long start,end;
        String result="";
        boolean closed;
        void put(int index,Step<T> next) {
            if(index==steps.size()) steps.add(next);
            else count(steps.set(index,next),-1);
            count(next,1);
            if(next.start>0 && (start==0 || next.start<start)) start=next.start;
            end=Math.max(next.end,end);
        }
        private void count(Step<T> step,int delta) {
            if(step.thought) thoughts+=delta; else tools+=delta;
            if(step.running) running+=delta;
            if(step.failed) failed+=delta;
        }
        String preview() {
            for(int i=steps.size()-1;i>=0;i--) {
                Step<T> step=steps.get(i);
                if(!step.thought && (running==0 || step.running)) return step.preview;
            }
            return "";
        }
        String heading(boolean live,long now) {
            if(live && !closed) return start>0?"Working "+ReplyState.elapsed(Math.max(0,now-start)/1000):"Working";
            if(!result.isEmpty()) return result;
            if(running>0) return "Unconfirmed";
            if(start<=0 || end<=start) return "Activity";
            long ms=end-start;
            return ms<1000?"Worked "+ms+"ms":"Worked "+ReplyState.elapsed(ms/1000);
        }
    }
    static final class Slot<T> {
        final Block<T> block;
        final int index;
        Slot(Block<T> block) {this.block=block; index=block.steps.size();}
    }

    private final IdentityHashMap<T,Slot<T>> slots=new IdentityHashMap<>();
    private Block<T> tail;
    Block<T> tail(){return tail;}
    void clear(){tail=null; slots.clear();}
    Slot<T> accept(Step<T> step) {
        Slot<T> slot=slots.get(step.row);
        if(slot==null) {
            if(tail==null) tail=new Block<>();
            slot=new Slot<>(tail);
            slots.put(step.row,slot);
        }
        slot.block.put(slot.index,step);
        return slot;
    }
    Block<T> boundary(String result) {
        Block<T> block=tail;
        tail=null;
        if(block!=null) {
            block.closed=true;
            block.result=result;
        }
        return block;
    }

    // A single collapsed work block counts as one feed item, even across a page boundary.
    static int pageStart(int end,int limit,IntPredicate isStep) {
        int i=end;
        while(i>0 && limit-->0) {
            if(isStep.test(--i)) while(i>0 && isStep.test(i-1)) i--;
        }
        return i;
    }
}
