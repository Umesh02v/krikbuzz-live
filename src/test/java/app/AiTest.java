package app;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class AiTest {
  private Ai ai(){ var a=new Ai(); a.key=""; return a; }
  @Test void intents(){
    assertEquals("TOP_SCORER",ai().intent("Who is the top scorer?"));
    assertEquals("TOP",ai().intent("who is top"));
    assertEquals("UNKNOWN",ai().intent("Who will win?"));
  }
  @Test void moderation(){ assertTrue(ai().abusive("you idiot")); assertFalse(ai().abusive("great shot")); }
}
