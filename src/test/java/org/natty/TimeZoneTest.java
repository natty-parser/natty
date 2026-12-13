package org.natty;

import org.junit.BeforeClass;
import org.junit.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.SimpleTimeZone;
import java.util.TimeZone;

import static org.junit.Assert.assertEquals;

public class TimeZoneTest extends AbstractTest {

  @BeforeClass
  public static void oneTime() {
    Locale.setDefault(Locale.US);
    TimeZone.setDefault(TimeZone.getTimeZone("US/Eastern"));
    initCalendarAndParser();
  }

  @Test
  public void testSpecific() throws Exception {
    final LocalDateTime refDateTime = LocalDateTime.of(2012, 5, 19, 12, 00, 00);
    Date reference = Date.from(refDateTime.atZone(TimeZone.getDefault().toZoneId()).toInstant());

    validateDateTime(reference, "2011-06-17T07:00:00Z", 6, 17, 2011, 3, 0, 0);
    validateDateTime(reference, "05-Aug-2013 14:10:56 UTC", 8, 5, 2013, 10, 10, 56);
    validateDateTime(reference, "5/1/13 01:00:00-8", 5, 1, 2013, 5, 0, 0);
    validateDateTime(reference, "5/1/13 01:00:00 UTC", 4, 30, 2013, 21, 0, 0);
    validateDateTime(reference, "5/1/13 01:00:00 UTC+8", 4, 30, 2013, 13, 0, 0);
    validateDateTime(reference, "5/1/13 01:00:00 GMT-1", 4, 30, 2013, 22, 0, 0);
    validateDateTime(reference, "tomorrow, 10 eastern time", 5, 20, 2012, 10, 0, 0);
    validateDateTime(reference, "tomorrow, 10 central time", 5, 20, 2012, 11, 0, 0);
    validateDateTime(reference, "tomorrow, 10 central", 5, 20, 2012, 11, 0, 0);
    validateDateTime(reference, "tomorrow, 10 mountain time", 5, 20, 2012, 12, 0, 0);
    validateDateTime(reference, "tomorrow, 10 pacific time", 5, 20, 2012, 13, 0, 0);
    validateDateTime(reference, "tomorrow, 10pm pacific", 5, 21, 2012, 1, 0, 0);
    validateDateTime(reference, "tomorrow, 10 alaska time", 5, 20, 2012, 14, 0, 0);
    validateDateTime(reference, "tomorrow, 10 hawaii time", 5, 20, 2012, 16, 0, 0);
  }

  @Test
  @SuppressWarnings("deprecation") // custom TimeZone rules can only be passed via the deprecated constructor
  public void testCustomTimeZoneId() {
    TimeZone timeZone = new SimpleTimeZone(60 * 60 * 1000, "ApplicationZone");
    Parser parser = new Parser(timeZone);
    Date reference = Date.from(Instant.parse("2012-05-19T11:00:00Z"));

    Date parsed = parser.parse("5/20/12 12:00:00", reference).get(0).getDates().get(0);

    assertEquals(Date.from(Instant.parse("2012-05-20T11:00:00Z")), parsed);
  }

  @Test
  @SuppressWarnings("deprecation")
  public void testCustomTimeZoneDaylightSavingRules() {
    TimeZone timeZone = new SimpleTimeZone(
      60 * 60 * 1000,
      "ApplicationZone",
      Calendar.MARCH, -1, Calendar.SUNDAY, 2 * 60 * 60 * 1000,
      Calendar.OCTOBER, -1, Calendar.SUNDAY, 3 * 60 * 60 * 1000,
      60 * 60 * 1000);
    Parser parser = new Parser(timeZone);
    Date reference = Date.from(Instant.parse("2012-01-15T11:00:00Z"));

    Date parsed = parser.parse("July 20, 2012 12:00:00", reference).get(0).getDates().get(0);

    assertEquals(Date.from(Instant.parse("2012-07-20T10:00:00Z")), parsed);
  }

  @Test
  public void testZonePreservedDuringMeridianPropagation() {
    Parser parser = new Parser(ZoneId.of("UTC"));
    Date reference = Date.from(Instant.parse("2012-01-15T00:00:00Z"));

    ZonedDateTime first = (ZonedDateTime) parser.parse("10:00 UTC+2 or 11:00pm", reference)
      .get(0).getTemporals().get(0);

    assertEquals(ZoneOffset.ofHours(2), first.getOffset());
  }

  @Test
  @SuppressWarnings("deprecation")
  public void testCustomRulesWithRecognizedId() {
    // id resolves to the registered UTC zone, but the rules are UTC+1
    TimeZone timeZone = new SimpleTimeZone(60 * 60 * 1000, "UTC");
    Parser parser = new Parser(timeZone);
    Date reference = Date.from(Instant.parse("2012-01-15T00:00:00Z"));

    List<Date> dates = parser.parse("12:30 or 1pm", reference).get(0).getDates();

    assertEquals(Date.from(Instant.parse("2012-01-15T11:30:00Z")), dates.get(0));
    assertEquals(Date.from(Instant.parse("2012-01-15T12:00:00Z")), dates.get(1));
  }

