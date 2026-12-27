package app;
import java.security.SecureRandom;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class Auth {
  public record User(long id,String name,String role){}
  private final JdbcTemplate db; private final byte[] key;
  private final BCryptPasswordEncoder enc=new BCryptPasswordEncoder();
  Auth(JdbcTemplate db,@Value("${app.secret}")String s,@Value("${app.admin.email}")String email,@Value("${app.admin.password}")String pw){
    this.db=db;
    if(s.isBlank()){ byte[] b=new byte[32]; new SecureRandom().nextBytes(b); key=b; } else key=s.getBytes();
    if(!email.isBlank()&&!pw.isBlank()&&db.queryForList("select id from users where email=?",email.toLowerCase()).isEmpty())
      db.update("insert into users(email,name,hash,role) values(?,?,?,'admin')",email.toLowerCase(),"Admin",enc.encode(pw));
  }
  static ResponseStatusException err(int c,String m){ return new ResponseStatusException(HttpStatus.valueOf(c),m); }
  private String sign(String p){ try{ Mac m=Mac.getInstance("HmacSHA256"); m.init(new SecretKeySpec(key,"HmacSHA256"));
    return Base64.getUrlEncoder().withoutPadding().encodeToString(m.doFinal(p.getBytes())); }catch(Exception e){throw new IllegalStateException(e);} }
  User require(String header){
    try{
      String[] t=header.substring(7).split("\\.");
      String[] p=t[0].split(":");
      if(!java.security.MessageDigest.isEqual(sign(t[0]).getBytes(),t[1].getBytes())||Long.parseLong(p[1])<System.currentTimeMillis()) throw new Exception();
      var u=db.queryForMap("select * from users where id=?",Long.parseLong(p[0]));
      return new User(((Number)u.get("id")).longValue(),(String)u.get("name"),(String)u.get("role"));
    }catch(Exception e){ throw err(401,"Log in to continue"); }
  }
  private Map<String,Object> session(String email){
    var u=db.queryForMap("select id,email,name,role from users where email=?",email);
    String p=u.get("id")+":"+(System.currentTimeMillis()+86_400_000);
    return Map.of("token",p+"."+sign(p),"user",u);
  }
  @PostMapping("/api/auth/signup") Object signup(@RequestBody Map<String,String> b){
    String e=b.getOrDefault("email","").trim().toLowerCase(),pw=b.getOrDefault("password",""),n=b.getOrDefault("name","").trim();
    if(!e.contains("@")||pw.length()<6||n.isEmpty()||n.length()>60) throw err(400,"Need a valid email, a name and 6+ character password");
    try{ db.update("insert into users(email,name,hash,role) values(?,?,?,'fan')",e,n,enc.encode(pw)); }
    catch(org.springframework.dao.DuplicateKeyException x){ throw err(409,"Email already registered"); }
    return session(e);
  }
  @PostMapping("/api/auth/login") Object login(@RequestBody Map<String,String> b){
    String e=b.getOrDefault("email","").trim().toLowerCase();
    var r=db.queryForList("select hash from users where email=?",e);
    if(r.isEmpty()||!enc.matches(b.getOrDefault("password",""),(String)r.get(0).get("hash"))) throw err(401,"Wrong email or password");
    return session(e);
  }
  @GetMapping("/api/health") Object health(){ return Map.of("status","ok"); }
}
