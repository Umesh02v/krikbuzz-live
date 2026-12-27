package app;
import static org.junit.jupiter.api.Assertions.*;
import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties="spring.datasource.url=jdbc:h2:mem:t;DATABASE_TO_LOWER=TRUE")
class ContractTest {
  @LocalServerPort int port;
  private HttpResponse<String> call(String method,String path) throws Exception {
    var req=HttpRequest.newBuilder(URI.create("http://localhost:"+port+path)).method(method,HttpRequest.BodyPublishers.noBody()).build();
    return HttpClient.newHttpClient().send(req,HttpResponse.BodyHandlers.ofString());
  }
  @Test void health() throws Exception { assertTrue(call("GET","/api/health").body().contains("ok")); }
  @Test void simulateNeedsLogin() throws Exception { assertEquals(401,call("POST","/api/matches/demo/simulate").statusCode()); }
}
