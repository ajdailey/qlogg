package io.github.ajdailey.qlogg.core.text;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/**
 * Matches a file name against a glob in the syntax of {@code FileSystem.getPathMatcher("glob:")},
 * in time proportional to the pattern's length times the name's: the glob compiles to a
 * nondeterministic automaton that steps over the name once with a set of states, so no pattern
 * backtracks. A name holds no separator, so {@code *} and {@code **} both match any run of chars.
 *
 * <ul>
 *   <li>{@code *} any run, {@code ?} one char, {@code \} escapes the next char.
 *   <li>{@code [abc]}, {@code [a-z]}, {@code [!a-z]}: one char in, or with {@code !} not in, the
 *       set. A {@code -} first or last is literal, and so is {@code \}.
 *   <li>{@code {a,b*,c}}: any one of the alternatives; groups do not nest.
 * </ul>
 *
 * <p>Immutable and thread-safe.
 */
public final class GlobMatcher {
  private static final int LITERAL = 0;
  private static final int ANY = 1;
  private static final int CLASS = 2;
  private static final int SPLIT = 3;
  private static final int JUMP = 4;
  private static final int MATCH = 5;

  /** Per state: its kind. */
  private final int[] kind;

  /** Per state: the char of a literal, the class index, or the first branch of a split. */
  private final int[] arg;

  /** Per state: the next state; the second branch of a split. */
  private final int[] next;

  private final List<CharClass> classes;
  private final int start;
  private final boolean ignoreCase;

  /** A bracket expression: ranges as pairs of inclusive bounds. */
  private record CharClass(char[] ranges, boolean negated) {}

  private GlobMatcher(Builder built, int start, boolean ignoreCase) {
    int size = built.kinds.size();
    kind = new int[size];
    arg = new int[size];
    next = new int[size];
    for (int i = 0; i < size; i++) {
      kind[i] = built.kinds.get(i);
      arg[i] = built.args.get(i);
      next[i] = built.nexts.get(i);
    }
    classes = built.classes;
    this.start = start;
    this.ignoreCase = ignoreCase;
  }

  /**
   * Compiles a glob.
   *
   * @param glob the pattern
   * @param ignoreCase true to compare chars without regard to case
   * @return the matcher
   * @throws IllegalArgumentException when the glob does not parse: a trailing {@code \}, an
   *     unclosed {@code [} or {@code {}, a nested {@code {}, a {@code /} in brackets, or a range
   *     with no start or reversed bounds
   */
  public static GlobMatcher compile(String glob, boolean ignoreCase) {
    Builder builder = new Builder(glob);
    int start = builder.sequence(false);
    if (builder.at < glob.length()) {
      throw new IllegalArgumentException("Unexpected '" + glob.charAt(builder.at) + "' in glob");
    }
    builder.patch(builder.add(MATCH, 0, -1));
    return new GlobMatcher(builder, start, ignoreCase);
  }

  /**
   * Reports whether the whole name matches.
   *
   * @param name the file name
   * @return true on a match
   */
  public boolean matches(CharSequence name) {
    BitSet current = new BitSet(kind.length);
    BitSet following = new BitSet(kind.length);
    int[] stack = new int[kind.length];
    close(start, current, stack);
    for (int i = 0; i < name.length() && !current.isEmpty(); i++) {
      char c = name.charAt(i);
      following.clear();
      for (int s = current.nextSetBit(0); s >= 0; s = current.nextSetBit(s + 1)) {
        if (accepts(s, c)) {
          close(next[s], following, stack);
        }
      }
      BitSet swap = current;
      current = following;
      following = swap;
    }
    for (int s = current.nextSetBit(0); s >= 0; s = current.nextSetBit(s + 1)) {
      if (kind[s] == MATCH) {
        return true;
      }
    }
    return false;
  }

  /** Adds a state and every state its splits and jumps reach to a set. */
  private void close(int from, BitSet set, int[] stack) {
    int top = 0;
    stack[top++] = from;
    while (top > 0) {
      int s = stack[--top];
      if (set.get(s)) {
        continue;
      }
      set.set(s);
      if (kind[s] == SPLIT) {
        stack[top++] = arg[s];
        stack[top++] = next[s];
      } else if (kind[s] == JUMP) {
        stack[top++] = next[s];
      }
    }
  }

  private boolean accepts(int s, char c) {
    switch (kind[s]) {
      case LITERAL:
        return same((char) arg[s], c);
      case ANY:
        return true;
      case CLASS:
        CharClass set = classes.get(arg[s]);
        boolean in = inRanges(set.ranges(), c);
        if (!in && ignoreCase) {
          in =
              inRanges(set.ranges(), Character.toUpperCase(c))
                  || inRanges(set.ranges(), Character.toLowerCase(c));
        }
        return in != set.negated();
      default:
        return false;
    }
  }

  private boolean same(char a, char b) {
    if (a == b) {
      return true;
    }
    return ignoreCase
        && (Character.toUpperCase(a) == Character.toUpperCase(b)
            || Character.toLowerCase(a) == Character.toLowerCase(b));
  }

