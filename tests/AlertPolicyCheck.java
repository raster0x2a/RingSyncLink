import io.github.raster0x2a.ringsynclink.AlertPolicy;

class AlertPolicyCheck {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        var p=new AlertPolicy();
        check(p.exclusion(true,false,true,0,true,true)!=null);
        check(p.exclusion(false,false,true,3,false)!=null);
        check(p.exclusion(false,false,true,3,false,true)==null);
        check(p.exclusion(false,true,true,3,true)!=null);
        check(p.exclusion(false,false,false,3,true)!=null);
        check(p.exclusion(false,false,true,2,true)!=null);
        check(p.exclusion(true,false,true,2,true)==null);
        check(!p.accept(0,1,false,true,true));
        check(!p.accept(0,1,true,false,true));
        check(!p.accept(0,1,true,true,false));
        check(p.accept(0,1,true,true,true));
        check(!p.accept(1999,2,true,true,true));
        check(p.accept(2000,2,true,true,true));
        check(!p.accept(4999,1,true,true,true));
        check(p.accept(5000,1,true,true,true));
        System.out.println("Alert policy and duplicate suppression OK");
    }
}
