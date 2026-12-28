package org.natty;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Calendar;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.TimeZone;

/**
 * Responsible for generating new Calendars that represent
 * the current point in time.  This is necessary, so we can
 * manipulate what the software thinks is the 'current'
 * time, which may be different from the system time
 *
 * @author Joe Stelmach
 */
public class CalendarSource {
  private ZonedDateTime referenceDate;

  /**
   * Only set if the time zone has rules that cannot be represented by the {@link ZoneId} of {@link #referenceDate}
   * (e.g. a {@link java.util.SimpleTimeZone} with custom daylight saving rules).
   */
  private TimeZone customTimeZone;

  /**
   * A calendar source for the current time, in the JVM's default {@link TimeZone}
   */
  public CalendarSource() {
    this(Instant.now(), TimeZone.getDefault());
  }

  /**
   * A calendar source for the given reference date, in the JVM's default {@link TimeZone}
   */
  public CalendarSource(Date referenceDate) {
    this(referenceDate == null ? null : Instant.ofEpochMilli(referenceDate.getTime()), TimeZone.getDefault());
  }

  CalendarSource(ZonedDateTime referenceDate) {
    this.referenceDate = referenceDate;
  }

  CalendarSource(Instant referenceDate) {
    this(referenceDate, TimeZone.getDefault());
  }

  /**
   * The time zone may be a custom one, which cannot be represented by a {@link ZoneId}; it then falls back to its
   * offset at the reference instant, while its rules are kept for calendar arithmetic.
   */
  CalendarSource(Instant referenceDate, TimeZone timeZone) {
    if (referenceDate != null) {
      this.referenceDate = referenceDate.atZone(getZoneId(timeZone, referenceDate));
      this.customTimeZone = customTimeZone(timeZone);
    }
  }

  TimeZone getTimeZone() {
    return customTimeZone != null ? customTimeZone : TimeZone.getTimeZone(referenceDate.getZone());
  }

  void setTimeZone(TimeZone timeZone) {
    this.referenceDate = referenceDate.withZoneSameInstant(getZoneId(timeZone, referenceDate.toInstant()));
    this.customTimeZone = customTimeZone(timeZone);
  }

  /**
   * @return the given time zone if its rules cannot be represented by a {@link ZoneId}, otherwise {@code null}
   */
  static TimeZone customTimeZone(TimeZone timeZone) {
    try {
      return TimeZone.getTimeZone(timeZone.toZoneId()).hasSameRules(timeZone) ? null : timeZone;
    } catch (DateTimeException e) {
      return timeZone;
    }
  }

  public GregorianCalendar getCurrentCalendar() {
    if (referenceDate == null) {
      return null;
    }
    GregorianCalendar calendar = new GregorianCalendar();
    calendar.setTime(Date.from(referenceDate.toInstant()));
    calendar.setTimeZone(getTimeZone());
    return calendar;
  }


  static ZonedDateTime toZonedDateTime(GregorianCalendar calendar) {
    try {
      TimeZone timeZone = calendar.getTimeZone();
      ZoneId zoneId = timeZone.toZoneId();
      if (!TimeZone.getTimeZone(zoneId).hasSameRules(timeZone)) {
        int offset = timeZone.getOffset(calendar.getTimeInMillis()) / 1000;
        return calendar.toInstant().atZone(ZoneOffset.ofTotalSeconds(offset));
      }
      return calendar.toZonedDateTime();
    } catch (DateTimeException e) {
      return calendar.toInstant().atZone(getZoneId(calendar));
    }
  }

  static ZoneId getZoneId(Calendar calendar) {
    return getZoneId(calendar.getTimeZone(), calendar.toInstant());
  }
  static ZoneId getZoneId(TimeZone timeZone, Instant referenceDate) {
    try {
      return timeZone.toZoneId();
    } catch (DateTimeException e) {
      int offset = timeZone.getOffset(referenceDate.toEpochMilli());
      return ZoneOffset.ofTotalSeconds(offset / 1000);
    }
  }
}
