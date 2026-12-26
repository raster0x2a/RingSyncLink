import io.github.raster0x2a.ringsynclink.*;
class LinkMetricsCheck{
 public static void main(String[] args){
    var m=new LinkMetrics();
    m.failed("GATT",false,50);
    assert m.recovered(100)==null;
    m.failed("電波確認",true,100);
    m.failed("GATT",false,800);
    assert m.recovered(1100)==1000;
    assert m.recovered(1200)==null;
    for(int i=0;i<101;i++){m.failed("書込",true,100);m.recovered(5100);}
    assert m.report(5200).contains("100回");
    m.reset();assert !m.report(5500).contains("復帰");
    assert LinkProfile.ECO.getRssi()>LinkProfile.STANDARD.getRssi();
    System.out.println("Link metrics OK");
 }
}
