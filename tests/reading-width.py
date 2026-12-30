"""Exercise the real measurement overrides with a host-side child measurement probe."""
from pathlib import Path
import subprocess
import tempfile

src = Path("src/dev/aiwolfie/alpineterm/AlpineUi.java").read_text()
methods = src[src.index("    private static void measureGutters"):src.index("    static int defaultFont")]
program = """
class WidthProbe {
    static class Context {}
    static int dp(Context context,int value){return Math.round(1.5f*value);}
    static class View {
        static class MeasureSpec {
            static final int UNSPECIFIED=0;
            static int getMode(int spec){return spec>>>30;}
            static int getSize(int spec){return spec&0x3fffffff;}
        }
        int left,right,top=18,bottom=48,childWidth;
        int getPaddingLeft(){return left;}
        int getPaddingRight(){return right;}
        int getPaddingTop(){return top;}
        int getPaddingBottom(){return bottom;}
        void setPadding(int l,int t,int r,int b){left=l;top=t;right=r;bottom=b;}
        protected void onMeasure(int width,int height){
            childWidth=MeasureSpec.getSize(width)-left-right;
        }
    }
    static class LinearLayout extends View {
        static final int VERTICAL=1;
        LinearLayout(Context c){}
        void setOrientation(int o){assert o==VERTICAL;}
    }
    static class ListView extends View {ListView(Context c){}}
""" + methods.replace("android.widget.ListView","ListView") + """
    public static void main(String[] args){
        Context c=new Context();
        for(View v:new View[]{readingColumn(c,680,14),readingList(c,680,14)}){
            for(int w:new int[]{1920,1200,540,1920,1920,480,1200}){
                v.onMeasure((1<<30)|w,0);
                assert v.childWidth==Math.min(1020,w-42):w;
                assert v.left==v.right && v.top==18 && v.bottom==48;
            }
        }
        System.out.println("First measure, rotation and split-screen width checks passed");
    }
}
"""
with tempfile.TemporaryDirectory() as folder:
    path = Path(folder)/"WidthProbe.java"
    path.write_text(program)
    subprocess.run(["java", "-ea", str(path)],check=True)
