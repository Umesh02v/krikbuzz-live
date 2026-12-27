package app;
import static app.Auth.err;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.socket.*;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.util.UriComponentsBuilder;

@RestController
public class Game extends TextWebSocketHandler {
  static final String[] BAT={"R. Iyer","K. Menon","A. Khan","S. Rao","D. Pillai","V. Shetty","M. Das","J. Thomas","P. Nair","H. Gill","T. Bose"};
  static final String[] BOWL={"Z. Ali","N. Kumar","B. Singh","C. Joseph","L. Yadav"};
  private final JdbcTemplate db; private final Auth auth; private final Ai ai;
  private final ObjectMapper om=new ObjectMapper(); private final Random rnd=new Random();
  private final Map<String,Client> fans=new ConcurrentHashMap<>();
  private final Map<Long,Deque<Long>> rate=new ConcurrentHashMap<>();
  private final ExecutorService pool=new ThreadPoolExecutor(2,2,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(10),new ThreadPoolExecutor.DiscardOldestPolicy());
  @Value("${app.redis}") boolean useRedis; @Value("${app.simulator}") boolean simulator;
  @org.springframework.beans.factory.annotation.Autowired StringRedisTemplate redis;
  Game(JdbcTemplate db,Auth auth,Ai ai){this.db=db;this.auth=auth;this.ai=ai;}

  private static int num(Map<String,Object> m,String k){ return m.get(k)==null?0:((Number)m.get(k)).intValue(); }
  private List<Map<String,Object>> balls(String where,Object... a){
    return db.queryForList("select 'ball' as \"type\",seq,innings,over_no as \"over\",ball_no as ball,batter,bowler,runs,extra,wicket,legal,commentary from balls where "+where+" order by seq",a);
  }
  private Map<String,Object> totals(){
    return db.queryForMap("select coalesce(max(seq),0) seq,coalesce(max(innings),1) innings,coalesce(sum(runs),0) runs,coalesce(sum(wicket),0) wickets,coalesce(sum(legal),0) legal from balls where innings=(select coalesce(max(innings),1) from balls)");
  }
  private static boolean ended(Map<String,Object> t){ return num(t,"wickets")>=10||num(t,"legal")>=120; }
  private int[] next(){
    var t=totals(); int i=num(t,"innings");
    if(num(t,"seq")==0) return new int[]{1,1};
    if(ended(t)) return new int[]{i+1,1};
    Integer o=db.queryForObject("select max(over_no) from balls where innings=?",Integer.class,i);
    return o>=20?new int[]{i+1,1}:new int[]{i,o+1};
  }
  private Map<String,Object> score(){
    var t=totals(); int l=num(t,"legal"); int[] n=next();
    var m=new LinkedHashMap<String,Object>(t);
    m.put("type","score"); m.put("id","demo"); m.put("title","Chennai Comets v Mumbai Mariners");
    m.put("overs",l/6+"."+l%6); m.put("runRate",l==0?0:Math.round(num(t,"runs")*600.0/l)/100.0);
    m.put("next",Map.of("innings",n[0],"over",n[1]));
    m.put("crowd",db.queryForList("select bucket,count(*) fans from predictions where innings=? and over_no=? group by bucket",n[0],n[1]));
    return m;
  }

