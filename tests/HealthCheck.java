import io.github.raster0x2a.ringsynclink.*;
import java.nio.*;
import java.util.*;

// Run with JDK 17 against the compiled Kotlin classes and Kotlin standard library.
class HealthCheck {
    static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    static byte[] page(int time, int... types) {
        ByteBuffer b = ByteBuffer.allocate(79).order(ByteOrder.LITTLE_ENDIAN);
        b.putShort((short)1).put((byte)1).put((byte)types.length);
        for (int type : types) { b.put((byte)type).putInt(time); time += 600; }
        return b.array();
    }
    static RingFrame deliver(RingData decoder, byte[] p) {
        byte[] head = new byte[20];
        head[2]=(byte)((p.length+8)/19);
        head[4]=2; head[5]=6; head[8]=(byte)p.length; head[9]=(byte)(p.length>>8);
        System.arraycopy(p,0,head,10,10);
        check(decoder.accept(head)==null);
        RingFrame f=null;
        for(int pos=10, i=1;pos<p.length;pos+=19,i++) {
            byte[] tail=new byte[20];
            tail[0]=(byte)i;
            System.arraycopy(p,pos,tail,1,Math.min(19,p.length-pos));
            f=decoder.accept(tail);
            if(pos+19<p.length)check(f==null);
        }
        return f;
    }
    public static void main(String[] args) {
        int t=1700000000,now=t+5000;
        byte[] first=page(t,1,2,3), second=page(t+1800,5,4);
        RingData decoder=new RingData();
        check(deliver(decoder,first)==null);
        decoder.setAllowSleep(true);
        check(Arrays.equals(deliver(decoder,first).getPayload(),first));
        SleepData s=new SleepData();
        check(s.accept(first,now) && s.nights().isEmpty());
        check(s.accept(second,now) && s.accept(first,now));
        check(s.nights().equals(List.of(new Night(t,t+2400,600,1200,600))));
        check(!s.accept(Arrays.copyOf(first,78),now));
        byte[] both=Arrays.copyOf(first,155);
        both[2]=2;
        System.arraycopy(second,3,both,79,76);
        s.clear();
        check(s.accept(deliver(decoder,both).getPayload(),now) && s.nights().size()==1);
        both[3]=16;
        check(!s.accept(both,now));
        History h=History.INSTANCE;
        String raw="invalid";
        for(int i=1;i<=503;i++) raw=h.append(raw,new Reading(i,72));
        var data=h.decode(raw);
        check(data.size()==500 && data.get(0).getTime()==4 && data.get(499).getTime()==503);
        System.out.println("Sleep opt-in, paging, deduplication, stages, malformed data and history retention passed");
    }
}
