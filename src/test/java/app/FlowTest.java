package app;
import static org.junit.jupiter.api.Assertions.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"spring.datasource.url=jdbc:h2:mem:flow;DATABASE_TO_LOWER=TRUE","app.simulator=false","llm.key="})
class FlowTest {
  @LocalServerPort int port;
  private HttpResponse<String> post(String path,String token,String json) throws Exception {
    var req=HttpRequest.newBuilder(URI.create("http://localhost:"+port+path)).header("Content-Type","application/json").header("Authorization","Bearer "+token).POST(HttpRequest.BodyPublishers.ofString(json)).build();
    return HttpClient.newHttpClient().send(req,HttpResponse.BodyHandlers.ofString());
  }
  @Test void fanFlow() throws Exception {
    var res=post("/api/auth/signup","","{\"email\":\"fan@test.com\",\"password\":\"secret123\",\"name\":\"Fan\"}");
    assertEquals(200,res.statusCode());
    String t=new ObjectMapper().readTree(res.body()).get("token").asText();
    String call="{\"innings\":1,\"over\":1,\"bucket\":\"6-10\"}";
    assertEquals(200,post("/api/matches/demo/predictions",t,call).statusCode());
    assertEquals(409,post("/api/matches/demo/predictions",t,call).statusCode());
    assertEquals(422,post("/api/matches/demo/chat",t,"{\"text\":\"you idiot\"}").statusCode());
    for(int i=0;i<4;i++) assertEquals(200,post("/api/matches/demo/chat",t,"{\"text\":\"nice shot\"}").statusCode());
    assertEquals(429,post("/api/matches/demo/chat",t,"{\"text\":\"again\"}").statusCode());
    assertEquals(403,post("/api/matches/demo/simulate",t,"{}").statusCode());
  }
}
