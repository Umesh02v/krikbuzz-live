package app;

import static org.junit.jupiter.api.Assertions.*;
import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT, properties={
  "spring.datasource.url=jdbc:h2:mem:contractcoverage;DATABASE_TO_LOWER=TRUE",
  "app.simulator=false",
  "app.secret=contract-test-secret",
  "llm.key="
})
class ContractCoverageTest {
  @LocalServerPort int port;
  private final HttpClient client=HttpClient.newHttpClient();
  private final ObjectMapper json=new ObjectMapper();

  private HttpResponse<String> request(String method,String path,String body,String token) throws Exception {
    var builder=HttpRequest.newBuilder(URI.create("http://localhost:"+port+path))
      .header("Content-Type","application/json");
    if(token!=null) builder.header("Authorization","Bearer "+token);
    var req=method.equals("GET")?builder.GET().build():
      builder.method(method,HttpRequest.BodyPublishers.ofString(body==null?"":body)).build();
    return client.send(req,HttpResponse.BodyHandlers.ofString());
  }

  @Test void requiredHttpContractAndFanAuthorization() throws Exception {
    var health=request("GET","/api/health",null,null);
    assertEquals(200,health.statusCode());
    assertEquals("{\"status\":\"ok\"}",health.body());

    var signup=request("POST","/api/auth/signup",
      "{\"email\":\"contract-fan@example.com\",\"password\":\"secret123\",\"name\":\"Contract Fan\"}",null);
    assertEquals(200,signup.statusCode());
    JsonNode session=json.readTree(signup.body());
    assertTrue(session.path("token").asText().length()>20);
    assertEquals("fan",session.path("user").path("role").asText());
    String token=session.path("token").asText();

    var login=request("POST","/api/auth/login",
      "{\"email\":\"contract-fan@example.com\",\"password\":\"secret123\"}",null);
    assertEquals(200,login.statusCode());
    assertTrue(json.readTree(login.body()).path("token").asText().length()>20);

    var matches=request("GET","/api/matches",null,null);
    assertEquals(200,matches.statusCode());
    assertTrue(matches.body().contains("\"id\":\"demo\""));

    var balls=request("GET","/api/matches/demo/balls?since=0",null,null);
    assertEquals(200,balls.statusCode());
    assertTrue(json.readTree(balls.body()).path("balls").isArray());

    var ask=request("POST","/api/matches/demo/ask",
      "{\"question\":\"what is the current score?\"}",token);
    assertEquals(200,ask.statusCode());
    assertFalse(json.readTree(ask.body()).path("answer").asText().isBlank());

    var forbidden=request("POST","/api/matches/demo/simulate","{}",token);
    assertEquals(403,forbidden.statusCode());
    assertEquals(404,request("GET","/api/matches/unknown/balls?since=0",null,null).statusCode());
  }
}
