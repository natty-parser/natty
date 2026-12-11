package org.natty;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.Serializable;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.Temporal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TimeZone;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.antlr.runtime.ANTLRInputStream;
import org.antlr.runtime.CommonTokenStream;
import org.antlr.runtime.RecognitionException;
import org.antlr.runtime.Token;
import org.antlr.runtime.TokenStream;
import org.antlr.runtime.tree.CommonTree;
import org.antlr.runtime.tree.CommonTreeNodeStream;
import org.antlr.runtime.tree.Tree;
import org.natty.generated.DateLexer;
import org.natty.generated.DateParser;
import org.natty.generated.DateWalker;
import org.natty.generated.TreeRewrite;

/**
 *
 * @author Joe Stelmach
 */
public class Parser implements Serializable {

  private static final long serialVersionUID = 233282586086252203L;
  private static final Logger _logger = Logger.getLogger(Parser.class.getName());


  private Clock _clock;

  /**
   * Only set when the parser was created with a {@link TimeZone} whose rules cannot be represented by a {@link ZoneId}
   * (e.g. a custom {@link java.util.SimpleTimeZone}).
   */
  private TimeZone _customTimeZone;

  /**
   * Tokens that should be removed from the end any list of tokens before parsing. These are
   * valid tokens, but could never add any meaningful parsing information when located at the
   * end of a token stream.
   */
  private static final Set<Integer> IGNORED_TRAILING_TOKENS =
    new HashSet<>(Arrays.asList(
      DateLexer.DOT,
      DateLexer.COLON,
      DateLexer.COMMA,
      DateLexer.DASH,
      DateLexer.SLASH,
      DateLexer.PLUS,
      DateLexer.SINGLE_QUOTE)
    );

  /**
   * Pattern that matches a decimal (fractional) amount followed by a duration unit,
   * e.g. "1.5 days", "2.5 hours", "0.5 weeks".
   */
  private static final Pattern FRACTIONAL_DURATION_PATTERN = Pattern.compile(
    "(\\d+\\.\\d+)\\s*(year|month|week|fortnight|day|hour|hr|minute|min|second|sec)s?",
    Pattern.CASE_INSENSITIVE
  );

  /**
   * Creates a new parser using the given zone as the default
   * @param defaultZone the zone
   * @since 1.2.0
   */
  public Parser(ZoneId defaultZone) {
    this(Clock.system(defaultZone));
  }

  /**
   * Creates a new parser using the given time zone as the default
   * @param defaultTimeZone the timezone
   * @deprecated use {@link #Parser(ZoneId)}
   */
  @Deprecated
  public Parser(TimeZone defaultTimeZone) {
    this(defaultTimeZone, Clock.systemUTC());
  }

  /**
   * @since 1.1.5
   * @deprecated use {@link #Parser(Clock)} with {@link Clock#withZone(ZoneId)}
   */
  @Deprecated
  public Parser(TimeZone defaultTimeZone, Clock clock) {
    this(
      clock.withZone(CalendarSource.getZoneId(defaultTimeZone, clock.instant())),
      CalendarSource.customTimeZone(defaultTimeZone)
    );
  }

  /**
   * Creates a new parser using the given clock for 'now', and its zone as the default zone.
   * @since 1.2.0
   */
  public Parser(Clock clock) {
    this(clock, null);
  }

  private Parser(Clock clock, TimeZone customTimeZone) {
    this._clock = clock;
    this._customTimeZone = customTimeZone;
  }

  /**
   * @since 1.2.0
   */
  public Parser(String now, String zoneId) {
    this(now, zoneId == null || zoneId.isEmpty() ? TimeZone.getDefault() : TimeZone.getTimeZone(ZoneId.of(zoneId)));
  }

  /**
   * Private, so a {@code null} zone id still resolves to {@link #Parser(String, String)}
   */
  private Parser(String now, TimeZone timeZone) {
    this(timeZone, clock(now, timeZone));
  }

