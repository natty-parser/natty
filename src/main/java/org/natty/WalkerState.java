package org.natty;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.temporal.Temporal;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import org.natty.eventsearchers.EventNotAvailable;

import static org.natty.CalendarSource.toZonedDateTime;

/**
 * @author Joe Stelmach
 */
public class WalkerState {

  private static final Logger _logger = Logger.getLogger(WalkerState.class.getName());


  private static final int TWO_DIGIT_YEAR_CENTURY_THRESHOLD = 20;
  private static final String MONTH = "month";
  private static final String DAY = "day";
  private static final String YEAR = "year";
  private static final String FORTNIGHT = "fortnight";
  private static final String WEEK = "week";
  private static final String HOUR = "hour";
  private static final String MINUTE = "minute";
  private static final String SECOND = "second";
  private static final String AM = "am";
  private static final String PM = "pm";
  private static final String DIR_LEFT = "<";
  private static final String DIR_RIGHT = ">";
  private static final String SEEK_PREFIX = "by_";
  private static final String SEEK_BY_DAY = "by_day";
  private static final String SEEK_BY_WEEK = "by_week";
  private static final String PLUS = "+";
  private static final String MINUS = "-";
  private static final String GMT = "GMT";

  private final CalendarSource calendarSource;
  private GregorianCalendar _calendar;
  private int _currentYear;
  private boolean _firstDateInvocationInGroup = true;
  private boolean _timeGivenInGroup = false;
  private boolean _dateGivenInGroup = false;
  private boolean _updatePreviousDates = false;
  private DateGroup _dateGroup;
  private final List<String> _amPmGivenPerCapture = new ArrayList<>();
  private final List<Boolean> _timeGivenPerCapture = new ArrayList<>();
  /**
   * The time zone that was in effect for each capture. Used to rebuild calendars for previous captures, so that
   * custom {@link TimeZone} rules (which may not be representable by the captured {@link ZonedDateTime}) are retained.
   */
  private final List<TimeZone> _timeZonePerCapture = new ArrayList<>();

  /**
   * Creates a new WalkerState representing the start of
   * the next hour from the current time
   */
  public WalkerState() {
    this(new CalendarSource());
  }

  /**
   * @param referenceDate the reference date, which is interpreted in the JVM's default {@link TimeZone} until
   *                      {@link #setTimeZone(TimeZone)} is called
   */
  public WalkerState(Date referenceDate) {
    this(new CalendarSource(referenceDate));
  }

  public WalkerState(ZonedDateTime referenceDate) {
    this(new CalendarSource(referenceDate));
  }

  private WalkerState(CalendarSource calendarSource) {
    this.calendarSource = calendarSource;
    resetCalendar();
    _dateGroup = new DateGroup();
  }



  public void setTimeZone(final TimeZone zone) {
    calendarSource.setTimeZone(zone);
    resetCalendar();
  }

  /**
   * seeks to a specified day of the week in the past or future.
   *
   * @param direction the direction to seek: two possibilities
   *    '&lt;' go backward
   *    '&gt;' go forward
   *
   * @param seekType the type of seek to perform (by_day or by_week)
   *     by_day means we seek to the very next occurrence of the given day
   *     by_week means we seek to the first occurrence of the given day week in the
   *     next (or previous), week (or multiple of next, or previous week depending
   *     on the seek amount.)
   *
   * @param seekAmount the amount to seek.  Must be guaranteed to parse as an integer
   *
   * @param dayOfWeek the day of the week to seek to, represented as an integer from
   *     1 to 7 (1 being Sunday, 7 being Saturday.) Must be guaranteed to parse as an Integer
   */
  public void seekToDayOfWeek(String direction, String seekType, String seekAmount, String dayOfWeek) {
    int dayOfWeekInt = Integer.parseInt(dayOfWeek);
    int seekAmountInt = Integer.parseInt(seekAmount);
    assert direction.equals(DIR_LEFT) || direction.equals(DIR_RIGHT);
    assert seekType.equals(SEEK_BY_DAY) || seekType.equals(SEEK_BY_WEEK);
    assert(dayOfWeekInt >= 1 && dayOfWeekInt <= 7);

    markDateInvocation();

    int sign = direction.equals(DIR_RIGHT) ? 1 : -1;
    if(seekType.equals(SEEK_BY_WEEK)) {
      // set our calendar to this weeks requested day of the week,
      // then add or subtract the week(s)
      _calendar.set(Calendar.DAY_OF_WEEK, dayOfWeekInt);
      _calendar.add(Calendar.DAY_OF_YEAR, seekAmountInt * 7 * sign);
    } else if(seekType.equals(SEEK_BY_DAY)) {
      // find the closest day
      do {
        _calendar.add(Calendar.DAY_OF_YEAR, sign);
      } while(_calendar.get(Calendar.DAY_OF_WEEK) != dayOfWeekInt);

      // now add/subtract any additional days
      if(seekAmountInt > 0) {
        _calendar.add(Calendar.WEEK_OF_YEAR, (seekAmountInt - 1) * sign);
      }
    }
  }

