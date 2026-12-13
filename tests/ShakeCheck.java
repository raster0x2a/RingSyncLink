import io.github.raster0x2a.ringsynclink.ShakeDetector;

class ShakeCheck {
    static void test(int pattern, int expected) {
        ShakeDetector detector = new ShakeDetector();
        for(int ms=0; ms<20000; ms+=25) {
            if(pattern==3 && ms<4000) continue;
            if(pattern==4 && ms>=4250 && ms<4800) continue;
            boolean moving = switch(pattern) {
                case 1,3 -> ms/4000%2==1;
                case 2 -> ms>=4000;
                case 4 -> ms>=4000 && ms<5000;
                default -> false;
            };
            byte x=(byte)((ms/25%2)*(moving?20:1));
            detector.add(ms,new byte[]{x,0,0,0,0,0});
        }
        detector.finish();
        if(detector.getCount()!=expected || (pattern==1 && !detector.summary().contains("1 / 0 / 1 / 0")))
            throw new AssertionError(pattern+" "+detector.summary());
    }
    public static void main(String[] args){
        test(0,0);
        test(1,2);
        test(2,1);
        test(3,0);
        test(4,0);
        System.out.println("ShakeCheck OK");
    }
}
