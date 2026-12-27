package app;
import static org.junit.jupiter.api.Assertions.*;
import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,
  properties={"spring.datasource.url=jdbc:h2:mem:t;DATABASE_TO_LOWER=TRUE","app.simulator=false","llm.key="})
class ContractTest {
  @LocalServerPort int port;
  private HttpResponse<String> call(String method,String path) throws Exception {
    var req=HttpRequest.newBuilder(URI.create("http://localhost:"+port+path))
      .method(method,HttpRequest.BodyPublishers.noBody()).build();
    return HttpClient.newHttpClient().send(req,HttpResponse.BodyHandlers.ofString());
  }
  @Test void health() throws Exception {
    var r=call("GET","/api/health");
    assertEquals(200,r.statusCode());
    assertTrue(r.body().contains("\"status\":\"ok\""));
  }
  @Test void matchesAndBallReplayContract() throws Exception {
    var matches=call("GET","/api/matches");
    assertEquals(200,matches.statusCode());
    assertTrue(matches.body().contains("\"id\":\"demo\""));
    var replay=call("GET","/api/matches/demo/balls?since=0");
    assertEquals(200,replay.statusCode());
    assertTrue(replay.body().contains("\"balls\":["));
  }
  @Test void unknownMatchIsNotFound() throws Exception {
    assertEquals(404,call("GET","/api/matches/unknown/balls?since=0").statusCode());
  }
  @Test void simulateNeedsLogin() throws Exception {
    assertEquals(401,call("POST","/api/matches/demo/simulate").statusCode());
  }
}
