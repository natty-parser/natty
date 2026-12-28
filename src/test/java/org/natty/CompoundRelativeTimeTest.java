package org.natty;

import org.junit.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class CompoundRelativeTimeTest {
  private final Parser parser = new Parser("2026-11-06T10:21:42.702Z", "UTC");

  private DateGroup assertSingle(String input, String expected) {
    List<DateGroup> groups = parser.parse(input);
    assertEquals(input, 1, groups.size());
    DateGroup group = groups.get(0);
    assertEquals(input, 1, group.getDates().size());
    assertEquals(input, Instant.parse(expected), group.getDates().get(0).toInstant());
    return group;
  }

  @Test
  public void includesMinutesButNotTrailingText() {
    String input = "in 1 hour 45 minutes do something";
    DateGroup group = assertSingle(input, "2026-11-06T12:06:42.702Z");
    assertEquals("in 1 hour 45 minutes", group.getText());
    assertEquals(input, group.getFullText());
    assertEquals(" do something", group.getSuffix(input.length()));
  }

  @Test
  public void acceptsConjunctionAndAbbreviations() {
    assertSingle("in 1 hour and 45 minutes", "2026-11-06T12:06:42.702Z");
    assertSingle("in 1 hr 45 mins", "2026-11-06T12:06:42.702Z");
    assertSingle("in two hours and five minutes", "2026-11-06T12:26:42.702Z");
  }

  @Test
  public void keepsOriginalLocationsAndSeparateDates() {
    String duration = "in 1 hr and 45 mins";
    String input = "noon then\n  " + duration + " then tomorrow at 3pm";
    List<DateGroup> groups = parser.parse(input);
    assertEquals(3, groups.size());
    DateGroup group = groups.get(1);
    assertEquals(Instant.parse("2026-11-06T12:06:42.702Z"), group.getDates().get(0).toInstant());
    assertEquals(duration, group.getText());
    assertEquals(input.indexOf(duration), group.getAbsolutePosition());
    ParseLocation location = group.getParseLocations().get("date_time_alternative").get(0);
    assertEquals(2, group.getLine());
    assertEquals(3, group.getPosition());
    assertEquals(group.getPosition(), location.getStart());
    assertEquals(duration, location.getText());
    assertEquals(group.getPosition() + duration.length(), location.getEnd());
    List<ParseLocation> units = group.getParseLocations().get("relative_time_span");
    assertEquals("hr", units.get(0).getText());
    assertEquals("mins", units.get(1).getText());
    assertEquals("noon", groups.get(0).getText());
    assertEquals("tomorrow at 3pm", groups.get(2).getText());
    assertEquals(Instant.parse("2026-11-07T15:00:00Z"), groups.get(2).getDates().get(0).toInstant());
  }

  @Test
  public void rollsOverAtMidnight() {
    assertSingle("in 13 hours 45 minutes", "2026-11-07T00:06:42.702Z");
  }

  @Test
  public void doesNotJoinSentencesOrAlternatives() {
    DateGroup first = assertSingle("in 1 hour. And 45 minutes later", "2026-11-06T11:21:42.702Z");
    assertEquals("in 1 hour", first.getText());

    DateGroup hours = parser.parse("in 1 or 2 hours").get(0);
    assertEquals(2, hours.getDates().size());
    assertEquals(Instant.parse("2026-11-06T11:21:42.702Z"), hours.getDates().get(0).toInstant());
    assertEquals(Instant.parse("2026-11-06T13:21:42.702Z"), hours.getDates().get(1).toInstant());
  }

  @Test
  public void leavesBrokenMinuteWordsInTheSuffix() {
    for (String suffix : new String[]{" twenty. One min", " and twenty. Five minutes later",
        " twenty\none min", " and twenty\r\none min"}) {
      DateGroup group = assertSingle("in 1 hr" + suffix, "2026-11-06T11:21:42.702Z");
      assertEquals("in 1 hr", group.getText());
      assertEquals(suffix, group.getSuffix(suffix.length()));
      ParseLocation match = group.getParseLocations().get("date_time_alternative").get(0);
      assertEquals(1, match.getStart());
      assertEquals(8, match.getEnd());
    }
  }

  @Test
  public void doesNotExtendAnHourAcrossAnEarlierBreak() {
    for (String gap : new String[]{". ", "\n", "\r\n"}) {
      String prefix = "in" + gap + "1 hr";
      assertEquals(prefix, assertSingle(prefix + " 1 min", "2026-11-06T11:21:42.702Z").getText());
      String hours = "in twenty" + gap + "one hrs";
      assertEquals(hours, assertSingle(hours + " and five minutes", "2026-11-07T07:21:42.702Z").getText());
    }
  }

  @Test
  public void acceptsNumberWordsAndDottedUnits() {
    assertSingle("in 1 hr. and twenty-one mins.", "2026-11-06T11:42:42.702Z");
    assertSingle("in twenty-one hrs. and thirty one mins.", "2026-11-07T07:52:42.702Z");
  }

  @Test
  public void keepsTheHourAndFollowingDateWhenMinIsPartOfAWord() {
    String input = "We leave in 1 hour and 2 minivans will follow tomorrow.";
    List<DateGroup> groups = parser.parse(input);
    assertEquals(2, groups.size());
    DateGroup hour = groups.get(0);
    assertEquals("in 1 hour", hour.getText());
    assertEquals(9, hour.getAbsolutePosition());
    assertEquals(" and 2 minivans will follow tomorrow.", hour.getSuffix(input.length()));
    assertEquals(Instant.parse("2026-11-06T11:21:42.702Z"), hour.getDates().get(0).toInstant());
    assertEquals("tomorrow", groups.get(1).getText());
    assertEquals(Instant.parse("2026-11-07T10:21:42.702Z"), groups.get(1).getDates().get(0).toInstant());
    assertEquals(input.indexOf("tomorrow"), groups.get(1).getAbsolutePosition());
  }

  @Test
  public void rejectsMinutePrefixesAfterRetryingTheStart() {
    for (String word : new String[]{"mint", "minstrel", "minutely", "minutesLong",
        "Min\u00e9", "MINS\u6771", "min\uD801\uDC00"}) {
      DateGroup group = assertSingle("or in 1 hr 1 " + word, "2026-11-06T11:21:42.702Z");
      assertEquals("in 1 hr", group.getText());
      assertEquals(" 1 " + word, group.getSuffix(word.length() + 3));
    }
  }

  @Test
  public void acceptsMinuteUnitsBeforePunctuationAndAtEndOfInput() {
    assertSingle("or in 1 hr 1 min", "2026-11-06T11:22:42.702Z");
    DateGroup group = assertSingle("We leave in 1 hour and 2 MiNs, OK?", "2026-11-06T11:23:42.702Z");
    assertEquals("in 1 hour and 2 MiNs", group.getText());
    assertEquals(", OK?", group.getSuffix(5));
  }
}
