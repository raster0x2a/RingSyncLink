import io.github.raster0x2a.ringsynclink.MotionStats;

class MotionCheck {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        MotionStats m=new MotionStats();
        byte[] p={83,0,8,0,21,0};
        m.add(-1,p);
        m.add(0,p);
        m.add(4999,p);
        m.add(5000,new byte[]{-1,-1,0,-128,0,0});
        m.add(9999,new byte[]{1,0,-1,127,0,-1});
        m.add(5000,new byte[5]);
        m.add(10000,p);
        String report=m.describe();
        check(report.contains("前半  2件") && report.contains("後半  2件"));
        check(report.contains("83〜83 / 8〜8 / 21〜21"));
        check(report.contains("0.0 / 0.0 / 0.0"));
        check(report.contains("2.0 / 65535.0 / 256.0"));
        System.out.println("Motion timing, signed values, change averages and invalid lengths passed");
    }
}
