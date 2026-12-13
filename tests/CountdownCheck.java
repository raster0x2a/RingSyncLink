import io.github.raster0x2a.ringsynclink.*;
import java.time.*;

class CountdownCheck {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    static void reject(Runnable call){
        try {call.run();throw new AssertionError();} catch(IllegalArgumentException expected){}
    }
    public static void main(String[] args){
        var c=Countdown.Companion;
        reject(()->c.after(1,0,1));
        reject(()->c.after(1,1441,1));
        reject(()->c.after(1,5,31));
        reject(()->c.after(1,5,0));
        for(int min=1;min<=1440;min++){
            var t=c.after(123,min,3);
            long due=t.getDue();
            check(due==123+min*60000L && t.remainingSeconds(123)==min*60);
            check(t.remainingSeconds(due-1)==1 && t.remainingSeconds(due)==0);
            check(!t.deliver(due-1,due) && !t.deliver(due,due-1));
            check(t.deliver(due,due) && t.deliver(due+90000,due) && !t.deliver(due+90001,due));
        }
        for(int i=0;i<=30;i++)for(int j=1;j<=30;j++)check(c.mergedCount(i,j)==Math.max(i,j));
        var zone=ZoneId.of("Asia/Tokyo");
        var date=LocalDate.of(2026,12,11);
        var time=LocalTime.of(7,30);
        long friday=date.atTime(time).atZone(zone).toInstant().toEpochMilli();
        var weekday=new AlarmRule("a",date,time,31,5,true);
        var weekend=new AlarmRule("b",date,time,96,3,true);
        var once=new AlarmRule("c",date,time,0,7,true);
        check(weekday.next(friday-1,zone)==friday);
        check(weekday.next(friday,zone)==friday+3*86400000L);
        check(weekend.next(friday,zone)==friday+86400000L);
        check(once.next(friday,zone)==null);
        check(once.next(friday-1,zone)==friday);
        System.out.println("Countdown, expiry, overlap and alarm calendar OK");
    }
}