  private static boolean inRanges(char[] ranges, char c) {
    for (int i = 0; i + 1 < ranges.length; i += 2) {
      if (c >= ranges[i] && c <= ranges[i + 1]) {
        return true;
      }
    }
    return false;
  }

  /**
   * Builds the automaton. Each fragment leaves its unfilled exits in {@link #open}; {@link #patch}
   * points them at the next state.
   */
  private static final class Builder {
    private final String glob;
    private final List<Integer> kinds = new ArrayList<Integer>();
    private final List<Integer> args = new ArrayList<Integer>();
    private final List<Integer> nexts = new ArrayList<Integer>();
    private final List<CharClass> classes = new ArrayList<CharClass>();
    private List<Integer> open = new ArrayList<Integer>();
    private int at;

    Builder(String glob) {
      this.glob = glob;
    }

    int add(int kind, int arg, int next) {
      kinds.add(kind);
      args.add(arg);
      nexts.add(next);
      return kinds.size() - 1;
    }

    /** Points every open exit at a state. */
    void patch(int target) {
      for (int s : open) {
        nexts.set(s, target);
      }
      open = new ArrayList<Integer>();
    }

    /**
     * Compiles items up to the end, or inside a group up to {@code ,} or {@code }}.
     *
     * @return the fragment's first state
     */
    int sequence(boolean inGroup) {
      int first = add(JUMP, 0, -1);
      open.add(first);
      while (at < glob.length()) {
        char c = glob.charAt(at);
        if (inGroup && (c == ',' || c == '}')) {
          break;
        }
        at++;
        switch (c) {
          case '*' -> {
            while (at < glob.length() && glob.charAt(at) == '*') {
              at++;
            }
            int split = add(SPLIT, -1, -1);
            patch(split);
            int any = add(ANY, 0, split);
            args.set(split, any);
            open.add(split);
          }
          case '?' -> single(ANY, 0);
          case '[' -> single(CLASS, bracket());
          case '{' -> group(inGroup);
          case '\\' -> {
            if (at == glob.length()) {
              throw new IllegalArgumentException("No char to escape at the end of the glob");
            }
            single(LITERAL, glob.charAt(at++));
          }
          default -> single(LITERAL, c);
        }
      }
      return first;
    }

    private void single(int kind, int arg) {
      int state = add(kind, arg, -1);
      patch(state);
      open.add(state);
    }

    /** Compiles {@code {a,b}} after its {@code {}. */
    private void group(boolean inGroup) {
      if (inGroup) {
        throw new IllegalArgumentException("Groups in a glob do not nest");
      }
      List<Integer> before = open;
      open = new ArrayList<Integer>();
      List<Integer> exits = new ArrayList<Integer>();
      List<Integer> starts = new ArrayList<Integer>();
      while (true) {
        starts.add(sequence(true));
        exits.addAll(open);
        open = new ArrayList<Integer>();
        if (at == glob.length()) {
          throw new IllegalArgumentException("Missing '}' in glob");
        }
        if (glob.charAt(at++) == '}') {
          break;
        }
      }
      int entry = starts.get(starts.size() - 1);
      for (int i = starts.size() - 2; i >= 0; i--) {
        entry = add(SPLIT, starts.get(i), entry);
      }
      open = before;
      patch(entry);
      open = exits;
    }

    /** Parses a bracket expression after its {@code [}; returns the class index. */
    private int bracket() {
      boolean negated = at < glob.length() && glob.charAt(at) == '!';
      if (negated) {
        at++;
      }
      List<Character> ranges = new ArrayList<Character>();
      if (at < glob.length() && glob.charAt(at) == '-') {
        ranges.add('-');
        ranges.add('-');
        at++;
      }
      boolean rangeStart = false;
      while (true) {
        char c = next();
        if (c == ']') {
          break;
        }
        if (c == '/') {
          throw new IllegalArgumentException("'/' in brackets in glob");
        }
        if (c != '-') {
          ranges.add(c);
          ranges.add(c);
          rangeStart = true;
          continue;
        }
        if (!rangeStart) {
          throw new IllegalArgumentException("Range with no start in glob");
        }
        char hi = next();
        if (hi == ']') {
          ranges.add('-');
          ranges.add('-');
          break;
        }
        if (hi < ranges.get(ranges.size() - 2)) {
          throw new IllegalArgumentException("Reversed range in glob");
        }
        ranges.set(ranges.size() - 1, hi);
        rangeStart = false;
      }
      char[] bounds = new char[ranges.size()];
      for (int i = 0; i < bounds.length; i++) {
        bounds[i] = ranges.get(i);
      }
      classes.add(new CharClass(bounds, negated));
      return classes.size() - 1;
    }

    private char next() {
      if (at == glob.length()) {
        throw new IllegalArgumentException("Missing ']' in glob");
      }
      return glob.charAt(at++);
    }
  }
}