  private static Clock clock(String now, TimeZone timeZone) {
    if (now == null || now.isEmpty()) {
      return Clock.systemUTC();
    }
    Instant reference = Instant.now();
    return Clock.fixed(parse(now, CalendarSource.getZoneId(timeZone, reference)), ZoneOffset.UTC);
  }

  /**
   * @since 1.2.0
   */
  public Clock getClock() {
    return _clock;

  }

  /**
   * Parsers serialized before 1.2.0 have a {@code _defaultTimeZone} field, which is migrated to the current
   * representation, the same way {@link #Parser(TimeZone, Clock)} does.
   */
  private void readObject(ObjectInputStream in) throws IOException, ClassNotFoundException {
    ObjectInputStream.GetField fields = in.readFields();
    _clock = (Clock) fields.get("_clock", null);
    TimeZone legacyTimeZone = null;
    try {
      legacyTimeZone = (TimeZone) fields.get("_defaultTimeZone", null);
    } catch (IllegalArgumentException e) {
      // not a legacy stream
    }
    if (legacyTimeZone != null) {
      Clock clock = _clock == null ? Clock.systemUTC() : _clock;
      _clock = clock.withZone(CalendarSource.getZoneId(legacyTimeZone, clock.instant()));
      _customTimeZone = CalendarSource.customTimeZone(legacyTimeZone);
    } else {
      _customTimeZone = (TimeZone) fields.get("_customTimeZone", null);
    }
  }

  private TimeZone getTimeZone() {
    return _customTimeZone != null ? _customTimeZone : TimeZone.getTimeZone(_clock.getZone());
  }

  private static Instant parse(String now, ZoneId zoneId) {
    try {
      return Instant.parse(now);
    } catch (DateTimeParseException e) {
      try {
        return ZonedDateTime.parse(now).toInstant();
      } catch (DateTimeParseException e2) {
        return LocalDateTime.parse(now).atZone(zoneId).toInstant();
      }
    }
  }


  private boolean isPossibleDateStartToken(int tokenType) {
    return tokenType != DateLexer.WHITE_SPACE
      && tokenType != DateLexer.UNKNOWN
      && tokenType != DateLexer.ON;
  }

  /**
   * Creates a new parser with no explicit default time zone (default will be {@link TimeZone#getDefault()})
   */
  public Parser() {
    this(TimeZone.getDefault());
  }

  /**
   * Parses the given input value for one or more groups of date alternatives
   *
   * @param value the date to parse
   * @return list of date alternatives
   */
  public List<DateGroup> parse(String value) {
    return parse(value, Date.from(_clock.instant()));
  }

