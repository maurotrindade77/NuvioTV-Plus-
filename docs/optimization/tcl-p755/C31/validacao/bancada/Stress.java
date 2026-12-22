import org.junit.runner.*;
public class Stress {
 public static void main(String[] args) throws Exception {
  int errors=0, rounds=Integer.parseInt(args[0]);
  JUnitCore j=new JUnitCore();
  var t=Class.forName("com.nuvio.tv.ui.screens.player.ParallelRangeChunkLeaseTest");
  Request r=Request.method(t,"paced reader stays correct while sessions are torn down repeatedly");
  for (int i=1;i<=rounds;i++) {
   var v=j.run(r);
   if (v.getRunCount()!=1 || v.getFailureCount()!=0) {
    System.out.println("failed round "+i+" "+v.getFailures());
    errors++;
   }
   if (i%20==0) System.out.println(i+" rounds, errors="+errors);
  }
  System.exit(errors==0 ? 0 : 1);
 }
}
