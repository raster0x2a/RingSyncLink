import io.github.raster0x2a.ringsynclink.*;
class LightTrialCheck {
    public static void main(String[] args){
        LightTrial t=new LightTrial();
        int[] code={170,20,20,24,24,20,20,24,24,170}, value={1,1,0,1,0,1,0,1,0,1}, delays={1000,1000,500,1000,500,1000,500,1000,850,0};
        for(int i=0;i<code.length;i++){
            byte[] b=t.frame((byte)4,(byte)i);
            assert (b[5]&255)==code[i] && b[10]==value[i];
            assert t.written(true,450)==delays[i];
        }
        assert t.getStep()==LightTrial.Step.DONE && !t.getFailed();
        t=new LightTrial();
        t.written(true,0);t.written(false,0);
        assert t.getStep()==LightTrial.Step.OFF;
        t.written(true,0);
        assert t.getStep()==LightTrial.Step.DONE && t.getFailed();
        t=new LightTrial(Metric.HEART);
        assert t.frame((byte)0,(byte)1)[10]==0;
        assert t.written(false,0)==120 && t.written(false,0)==120 && t.written(false,0)==0;
        assert t.getStep()==LightTrial.Step.DONE;
        assert AlarmRuleKt.alarmCountdown(59000).endsWith("1分未満");
        assert AlarmRuleKt.alarmCountdown(90000000).endsWith("1日1時間");
        assert AlarmRuleKt.alarmCountdown(3660000).endsWith("1時間1分");
        System.out.println("LightTrialCheck OK");
    }
}