  /**
   * Parses the given input value for one or more groups of
   * date alternatives with relative dates resolved according
   * to referenceDate
   *
   * @param value the date string to parse
   * @param referenceDate the reference date for relative dates
   * @return list of date alternatives
   */
  public List<DateGroup> parse(String value, Date referenceDate) {
    // convert fractional durations (e.g. "1.5 days") to integer sub-unit equivalents
    // that the parser can handle (e.g. "36 hours")
    value = normalizeFractionalDurations(value);

    // lex the input value to obtain our global token stream
    ANTLRInputStream input = null;
    try {
      input = new ANTLRNoCaseInputStream(new ByteArrayInputStream(value.getBytes()));

    } catch (IOException e) {
      _logger.log(Level.WARNING, "could not lex input", e);
    }
    final DateLexer lexer = new DateLexer(input);

    // collect all sub-token streams that may include date information
    final List<TokenStream> streams = collectTokenStreams(new CommonTokenStream(lexer));

    // and parse each of them
    final List<DateGroup> groups = new ArrayList<>();
    TokenStream lastStream;
    for(TokenStream stream:streams) {
      lastStream = stream;
      List<Token> tokens = ((NattyTokenSource) stream.getTokenSource()).getTokens();
      DateGroup group = singleParse(stream, value, referenceDate);
      while((group == null || group.isEmpty()) && !tokens.isEmpty()) {
        if(group == null || group.isEmpty()) {

          // we have two options:
          // 1. Continuously remove tokens from the end of the stream and re-parse.  This will
          //    recover from the case of an extraneous token at the end of the token stream.
          //    For example, 'june 20th on'
          List<Token> endRemovedTokens = new ArrayList<>(tokens);
          while((group == null || group.isEmpty()) && !endRemovedTokens.isEmpty()) {
            endRemovedTokens = endRemovedTokens.subList(0, endRemovedTokens.size() - 1);
            TokenStream newStream = new CommonTokenStream(new NattyTokenSource(endRemovedTokens));
            group = singleParse(newStream, value, referenceDate);
            lastStream = newStream;
          }

          // 2. Continuously look for another possible starting point in the token
          //    stream and re-parse.
          while((group == null || group.isEmpty()) && !tokens.isEmpty()) {
            tokens = tokens.subList(1, tokens.size());
            Iterator<Token> iter = tokens.iterator();
            while(iter.hasNext()) {
              Token token = iter.next();
              if (!isPossibleDateStartToken(token.getType())) {
                iter.remove();
              }
              else {
                break;
              }
            }
            TokenStream newStream = new CommonTokenStream(new NattyTokenSource(tokens));
            group = singleParse(newStream, value, referenceDate);
            lastStream = newStream;
          }
        }
      }

      // If a group with at least one date was found, we'll most likely want to add it to our list,
      // but not if multiple streams were found and the group contains only numeric time information.
      // For example: A full text string of '1' should parse to 1 o'clock, but 'I need 1 hard drive'
      // should result in no groups found.
      if(group != null && !group.isEmpty() &&
          (streams.size() == 1 || !group.isDateInferred() || !isAllNumeric(lastStream))) {

        // Additionally, we'll only accept this group if the associated text does not have an
        // alphabetic character to the immediate left or right, which would indicate a portion
        // of a word was tokenized. For example, 'nightingale' will result in a 'NIGHT' token,
        // but there's clearly no datetime information there.
        group.setFullText(value);
        String prefix = group.getPrefix(1);
        String suffix = group.getSuffix(1);
        if((prefix.isEmpty() || !Character.isLetter(prefix.charAt(0))) &&
           (suffix.isEmpty() || !Character.isLetter(suffix.charAt(0)))) {

          groups.add(group);
        }
      }
    }
    return groups;
  }

  /**
   * Determines if a token stream contains only numeric tokens
   * @param stream
   * @return true if all tokens in the given stream can be parsed as an integer
   */
  private boolean isAllNumeric(TokenStream stream) {
    List<Token> tokens = ((NattyTokenSource) stream.getTokenSource()).getTokens();
    for(Token token:tokens) {
      try {
        Integer.parseInt(token.getText());
      } catch(NumberFormatException e) {
        return false;
      }
    }
    return true;
  }

