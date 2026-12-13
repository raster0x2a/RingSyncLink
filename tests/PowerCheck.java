import io.github.raster0x2a.ringsynclink.*;
import java.util.*;

class PowerCheck {
    static final PowerData D = PowerData.INSTANCE;
    static final long T = 1700000000000L;
    static final long M = 60000L;
    static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    static PowerPoint at(int minute, int level, boolean charge) {
        return new PowerPoint(T+minute*M,level,charge,90-minute/15,false);
    }
    public static void main(String[] args) {
        check(D.lowDue(at(0,20,false),20,false));
        check(!D.lowDue(at(0,21,false),20,false));
        check(!D.lowDue(at(0,20,false),20,true));
        check(!D.lowDue(at(0,20,true),20,false));
        check(!D.lowDue(at(0,0,false),0,false));
        check(!D.fullDue(at(0,100,true),-1,false));
        check(!D.fullDue(at(0,100,false),100,false));
        check(!D.fullDue(at(0,100,true),98,true));
        check(D.fullDue(at(0,100,false),98,false));
        String raw="";
        for(int i=0;i<=8;i++)raw=D.append(raw,at(i*15,94-i,false));
        long now=T+120*M;
        var rows=D.read(raw,now);
        check(rows.size()==9);
        check(D.read(D.append(raw,at(120,86,false)),now).size()==9);
        check(D.read(raw,now+8*PowerData.DAY).isEmpty());
        check(D.read("x;1,2,3,4,5",now).isEmpty());
        check(D.drain(rows,false,now).getRate()==4.0);
        check(D.drain(rows,true,now).getRate()==4.0);
        check(D.drain(rows,false,now).getRemaining()==21.5);
        check(D.drain(rows,false,now+46*M)==null);
        check(D.drain(rows.subList(1,9),false,now)==null);
        for(var bad:List.of(at(60,90,true),at(60,99,false))){
            var copy=new ArrayList<>(rows);copy.set(4,bad);
            check(D.drain(copy,false,now)==null);
            check(D.drain(copy,true,now)!=null);
        }
        check(D.drain(List.of(rows.get(0),rows.get(8)),false,now)==null);
        check(D.drain(List.of(at(0,80,false),at(40,80,false),at(80,79,false),at(120,78,false)),false,now)==null);
        System.out.println("Battery alert, retention, duplicate, rate, charging, stale and gap checks passed");
    }
}
