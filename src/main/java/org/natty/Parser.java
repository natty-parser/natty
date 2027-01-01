package org.natty;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.Serializable;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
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
import java.util.concurrent.atomic.AtomicBoolean;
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


  private final TimeZone _defaultTimeZone;

  private final Clock _clock;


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
   * Creates a new parser using the given time zone as the default
   * @param defaultTimeZone the timezone
   */
  public Parser(TimeZone defaultTimeZone) {
    this(defaultTimeZone, Clock.systemUTC());
  }

  /**
   * @since 1.1.5
   */
  public Parser(TimeZone defaultTimeZone, Clock clock) {
    this._defaultTimeZone = defaultTimeZone;
    this._clock = clock;
  }

  /**
   * @since 1.1.5
   */
  public Parser(Clock clock) {
    this(TimeZone.getTimeZone(clock.getZone()), clock);
  }

  /**
   * @since 1.1.5
   */
  public Parser(String now, String zoneId) {
    this(
      now == null || now.isEmpty() ?
        Clock.system(zoneId == null || zoneId.isEmpty() ? ZoneId.systemDefault() : ZoneId.of(zoneId)) :
        Clock.fixed(Instant.parse(now), zoneId == null || zoneId.isEmpty() ? ZoneId.systemDefault() : ZoneId.of(zoneId)));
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
      // set as soon as an amount in this stream turns out to be too large to seek by
      AtomicBoolean amountOverflow = new AtomicBoolean();
      List<Token> tokens = ((NattyTokenSource) stream.getTokenSource()).getTokens();
      DateGroup group = singleParse(stream, value, referenceDate, amountOverflow);
      while((group == null || group.getDates().isEmpty()) && !tokens.isEmpty()) {
        if(group == null || group.getDates().isEmpty()) {

          // we have two options:
          // 1. Continuously remove tokens from the end of the stream and re-parse.  This will
          //    recover from the case of an extraneous token at the end of the token stream.
          //    For example, 'june 20th on'
          List<Token> endRemovedTokens = new ArrayList<>(tokens);
          while((group == null || group.getDates().isEmpty()) && !endRemovedTokens.isEmpty()) {
            endRemovedTokens = endRemovedTokens.subList(0, endRemovedTokens.size() - 1);
            TokenStream newStream = new CommonTokenStream(new NattyTokenSource(endRemovedTokens));
            group = singleParse(newStream, value, referenceDate, amountOverflow);
            lastStream = newStream;
          }

          // 2. Continuously look for another possible starting point in the token
          //    stream and re-parse.
          while((group == null || group.getDates().isEmpty()) && !tokens.isEmpty()) {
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
            group = singleParse(newStream, value, referenceDate, amountOverflow);
            lastStream = newStream;
          }
        }
      }

      // If a group with at least one date was found, we'll most likely want to add it to our list,
      // but not if multiple streams were found and the group contains only numeric time information.
      // For example: A full text string of '1' should parse to 1 o'clock, but 'I need 1 hard drive'
      // should result in no groups found.
      if(group != null && !group.getDates().isEmpty() &&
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
   * @param amountOverflow set to true if an amount is too large to seek by. From then on, results
   *     that would skip (a part of) a number are ignored
   * @return
   */
  private DateGroup singleParse(TokenStream stream, String fullText, Date referenceDate, AtomicBoolean amountOverflow) {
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
        walker.getState().setTimeZone(_defaultTimeZone);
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
        // long numbers consist of several tokens, so a retry may have dropped some or all of the digits
        else if(amountOverflow.get() && ignoresDigits(group)) {
          group = null;
        }

      }

    } catch(RecognitionException e) {
      _logger.log(Level.FINE, "Could not parse input", e);
    } catch(ArithmeticException e) {
      _logger.log(Level.FINE, "Amount too large", e);
      amountOverflow.set(true);
    }

    return group;
  }

  /**
   * Determines if the group's text directly follows a number, or ends halfway one. E.g. 'days from now'
   * in '99999999999 days from now' would be tomorrow.
   */
  private static boolean ignoresDigits(DateGroup group) {
    String prefix = group.getPrefix(Integer.MAX_VALUE).trim();
    String text = group.getText();
    String suffix = group.getSuffix(1);
    return (!prefix.isEmpty() && Character.isDigit(prefix.charAt(prefix.length() - 1))) ||
      (!text.isEmpty() && Character.isDigit(text.charAt(text.length() - 1)) &&
        !suffix.isEmpty() && Character.isDigit(suffix.charAt(0)));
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
    return Objects.equals(_defaultTimeZone, parser._defaultTimeZone);
  }
  @Override
  public int hashCode() {
    return Objects.hashCode(_defaultTimeZone);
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
      List<Date> dates = group.getDates();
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