  /**
   * Parses the token stream for a SINGLE date time alternative.  This
   * method assumes that the entire token stream represents date and or
   * time information (no extraneous tokens)
   *
   * @param stream
   * @return
   */
  private DateGroup singleParse(TokenStream stream, String fullText, Date referenceDate) {
    DateGroup group = null;
    List<Token> tokens = ((NattyTokenSource) stream.getTokenSource()).getTokens();
    if(tokens.isEmpty()) return group;
    StringBuilder tokenString = new StringBuilder();
    for(Token token:tokens) {
      tokenString.append(DateParser.tokenNames[token.getType()]);
      tokenString.append(" ");
    }

    try {
      // parse
      ParseListener listener = new ParseListener();
      DateParser parser = new DateParser(stream, listener);
      DateParser.parse_return parseReturn = parser.parse();

      Tree tree = (Tree) parseReturn.getTree();

      // we only continue if a meaningful syntax tree has been built
      if(tree.getChildCount() > 0) {
        _logger.finer(() -> String.format("PARSE: %s",  tokenString));

        // rewrite the tree (temporary fix for http://www.antlr.org/jira/browse/ANTLR-427)
        CommonTreeNodeStream nodes = new CommonTreeNodeStream(tree);
        TreeRewrite s = new TreeRewrite(nodes);
        tree = (CommonTree)s.downup(tree);

        // and walk it
        nodes = new CommonTreeNodeStream(tree);
        nodes.setTokenStream(stream);
        DateWalker walker = new DateWalker(nodes);
        walker.setReferenceDate(referenceDate);
        walker.getState().setTimeZone(getTimeZone());
        walker.parse();
        Tree finalTree = tree;
        _logger.finer(() -> String.format("AST: %s", finalTree.toStringTree()));

        // run through the results and append the parse information
        group = walker.getState().getDateGroup();
        ParseLocation location = listener.getDateGroupLocation();
        group.setLine(location.getLine());
        group.setText(location.getText());
        group.setPosition(location.getStart());
        group.setSyntaxTree(tree);
        group.setParseLocations(listener.getLocations());
        group.setFullText(fullText);

        // if the group's matching text has an immediate alphabetic prefix or suffix,
        // we ignore this result
        String prefix = group.getPrefix(1);
        String suffix = group.getSuffix(1);
        if((!prefix.isEmpty() && Character.isLetter(prefix.charAt(0))) ||
            (!suffix.isEmpty() && Character.isLetter(suffix.charAt(0)))) {

          group = null;
        }

      }

    } catch(RecognitionException e) {
      _logger.log(Level.FINE, "Could not parse input", e);
    }

    return group;
  }

  /**
   * Scans the given token global token stream for a list of sub-token
   * streams representing those portions of the global stream that
   * may contain date time information
   *
   * @param stream
   * @return
   */
  private List<TokenStream> collectTokenStreams(TokenStream stream) {

    // walk through the token stream and build a collection
    // of sub token streams that represent possible date locations
    List<Token> currentGroup = null;
    List<List<Token>> groups = new ArrayList<>();
    Token currentToken;
    int currentTokenType;
    StringBuilder tokenString = new StringBuilder();
    while((currentToken = stream.getTokenSource().nextToken()).getType() != DateLexer.EOF) {
      currentTokenType = currentToken.getType();
      tokenString.append(DateParser.tokenNames[currentTokenType]).append(" ");

      // we're currently NOT collecting for a possible date group
      if(currentGroup == null) {
        // skip over white space and known tokens that cannot be the start of a date
        if(currentTokenType != DateLexer.WHITE_SPACE &&
            isPossibleDateStartToken(currentTokenType)) {

          currentGroup = new ArrayList<>();
          currentGroup.add(currentToken);
        }
      }

      // we're currently collecting
      else {
        // preserve white space
        if(currentTokenType == DateLexer.WHITE_SPACE) {
          currentGroup.add(currentToken);
        }

        else {
          // if this is an unknown token, we'll close out the current group
          if(currentTokenType == DateLexer.UNKNOWN) {
            addGroup(currentGroup, groups);
            currentGroup = null;
          }
          // otherwise, the token is known and we're currently collecting for
          // a group, so we'll add it to the current group
          else {
            currentGroup.add(currentToken);
          }
        }
      }
    }

    if(currentGroup != null) {
      addGroup(currentGroup, groups);
    }

    _logger.fine(() -> String.format("STREAM: %s",  tokenString));
    List<TokenStream> streams = new ArrayList<>();
    for(List<Token> group:groups) {
      if(!group.isEmpty()) {
        StringBuilder builder = new StringBuilder();
        builder.append("GROUP: ");
        for (Token token : group) {
          builder.append(DateParser.tokenNames[token.getType()]).append(" ");
        }
        _logger.fine(builder::toString);

        streams.add(new CommonTokenStream(new NattyTokenSource(group)));
      }
    }

    return streams;
  }

