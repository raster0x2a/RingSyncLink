import io.github.raster0x2a.ringsynclink.*;
class LightPlanCheck {
    static void invalid(Integer r,Integer g,int count,int gap){
        try {new LightPlan(r,g,count,gap);throw new AssertionError();}
        catch(IllegalArgumentException expected){}
    }
    public static void main(String[] args){
        invalid(null,null,1,0);invalid(1,25,1,0);invalid(0,0,11,0);invalid(400,null,1,-1);
        Integer[] options={null,0,25,50,100,200,400,1000,2500};
        int cases=0;
        for(Integer red:options)for(Integer green:options){
            if(red==null && green==null)continue;
            for(int n:LightPlan.Companion.getCounts())for(int gap:LightPlan.Companion.getGaps()){
                LightPlan p=new LightPlan(red,green,n,gap);
                LightTrial t=new LightTrial(null,p);
                assert p.getTotal()==n*((red!=null && green!=null)?2:1);
                assert p.getRequestedMs()==n*((red==null?0:red)+(green==null?0:green))+(p.getTotal()-1)*gap;
                for(int i=0;i<p.getTotal();i++){
                    boolean r=red!=null && (green==null || i%2==0);
                    byte[] on=t.frame((byte)1,(byte)1);
                    assert on[5]==(r?20:24) && on[10]==1;
                    assert t.written(true,0)==(r?red:green);
                    byte[] off=t.frame((byte)1,(byte)2);
                    assert off[5]==on[5] && off[10]==0;
                    assert t.written(true,0)==(i+1==p.getTotal()?0:gap);
                }
                assert t.getStep()==LightTrial.Step.DONE;
                cases++;
            }
        }
        LightPlan p=new LightPlan(25,50,10,100);
        LightTrial t=new LightTrial(null,p);
        t.cancel(true);
        assert t.written(true,0)==0 && t.getStep()==LightTrial.Step.OFF;
        t.written(true,0);
        assert t.getStep()==LightTrial.Step.DONE;
        t=new LightTrial(null,p);
        t.written(true,0);t.cancel(false);
        assert t.getStep()==LightTrial.Step.OFF;
        t.written(true,0);
        assert t.getStep()==LightTrial.Step.DONE;
        t=new LightTrial(null,p);
        t.written(true,0);t.written(true,0);t.cancel(false);
        assert t.getStep()==LightTrial.Step.DONE;
        System.out.println("LightPlanCheck: "+cases+" sequences and cancellation OK");
    }
}
