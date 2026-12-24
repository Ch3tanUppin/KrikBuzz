package live;

import com.mongodb.client.*;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.MongoWriteException;
import static com.mongodb.client.model.Filters.*;
import static com.mongodb.client.model.Sorts.*;
import static com.mongodb.client.model.Updates.set;
import org.bson.Document;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.security.crypto.bcrypt.BCrypt;
import org.springframework.http.HttpStatus;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.security.*;
import java.nio.charset.StandardCharsets;

@SpringBootApplication
@EnableScheduling
@RestController
@RequestMapping("/api")
public class Game {
    @org.springframework.context.annotation.Bean
    org.springframework.web.servlet.config.annotation.WebMvcConfigurer frontendCors(){
        return new org.springframework.web.servlet.config.annotation.WebMvcConfigurer(){
            @Override public void addCorsMappings(org.springframework.web.servlet.config.annotation.CorsRegistry registry){
                String origin=env("FRONTEND_ORIGIN","");
                if(!origin.isBlank()) registry.addMapping("/api/**").allowedOrigins(origin)
                    .allowedMethods("GET","POST").allowedHeaders("Authorization","Content-Type");
            }
        };
    }
    final boolean replica=Boolean.parseBoolean(env("REPLICA","false"));
    final MongoCollection<Document> summaries() {return db.getCollection("summaries");}
    public static void main(String[] args){ SpringApplication.run(Game.class,args); }
    static String env(String key,String fallback){return System.getenv().getOrDefault(key,fallback);}
    final MongoClient mongo=MongoClients.create(env("MONGO_URI","mongodb://127.0.0.1:27018"));
    final MongoDatabase db=mongo.getDatabase(env("MONGO_DB","krikbuzz"));
    final MongoCollection<Document> balls=db.getCollection("balls"), users=db.getCollection("users"),
        picks=db.getCollection("predictions"), chats=db.getCollection("chat"), sessions=db.getCollection("sessions");
    volatile Document last;
    volatile Consumer<Object> broadcast=data->{};
    final Executor ai=Executors.newFixedThreadPool(3);
    final Map<String,Deque<Long>> limits=new ConcurrentHashMap<>();

