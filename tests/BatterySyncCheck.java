import io.github.raster0x2a.ringsynclink.*;
class BatterySyncCheck {
    public static void main(String[] args){
        var b=BatterySync.INSTANCE;
        assert b.subscription(2)==0 && b.subscription(18)==1 && b.subscription(32)==2 && b.subscription(48)==1;
        assert b.standard(new byte[]{0})==0 && b.standard(new byte[]{100})==100;
        assert b.standard(new byte[]{101})==null && b.standard(new byte[]{-1})==null;
        assert b.standard(new byte[]{1,2})==null && b.standard(new byte[0])==null;
        var d=new RingData();
        var r=RingData.Companion;
        byte[] ack=r.packet((byte)1,(byte)9,4,3,new byte[]{1});
        assert b.summary(ack).contains("ACK") && d.accept(ack)==null && !b.pendingRequest(ack);
        assert b.pendingRequest(r.battery((byte)1,(byte)2));
        byte[] open=b.appOpening((byte)1,(byte)3);
        assert b.pendingRequest(open) && (open[5]&255)==165 && open[10]==1 && open[8]==1;
        for(int kind=1;kind<=2;kind++){
            byte[] p=r.packet((byte)1,(byte)9,kind,3,new byte[]{67,1});
            assert d.accept(p).level()==67 && d.accept(p).charging();
            assert b.summary(p).startsWith("データ ·");
            assert b.summary(java.util.Arrays.copyOf(p,11)).contains("不足");
            p[2]=2;
            assert d.accept(p)==null && b.summary(p).contains("不一致");
        }
        System.out.println("BatterySyncCheck OK");
    }
}
