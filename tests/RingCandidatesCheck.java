import io.github.raster0x2a.ringsynclink.*;
class RingCandidatesCheck {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        var list=new RingCandidates();
        String a="00:00:00:00:00:01", b="00:00:00:00:00:02", c="00:00:00:00:00:03";
        check(!list.add(null,"K100","登録",true));
        check(!list.add("invalid","K100","検出",true));
        check(list.add(a,"Other","登録",false));
        check(list.add(b,null,"検出",true));
        check(list.add(c,"k100","接続中",false));
        check(list.add(c.replace(':','-'),null,"検出",false));
        check(!list.add(c,"","検出",false));
        var rows=list.sorted();
        check(rows.size()==3);
        check(rows.get(0).getAddress().equals(c));
        check(rows.get(0).getName().equals("k100"));
        check(rows.get(0).getSources().size()==2);
        check(rows.get(1).getAddress().equals(b));
        check(rows.get(2).getAddress().equals(a));
        System.out.println("RingCandidatesCheck OK");
    }
}