  /**
   * Seeks to the given day within the current month
   * @param dayOfMonth the day of the month to seek to, represented as an integer
   *     from 1 to 31. Must be guaranteed to parse as an Integer.  If this day is
   *     beyond the last day of the current month, the actual last day of the month
   *     will be used.
   */
  public void seekToDayOfMonth(String dayOfMonth) {
    int dayOfMonthInt = Integer.parseInt(dayOfMonth);
    assert(dayOfMonthInt >= 1 && dayOfMonthInt <= 31);

    markDateInvocation();

    dayOfMonthInt = Math.min(dayOfMonthInt, _calendar.getActualMaximum(Calendar.DAY_OF_MONTH));
    _calendar.set(Calendar.DAY_OF_MONTH, dayOfMonthInt);
  }

  /**
   * Seeks to the nearest upcoming occurrence of a day-of-month. If the day has already passed
   * in the current month, this seeks to that day in the next month.
   *
   * @param dayOfMonth the requested day of month, from 1 to 31.
   */
  public void seekToUpcomingDayOfMonth(String dayOfMonth) {
    int dayOfMonthInt = Integer.parseInt(dayOfMonth);
    assert(dayOfMonthInt >= 1 && dayOfMonthInt <= 31);

    markDateInvocation();

    if (_calendar.get(Calendar.DAY_OF_MONTH) > dayOfMonthInt) {
      _calendar.add(Calendar.MONTH, 1);
    }

    dayOfMonthInt = Math.min(dayOfMonthInt, _calendar.getActualMaximum(Calendar.DAY_OF_MONTH));
    _calendar.set(Calendar.DAY_OF_MONTH, dayOfMonthInt);
  }

  /**
   * Seeks to the given day within the current year
   * @param dayOfYear the day of the year to seek to, represented as an integer
   *     from 1 to 366. Must be guaranteed to parse as an Integer.  If this day is
   *     beyond the last day of the current year, the actual last day of the year
   *     will be used.
   */
  public void seekToDayOfYear(String dayOfYear) {
    int dayOfYearInt = Integer.parseInt(dayOfYear);
    assert(dayOfYearInt >= 1 && dayOfYearInt <= 366);

    markDateInvocation();

    dayOfYearInt = Math.min(dayOfYearInt, _calendar.getActualMaximum(Calendar.DAY_OF_YEAR));
    _calendar.set(Calendar.DAY_OF_YEAR, dayOfYearInt);
  }

  /**
   * Seek to the given year
   * @param year the year to seek to.
   */
  public void seekToYear(String year) {
    int yearInt = Integer.parseInt(year);
    assert(yearInt >= 0 && yearInt <= 9999);

    markDateInvocation();

    _calendar.set(Calendar.YEAR, getFullYear(yearInt));
  }

