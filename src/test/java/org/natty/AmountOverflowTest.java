package org.natty;

import org.junit.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class AmountOverflowTest {
  private final Parser parser = new Parser("2026-11-06T10:21:42.702Z", "UTC");

  private void assertSingle(String input, String text, String expected) {
    List<DateGroup> groups = parser.parse(input);
    assertEquals(input, 1, groups.size());
    assertEquals(input, text, groups.get(0).getText());
    assertEquals(input, 1, groups.get(0).getDates().size());
    assertEquals(input, Instant.parse(expected), groups.get(0).getDates().get(0).toInstant());
  }

  @Test
  public void ignoresSpansThatAreTooLarge() {
    for (String input : new String[]{
        "in 99999999999 minutes", "in 99999999999 hours", "99999999999 days ago",
        "in 2147483648 seconds", "in 1073741824 fortnights", "99999999999.5 hours",
        // the leading digits would be a valid time
        "12000000000 minutes", "in 12000000000 minutes"}) {
      assertEquals(input, 0, parser.parse(input).size());
    }
  }

  @Test
  public void fallsBackToTheHour() {
    assertSingle("in 1 hour 99999999999 minutes", "in 1 hour", "2026-11-06T11:21:42.702Z");
    assertSingle("in 1 hour and 99999999999 minutes", "in 1 hour", "2026-11-06T11:21:42.702Z");
  }

  @Test
  public void stillFindsOtherDates() {
    assertSingle("in 99999999999 minutes, call me tomorrow", "tomorrow", "2026-11-07T10:21:42.702Z");
  }

  @Test
  public void doesNotUseTheSpanWithoutItsAmount() {
    // 'days from now' and 'days after tomorrow' are valid too, but would give the wrong date
    assertSingle("99999999999 days from now", "now", "2026-11-06T10:21:42.702Z");
    assertSingle("99999999999 days after tomorrow", "tomorrow", "2026-11-07T10:21:42.702Z");
  }

  @Test
  public void acceptsTheLargestAmount() {
    assertSingle("in 2147483647 seconds", "in 2147483647 seconds", "2094-11-24T13:35:49.702Z");
  }
}
