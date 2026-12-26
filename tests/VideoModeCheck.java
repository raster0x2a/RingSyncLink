import io.github.raster0x2a.ringsynclink.*;
class VideoModeCheck {
    public static void main(String[] args){
        assert VideoMode.values().length==2;
        for(VideoMode mode:VideoMode.values()){
            VideoSession session=new VideoSession(mode);
            byte[] p=mode.packet((byte)4,(byte)9);
            assert p.length==20 && p[1]==4 && p[3]==9 && p[4]==1 && p[5]==44 && p[8]==1;
            assert p[10]==(mode==VideoMode.WRIST?1:0);
            assert session.receive(p)==null;
            p[4]=4;p[10]=1;
            assert session.receive(p)!=null && session.receive(p)==null;
            session.written(true);
            assert !session.getPending() && session.status().contains("応答あり");
        }
        VideoSession v=new VideoSession(VideoMode.WRIST);
        v.written(false);
        assert !v.getPending() && v.getFailed();
        v=new VideoSession(VideoMode.WRIST);
        v.written(true);
        assert v.status().contains("未確認");
        assert v.receive(new byte[2])==null;
        assert v.receive(RingData.Companion.packet((byte)1,(byte)1,4,11,new byte[]{1}))==null;
        v.receive(RingData.Companion.packet((byte)1,(byte)1,4,44,new byte[]{0}));
        assert v.status().contains("確認してください");
        System.out.println("VideoModeCheck OK");
    }
}
