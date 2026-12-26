import io.github.raster0x2a.ringsynclink.*;
import java.util.*;
import java.time.*;
class PortableCheck {
    static void reject(Runnable r){try{r.run();throw new AssertionError();}catch(RuntimeException ok){}}
    public static void main(String[] args){
        var app=new AppRule("org.example.app",3,1300,60,List.of(1500,3300));
        var alarm=new AlarmRule(UUID.randomUUID().toString(),LocalDate.of(2026,12,14),LocalTime.of(8,30),31,5,true);
        var d=new DeviceConfig(20,true,false,true,15,false);
        var p=new Portable(1,true,false,1320,420,2,List.of(app),List.of(alarm),d);
        var codec=Portable.Companion;
        String txt=p.encode();
        assert codec.decode(txt).equals(p);
        var bare=new Portable(0,false,false,0,0,0,List.of(),List.of(),null);
        assert codec.decode(bare.encode()).equals(bare);
        reject(()->codec.decode(txt.replace("1300","1350")));
        reject(()->codec.decode(txt.substring(0,txt.length()-1)));
        reject(()->codec.decode("x".repeat(524289)));
        reject(()->new AppRule("a|b",2,1300,0,List.of()));
        reject(()->new AppRule("a",5,1300,0,List.of(1500)));
        reject(()->new DeviceConfig(100,false,false,false,1,false));
        reject(()->new Portable(1,true,false,0,0,1,List.of(app,app),List.of(),null));
        System.out.println("Portable settings OK");
    }
}
