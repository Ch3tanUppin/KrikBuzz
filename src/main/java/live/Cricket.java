package live;

import org.bson.Document;
import java.util.*;

class Cricket {
    static final List<String> buckets = List.of("0-5","6-10","11+");
    static final String[] players = "Rao Gill Sharma Iyer Pant Singh Roy Patel Kumar Shah Das Khan Ali Dev Nair Jain Sen Kapoor Malik Gupta Bose Verma".split(" ");

    static int points(int runs, String pick) {
        int actual = runs < 6 ? 0 : runs <= 10 ? 1 : 2;
        return new int[]{10,3,0}[Math.abs(actual - buckets.indexOf(pick))];
    }

    // -1 is a wide, -2 a wicket. A snapshot holds everything needed for restart.
    static Document next(Document old, int event) {
        boolean fresh = old == null || old.getBoolean("ended");
        int innings = old == null ? 1 : old.getInteger("innings") + (fresh ? 1 : 0);
        int previous = fresh ? 0 : old.getInteger("legalBalls");
        int legal = previous + (event == -1 ? 0 : 1);
        int over = previous / 6 + 1;
        int runs = event == -1 ? 1 : Math.max(event,0);
        int total = runs + (fresh ? 0 : old.getInteger("total"));
        int wickets = (fresh ? 0 : old.getInteger("wickets")) + (event == -2 ? 1 : 0);
        boolean chase = innings % 2 == 0;
        int target = !chase ? 0 : fresh ? old.getInteger("total")+1 : old.getInteger("target");
        boolean ended = legal == 30 || wickets == 10 || (chase && total >= target);
        boolean complete = ended || (legal != previous && legal % 6 == 0);
        int overRuns = runs + (fresh || old.getBoolean("complete") ? 0 : old.getInteger("overRuns"));
        int a = fresh ? 0 : old.getInteger("strike"), b = fresh ? 1 : old.getInteger("other");
        String batter = players[a + (chase ? 11 : 0)];
        Document scores = fresh ? new Document() : new Document(old.get("scores", Document.class));
        scores.put(batter,scores.getInteger(batter,0)+Math.max(event,0));
        if (event == -2) a = wickets+1;
        if ((event > 0 && event % 2 == 1) != complete) { int tmp=a; a=b; b=tmp; }
        String result = switch(event) {
            case -2 -> "OUT"; case -1 -> "Wd"; default -> ""+event;
        };
        String line = switch(event) {
            case -2 -> batter+" is out!";
            case -1 -> "Wide. One extra for the batting side.";
            case 0 -> "Dot ball to "+batter+".";
            default -> batter+" scores "+runs+(runs==1?" run.":" runs.");
        };
        return new Document("type","ball").append("matchId","demo")
            .append("seq",old==null?1:old.getInteger("seq")+1).append("time",System.currentTimeMillis())
            .append("innings",innings).append("team",chase?"Chennai":"Mumbai").append("target",target)
            .append("over",over).append("ball",previous%6+1).append("legal",event!=-1)
            .append("legalBalls",legal).append("overs",legal/6+"."+legal%6)
            .append("runRate",legal==0?0.0:Math.round(total*600.0/legal)/100.0)
            .append("runs",runs).append("result",result).append("wicket",event==-2)
            .append("total",total).append("wickets",wickets).append("overRuns",overRuns)
            .append("complete",complete).append("ended",ended).append("batter",batter)
            .append("strike",a).append("other",b).append("scores",scores).append("commentary",line);
    }
}
