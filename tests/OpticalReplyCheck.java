import io.github.raster0x2a.ringsynclink.*;
import static io.github.raster0x2a.ringsynclink.OpticalReply.Result.*;
class OpticalReplyCheck {
    public static void main(String[] args){
        OpticalReply reply=new OpticalReply();
        byte[] cmd=RingData.Companion.sensor((byte)1,(byte)98,Metric.HEART,false);
        byte[] ack=RingData.Companion.packet((byte)1,(byte)98,4,24,new byte[]{1});
        reply.start(cmd);
        assert reply.receive(cmd)==null && reply.receive(new byte[3])==null;
        assert reply.receive(ack)==1 && reply.receive(ack)==null;
        assert reply.finish(false)==ACCEPT;
        cmd[3]++;
        reply.start(cmd);
        assert reply.finish(false)==WAIT && reply.awaiting();
        assert reply.receive(ack)==null;
        ack[3]++;
        ack[5]=20;
        assert reply.receive(ack)==null;
        ack[5]=24;
        assert reply.receive(ack)==1 && reply.finish(false)==ACCEPT;
        reply.start(cmd);
        assert reply.finish(false)==WAIT && reply.finish(true)==RETRY;
        reply.start(cmd);
        assert reply.finish(true)==UNKNOWN && reply.getUnconfirmed()==1;
        reply.start(RingData.Companion.sensor((byte)1,(byte)97,Metric.HEART,true));
        ack[10]=0;
        reply.start(cmd);
        assert reply.receive(ack)==0 && reply.finish(false)==RETRY;
        reply.start(cmd);
        assert reply.receive(ack)==0 && reply.finish(false)==REJECT;
        System.out.println("OpticalReplyCheck OK");
    }
}
