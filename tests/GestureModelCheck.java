import io.github.raster0x2a.ringsynclink.*;
import java.util.*;
class GestureModelCheck{
    static MotionTrace motion(long id,int axis){
        var t=new MotionTrace("その他",id);
        for(int ms=0;ms<12000;ms+=50){
            byte[] values=new byte[6];
            if(axis>=0 && ms>=3000 && ms%3000<1600)values[axis*2]=(byte)(ms%100==0?24:-24);
            t.add(ms,values);
        }
        return t;
    }
    public static void main(String[] args){
        var m=GestureModel.INSTANCE;
        var x=motion(1,1);
        var y=motion(2,2);
        var other=motion(3,1);
        var a=new GestureTemplate("右",2,1,List.of(m.features(x,1),m.features(x,2)));
        var b=new GestureTemplate("上",1,2,List.of(m.features(y,2),m.features(y,3)));
        assert GestureTemplate.Companion.decode(a.encode()).getName().equals("右");
        assert GestureTemplate.Companion.decode("bad")==null;
        assert m.classify(x,1,List.of(a,b),85)==null;
        assert m.classify(other,1,List.of(a,b),85)==a;
        assert m.classify(motion(4,-1),1,List.of(a,b),85)==null;
        assert m.classify(other,1,List.of(a,a),85)==null;
        assert m.winner(Arrays.asList(a,null,b))==null;
        assert m.winner(Arrays.asList(a,null,a))==a;
        other.setInterrupted(true);assert m.features(other,1)==null;
        System.out.println("Gesture templates, unknowns and votes OK");
    }
}