  /**
   * seeks to a particular month
   *
   * @param direction the direction to seek: two possibilities
   *    '&lt;' go backward
   *    '&gt;' go forward
   *
   * @param seekAmount the amount to seek.  Must be guaranteed to parse as an integer
   *
   * @param month the month to seek to.  Must be guaranteed to parse as an integer
   *     between 1 and 12
   */
  public void seekToMonth(String direction, String seekAmount, String month) {
    int seekAmountInt = Integer.parseInt(seekAmount);
    int monthInt = Integer.parseInt(month);
    assert direction.equals(DIR_LEFT) || direction.equals(DIR_RIGHT);
    assert monthInt >= 1 && monthInt <= 12;

    markDateInvocation();

    // set the day to the first of month. This step is necessary because if we seek to the
    // current day of a month whose number of days is less than the current day, will
    // pushed into the next month.
    _calendar.set(Calendar.DAY_OF_MONTH, 1);

    // seek to the appropriate year
    if(seekAmountInt > 0) {
      int currentMonth = _calendar.get(Calendar.MONTH) + 1;
      int sign = direction.equals(DIR_RIGHT) ? 1 : -1;
      int numYearsToShift = seekAmountInt +
              (currentMonth == monthInt ? 0 : (currentMonth < monthInt ? sign > 0 ? -1 : 0 : sign > 0 ? 0 : -1));

      _calendar.add(Calendar.YEAR, (numYearsToShift * sign));
    }

    // now set the month
    _calendar.set(Calendar.MONTH, monthInt - 1);
  }

  /**
   * seeks by a span of time (weeks, months, etc)
   *
   * @param direction the direction to seek: two possibilities
   *    '&lt;' go backward
   *    '&gt;' go forward
   *
   * @param seekAmount the amount to seek. May be an integer or a decimal value (e.g., "1.5")
   *
   * @param span the span to seek by, one of DAY, WEEK, MONTH, YEAR, HOUR, MINUTE, SECOND
   */
  public void seekBySpan(String direction, String seekAmount, String span) {
    if(span.startsWith(SEEK_PREFIX)) span = span.substring(3);
    int seekAmountInt = Integer.parseInt(seekAmount);
    assert direction.equals(DIR_LEFT) || direction.equals(DIR_RIGHT);
    assert span.equals(DAY) || span.equals(WEEK) || span.equals(FORTNIGHT) || span.equals(MONTH) ||
        span.equals(YEAR) || span.equals(HOUR) || span.equals(MINUTE) ||
        span.equals(SECOND);

    boolean isDateSeek = span.equals(DAY) || span.equals(WEEK) || span.equals(FORTNIGHT) || span.equals(MONTH) || span.equals(YEAR);

    if(isDateSeek) {
      markDateInvocation();
    } else {
      markTimeInvocation(null);
    }

    int sign = direction.equals(DIR_RIGHT) ? 1 : -1;
    int field =
      span.equals(DAY) ? Calendar.DAY_OF_YEAR :
        span.equals(WEEK) ? Calendar.WEEK_OF_YEAR :
          // FORTNIGHT uses WEEK_OF_YEAR field, with seekAmount doubled below (see line 250)
          span.equals(FORTNIGHT) ? Calendar.WEEK_OF_YEAR :

            span.equals(MONTH) ? Calendar.MONTH :
              span.equals(YEAR) ? Calendar.YEAR :
                span.equals(HOUR) ? Calendar.HOUR:
                  span.equals(MINUTE) ? Calendar.MINUTE:
                    span.equals(SECOND) ? Calendar.SECOND:
                      null;

    if (span.equals(FORTNIGHT)) {
      seekAmountInt *= 2; // a fortnight is two weeks
    }
    if(field > 0) {
      _calendar.add(field, seekAmountInt * sign);
    }
  }

  public void setDayOfWeekIndex(String index, String dayOfWeek) {
    int indexInt = Integer.parseInt(index);
    assert(indexInt > 0 && indexInt < 6);

    int dayOfWeekInt = Integer.parseInt(dayOfWeek);
    assert(dayOfWeekInt >= 1 && dayOfWeekInt <= 7);

    markDateInvocation();

    // seek to the first day of the current month
    _calendar.set(Calendar.DAY_OF_MONTH, 1);

    // if we already passed the day we're looking for, we add a week
    if(_calendar.get(Calendar.DAY_OF_WEEK) > dayOfWeekInt) {
      _calendar.add(Calendar.WEEK_OF_MONTH, 1);
    }

    // now move to the requested day within the week
    _calendar.set(Calendar.DAY_OF_WEEK, dayOfWeekInt);
    int currentMonth = _calendar.get(Calendar.MONTH);

    // add weeks for our requested index
    _calendar.add(Calendar.WEEK_OF_MONTH, indexInt - 1);

    // if we bled into the next month, push back a week
    if(currentMonth != _calendar.get(Calendar.MONTH)) {
      _calendar.add(Calendar.WEEK_OF_MONTH, -1);
    }
  }

