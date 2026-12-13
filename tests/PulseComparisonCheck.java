import io.github.raster0x2a.ringsynclink.PulseComparison;

class PulseComparisonCheck {
    static void check(boolean pass){if(!pass) throw new AssertionError();}
    public static void main(String[] args){
        PulseComparison p=new PulseComparison();
        for(boolean first:new boolean[]{true,false}){
            for(int i=0;i<4;i++){
                p.begin(first);
                p.answer(i);
                check(p.getRunning() && !p.getReady());
                p.setCutMs(151);
                p.setWrites(3);
                p.complete();
                check(p.getReady());
                p.answer(i);
                p.answer(i);
                check(!p.getRunning() && !p.getReady());
            }
        }
        check(p.summary().contains("比較 8組") && p.summary().contains("150 ms設定 2  /  通常 2"));
        check(p.summary().contains("同じ 2  /  判定不能 2"));
        p.begin(true); p.setCutMs(150); p.setWrites(2); p.complete();
        check(!p.getReady());
        p.begin(false); p.setCutMs(220); p.setWrites(3); p.complete();
        check(!p.getReady());
        p.begin(false); p.cancel(); p.complete();
        check(p.summary().contains("中断 3組"));
        System.out.println("PulseComparisonCheck OK");
    }
}
