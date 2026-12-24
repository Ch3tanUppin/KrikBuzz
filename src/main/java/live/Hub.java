package live;

import java.util.*;
import java.util.concurrent.*;
import redis.clients.jedis.*;
import java.net.URI;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.*;
import org.springframework.web.socket.config.annotation.*;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.util.UriComponentsBuilder;
import com.fasterxml.jackson.databind.ObjectMapper;

@Component
@EnableWebSocket
class Hub extends TextWebSocketHandler implements WebSocketConfigurer {
    final Game game;
    final ObjectMapper mapper;
    final Executor pool = Executors.newCachedThreadPool();
    final Map<WebSocketSession,Peer> peers = new ConcurrentHashMap<>();
    Hub(Game game,ObjectMapper mapper) {
        this.game=game;
        this.mapper=mapper;
        String url=Game.env("REDIS_URL","");
        if(url.isBlank()) game.broadcast=this::publish;
        else if(game.replica) pool.execute(()->subscribe(URI.create(url)));
        else {
            JedisPooled redis=new JedisPooled(URI.create(url));
            Executor outgoing=Executors.newSingleThreadExecutor();
            game.broadcast=data->{
                publish(data);
                outgoing.execute(()->{
                    try {redis.publish("krikbuzz:"+game.db.getName(),mapper.writeValueAsString(data));}
                    catch(Exception e){System.err.println("Redis publish failed");}
                });
            };
        }
    }
    void subscribe(URI uri){
        while(!Thread.currentThread().isInterrupted()){
            try(Jedis redis=new Jedis(uri)){
                redis.subscribe(new JedisPubSub(){
                    public void onMessage(String channel,String payload){
                        var event=org.bson.Document.parse(payload);
                        if("ball".equals(event.get("type"))) catchUp();
                        else publish(event);
                    }
                },"krikbuzz:"+game.db.getName());
            } catch(Exception e){
                try{Thread.sleep(500);}catch(InterruptedException stop){return;}
            }
        }
    }
    // Pub/sub is transient. Reconcile the durable sequence even after a lost notification.
    @Scheduled(fixedDelay=500)
    public void catchUp(){
        if(!game.replica) return;
        synchronized(game){
            for(var ball:game.history(game.last.getInteger("seq"))){
                game.last=ball;
                publish(ball);
            }
        }
    }
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        var endpoint=registry.addHandler(this,"/ws");
        String origin=Game.env("FRONTEND_ORIGIN","");
        if(!origin.isBlank()) endpoint.setAllowedOrigins(origin);
    }
    class Peer {
        final WebSocketSession socket;
        CompletableFuture<Void> tail=CompletableFuture.completedFuture(null);
        int queued;
        void replay(int since,int through){
            tail=CompletableFuture.runAsync(()->{
                try(var cursor=game.balls.find(com.mongodb.client.model.Filters.and(
                        com.mongodb.client.model.Filters.gt("seq",since),
                        com.mongodb.client.model.Filters.lte("seq",through)))
                        .projection(new org.bson.Document("_id",0))
                        .sort(com.mongodb.client.model.Sorts.ascending("seq")).iterator()){
                    while(socket.isOpen() && cursor.hasNext())
                        socket.sendMessage(new TextMessage(mapper.writeValueAsString(cursor.next())));
                }catch(Exception ex){drop();}
            },pool);
        }
        Peer(WebSocketSession s){socket=s;}
        synchronized void send(TextMessage m){
            if(++queued>4096){ pool.execute(this::drop); return; }
            tail=tail.thenRunAsync(()->{
                try { if(socket.isOpen()) socket.sendMessage(m); }
                catch(Exception ex){drop();}
                finally { synchronized(this){queued--;} }
            },pool);
        }
        void drop(){
            peers.remove(socket);
            try {socket.close();} catch(Exception ignored){}
        }
    }
    public void afterConnectionEstablished(WebSocketSession socket) throws Exception {
        var query=UriComponentsBuilder.fromUri(socket.getUri()).build().getQueryParams();
        if(!"demo".equals(query.getFirst("matchId"))){socket.close(CloseStatus.BAD_DATA);return;}
        int since=Integer.parseInt(Optional.ofNullable(query.getFirst("since")).orElse("0"));
        Peer peer=new Peer(socket);
        // Capture the cutoff and enqueue a streaming replay before live messages.
        synchronized(game){
            synchronized(peer){
                peers.put(socket,peer);
                peer.replay(since,game.last.getInteger("seq"));
            }
        }
    }
    public void afterConnectionClosed(WebSocketSession socket,CloseStatus status){peers.remove(socket);}
    void publish(Object data){
        try {
            var message=new TextMessage(mapper.writeValueAsString(data));
            peers.values().forEach(p->p.send(message));
        } catch(Exception e){throw new IllegalStateException(e);}
    }
}