  /**
   *
   * @param month the month to set.  Must be guaranteed to parse as an integer
   *     between 1 and 12
   *
   * @param dayOfMonth the day of month to set.  Must be guaranteed to parse as an
   *     integer between 1 and 31
   *
   * @param dayOfWeek the day of the week.  This is optional and will only be used
   *     when no year is given.  If the current year's month and day does not fall on the
   *     given day of week, we walk backwards in 1 year iterations until we find the first
   *     such date.  If given, must be guaranteed to parse as an integer between 1 and 7.
   *
   * @param year the year to set (optional).  If present, must be guaranteed to
   *     parse as an integer between 0 and 9999
   */
  public void setExplicitDate(String month, String dayOfMonth, String dayOfWeek, String year) {
    int monthInt = Integer.parseInt(month);
    assert(monthInt > 0 && monthInt <= 12);

    int dayOfMonthInt = Integer.parseInt(dayOfMonth);
    assert(dayOfMonthInt > 0 && dayOfMonthInt <= 31);

    markDateInvocation();

    _calendar.set(Calendar.MONTH, monthInt - 1);
    _calendar.set(Calendar.DAY_OF_MONTH, dayOfMonthInt);

    if(year != null) {
      seekToYear(year);
    }

    // if no year is given, but a day of week is, we ensure that the resulting
    // date falls on the given day of week.
    else if(dayOfWeek != null) {
      int dayOfWeekInt = Integer.parseInt(dayOfWeek);
      assert dayOfWeekInt >= 1 && dayOfWeekInt <= 7;
      while(_calendar.get(Calendar.DAY_OF_WEEK) != dayOfWeekInt) {
        _calendar.roll(Calendar.YEAR, false);
      }
    }
  }

  /**
   * Sets the time of day
   *
   * @param hours the hours to set.  Must be guaranteed to parse as an
   *     integer between 0 and 23
   *
   * @param minutes the minutes to set.  Must be guaranteed to parse as
   *     an integer between 0 and 59
   *
   * @param seconds the optional seconds to set.  Must be guaranteed to parse as
   *     an integer between 0 and 59
   *
   * @param amPm the meridian indicator to use.  Must be either 'am' or 'pm'
   *
   * @param zoneString the time zone to use in one of two formats:
   *     - zoneinfo format (America/New_York, America/Los_Angeles, etc)
   *     - GMT offset (+05:00, -0500, +5, etc)
   */
  public void setExplicitTime(String hours, String minutes, String seconds, String amPm, String zoneString) {
    int hoursInt = Integer.parseInt(hours);
    int minutesInt = minutes != null ? Integer.parseInt(minutes) : 0;
    assert(amPm == null || amPm.equals(AM) || amPm.equals(PM));
    assert(hoursInt >= 0);
    assert(minutesInt >= 0 && minutesInt < 60);

    markTimeInvocation(amPm);

    // reset milliseconds to 0
    _calendar.set(Calendar.MILLISECOND, 0);

    // if no explicit zone is given, we use our own
    TimeZone zone = null;
    if(zoneString != null) {
      if(zoneString.startsWith(PLUS) || zoneString.startsWith(MINUS)) {
        zoneString = GMT + zoneString;
      }
      zone = TimeZone.getTimeZone(zoneString);
    }

    _calendar.setTimeZone(zone != null ? zone : calendarSource.getTimeZone());

    _calendar.set(Calendar.HOUR_OF_DAY, hoursInt);
    // hours greater than 12 are in 24-hour time
    if(hoursInt <= 12) {
      int amPmInt = amPm == null ?
        (hoursInt >= 12 ? Calendar.PM : Calendar.AM) :
        amPm.equals(PM) ? Calendar.PM : Calendar.AM;
      _calendar.set(Calendar.AM_PM, amPmInt);

      // calendar is whacky at 12 o'clock (must use 0)
      if(hoursInt == 12) hoursInt = 0;
      _calendar.set(Calendar.HOUR, hoursInt);
    }

    if(seconds != null) {
      int secondsInt = Integer.parseInt(seconds);
      assert(secondsInt >= 0 && secondsInt < 60);
      _calendar.set(Calendar.SECOND, secondsInt);
    }
    else {
      _calendar.set(Calendar.SECOND, 0);
    }

    _calendar.set(Calendar.MINUTE, minutesInt);
  }

