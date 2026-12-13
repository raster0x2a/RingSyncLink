import io.github.raster0x2a.ringsynclink.FindTrial;
import java.util.*;
class FindTrialCheck {
    static void check(boolean v){if(!v)throw new AssertionError();}
    public static void main(String[] args){
        FindTrial f=new FindTrial();
        for(int n=0;n<10;n++){
            Set<Integer> seen=new HashSet<>();
            f.begin();f.cancel();
            for(int j=0;j<3;j++){
                int d=f.begin();
                check(!f.valid() && seen.add(d));
                f.setWrites(d==0?1:2);
                if(d!=0){
                    f.setElapsed(d+51);
                    check(!f.valid());
                    f.setElapsed(d+1);
                }
                check(f.valid());
                f.answer(7,0);
                check(f.getRunning());
                f.answer(j,1);
                f.answer(j,1);
                check(!f.getRunning());
            }
            check(seen.equals(Set.of(0,150,800)));
        }
        check(f.getCompleted()==30 && f.report().lines().count()==18);
        check(f.report().contains("初回 同じ") && f.report().contains("停止なし"));
        System.out.println("FindTrialCheck OK");
    }
}