  @Scheduled(fixedRate=2500) public void tick(){ if(simulator) bowl(); }
  public synchronized void bowl(){
    var t=totals(); int inn=num(t,"innings");
    if(num(t,"seq")>0&&ended(t)) inn++;
    int s=0,ns=1,nx=2,legal=0;
    for(var b:balls("innings=?",inn)){
      if(num(b,"wicket")==1) s=nx++; else if(num(b,"legal")==1&&num(b,"runs")%2==1){int x=s;s=ns;ns=x;}
      if(num(b,"legal")==1&&++legal%6==0){int x=s;s=ns;ns=x;}
    }
    int roll=rnd.nextInt(100);
    int extra=roll<4?1:0, wicket=roll>=4&&roll<9?1:0;
    int runs=extra==1?1:wicket==1?0:roll<40?0:roll<70?1:roll<80?2:roll<82?3:roll<93?4:6;
    int seq=db.queryForObject("select coalesce(max(seq),0)+1 from balls",Integer.class);
    int over=legal/6+1;
    var b=new LinkedHashMap<String,Object>(Map.of("batter",BAT[Math.min(s,10)],"bowler",BOWL[(over-1)%5],"runs",runs,"extra",extra,"wicket",wicket));
    db.update("insert into balls values(?,?,?,?,?,?,?,?,?,?,null)",seq,inn,over,legal%6+1,b.get("batter"),b.get("bowler"),runs,extra,wicket,1-extra);
    broadcast(balls("seq=?",seq).get(0));
    var after=totals();
    if((extra==0&&(legal+1)%6==0)||ended(after)) settle(inn,over);
    if(ended(after)) summarise(inn);
    broadcast(score());
    pool.execute(()->{ String c=ai.commentary(b); db.update("update balls set commentary=? where seq=?",c,seq); broadcast(Map.of("type","commentary","seq",seq,"text",c)); });
  }
  private void settle(int inn,int over){
    int r=db.queryForObject("select sum(runs) from balls where innings=? and over_no=?",Integer.class,inn,over);
    int real=r<=5?0:r<=10?1:2;
    db.update("update predictions set points=case abs(case bucket when '0-5' then 0 when '6-10' then 1 else 2 end - ?) when 0 then 10 when 1 then 3 else 0 end where innings=? and over_no=?",real,inn,over);
  }

  private String json(Object o){ try{return om.writeValueAsString(o);}catch(Exception e){throw new IllegalStateException(e);} }
  /** One ordered queue per fan, so a slow phone never delays the others. */
  private final ExecutorService out=Executors.newCachedThreadPool();
  private class Client {
    final WebSocketSession s; int last; final Queue<String> q=new ConcurrentLinkedQueue<>(); final java.util.concurrent.atomic.AtomicBoolean busy=new java.util.concurrent.atomic.AtomicBoolean();
    Client(WebSocketSession s){this.s=s;}
    void send(String m){ q.add(m); drain(); }
    /** Skips repeats and refills anything pub/sub dropped. */
    void ball(int seq,String m){
      if(seq<=last) return;
      if(seq>last+1) balls("seq>? and seq<?",last,seq).forEach(b->send(json(b)));
      last=seq; send(m);
    }
    void drain(){
      if(!busy.compareAndSet(false,true)) return;
      out.execute(()->{
        try{ String m; while((m=q.poll())!=null) s.sendMessage(new TextMessage(m)); }
        catch(Exception e){ fans.remove(s.getId()); q.clear(); }
        finally{ busy.set(false); if(!q.isEmpty()) drain(); }
      });
    }
  }
  private Map<String,Object> totalMax(){ return db.queryForMap("select coalesce(max(seq),0) m from balls"); }
  private void broadcast(Object o){ if(useRedis) redis.convertAndSend("kb",json(o)); else receive(json(o)); }
  synchronized void receive(String m){
    if(m.equals("bowl")){ if(simulator) bowl(); return; }
    try{ var n=om.readTree(m);
      if(n.path("type").asText().equals("ball")) fans.values().forEach(c->c.ball(n.path("seq").asInt(),m));
      else fans.values().forEach(c->c.send(m));
    }catch(java.io.IOException e){ throw new IllegalStateException(e); }
  }
  /** Queue the backlog and join under the broadcast lock: no gap, no duplicate. */
  @Override public synchronized void afterConnectionEstablished(WebSocketSession s){
    var q=UriComponentsBuilder.fromUri(s.getUri()).build().getQueryParams();
    int since; try{ since=Integer.parseInt(q.getFirst("since")); }catch(Exception e){ since=0; }
    if(!"demo".equals(q.getFirst("matchId"))) return;
    var c=new Client(s); c.last=Math.max(0,Math.min(since,num(totalMax(),"m")));
    balls("seq>?",c.last).forEach(b->c.ball(num(b,"seq"),json(b))); c.send(json(score())); fans.put(s.getId(),c);
  }
  @Override public void afterConnectionClosed(WebSocketSession s,CloseStatus c){ fans.remove(s.getId()); }