  /**
   * Seeks forward or backwards to a particular holiday based on the current date
   *
   * @param holidayString The holiday to seek to
   * @param direction     The direction to seek
   * @param seekAmount    The number of years to seek
   * @throws EventNotAvailable if the holiday is not available in the given direction and seek amount
   */
  public void seekToHoliday(String holidayString, String direction, String seekAmount) throws EventNotAvailable {
    Holiday holiday = Holiday.valueOf(holidayString);
    assert holiday != null;
    seekToEvent(holiday.getSummary(), direction, seekAmount);

  }

  /**
   * Seeks to the given holiday within the given year
   * @see Holiday
   * @param holidayString the name of the holiday as per Holiday enum
   * @param yearString the year
   */
  public void seekToHolidayYear(String holidayString, String yearString) {
    Holiday holiday = Holiday.valueOf(holidayString);
    assert holiday != null;

    seekToEventYear(yearString, holiday.getSummary());
  }

  /**
   * Seeks forward or backwards to a particular season based on the current date
   *
   * @param seasonString The season to seek to
   * @param direction     The direction to seek
   * @param seekAmount    The number of years to seek
   * @throws EventNotAvailable if the season is not available in the given direction and seek amount
   */
  public void seekToSeason(String seasonString, String direction, String seekAmount) throws EventNotAvailable {
    Season season = Season.valueOf(seasonString);
    assert season!= null;
    seekToEvent(season.getSummary(), direction, seekAmount);
  }

  /**
   * Seeks to the given season within the given year
   *
   * @param seasonString The season to seek to
   * @param yearString The year
   */
  public void seekToSeasonYear(String seasonString, String yearString) {
    Season season = Season.valueOf(seasonString);
    assert season != null;

    seekToEventYear(yearString, season.getSummary());
  }

  /**
   *
   */
  public void setRecurring() {
    _dateGroup.setRecurring(true);
  }

  /**
   *
   */
  public void captureDateTime() {

    // The list of times found per capture should always be 1 larger than the number of captures.
    // If not, that mean no time was given for this capture
    if(_timeGivenPerCapture.size() < _dateGroup.getTemporals().size() + 1) {
      _timeGivenPerCapture.add(false);
    }

    // ditto for meridien indicators found per capture
    if(_amPmGivenPerCapture.size() < _dateGroup.getTemporals().size() + 1) {
      _amPmGivenPerCapture.add(null);
    }

    // if other dates have already been added to the date group, we'll
    // update them to match this one
    if(_updatePreviousDates) {
      List<Temporal> dates = _dateGroup.getTemporals();
      if (!dates.isEmpty()) {
        for (int i = 0; i < dates.size(); i++) {
          GregorianCalendar calendar = getCalendar(i);
          for (int field : new int[] { Calendar.DAY_OF_MONTH, Calendar.MONTH, Calendar.YEAR }) {
            calendar.set(field, _calendar.get(field));
          }
          _dateGroup.set(i, toZonedDateTime(calendar));
        }
      }
      _updatePreviousDates = false;
    }

    // if a time was given in this capture, we'll want to use the same time for any previous
    // captures that lacked time information
    boolean thisTimeGiven = _timeGivenPerCapture.get(_timeGivenPerCapture.size() - 1);
    if(thisTimeGiven) {
      for (int i = 0; i < _timeGivenPerCapture.size() - 1; i++) {
        boolean timeGiven = _timeGivenPerCapture.get(i);
        if (!timeGiven) {
          GregorianCalendar calendar = getCalendar(i);
          for (int field : new int[] { Calendar.HOUR_OF_DAY, Calendar.MINUTE, Calendar.SECOND, Calendar.MILLISECOND}) {
            calendar.set(field, _calendar.get(field));
          }
          _dateGroup.set(i, toZonedDateTime(calendar));
        }
      }
    }

    // similarly, if a meridian indicator was given in this capture, we'll want to use the same
    // indicator for any previous times found without an explicit indicator
    String thisAmPm = _amPmGivenPerCapture.get(_amPmGivenPerCapture.size() - 1);
    if (thisAmPm != null) {
      for (int i = 0; i < _amPmGivenPerCapture.size() - 1; i++) {
        String amPm = _amPmGivenPerCapture.get(i);
        if (amPm == null && _timeGivenPerCapture.get(i)) {
          GregorianCalendar calendar = getCalendar(i);
          int hour = calendar.get(Calendar.HOUR_OF_DAY);
          if(thisAmPm.equals("am") && hour > 11) {
            calendar.set(Calendar.HOUR_OF_DAY, hour - 12);
          }
          if(thisAmPm.equals("pm") && calendar.get(Calendar.HOUR_OF_DAY) < 12) {
            calendar.set(Calendar.HOUR_OF_DAY, hour + 12);
          }
          _dateGroup.set(i, toZonedDateTime(calendar));
        }
      }
    }

    if(_dateGroup.isRecurring()) {
      _dateGroup.setRecurringUntil(_calendar.getTime());
    } else {
      _dateGroup.addZonedDateTime(toZonedDateTime(_calendar));
      _timeZonePerCapture.add(_calendar.getTimeZone());
    }
    _firstDateInvocationInGroup = true;
  }


