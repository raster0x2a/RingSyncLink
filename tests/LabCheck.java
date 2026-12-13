import io.github.raster0x2a.ringsynclink.*;
import java.util.*;

class LabCheck {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        var d=DeviceInfo.INSTANCE;
        check(d.describe(2,new byte[]{6,1,2,3,4,5}).equals("1.2.3.4.5"));
        check(d.describe(2,new byte[]{12,1,2,3,4,5,1}).equals("257.2.3.4.5"));
        check(d.describe(2,new byte[]{12,1,2,3,4,5}).contains("形式未確認"));
        var flags=d.describe(22,new byte[]{2,0,48,4,0,0,0,0});
        for(var key:List.of("ジェスチャー","HRV","音楽操作","SpO₂"))check(flags.contains(key));
        check(!flags.contains("温度"));
        check(d.describe(22,new byte[]{0,0,1,0}).contains("ゲーム"));
        check(!d.describe(22,new byte[]{0,(byte)128,0,0}).contains("ゲーム"));
        check(d.motion(new byte[]{1,0,-1,-1,0,-128}).equals("速度 1   X -1   Y -32768"));
        check(d.motion(new byte[5]).contains("未確認"));
        for(int code:new int[]{11,170,143}){
            var on=d.testPacket((byte)1,code,1);
            if(code!=143)check(Arrays.equals(on,Wire.INSTANCE.packet((byte)1,code==11)));
            on[10]=0;
            check(Arrays.equals(on,d.testPacket((byte)1,code,0)));
        }
        for(int code=0;code<256;code++){
            if(code==11 || code==170 || code==143)continue;
            try{d.testPacket((byte)1,code,1);throw new AssertionError();}catch(IllegalArgumentException expected){}
        }
        for(var code:d.getRequests().keySet()){
            var frame=RingData.Companion.packet((byte)1,(byte)9,1,code,new byte[]{1,2,3,4});
            var reader=new RingData();
            check(reader.accept(frame)==null);
            reader.setProbe(code);
            check(reader.accept(RingData.Companion.packet((byte)1,(byte)9,4,code,new byte[]{1}))==null);
            check(reader.accept(frame).getCode()==code);
            frame[2]=1;frame[8]=17;
            check(reader.accept(frame)==null);
            check(reader.accept(new byte[]{1,2,3,4,5,6,7,8}).getPayload().length==17);
        }
        System.out.println("Lab firmware, flags, motion, vibration bounds, isolated reads and paging passed");
    }
}