  private void check(String id){ if(!"demo".equals(id)) throw err(404,"No such match"); }
  @GetMapping("/api/matches") Object matches(){ return List.of(score()); }
  @GetMapping("/api/matches/{id}/balls") Object since(@PathVariable String id,@RequestParam(defaultValue="0")int since){
    check(id); return Map.of("balls",balls("seq>?",since));
  }
  @PostMapping("/api/matches/{id}/predictions") Object predict(@PathVariable String id,@RequestHeader(value="Authorization",required=false)String h,@RequestBody Map<String,Object> b){
    check(id); var u=auth.require(h);
    if(!List.of("0-5","6-10","11+").contains(String.valueOf(b.get("bucket")))) throw err(400,"Bucket must be 0-5, 6-10 or 11+");
    synchronized(this){
      int[] n=next();
      if(!(b.get("innings") instanceof Integer i&&b.get("over") instanceof Integer o&&i==n[0]&&o==n[1])) throw err(409,"That over is locked. Next open: innings "+n[0]+", over "+n[1]);
      try{ if(db.update("insert into predictions select cast(? as bigint),cast(? as int),cast(? as int),cast(? as varchar),cast(null as int) where not exists(select 1 from balls where innings=? and over_no=?)",u.id(),n[0],n[1],b.get("bucket"),n[0],n[1])==0) throw err(409,"That over has started"); }
      catch(org.springframework.dao.DuplicateKeyException e){ throw err(409,"You already called this over"); }
    }
    return Map.of("saved",true);
  }
  @GetMapping("/api/matches/{id}/leaderboard") Object board(@PathVariable String id){
    check(id); return Map.of("leaderboard",db.queryForList("select u.name,sum(p.points) points from predictions p join users u on u.id=p.user_id where p.points is not null group by u.id,u.name order by points desc limit 10"));
  }
  @PostMapping("/api/matches/{id}/chat") Object chat(@PathVariable String id,@RequestHeader(value="Authorization",required=false)String h,@RequestBody Map<String,String> b){
    check(id); var u=auth.require(h); String text=b.getOrDefault("text","").trim();
    if(text.isEmpty()||text.length()>200) throw err(400,"Write 1 to 200 characters");
    if(!allow(u.id())) throw err(429,"Slow down: 5 messages per 10 seconds");
    if(ai.abusive(text)) throw err(422,"Message blocked by moderation");
    db.update("insert into chat(user_id,name,text) values(?,?,?)",u.id(),u.name(),text);
    var m=Map.of("type","chat","name",u.name(),"text",text); broadcast(m); return m;
  }
  private static final String LIMIT="local t=redis.call('TIME') local n=t[1]*1000+math.floor(t[2]/1000) redis.call('ZREMRANGEBYSCORE',KEYS[1],0,n-10000) if redis.call('ZCARD',KEYS[1])>=5 then return 0 end redis.call('ZADD',KEYS[1],n,ARGV[1]) redis.call('PEXPIRE',KEYS[1],10000) return 1";
  private boolean allow(long id){
    if(useRedis) return redis.execute(new DefaultRedisScript<>(LIMIT,Long.class),List.of("rate:"+id),UUID.randomUUID().toString())==1L;
    var q=rate.computeIfAbsent(id,k->new ArrayDeque<>()); long now=System.currentTimeMillis();
    synchronized(q){ while(!q.isEmpty()&&q.peek()<now-10_000) q.poll(); if(q.size()>=5) return false; q.add(now); return true; }
  }
  @GetMapping("/api/matches/{id}/chat") Object history(@PathVariable String id){
    check(id); return Map.of("messages",db.queryForList("select name,text from chat order by id desc limit 30"));
  }
  @GetMapping("/api/matches/{id}/summaries") Object summaries(@PathVariable String id){
    check(id); return Map.of("summaries",db.queryForList("select innings,body from summaries order by innings desc limit 3"));
  }
  private static final String BATTING="select batter n,sum(case when extra=0 then runs else 0 end) v from balls where innings=? group by batter";
  private static final String BOWLING="select bowler n,sum(wicket) v from balls where innings=? group by bowler";
  private void summarise(int i){
    var o=db.queryForMap("select over_no o,sum(runs) r from balls where innings=? group by over_no order by r desc,over_no limit 1",i);
    var high=List.of("Top scorer: "+leader(BATTING,i,"runs"),"Top bowler: "+leader(BOWLING,i,"wickets"),"Biggest over: over "+num(o,"o")+", "+num(o,"r")+" runs.");
    out.execute(()->{
      String body=ai.headline(high.toString())+"\n"+String.join("\n",high);
      db.update("insert into summaries values(?,?)",i,body);
      broadcast(Map.of("type","summary","innings",i,"body",body));
    });
  }
  @PostMapping("/api/matches/{id}/ask") Object ask(@PathVariable String id,@RequestHeader(value="Authorization",required=false)String h,@RequestBody Map<String,String> b){
    check(id); auth.require(h); var t=totals(); int i=num(t,"innings"); String q=b.getOrDefault("question","");
    String s=q.substring(0,Math.min(q.length(),200)).toLowerCase();
    String p=ai.answerable(s)?player(i,s):null;
    if(p!=null) return Map.of("answer",p);
    String a=switch(ai.intent(s).replaceAll("[^A-Z_]","")){
      case "TOP"->"Top scorer: "+leader(BATTING,i,"runs")+" Top bowler: "+leader(BOWLING,i,"wickets");
      case "TOP_SCORER"->leader(BATTING,i,"runs");
      case "TOP_BOWLER"->leader(BOWLING,i,"wickets");
      case "SCORE"->"This innings: "+num(t,"runs")+"/"+num(t,"wickets")+" after "+score().get("overs")+" overs, run rate "+score().get("runRate")+".";
      case "WICKETS"->num(t,"wickets")+" wickets have fallen this innings.";
      case "EXTRAS"->sum("select coalesce(sum(runs),0) from balls where innings=? and extra=1",i)+" extras this innings.";
      case "LAST_OVER"->sum("select coalesce(sum(runs),0) from balls where innings=? and over_no=(select max(over_no) from balls where innings=?)",i,i)+" runs in the latest over.";
      case "SIXES"->count(i,6)+" sixes this innings.";
      case "FOURS"->count(i,4)+" fours this innings.";
      default->"I can't answer that from this innings' ball data.";
    };
    return Map.of("answer",a);
  }
  private int sum(String sql,Object... a){ return db.queryForObject(sql,Integer.class,a); }
  private String player(int i,String s){
    for(String n:BAT) if(named(s,n)){
      String where=" from balls where innings=? and batter=? and extra=0";
      if(sum("select count(*)"+where,i,n)==0) return n+" has not faced a ball this innings.";
      if(s.matches(".*six.*")) return n+": "+sum("select count(*)"+where+" and runs=6",i,n)+" sixes this innings.";
      if(s.contains("four")) return n+": "+sum("select count(*)"+where+" and runs=4",i,n)+" fours this innings.";
      if(s.contains("balls")) return n+": "+sum("select count(*)"+where,i,n)+" balls faced this innings.";
      if(s.contains("run")||s.contains("score")) return n+": "+sum("select coalesce(sum(runs),0)"+where,i,n)+" runs this innings.";
    }
    for(String n:BOWL) if(named(s,n)){
      String where=" from balls where innings=? and bowler=?";
      if(s.contains("wicket")) return n+": "+sum("select coalesce(sum(wicket),0)"+where,i,n)+" wickets this innings.";
      if(s.contains("run")) return n+": "+sum("select coalesce(sum(runs),0)"+where,i,n)+" runs conceded this innings.";
    }
    return null;
  }
  private static boolean named(String s,String n){ return s.matches("(?s).*\\b"+n.substring(n.indexOf(' ')+1).toLowerCase()+"\\b.*"); }
  private String leader(String sql,int i,String unit){
    var r=db.queryForList(sql+" order by v desc",i);
    if(r.isEmpty()||num(r.get(0),"v")==0) return "No "+unit+" yet this innings.";
    int best=num(r.get(0),"v");
    return String.join(" and ",r.stream().filter(x->num(x,"v")==best).map(x->(String)x.get("n")).toList())+": "+best+" "+unit+" this innings.";
  }
  private int count(int i,int runs){ return db.queryForObject("select count(*) from balls where innings=? and runs=? and extra=0",Integer.class,i,runs); }
  @PostMapping("/api/matches/{id}/simulate") Object simulate(@PathVariable String id,@RequestHeader(value="Authorization",required=false)String h){
    check(id); if(!auth.require(h).role().equals("admin")) throw err(403,"Admins only"); if(simulator) bowl(); else redis.convertAndSend("kb","bowl"); return score();
  }
}
