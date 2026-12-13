import io.github.raster0x2a.ringsynclink.*;
import java.util.*;

class DiagnosticsCheck {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        var d=RingDiagnostics.INSTANCE;
        byte[] body={0,0,3,9,0,2,6,1,2,3,4,5,4,0,7,88,7,0,22,0,0,16,0};
        for(int i=0;i<body.length;i++)check(d.mixed(Arrays.copyOf(body,i))==null);
        var values=d.mixed(body);
        check(values.keySet().equals(Set.of(2,22)));
        check(d.describe(2,values.get(2)).contains("HW ID 2"));
        check(d.describe(22,values.get(22)).contains("ジェスチャー"));
        byte[] hw=new byte[16];hw[8]=2;hw[9]=1;
        check(d.describe(23,hw).contains("258 B"));
        check(d.describe(23,new byte[9]).contains("形式未確認"));
        check(d.standardText("K100\0".getBytes()).equals("K100"));
        check(d.standardText("v1.2.3".getBytes()).equals("v1.2.3"));
        check(d.standardText("AA:BB:CC:DD:EE:FF".getBytes()).contains("非表示"));
        check(!d.getStandard().containsKey(0x2a25));
        var reader=new RingData();
        reader.setProbe(9);
        check(reader.accept(RingData.Companion.packet((byte)1,(byte)1,4,9,new byte[]{1}))==null);
        byte[] first=new byte[20];first[2]=1;first[4]=1;first[5]=9;first[8]=(byte)body.length;
        System.arraycopy(body,0,first,10,10);
        check(reader.accept(first)==null);
        byte[] next=new byte[20];next[0]=1;
        System.arraycopy(body,10,next,1,body.length-10);
        check(Arrays.equals(reader.accept(next).getPayload(),body));
        check(reader.accept(RingData.Companion.packet((byte)1,(byte)1,1,2,values.get(2)))!=null);
        check(reader.accept(RingData.Companion.packet((byte)1,(byte)1,1,7,new byte[]{1}))==null);
        body[3]=2;check(d.mixed(body)==null);
        body[4]=-1;check(d.mixed(body)==null);
        System.out.println("Diagnostics OK");
    }
}
