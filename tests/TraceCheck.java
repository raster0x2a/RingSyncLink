import io.github.raster0x2a.ringsynclink.MotionTrace;
import java.io.StringWriter;
import java.util.*;
class TraceCheck {
    static void check(boolean c){if(!c)throw new AssertionError();}
    public static void main(String[] args){
        var api=MotionTrace.Companion;
        int[] times={0,2999,3000,4999,5000,5999,6000,8000,9000,11000,12000};
        int[] phases={0,0,1,1,-1,-1,2,-1,3,-1,-1};
        for(int i=0;i<times.length;i++) check(api.trial(times[i])==phases[i]);
        var t=new MotionTrace("上スワイプ",123456789L);
        var p=new byte[]{-1,127,0,-128,-1,-1};
        for(int i=0;i<12000;i+=25)t.add(i,p);
        t.add(12000,p);
        t.add(0,p);
        t.add(11999,new byte[4]);
        check(t.getPoints().size()==480 && t.getInvalid()==2);
        check(t.rate().equals("40.0"));
        check(t.stats().contains("0.0  /  0.0  /  0.0  /  0.0"));
        t.setInterrupted(true);
        var restored=api.decode(t.bytes());
        check(Arrays.equals(restored.bytes(),t.bytes()));
        check(Arrays.equals(restored.getPoints().get(1).getValues(),new int[]{32767,-32768,-1}));
        var out=new StringWriter();
        t.csv(out,1);
        restored.csv(out,2);
        String csv=out.toString();
        check(csv.lines().count()==961 && !csv.contains("123456789"));
        check(csv.contains("2,上スワイプ,true,6000,cue,2,32767,-32768,-1"));
        check(csv.contains("5000,rest,0") && csv.contains("0,baseline,0"));
        var g=new MotionTrace("静止",0L);
        for(int i=0;i<10;i++)g.add(i<5?i*25:400+i*25,new byte[]{(byte)(i<5?0:100),0,0,0,0,0});
        check(g.stats().contains("受信間隔 1 件") && g.stats().contains("0.0  /  —"));
        try{api.decode(Arrays.copyOf(t.bytes(),20));throw new AssertionError();}catch(Exception expected){}
        System.out.println("TraceCheck OK");
    }
}