    public Game(){
        balls.createIndex(ascending("seq"),new IndexOptions().unique(true));
        users.createIndex(ascending("email"),new IndexOptions().unique(true));
        picks.createIndex(ascending("innings","over","user"),new IndexOptions().unique(true));
        sessions.createIndex(ascending("expires"),new IndexOptions().expireAfter(0L,TimeUnit.SECONDS));
        last=balls.find().sort(descending("seq")).first();
        if(replica){
            if(last==null || env("REDIS_URL","").isBlank()) throw new IllegalStateException("Start writer and Redis first");
            return;
        }
        for(var b:balls.find(eq("complete",true))) settle(b);
        String password=env("ADMIN_PASSWORD","");
        if(password.length()>=12 && users.find(eq("role","admin")).first()==null)
            register(env("ADMIN_EMAIL","admin@krikbuzz.local"),password,"Admin","admin");
        if(last==null) tick();
        var previous=balls.find(eq("ended",true)).sort(descending("seq")).first();
        if(previous!=null && summaries().find(eq("_id",previous.get("innings"))).first()==null)
            ai.execute(()->summarize(previous));
    }
    static void check(boolean ok,int code,String msg){
        if(!ok) throw new ResponseStatusException(HttpStatus.valueOf(code),msg);
    }
    static String field(Map<String,String> body,String key,int max){
        String value=body.get(key);
        check(value!=null && !value.isBlank() && value.length()<=max,400,"Invalid "+key);
        return key.equals("password")?value:value.strip();
    }
    @ModelAttribute void validateMatch(@PathVariable(required=false) String id){
        check(id==null || id.equals("demo"),404,"Unknown match");
    }
    @GetMapping("/health") Object health(){return Map.of("status","ok");}
    Document register(String email,String password,String name,String role){
        check(email.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+") && password.length()>=8 &&
            password.getBytes(StandardCharsets.UTF_8).length<=72,400,"Check email and password (8–72 bytes)");
        var user=new Document("_id",UUID.randomUUID().toString()).append("email",email)
            .append("hash",BCrypt.hashpw(password,BCrypt.gensalt(11))).append("name",name).append("role",role);
        try{ users.insertOne(user); }catch(MongoWriteException e){check(false,409,"Email already registered");}
        return user;
    }
    static String digest(String token){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    @PostMapping("/auth/{action}") Object auth(@PathVariable String action,@RequestBody Map<String,String> body){
        String email=field(body,"email",254).toLowerCase(Locale.ROOT), password=field(body,"password",72);
        Document u;
        if(action.equals("signup")) u=register(email,password,field(body,"name",40),"fan");
        else {
            check(action.equals("login"),404,"Unknown action");
            u=users.find(eq("email",email)).first();
            check(u!=null && password.getBytes(StandardCharsets.UTF_8).length<=72 && BCrypt.checkpw(password,u.getString("hash")),401,"Invalid credentials");
        }
        String token=UUID.randomUUID().toString()+UUID.randomUUID();
        sessions.insertOne(new Document("_id",digest(token)).append("user",u.get("_id"))
            .append("expires",new Date(System.currentTimeMillis()+86400000)));
        return Map.of("token",token,"user",Map.of("id",u.get("_id"),"email",email,"role",u.get("role"),"name",u.get("name")));
    }
    Document fan(String header){
        check(header.startsWith("Bearer "),401,"Sign in first");
        var session=sessions.find(and(eq("_id",digest(header.substring(7))),gt("expires",new Date()))).first();
        check(session!=null,401,"Session expired");
        return users.find(eq("_id",session.get("user"))).first();
    }
    @GetMapping("/matches") Object matches(){
        return List.of(Map.of("id","demo","score",last,"ai",Brain.enabled()));
    }
    List<Document> history(int since){
        return balls.find(gt("seq",since)).projection(new Document("_id",0)).sort(ascending("seq")).into(new ArrayList<>());
    }
    @GetMapping("/matches/{id}/balls") Object historyApi(@RequestParam(defaultValue="0") int since){
        return Map.of("balls",history(since));
    }
    @Scheduled(fixedRate=2500,initialDelay=2500)
    public synchronized void tick(){
        if(replica) return;
        int[] events={0,0,0,1,1,1,1,2,2,3,4,4,6,-1,-2};
        Document b=Cricket.next(last,events[ThreadLocalRandom.current().nextInt(events.length)]);
        b.put("_id",b.get("seq"));
        balls.insertOne(b);
        b.remove("_id");
        last=b;
        broadcast.accept(b);
        if(Brain.enabled()) ai.execute(()->comment(b));
        if(b.getBoolean("ended")) ai.execute(()->summarize(b));
        if(b.getBoolean("complete")){
            settle(b);
            broadcast.accept(Map.of("type","leaderboard","rows",board()));
        }
    }
    @GetMapping("/matches/{id}/summary") Object summary(){
        Document row=summaries().find().sort(descending("_id")).first();
        return row==null?Map.of("highlights",List.of()):row;
    }
    void summarize(Document b){
        var innings=balls.find(eq("innings",b.get("innings"))).sort(ascending("seq")).into(new ArrayList<>());
        Document report=Brain.summary(b,innings);
        summaries().replaceOne(eq("_id",b.get("innings")),report,new com.mongodb.client.model.ReplaceOptions().upsert(true));
        broadcast.accept(report);
    }
    void comment(Document b){
        String line=Brain.line(b);
        balls.updateOne(eq("seq",b.get("seq")),set("commentary",line));
        broadcast.accept(Map.of("type","commentary","seq",b.get("seq"),"commentary",line));
    }
    @PostMapping("/matches/{id}/simulate") Object simulate(@RequestHeader(defaultValue="") String authorization){
        check(!replica,503,"Use writer");
        check("admin".equals(fan(authorization).get("role")),403,"Admin only");
        tick(); return last;
    }
    record Pick(int innings,int over,String bucket){}
    @PostMapping("/matches/{id}/predictions") synchronized Object predict(@RequestHeader(defaultValue="") String authorization,@RequestBody Pick pick){
        check(!replica,503,"Use writer");
        var user=fan(authorization);
        check(pick.bucket!=null && Cricket.buckets.contains(pick.bucket),400,"Invalid bucket");
        boolean next=last.getBoolean("ended") || last.getInteger("over")==5;
        check(pick.innings==last.getInteger("innings")+(next?1:0) && pick.over==(next?1:last.getInteger("over")+1),409,"Over locked or unavailable");
        Document p=new Document("innings",pick.innings).append("over",pick.over).append("bucket",pick.bucket)
            .append("user",user.get("_id")).append("name",user.get("name")).append("points",0);
        try{picks.insertOne(p);}catch(MongoWriteException e){check(false,409,"Already predicted");}
        p.remove("_id");return p;
    }
    void settle(Document b){
        for(String bucket:Cricket.buckets)
            picks.updateMany(and(eq("innings",b.get("innings")),eq("over",b.get("over")),eq("bucket",bucket)),
                set("points",Cricket.points(b.getInteger("overRuns"),bucket)));
    }
    @GetMapping("/matches/{id}/leaderboard") List<Document> board(){
        return picks.aggregate(List.of(Document.parse("{ $group: { _id: '$user', name: {$first:'$name'}, points: {$sum:'$points'} } }"),
            new Document("$sort",new Document("points",-1).append("_id",1)),new Document("$limit",100))).into(new ArrayList<>());
    }
    @GetMapping("/matches/{id}/chat") Object messages(){
        var list=chats.find().sort(descending("_id")).limit(50).into(new ArrayList<>());
        Collections.reverse(list);return list;
    }
    @PostMapping("/matches/{id}/chat") Object chat(@RequestHeader(defaultValue="") String authorization,@RequestBody Map<String,String> body){
        check(!replica,503,"Use writer");
        var user=fan(authorization);
        String text=field(body,"text",300);
        var q=limits.computeIfAbsent(user.getString("_id"),k->new ArrayDeque<>());
        synchronized(q){
            long now=System.currentTimeMillis();
            while(!q.isEmpty() && q.peek()<=now-10000) q.remove();
            check(q.size()<5,429,"Five messages per ten seconds"); q.add(now);
        }
        check(Brain.safe(text),422,"Please keep chat respectful");
        var msg=new Document("type","chat").append("name",user.get("name")).append("text",text)
            .append("time",System.currentTimeMillis()).append("_id",new org.bson.types.ObjectId().toHexString());
        chats.insertOne(msg);broadcast.accept(msg);return msg;
    }
    @PostMapping("/matches/{id}/ask") Object ask(@RequestBody Map<String,String> body){
        return Map.of("answer",Brain.answer(field(body,"question",240),last));
    }
}
