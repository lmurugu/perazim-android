import org.perazimchurch.app.domain.reading.JourneyPathProgress;
import java.util.Arrays;
class JourneyPathProgressCheck {
 static void check(int path,int prayer,int read,int reflect,int prayed){
  int[] actual=JourneyPathProgress.percentages(path,prayer);
  if(!Arrays.equals(actual,new int[]{read,reflect,prayed}))throw new AssertionError(Arrays.toString(actual));
 }
 public static void main(String[] a){
  check(1,0,0,0,0);check(2,0,100,0,0);check(3,1,100,100,33);
  check(3,2,100,100,67);check(3,3,100,100,100);check(4,0,100,100,100);
  check(-5,-2,0,0,0);check(1,12,0,0,100);
  System.out.println("8 checkpoint and bounds checks passed.");
 }
}