  /**
   * @return the list of date times found
   */
  public DateGroup getDateGroup() {
    return _dateGroup;
  }

  /**
   * Clears any date/times that have been captured
   */
  public void clearDateGroup() {
    _dateGroup = new DateGroup();
    _amPmGivenPerCapture.clear();
    _timeGivenPerCapture.clear();
    _timeZonePerCapture.clear();
    _firstDateInvocationInGroup = true;
    _timeGivenInGroup = false;
    _dateGivenInGroup = false;
    _updatePreviousDates = false;
  }

  /**
   *  Resets the calendar
   */
  public void resetCalendar() {
    _calendar = getCalendar();
    if (_calendar != null) {
      _currentYear = _calendar.get(Calendar.YEAR);
      _logger.fine(() -> String.format("Resetting calendar to current date: %s (timezone %s)", _calendar.getTime(), calendarSource.getTimeZone()));
    }
  }


  /**
   * @throws IllegalStateException If the event cannot be found.
   */
  private void seekToEvent(final String eventSummary, final String direction, final String seekAmount) throws EventNotAvailable {
    final int seekAmountInt = Integer.parseInt(seekAmount);
    assert direction.equals(DIR_LEFT) || direction.equals(DIR_RIGHT);
    assert seekAmountInt >= 0;

    markDateInvocation();

    // get the current year
    Calendar cal = getCalendar();
    int currentYear = cal.get(Calendar.YEAR);

    // look up a suitable period of occurrences
    final boolean forwards = direction.equals(DIR_RIGHT);
    TimeZone timeZone = calendarSource.getTimeZone();
    Map<Integer, Date> dates = EventSearcherService.INSTANCE
      .findEventInstants(Range.fromYear(currentYear, forwards), timeZone, eventSummary)
      .limit(10)
      .collect(Collectors.toMap((d) -> {
        Calendar c = new GregorianCalendar(timeZone);
        c.setTimeInMillis(d.toEpochMilli());
        return c.get(Calendar.YEAR);
      }, Date::from));


    Date currentYearDate = dates.get(currentYear);
    if (currentYearDate == null) {
      throw new EventNotAvailable("No date found for event '" + eventSummary + "' for year " + currentYear);
    }
    // grab the right one
    boolean hasPassed = cal.getTime().after(currentYearDate);
    int targetYear = currentYear +
        (forwards ? seekAmountInt + (hasPassed ? 0 : -1) :
          (seekAmountInt - (hasPassed ? 1 : 0)) * -1);

    cal.setTimeZone(_calendar.getTimeZone());
    Date targetYearDate = dates.get(targetYear);
    if (targetYearDate == null) {
      throw new EventNotAvailable("No date found for event '" + eventSummary + "' for year " + targetYear);
    }
    cal.setTime(dates.get(targetYear));
    _calendar.set(Calendar.YEAR, cal.get(Calendar.YEAR));
    _calendar.set(Calendar.MONTH, cal.get(Calendar.MONTH));
    _calendar.set(Calendar.DAY_OF_MONTH, cal.get(Calendar.DAY_OF_MONTH));
  }

