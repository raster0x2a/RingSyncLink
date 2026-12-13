import io.github.raster0x2a.ringsynclink.*;
import java.util.Random;

class ConnectionHistoryCheck {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        var h=ConnectionHistory.INSTANCE;
        long hour=3600000L;
        var night=h.sample(10000,9000,100,8*hour+100,3*hour,4*hour,1,3*hour,SessionEnd.LIVE);
        check(night.summary().contains("87.50%") && night.summary().contains("04:00:00"));
        check(night.equals(ConnectionSample.Companion.decode(night.encode())));
        String log=h.archive("broken",night);
        check(h.rows(log).get(0).getEnd()==SessionEnd.LOST);
        check(h.rows(log).get(0).getElapsed()==8*hour);
        check(h.rows("1,2,2,3,0,0,STOP\n1,2,2,2,-1,0,STOP\n1,2,2,2,1,3,STOP\n1,2,2,2,1,0,BAD").isEmpty());
        for(int i=1;i<=30;i++)log=h.archive(log,h.sample(i,i+1,100,100,0,0,0,0,SessionEnd.STOP));
        check(h.rows(log).size()==14 && h.rows(log).get(13).getBegan()==17);
        check(h.rows(log).get(0).summary().contains("—"));
        var random=new Random(42);
        for(int i=0;i<10000;i++){
            long up=random.nextInt(999999),cur=random.nextInt(999999),down=random.nextInt(999999);
            var row=h.sample(1,2,123,123+up+cur+down,up,cur,1,up,SessionEnd.STOP);
            check(row.getConnected()==up+cur && row.getLongest()==Math.max(up,cur));
            check(row.getElapsed()-row.getConnected()==down);
            check(row.equals(ConnectionSample.Companion.decode(row.encode())));
        }
        System.out.println("Connection history OK");
    }
}
