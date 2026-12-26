import io.github.raster0x2a.ringsynclink.*;
import java.util.*;
class ReadingSummaryCheck{
 public static void main(String[] args){
    var points=List.of(new Reading(1,250),new Reading(2,80),new Reading(3,86),new Reading(4,65),new Reading(5,100));
    var even=HealthDataKt.summarizeReadings(points,3,1);
    assert even.getMedian()==83 && even.getMean()==83 && even.getCount()==2;
    var odd=HealthDataKt.summarizeReadings(points,4,2);
    assert odd.getMedian()==80 && odd.getMin()==65 && odd.getMax()==86;
    assert HealthDataKt.summarizeReadings(points,9,2)==null;
    System.out.println("Reading windows, median and average OK");
 }
}
