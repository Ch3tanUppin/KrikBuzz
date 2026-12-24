package live;

import org.junit.jupiter.api.Test;
import org.bson.Document;
import static org.junit.jupiter.api.Assertions.*;

class CricketTest {
    @Test void wideAndStrike(){
        Document b=Cricket.next(null,-1);
        assertEquals("0.0",b.get("overs"));
        assertEquals(1,b.get("total"));
        b=Cricket.next(b,1);
        assertEquals(12.0,b.get("runRate"));
        b=Cricket.next(b,-2);
        assertEquals("Gill",b.get("batter"));
        assertEquals(1,b.get("wickets"));
        assertEquals("Sharma",Cricket.next(b,0).get("batter"));
    }
    @Test void chaseAndLoop(){
        Document b=null;
        for(int i=0;i<30;i++) b=Cricket.next(b,0);
        assertTrue(b.getBoolean("ended"));
        b=Cricket.next(b,-1);
        assertTrue(b.getBoolean("ended"));
        assertEquals(1,b.get("target"));
        b=Cricket.next(b,4);
        assertEquals(3,b.get("innings"));
        assertEquals(32,b.get("seq"));
        assertEquals(4,b.get("overRuns"));
    }
    @Test void buckets(){
        assertEquals(10,Cricket.points(5,"0-5"));
        assertEquals(3,Cricket.points(6,"0-5"));
        assertEquals(10,Cricket.points(10,"6-10"));
        assertEquals(0,Cricket.points(11,"0-5"));
    }
}
