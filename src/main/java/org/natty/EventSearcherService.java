package org.natty;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.Year;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.Temporal;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.TimeZone;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

@SuppressWarnings("rawtypes")
public class EventSearcherService implements EventSearcher<Temporal> {

  public static final EventSearcherService INSTANCE = new EventSearcherService();

  private final Map<Class<? extends EventSearcher>, EventSearcher> eventSearchers = new HashMap<>();


  public ServiceLoader<? extends EventSearcher> loader;

  private EventSearcherService() {
    loader = ServiceLoader.load(EventSearcher.class);
  }


  @SuppressWarnings("unchecked")
  @Override
  public Stream<Temporal> findEvents(Range<Year> range, String eventSummary) {
    Spliterator<? extends EventSearcher> splitIterator = Spliterators.spliteratorUnknownSize(loader.iterator(), Spliterator.ORDERED);

    return StreamSupport.stream(splitIterator, false)
      .flatMap(searcher -> searcher.findEvents(range, eventSummary))
      ;
  }


  /**
   * @deprecated use {@link #findEvents(Range, ZoneId, String)}
   */
  @Deprecated
  public Stream<Instant> findEvents(Range<Year> range, TimeZone timeZone, String eventSummary) {
    return findEventInstants(range, timeZone, eventSummary);
  }

  /**
   * Like {@link #findEvents(Range, ZoneId, String)}, but dates are converted using the rules of the given
   * {@link TimeZone}, which may be custom ones that cannot be represented by a {@link ZoneId}.
   */
  Stream<Instant> findEventInstants(Range<Year> range, TimeZone timeZone, String eventSummary) {
    return findEvents(range, eventSummary)
      .map(t -> toInstant(t, timeZone))
      .filter(Optional::isPresent)
      .map(Optional::get);
  }

  /**
   * @since 1.2.0
   */
  public Stream<Instant> findEvents(Range<Year> range, ZoneId zoneId, String eventSummary) {
    return findEvents(range, eventSummary)
      .map(t -> {
        return toInstant(t, zoneId);
      }).filter(Optional::isPresent)
      .map(Optional::get);
  }

  protected Optional<Instant> toInstant(Temporal date, ZoneId zoneId) {
  // this date is at the date of the holiday at 12 AM UTC
    if (date instanceof LocalDate) {
      return Optional.of(((LocalDate) date).atStartOfDay().atZone(zoneId).toInstant());
    } else if (date instanceof OffsetDateTime) {
      return Optional.of(((OffsetDateTime) date).toInstant());
    } else if (date instanceof Instant) {
      return Optional.of((Instant) date);
    } else if (date instanceof Date) {
      return Optional.of(((Date) date).toInstant());
    } else {
      return Optional.empty();
    }
  }


  Optional<Instant> toInstant(Temporal date, TimeZone timeZone) {
    if (date instanceof LocalDate) {
      LocalDate localDate = (LocalDate) date;
      GregorianCalendar calendar = new GregorianCalendar(timeZone);
      calendar.clear();
      calendar.set(localDate.getYear(), localDate.getMonthValue() - 1, localDate.getDayOfMonth());
      return Optional.of(calendar.toInstant());
    }
    return toInstant(date, ZoneOffset.UTC); // the zone is not used for the other types
  }

  public <T extends Temporal, E extends EventSearcher<T>> Stream<E> getEventSearchers(Class<E> eventSearcherClass) {
    Spliterator<? extends EventSearcher> splitIterator = Spliterators.spliteratorUnknownSize(loader.iterator(), Spliterator.ORDERED);

    return StreamSupport.stream(splitIterator, false)
      .filter(eventSearcherClass::isInstance)
      .map(eventSearcherClass::cast);
  }

  @SuppressWarnings("unchecked")
  public <T extends Temporal, E extends EventSearcher<T>> E getEventSearcher(Class<E> eventSearcherClass) {
    return (E) eventSearchers.computeIfAbsent(eventSearcherClass, cls -> {
      List<E> searchers = getEventSearchers(eventSearcherClass).collect(Collectors.toList());
      if (searchers.size() != 1) {
        throw new IllegalStateException("Expected exactly one event searcher of type " + cls.getName() + ", but found: " + searchers);
      }
      return searchers.get(0);
    });
  }

  /**
   * @deprecated the time zone is not used; use {@link #findEvents(Range, String, Class)}
   */
  @Deprecated
  public <T extends Temporal,  E extends EventSearcher<T>> Stream<T> findEvents(Range<Year> range, TimeZone timeZone, String eventSummary, Class<E> eventSearcherClass) {
    return findEvents(range, eventSummary, eventSearcherClass);
  }

  /**
   * @since 1.2.0
   */
  public <T extends Temporal,  E extends EventSearcher<T>> Stream<T> findEvents(Range<Year> range, String eventSummary, Class<E> eventSearcherClass) {
    return getEventSearchers(eventSearcherClass)
      .flatMap(searcher -> searcher.findEvents(range, eventSummary))
      .filter(Objects::nonNull);
  }
}
