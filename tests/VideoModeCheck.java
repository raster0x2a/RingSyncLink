import io.github.raster0x2a.ringsynclink.*;
class VideoModeCheck {
    static void check(boolean value){if(!value)throw new AssertionError();}
    static void scenario(VideoMode m,int first,int second,int enabled){
        VideoSession session=new VideoSession(m);
        for(int i=0;i<2;i++){
            int code=i==0?first:second;
            byte[] p=m.packet((byte)4,(byte)(i+1),i);
            check(p.length==20 && p[1]==4 && p[3]==i+1 && p[4]==1 && p[5]==code && p[8]==1 && p[10]==(i==0?0:enabled));
            check(session.receive(p)==null);
            p[4]=4;p[10]=1;
            check(session.receive(p)!=null && session.receive(p)==null);
            session.written(true);
            check(session.getPending()==(i==0));
        }
        check(session.status().contains("応答あり"));
    }
    public static void main(String[] args){
        scenario(VideoMode.WRIST,59,44,1);
        scenario(VideoMode.TOUCH,44,59,1);
        scenario(VideoMode.OFF,44,59,0);
        VideoSession v=new VideoSession(VideoMode.WRIST);
        v.written(false);
        check(!v.getPending() && v.getFailed() && v.getStep()==0);
        v=new VideoSession(VideoMode.TOUCH);
        v.written(true);v.written(true);
        check(v.status().contains("未確認"));
        check(v.receive(new byte[2])==null);
        check(v.receive(RingData.Companion.packet((byte)1,(byte)1,4,11,new byte[]{1}))==null);
        v.receive(RingData.Companion.packet((byte)1,(byte)1,4,59,new byte[]{0}));
        check(v.status().contains("確認してください"));
        System.out.println("VideoModeCheck OK");
    }
}