  private void seekToEventYear(String yearString, String eventSummary) {
    int yearInt = Integer.parseInt(yearString);
    assert yearInt >= 0;

    markDateInvocation();

    // if we couldn't find a date for the given year due to it falling outside of the range of
    // years present in the ics file, we'll make an educated guess based on the current year.
    // This is likely to represent the correct start date of the given season, but is not
    // guaranteed as these dates do shift over time
    int year = getFullYear(yearInt);
    Date date = seasonalDate(eventSummary, year);
    if(date == null) {
      date = seasonalDate(eventSummary, getCalendar().get(Calendar.YEAR));
      if(date != null) {
        Calendar cal = getCalendar();
        cal.setTime(date);
        cal.set(Calendar.YEAR, year);
        date = cal.getTime();
      }
    }

    if(date != null) {
      Calendar cal = getCalendar();
      cal.setTimeZone(_calendar.getTimeZone());
      cal.setTime(date);
      _calendar.set(Calendar.YEAR, cal.get(Calendar.YEAR));
      _calendar.set(Calendar.MONTH, cal.get(Calendar.MONTH));
      _calendar.set(Calendar.DAY_OF_MONTH, cal.get(Calendar.DAY_OF_MONTH));
    }
  }

  /**
   * Finds and returns the date for the given event summary and year within the given ics file,
   * or null if not present.
   */
  private Date seasonalDate(String eventSummary, int year) {
    Instant instant = EventSearcherService.INSTANCE.findEventInstants(Range.ofYear(year), calendarSource.getTimeZone(), eventSummary).findFirst().orElse(null);
    return instant == null ? null : Date.from(instant);
  }

  /**
   * ensures that the first invocation of a date seeking
   * rule is captured
   */
  private void markDateInvocation() {

    _updatePreviousDates = !_dateGivenInGroup;
    _dateGivenInGroup = true;
    _dateGroup.setDateInferred(false);

    if(_firstDateInvocationInGroup) {
      // if a time has been given within the current date group,
      // we capture the current time before resetting the calendar
      if(_timeGivenInGroup) {
        int hours = _calendar.get(Calendar.HOUR_OF_DAY);
        int minutes = _calendar.get(Calendar.MINUTE);
        int seconds = _calendar.get(Calendar.SECOND);
        resetCalendar();
        _calendar.set(Calendar.HOUR_OF_DAY, hours);
        _calendar.set(Calendar.MINUTE, minutes);
        _calendar.set(Calendar.SECOND, seconds);
      }
      else {
        resetCalendar();
      }
      _firstDateInvocationInGroup = false;
    }
  }

  /**
   *
   */
  private void markTimeInvocation(String amPm) {
    _timeGivenInGroup = true;
    _dateGroup.setIsTimeInferred(false);
    _amPmGivenPerCapture.add(amPm);
    _timeGivenPerCapture.add(true);
  }


  private int getFullYear(Integer year) {
    int result = year;

    if(year.toString().length() <= 2) {
      int century = (year > ((_currentYear - 2000) + TWO_DIGIT_YEAR_CENTURY_THRESHOLD)) ? 1900 : 2000;
      result = year + century;
    }

    return result;
  }

  /**
   * @return the current calendar
   */
  protected GregorianCalendar getCalendar() {
    return calendarSource.getCurrentCalendar();
  }

  /**
   * @return a calendar for the i-th captured date, in the time zone that was in effect when it was captured
   */
  private GregorianCalendar getCalendar(int i) {
    GregorianCalendar calendar = new GregorianCalendar(_timeZonePerCapture.get(i));
    calendar.setTimeInMillis(Instant.from(_dateGroup.getTemporals().get(i)).toEpochMilli());
    return calendar;
  }
}