  /**
   * Cleans up the given group and adds it to the list of groups if still valid
   * @param group
   * @param groups
   */
  private void addGroup(List<Token> group, List<List<Token>> groups) {

    if(group.isEmpty()) return;

    // remove trailing tokens that should be ignored
    while(!group.isEmpty() && IGNORED_TRAILING_TOKENS.contains(
        group.get(group.size() - 1).getType())) {
      group.remove(group.size() - 1);
    }

    // if the group still has some tokens left, we'll add it to our list of groups
    if(!group.isEmpty()) {
      groups.add(group);
    }
  }



  @Override
  public final boolean equals(Object o) {
    if (!(o instanceof Parser)) return false;

    Parser parser = (Parser) o;
    return Objects.equals(_clock, parser._clock) && Objects.equals(_customTimeZone, parser._customTimeZone);
  }
  @Override
  public int hashCode() {
    return Objects.hash(_clock, _customTimeZone);
  }

  /**
   * Converts fractional duration amounts in the input string to integer sub-unit equivalents
   * that the parser's grammar can handle. For example:
   * <ul>
   *   <li>"1.5 days" → "36 hours"</li>
   *   <li>"2.5 hours" → "150 minutes"</li>
   *   <li>"0.5 weeks" → "4 days"</li>
   * </ul>
   *
   * @param value the raw input string
   * @return the input string with fractional durations converted
   */
  static String normalizeFractionalDurations(String value) {
    Matcher matcher = FRACTIONAL_DURATION_PATTERN.matcher(value);
    StringBuffer sb = new StringBuffer();
    while (matcher.find()) {
      double amount = Double.parseDouble(matcher.group(1));
      String unit = matcher.group(2).toLowerCase();
      String replacement = convertFractionalDuration(amount, unit);
      if (replacement != null) {
        matcher.appendReplacement(sb, replacement);
      } else {
        matcher.appendReplacement(sb, matcher.group(0));
      }
    }
    matcher.appendTail(sb);
    return sb.toString();
  }

  private static String convertFractionalDuration(double amount, String unit) {
    long rounded;
    String subUnit;
    switch (unit) {
      case "year":
        rounded = Math.round(amount * 12);
        subUnit = "months";
        break;
      case "month":
        rounded = Math.round(amount * 30);
        subUnit = "days";
        break;
      case "week":
        rounded = Math.round(amount * 7);
        subUnit = "days";
        break;
      case "fortnight":
        rounded = Math.round(amount * 14);
        subUnit = "days";
        break;
      case "day":
        rounded = Math.round(amount * 24);
        subUnit = "hours";
        break;
      case "hour":
      case "hr":
        rounded = Math.round(amount * 60);
        subUnit = "minutes";
        break;
      case "minute":
      case "min":
        rounded = Math.round(amount * 60);
        subUnit = "seconds";
        break;
      case "second":
      case "sec":
        rounded = Math.round(amount);
        subUnit = "seconds";
        break;
      default:
        return null;
    }
    return rounded + " " + subUnit;
  }

  public static void main(String[] args) {
    Parser parser = new Parser();
    String input;
    if (args.length > 0) {
      input = args[0];
    } else {
      input = "next monday at 3pm";
    }
    System.out.println("Parsing input: " + input);
    List<DateGroup> groups = parser.parse(input);
    for (DateGroup group : groups) {
      List<Temporal> dates = group.getTemporals();
      int line = group.getLine();
      int column = group.getPosition();
      String matchingValue = group.getText();
      String syntaxTree = group.getSyntaxTree().toStringTree();
      System.out.println(matchingValue + " " + dates);
      System.out.println(syntaxTree);
      Map<String, List<ParseLocation>> parseMap = group.getParseLocations();
      System.out.println("Parse locations: " + parseMap);
      boolean isRecurring = group.isRecurring();
      if (isRecurring) {

        Date recursUntil = group.getRecursUntil();
        System.out.println("Recurse until: " + parseMap);
      }
    }
  }

}
