import io.github.raster0x2a.ringsynclink.*;
class VideoRecoveryCheck {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        VideoRecovery recovery=new VideoRecovery();
        check(VideoRecovery.Companion.saved(null)==null);
        check(VideoRecovery.Companion.saved("invalid")==null);
        for(VideoMode mode:VideoMode.values())check(VideoRecovery.Companion.saved(mode.name())==mode);
        check(recovery.take(1000) && recovery.take(8000) && recovery.take(25000));
        check(!recovery.take(26000) && recovery.cooldown(26000)==95000);
        check(!recovery.take(120999) && recovery.take(121000));
        check(!recovery.take(121001));
        recovery.reset();
        check(recovery.take(121002));
        check(recovery.cooldown(300000)==0);
        System.out.println("VideoRecoveryCheck OK");
    }
}