  @Test
  @SuppressWarnings("deprecation")
  public void testCustomTimeZoneDaylightSavingRulesDuringPropagation() {
    TimeZone timeZone = new SimpleTimeZone(
      60 * 60 * 1000,
      "ApplicationZone",
      Calendar.MARCH, -1, Calendar.SUNDAY, 2 * 60 * 60 * 1000,
      Calendar.OCTOBER, -1, Calendar.SUNDAY, 3 * 60 * 60 * 1000,
      60 * 60 * 1000);
    Parser parser = new Parser(timeZone);
    Date reference = Date.from(Instant.parse("2012-01-15T11:00:00Z"));

    List<Date> dates = parser.parse("10:00 to 11:00 on July 20", reference).get(0).getDates();

    assertEquals(Date.from(Instant.parse("2012-07-20T08:00:00Z")), dates.get(0));
    assertEquals(Date.from(Instant.parse("2012-07-20T09:00:00Z")), dates.get(1));
  }

  /**
   * UTC-5 in winter, UTC-4 in summer, with an id that cannot be resolved to a {@link ZoneId}
   */
  private static TimeZone customEasternTime() {
    return new SimpleTimeZone(
      -5 * 60 * 60 * 1000,
      "ApplicationZone",
      Calendar.MARCH, 8, -Calendar.SUNDAY, 2 * 60 * 60 * 1000,
      Calendar.NOVEMBER, 1, -Calendar.SUNDAY, 2 * 60 * 60 * 1000,
      60 * 60 * 1000);
  }

  @Test
  @SuppressWarnings("deprecation")
  public void testHolidayInCustomDaylightSavingZone() {
    TimeZone timeZone = customEasternTime();
    Parser parser = new Parser(timeZone);
    Date reference = Date.from(Instant.parse("2012-07-15T12:00:00Z"));

    for (String input : new String[] {"veterans day", "veterans day 2012"}) {
      Calendar calendar = Calendar.getInstance(timeZone);
      calendar.setTime(parser.parse(input, reference).get(0).getDates().get(0));
      assertEquals(input, 2012, calendar.get(Calendar.YEAR));
      assertEquals(input, Calendar.NOVEMBER, calendar.get(Calendar.MONTH));
      assertEquals(input, 11, calendar.get(Calendar.DAY_OF_MONTH));
    }
  }

  @Test
  public void testCustomJvmDefaultTimeZone() {
    TimeZone original = TimeZone.getDefault();
    try {
      TimeZone.setDefault(new SimpleTimeZone(60 * 60 * 1000, "ApplicationZone"));
      Date reference = Date.from(Instant.parse("2012-01-15T12:00:00Z"));

      // a configured zone is used, the unresolvable default must not get in the way
      assertEquals(Date.from(Instant.parse("2012-01-16T10:00:00Z")),
        new Parser(ZoneId.of("UTC")).parse("tomorrow at 10am", reference).get(0).getDates().get(0));
      // without configured zone, the default's rules are used
      assertEquals(Date.from(Instant.parse("2012-01-16T09:00:00Z")),
        new Parser().parse("tomorrow at 10am", reference).get(0).getDates().get(0));
      assertEquals(Date.from(Instant.parse("2012-01-16T09:00:00Z")),
        new Parser("", (String) null).parse("tomorrow at 10am", reference).get(0).getDates().get(0));

      // a recognized id, but different rules
      TimeZone.setDefault(new SimpleTimeZone(60 * 60 * 1000, "UTC"));
      assertEquals(Date.from(Instant.parse("2012-01-16T09:00:00Z")),
        new Parser().parse("tomorrow at 10am", reference).get(0).getDates().get(0));
    } finally {
      TimeZone.setDefault(original);
    }
  }

  @Test
  public void clearDateGroupResetsCaptureTimeZones() {
    WalkerState state = new WalkerState(Date.from(Instant.parse("2012-01-15T10:00:00Z")));
    state.setTimeZone(new SimpleTimeZone(60 * 60 * 1000, "ApplicationZone"));
    state.setExplicitTime("10", "00", null, null, null);
    state.captureDateTime();

    state.clearDateGroup();
    state.setTimeZone(TimeZone.getTimeZone("UTC"));
    state.setExplicitTime("10", "00", null, null, null);
    state.captureDateTime();
    state.setExplicitDate("7", "20", null, null);
    state.captureDateTime();

    assertEquals(
      Date.from(Instant.parse("2012-07-20T10:00:00Z")),
      state.getDateGroup().getDates().get(0));
  }
}
