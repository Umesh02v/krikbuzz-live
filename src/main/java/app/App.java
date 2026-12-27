package app;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.*;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.socket.config.annotation.*;

@SpringBootApplication @EnableScheduling @EnableWebSocket
public class App {
  public static void main(String[] a){ SpringApplication.run(App.class,a); }
  @Bean @ConditionalOnProperty(name="app.redis",havingValue="true") RedisMessageListenerContainer listener(RedisConnectionFactory f,Game g){
    var c=new RedisMessageListenerContainer(); c.setConnectionFactory(f);
    c.setTaskExecutor(java.util.concurrent.Executors.newSingleThreadExecutor()); c.setSubscriptionExecutor(new SimpleAsyncTaskExecutor());
    c.addMessageListener((m,p)->g.receive(new String(m.getBody(),java.nio.charset.StandardCharsets.UTF_8)),new ChannelTopic("kb"));
    return c;
  }
  @Bean WebSocketConfigurer ws(Game g){ return r->r.addHandler(g,"/ws").setAllowedOriginPatterns("*"); }
}
